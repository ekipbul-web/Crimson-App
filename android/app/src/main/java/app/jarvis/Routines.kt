package app.jarvis

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/** A task Crimson runs by itself at a set time, even when the app is closed. */
class Routine(
    val id: String,
    var name: String,
    var task: String,
    var hour: Int,
    var minute: Int,
    var days: List<Int>,
    var enabled: Boolean,
    var speak: Boolean,
    var last: Long,
    var lastResult: String
)

object Routines {
    private const val KEY = "routines"
    const val ACTION_FIRE = "app.jarvis.ROUTINE_FIRE"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    // ---------- storage ----------

    @Synchronized
    fun load(ctx: Context): MutableList<Routine> {
        val out = ArrayList<Routine>()
        try {
            val arr = JSONArray(prefs(ctx).getString(KEY, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val ds = ArrayList<Int>()
                val da = o.optJSONArray("days")
                if (da != null) {
                    for (k in 0 until da.length()) ds.add(da.getInt(k))
                }
                out.add(
                    Routine(
                        o.getString("id"), o.optString("name"), o.optString("task"),
                        o.optInt("h"), o.optInt("m"), ds,
                        o.optBoolean("on", true), o.optBoolean("speak", true),
                        o.optLong("last", 0L), o.optString("res")
                    )
                )
            }
        } catch (e: Exception) {
        }
        return out
    }

    @Synchronized
    private fun write(ctx: Context, list: List<Routine>) {
        val arr = JSONArray()
        for (r in list) {
            val da = JSONArray()
            for (d in r.days) da.put(d)
            arr.put(
                JSONObject().put("id", r.id).put("name", r.name).put("task", r.task)
                    .put("h", r.hour).put("m", r.minute).put("days", da)
                    .put("on", r.enabled).put("speak", r.speak)
                    .put("last", r.last).put("res", r.lastResult)
            )
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    @Synchronized
    private fun edit(ctx: Context, block: (MutableList<Routine>) -> Unit) {
        val list = load(ctx)
        block(list)
        write(ctx, list)
    }

    private fun nk(s: String): String = s.lowercase(Locale.ROOT)
        .replace('ı', 'i').replace('ş', 's').replace('ç', 'c')
        .replace('ğ', 'g').replace('ö', 'o').replace('ü', 'u')
        .filter { it.isLetterOrDigit() }

    /** Finds a routine by id, exact name, or part of the name. */
    fun find(ctx: Context, key: String): Routine? {
        val list = load(ctx)
        val k = nk(key)
        if (k.isEmpty()) return null
        return list.firstOrNull { it.id == key.trim() }
            ?: list.firstOrNull { nk(it.name) == k }
            ?: list.firstOrNull { nk(it.name).contains(k) || nk(it.task).contains(k) }
    }

    // ---------- changes ----------

    fun create(
        ctx: Context, name: String, task: String, hour: Int, minute: Int, days: List<Int>, speak: Boolean
    ): Routine {
        val id = System.currentTimeMillis().toString(36) + (1000 + (Math.random() * 8999).toInt()).toString(36)
        val cleanDays = days.filter { it in 1..7 }.distinct().sorted()
        val r = Routine(
            id, name.ifBlank { task.take(30) }, task, hour, minute, cleanDays, true, speak, 0L, ""
        )
        edit(ctx) { it.add(r) }
        arm(ctx, r)
        return r
    }

    fun remove(ctx: Context, key: String): Boolean {
        val r = find(ctx, key) ?: return false
        cancel(ctx, r)
        edit(ctx) { list -> list.removeAll { it.id == r.id } }
        return true
    }

    fun setEnabled(ctx: Context, key: String, on: Boolean): Routine? {
        val r = find(ctx, key) ?: return null
        edit(ctx) { list -> list.firstOrNull { it.id == r.id }?.enabled = on }
        r.enabled = on
        arm(ctx, r)
        return r
    }

    fun setSpeak(ctx: Context, id: String, on: Boolean) {
        edit(ctx) { list -> list.firstOrNull { it.id == id }?.speak = on }
    }

    private fun saveResult(ctx: Context, id: String, text: String) {
        edit(ctx) { list ->
            val r = list.firstOrNull { it.id == id }
            if (r != null) {
                r.last = System.currentTimeMillis()
                r.lastResult = text.take(800)
            }
        }
    }

    // ---------- scheduling ----------

    fun nextTime(r: Routine, from: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = from
        c.set(Calendar.HOUR_OF_DAY, r.hour)
        c.set(Calendar.MINUTE, r.minute)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        var guard = 0
        while ((c.timeInMillis <= from || (r.days.isNotEmpty() && !r.days.contains(c.get(Calendar.DAY_OF_WEEK)))) && guard < 9) {
            c.add(Calendar.DAY_OF_MONTH, 1)
            guard++
        }
        return c.timeInMillis
    }

    private fun pending(ctx: Context, r: Routine): PendingIntent {
        val i = Intent(ctx, RoutineReceiver::class.java).setAction(ACTION_FIRE).putExtra("id", r.id)
        i.data = Uri.parse("jarvis://routine/" + r.id)
        return PendingIntent.getBroadcast(
            ctx, r.id.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    fun canExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun exactSettingsIntent(ctx: Context): Intent? {
        if (Build.VERSION.SDK_INT < 31) return null
        return Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun arm(ctx: Context, r: Routine) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(ctx, r)
        if (!r.enabled) {
            am.cancel(pi)
            return
        }
        val at = nextTime(r, System.currentTimeMillis())
        if (canExact(ctx)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun cancel(ctx: Context, r: Routine) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pending(ctx, r))
    }

    fun rearmAll(ctx: Context) {
        try {
            for (r in load(ctx)) arm(ctx, r)
        } catch (e: Exception) {
        }
    }

    // ---------- text ----------

    fun describe(r: Routine, en: Boolean): String {
        val time = String.format(Locale.US, "%02d:%02d", r.hour, r.minute)
        return time + " " + daysText(r.days, en)
    }

    fun daysText(days: List<Int>, en: Boolean): String {
        if (days.isEmpty() || days.size == 7) return tx(en, "her gün", "every day")
        if (days.toSet() == setOf(2, 3, 4, 5, 6)) return tx(en, "hafta içi", "weekdays")
        if (days.toSet() == setOf(1, 7)) return tx(en, "hafta sonu", "weekends")
        val tr = arrayOf("", "Paz", "Pzt", "Sal", "Çar", "Per", "Cum", "Cmt")
        val e = arrayOf("", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        return days.joinToString(", ") { if (en) e[it] else tr[it] }
    }

    // ---------- running ----------

    /** Runs the task, shows the result in a notification and reads it aloud. Blocks, call off the main thread. */
    fun execute(ctx: Context, r: Routine) {
        Usage.init(ctx)
        val en = isEn(ctx)
        var ok = true
        val result: String = try {
            Agent.run(ctx, r.task)
        } catch (e: Exception) {
            ok = false
            tx(en, "Rutin çalışmadı: ", "The routine failed: ") + e.message.orEmpty().take(140)
        }
        saveResult(ctx, r.id, result)
        notifyResult(ctx, r.name, result)
        if (ok && r.speak) {
            val sp = Speaker(ctx)
            try {
                sp.speak(result, if (en) "en-US" else "tr-TR")
            } catch (e: Exception) {
            } finally {
                sp.shutdown()
            }
        }
    }

    fun notifyResult(ctx: Context, title: String, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel("jarvis_routine", "Crimson rutinler", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            ctx, 4, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(ctx, "jarvis_routine")
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Crimson · " + title)
            .setContentText(text.take(120))
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() % 100000).toInt() + 2000, n)
    }

    /** Starts a run now, from the app or from the alarm. */
    fun start(ctx: Context, id: String) {
        ctx.startForegroundService(Intent(ctx, RoutineService::class.java).putExtra("id", id))
    }
}

/** The alarm went off: plan the next run, then start the service that does the work. */
class RoutineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val r = Routines.find(context, id) ?: return
        if (!r.enabled) return
        Routines.arm(context, r)
        try {
            Routines.start(context, id)
        } catch (e: Exception) {
            Routines.notifyResult(
                context, r.name,
                tx(isEn(context), "Rutin başlatılamadı. Pil kısıtlamasını kaldırıp uygulamayı bir kez aç.",
                    "The routine could not start. Remove battery restrictions and open the app once.")
            )
        }
    }
}

/** After a reboot, an update or a clock change the alarms are planned again. */
class RoutineBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Routines.rearmAll(context)
    }
}

/** Foreground service that runs one routine, so the work survives while the screen is off. */
class RoutineService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id")
        val r = if (id == null) null else Routines.find(this, id)
        startFg(r?.name ?: "Crimson")
        if (r == null) {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val svc = this
        Thread {
            val pm = svc.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:routine")
            wl.acquire(4 * 60 * 1000L)
            try {
                Routines.execute(svc, r)
            } catch (e: Exception) {
            } finally {
                if (wl.isHeld) wl.release()
                svc.stopForeground(Service.STOP_FOREGROUND_REMOVE)
                svc.stopSelf(startId)
            }
        }.start()
        return START_NOT_STICKY
    }

    private fun startFg(name: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel("jarvis_routine_run", "Crimson çalışıyor", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, "jarvis_routine_run")
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Crimson")
            .setContentText(name)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(7001, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(7001, n)
        }
    }
}
