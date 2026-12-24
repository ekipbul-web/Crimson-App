package app.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * "Hey Crimson": listens offline for the word Crimson with a small Vosk model, then opens the app.
 * The microphone is released whenever the app itself needs it (see [setActive]).
 */
class WakeService : Service() {

    companion object {
        const val ACTION_STOP = "app.jarvis.WAKE_STOP"
        private const val CH_LISTEN = "jarvis_wake"
        private const val CH_ALERT = "jarvis_alert"
        private const val ID_LISTEN = 41
        private const val ID_ALERT = 42
        private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
        private const val GRAMMAR = "[\"crimson\", \"[unk]\"]"

        @Volatile
        var instance: WakeService? = null

        @Volatile
        var desired = false

        @Volatile
        var status = ""

        /** True when the wake word should be listened for right now. */
        fun setActive(on: Boolean) {
            desired = on
            instance?.poke()
        }

        fun cancelAlert(ctx: Context) {
            try {
                (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID_ALERT)
            } catch (e: Exception) {
            }
        }
    }

    private lateinit var thread: HandlerThread
    private lateinit var h: Handler
    private var model: Model? = null
    private var speech: SpeechService? = null
    private var lastWake = 0L
    private var lastShown = ""
    private var lastNote = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        makeChannels()
        try {
            val n = buildNotification("Crimson hazırlanıyor…")
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID_LISTEN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(ID_LISTEN, n)
            }
        } catch (e: Exception) {
            status = "Başlatılamadı: " + (e.message ?: e.javaClass.simpleName).take(80)
            stopSelf()
            return
        }
        thread = HandlerThread("jarvis-wake")
        thread.start()
        h = Handler(thread.looper)
        instance = this
        h.post { prepare() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences("jarvis", MODE_PRIVATE).edit().putBoolean("wake_on", false).apply()
            status = "Kapalı"
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        instance = null
        if (this::h.isInitialized) {
            h.post { stopListening() }
            thread.quitSafely()
        }
        model = null
        super.onDestroy()
    }

    // ---------- model ----------

    private fun prepare() {
        try {
            val dir = ensureModel() ?: return
            model = Model(dir.absolutePath)
            status = "Hazır"
            apply()
        } catch (e: Throwable) {
            status = "Hata: " + (e.message ?: e.javaClass.simpleName).take(80)
            updateNote(status)
        }
    }

    private fun ensureModel(): File? {
        val root = File(filesDir, "vosk")
        val modelDir = File(root, "model")
        if (File(modelDir, ".ok").exists()) return modelDir
        root.mkdirs()
        status = "Model indiriliyor"
        val zip = File(cacheDir, "vosk-model.zip")
        download(zip)
        val tmp = File(root, "tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        unzip(zip, tmp)
        zip.delete()
        val inner = tmp.listFiles()?.firstOrNull { it.isDirectory && File(it, "am").exists() }
            ?: (if (File(tmp, "am").exists()) tmp else null)
        if (inner == null) {
            status = "Model dosyası beklenen düzende değil"
            updateNote(status)
            return null
        }
        modelDir.deleteRecursively()
        if (!inner.renameTo(modelDir)) throw IOException("model klasörü taşınamadı")
        File(modelDir, ".ok").writeText("ok")
        tmp.deleteRecursively()
        return modelDir
    }

    private fun download(dest: File) {
        val c = URL(MODEL_URL).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("indirme HTTP " + code)
            val total = c.contentLength.toLong()
            c.inputStream.use { ins ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(65536)
                    var done = 0L
                    var lastShow = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastShow > 1500) {
                            lastShow = now
                            val shown = if (total > 0) "%" + (done * 100 / total) else (done / 1_000_000).toString() + " MB"
                            updateNote("Model indiriliyor " + shown)
                        }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }

    private fun unzip(zip: File, dest: File) {
        val base = dest.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                val f = File(dest, e.name)
                if (!f.canonicalPath.startsWith(base)) throw IOException("geçersiz zip kaydı")
                if (e.isDirectory) {
                    f.mkdirs()
                } else {
                    f.parentFile?.mkdirs()
                    FileOutputStream(f).use { zin.copyTo(it) }
                }
                zin.closeEntry()
                e = zin.nextEntry
            }
        }
    }

    // ---------- listening ----------

    private fun poke() {
        if (this::h.isInitialized) h.post { apply() }
    }

    private fun apply() {
        val m = model ?: return
        if (desired && speech == null) {
            startListening(m)
        } else if (!desired && speech != null) {
            stopListening()
            updateNote("Duraklatıldı (Crimson açık)")
        } else if (!desired) {
            updateNote("Duraklatıldı (Crimson açık)")
        }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {
            heard(hypothesis)
        }

        override fun onResult(hypothesis: String?) {
            heard(hypothesis)
        }

        override fun onFinalResult(hypothesis: String?) {
            heard(hypothesis)
        }

        override fun onError(exception: Exception?) {
            status = "Hata: " + (exception?.message ?: "ses hatası").take(80)
            updateNote(status)
        }

        override fun onTimeout() {}
    }

    private fun startListening(m: Model) {
        try {
            val rec = Recognizer(m, 16000.0f, GRAMMAR)
            val ss = SpeechService(rec, 16000.0f)
            ss.startListening(listener)
            speech = ss
            status = "Dinliyor"
            updateNote("Dinliyor: \"Crimson\" de")
        } catch (e: Throwable) {
            status = "Hata: " + (e.message ?: e.javaClass.simpleName).take(80)
            updateNote(status)
        }
    }

    private fun stopListening() {
        val ss = speech ?: return
        speech = null
        try {
            ss.stop()
            ss.shutdown()
        } catch (e: Throwable) {
        }
    }

    private fun heard(raw: String?) {
        if (raw == null) return
        val parsed = try {
            val o = JSONObject(raw)
            o.optString("text", o.optString("partial", ""))
        } catch (e: Exception) {
            ""
        }
        val txt = parsed.lowercase(Locale.ROOT)
        if (txt.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        if (txt.contains("crimson")) {
            if (now - lastWake < 5000L) return
            lastWake = now
            if (this::h.isInitialized) {
                h.post {
                    stopListening()
                    launch()
                }
                // If the app did not come to the front, start listening again.
                h.postDelayed({ if (desired) apply() }, 9000L)
            }
            return
        }
        if (txt != lastShown && now - lastNote > 2500L) {
            lastShown = txt
            updateNote("Son duyulan: " + txt.take(40))
        }
    }

    private fun launch() {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            .putExtra("listen", true)
            .putExtra("wake", true)
        try {
            val acc = JarvisAccess.instance
            if (acc != null) acc.startActivity(i) else startActivity(i)
        } catch (e: Exception) {
        }
        // Backup for phones that block starting the app from the background.
        try {
            val pi = PendingIntent.getActivity(
                this, 7, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(this, CH_ALERT)
                .setSmallIcon(R.drawable.ic_tile)
                .setContentTitle("Crimson")
                .setContentText("Dinliyorum, açmak için dokun")
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
                .build()
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID_ALERT, n)
        } catch (e: Exception) {
        }
    }

    // ---------- notification ----------

    private fun makeChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_LISTEN, "Hey Crimson", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, "Crimson çağrısı", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, WakeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        @Suppress("DEPRECATION")
        return Notification.Builder(this, CH_LISTEN)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Crimson")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(R.drawable.ic_tile, "Kapat", stop)
            .build()
    }

    private fun updateNote(text: String) {
        lastNote = SystemClock.elapsedRealtime()
        try {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(ID_LISTEN, buildNotification(text))
        } catch (e: Exception) {
        }
    }
}
