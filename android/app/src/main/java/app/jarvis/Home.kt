package app.jarvis

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/** A plug or light reached with a plain web address (Shelly, Tasker, IFTTT, a custom bridge...). */
class Hook(val name: String, val on: String, val off: String, val toggle: String)

/**
 * Smart home control. Two ways: the Home Assistant REST API (lights, plugs, fans, scenes are found by name)
 * and webhook devices that the user adds by hand. Doors, garages and locks are deliberately not supported.
 */
object Home {
    private class Dev(val domain: String, val entity: String, val name: String)

    private val DOMAINS = setOf("light", "switch", "input_boolean", "fan", "cover", "scene", "script")
    private val BLOCKED_CLASSES = setOf("garage", "gate", "door", "garage_door")

    @Volatile
    private var cached: List<Dev> = emptyList()

    @Volatile
    private var cachedAt = 0L

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    private fun nk(s: String): String = s.replace('İ', 'i').lowercase(Locale.ROOT)
        .replace('ı', 'i').replace('ş', 's').replace('ç', 'c')
        .replace('ğ', 'g').replace('ö', 'o').replace('ü', 'u')
        .filter { it.isLetterOrDigit() }

    // ---------- settings ----------

    fun haUrl(ctx: Context): String {
        var u = (prefs(ctx).getString("ha_url", "") ?: "").trim().trimEnd('/')
        if (u.isNotEmpty() && !u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u
        return u
    }

    fun haToken(ctx: Context): String = Secrets.get(prefs(ctx), "ha_token").trim()

    fun haConfigured(ctx: Context): Boolean = haUrl(ctx).isNotEmpty() && haToken(ctx).isNotEmpty()

    fun hooks(ctx: Context): MutableList<Hook> {
        val out = ArrayList<Hook>()
        try {
            val arr = JSONArray(prefs(ctx).getString("webhooks", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Hook(o.optString("name"), o.optString("on"), o.optString("off"), o.optString("toggle")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun saveHooks(ctx: Context, list: List<Hook>) {
        val arr = JSONArray()
        for (h in list) {
            arr.put(JSONObject().put("name", h.name).put("on", h.on).put("off", h.off).put("toggle", h.toggle))
        }
        prefs(ctx).edit().putString("webhooks", arr.toString()).apply()
    }

    fun configured(ctx: Context): Boolean = haConfigured(ctx) || hooks(ctx).isNotEmpty()

    // ---------- Home Assistant ----------

    private fun auth(ctx: Context): Map<String, String> = mapOf("Authorization" to ("Bearer " + haToken(ctx)))

    private fun states(ctx: Context, force: Boolean): List<Dev> {
        val now = System.currentTimeMillis()
        if (!force && cached.isNotEmpty() && now - cachedAt < 45000L) return cached
        val text = Net.get(haUrl(ctx) + "/api/states", auth(ctx), 15000)
        val arr = JSONArray(text)
        val out = ArrayList<Dev>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val entity = o.optString("entity_id")
            val domain = entity.substringBefore(".")
            if (domain !in DOMAINS) continue
            val attrs = o.optJSONObject("attributes")
            val cls = attrs?.optString("device_class").orEmpty()
            if (domain == "cover" && cls in BLOCKED_CLASSES) continue
            val name = attrs?.optString("friendly_name").orEmpty().ifEmpty { entity }
            out.add(Dev(domain, entity, name))
        }
        cached = out
        cachedAt = now
        return out
    }

    /** For the settings screen: connects once and says what was found. */
    fun test(ctx: Context): String {
        val en = isEn(ctx)
        if (!haConfigured(ctx)) return tx(en, "Home Assistant adresi ve token girilmemiş.", "Home Assistant address and token are not set.")
        return try {
            val list = states(ctx, true)
            tx(en, "Bağlandı. ", "Connected. ") + list.size + tx(en, " cihaz bulundu.", " devices found.")
        } catch (e: ApiError) {
            if (e.code == 401) tx(en, "Token reddedildi (401).", "The token was rejected (401).") else "HTTP " + e.code
        } catch (e: Exception) {
            tx(en, "Bağlanılamadı: ", "Could not connect: ") + e.javaClass.simpleName + " " + e.message.orEmpty().take(80)
        }
    }

    fun list(ctx: Context): String {
        val sb = StringBuilder()
        for (h in hooks(ctx)) sb.append("- ").append(h.name).append(" (webhook: on/off").append(if (h.toggle.isNotEmpty()) "/toggle" else "").append(")\n")
        if (haConfigured(ctx)) {
            try {
                for (d in states(ctx, false).take(60)) sb.append("- ").append(d.name).append(" (").append(d.domain).append(")\n")
            } catch (e: Exception) {
                sb.append("error: Home Assistant is not reachable (").append(e.javaClass.simpleName).append(")\n")
            }
        }
        return if (sb.isEmpty()) "no smart home devices are set up" else sb.toString().trim()
    }

    // ---------- acting ----------

    fun act(ctx: Context, device: String, actionRaw: String, value: Int): String {
        val action = actionRaw.lowercase(Locale.ROOT).trim()
        if (action != "on" && action != "off" && action != "toggle" && action != "status" && action != "set") {
            return "error: action must be on, off, toggle, status or set"
        }
        val k = nk(device)
        if (k.isEmpty()) return "error: no device given"

        val saved = hooks(ctx)
        val h = saved.firstOrNull { nk(it.name) == k }
            ?: saved.firstOrNull { nk(it.name).contains(k) || k.contains(nk(it.name)) }
        if (h != null) return webhook(h, action)

        if (!haConfigured(ctx)) {
            return "error: there is no smart home device named " + device +
                " and Home Assistant is not set up. Tell the user to add devices under More, Smart home."
        }
        return try {
            actHa(ctx, device, k, action, value)
        } catch (e: ApiError) {
            when (e.code) {
                401 -> "error: Home Assistant rejected the token"
                404 -> "error: Home Assistant does not know that service"
                else -> "error: Home Assistant answered HTTP " + e.code
            }
        } catch (e: IOException) {
            "error: cannot reach Home Assistant. The phone may not be on the home network (" + e.javaClass.simpleName + ")"
        }
    }

    private fun find(ctx: Context, device: String, k: String, force: Boolean): List<Dev> {
        val devs = states(ctx, force)
        val exact = devs.filter { nk(it.name) == k || it.entity.lowercase(Locale.ROOT) == device.trim().lowercase(Locale.ROOT) }
        if (exact.isNotEmpty()) return exact
        return devs.filter { nk(it.name).contains(k) }
    }

    private fun actHa(ctx: Context, device: String, k: String, action: String, value: Int): String {
        var match = find(ctx, device, k, false)
        if (match.isEmpty()) match = find(ctx, device, k, true)
        if (match.isEmpty()) {
            val known = states(ctx, false).take(15).joinToString(", ") { it.name }
            return "error: no device named " + device + ". Known devices: " + known
        }
        if (match.size > 1) {
            return "error: several devices match: " + match.take(5).joinToString(", ") { it.name } + ". Ask the user which one."
        }
        val d = match[0]
        val base = haUrl(ctx)

        if (action == "status") {
            val o = JSONObject(Net.get(base + "/api/states/" + d.entity, auth(ctx), 12000))
            val attrs = o.optJSONObject("attributes")
            val br = attrs?.optInt("brightness", -1) ?: -1
            return d.name + " is " + o.optString("state") + (if (br >= 0) ", brightness " + (br * 100 / 255) + " percent" else "")
        }

        val data = JSONObject().put("entity_id", d.entity)
        val service: String
        if (d.domain == "scene" || d.domain == "script") {
            if (action != "on") return "error: " + d.name + " is a " + d.domain + " and can only be started (on)"
            service = "turn_on"
        } else if (d.domain == "cover") {
            service = when (action) {
                "on" -> "open_cover"
                "off" -> "close_cover"
                "toggle" -> "toggle"
                else -> return "error: covers support on, off and toggle"
            }
        } else if (action == "set") {
            if (value !in 1..100) return "error: value must be 1 to 100"
            if (d.domain == "light") {
                service = "turn_on"
                data.put("brightness_pct", value)
            } else if (d.domain == "fan") {
                service = "set_percentage"
                data.put("percentage", value)
            } else {
                return "error: set works only for lights (brightness) and fans (speed)"
            }
        } else {
            service = when (action) {
                "on" -> "turn_on"
                "off" -> "turn_off"
                else -> "toggle"
            }
            if (action == "on" && d.domain == "light" && value in 1..100) data.put("brightness_pct", value)
        }
        val beforeState = if (action == "toggle") {
            try {
                JSONObject(Net.get(base + "/api/states/" + d.entity, auth(ctx), 12000)).optString("state")
            } catch (e: Exception) {
                ""
            }
        } else ""
        Net.request("POST", base + "/api/services/" + d.domain + "/" + service, auth(ctx), data.toString(), 15000)
        cachedAt = 0L

        if (d.domain == "scene" || d.domain == "script") {
            return "warning: Home Assistant accepted the " + d.name + " action, but the final scene/script state cannot be independently verified"
        }

        val after = try {
            JSONObject(Net.get(base + "/api/states/" + d.entity, auth(ctx), 12000))
        } catch (e: Exception) {
            return "warning: Home Assistant accepted the command for " + d.name +
                ", but read-back verification failed; check the device before assuming it completed"
        }
        val actual = after.optString("state")
        val attrs = after.optJSONObject("attributes")
        val expected = when (d.domain) {
            "cover" -> when (action) {
                "on" -> "open"
                "off" -> "closed"
                "toggle" -> if (beforeState == "open") "closed" else "open"
                else -> ""
            }
            else -> when (action) {
                "on", "set" -> "on"
                "off" -> "off"
                "toggle" -> if (beforeState == "on") "off" else "on"
                else -> ""
            }
        }
        if (expected.isNotEmpty() && actual != expected) {
            return "warning: command accepted for " + d.name + ", but read-back state is " + actual +
                " (expected " + expected + "); the device result is not verified"
        }
        if (action == "set") {
            val actualPercent = if (d.domain == "light") {
                val brightness = attrs?.optInt("brightness", -1) ?: -1
                if (brightness < 0) -1 else brightness * 100 / 255
            } else {
                attrs?.optInt("percentage", -1) ?: -1
            }
            if (actualPercent < 0 || kotlin.math.abs(actualPercent - value) > 4) {
                return "warning: " + d.name + " is on, but requested " + value +
                    " percent was not confirmed (read-back " + actualPercent + " percent)"
            }
        }
        return "verified: " + d.name + " is " + actual +
            (if (action == "set") ", " + value + " percent confirmed" else "")
    }

    // ---------- webhooks ----------

    private fun webhook(h: Hook, action: String): String {
        if (action == "status" || action == "set") return "error: " + h.name + " only supports on, off and toggle"
        val raw = when (action) {
            "on" -> h.on
            "off" -> h.off
            else -> h.toggle
        }
        if (raw.isBlank()) return "error: no address is saved for " + action + " on " + h.name
        var method = "GET"
        var url = raw.trim()
        if (url.uppercase(Locale.ROOT).startsWith("POST ")) {
            method = "POST"
            url = url.substring(5).trim()
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) return "error: the saved address is not valid"
        return try {
            Net.request(method, url, emptyMap(), if (method == "POST") "{}" else null, 10000)
            "warning: webhook accepted for " + h.name + " (HTTP success); physical device state is not independently verified"
        } catch (e: ApiError) {
            "error: the device answered HTTP " + e.code
        } catch (e: IOException) {
            "error: cannot reach " + h.name + " (" + e.javaClass.simpleName + ")"
        }
    }
}
