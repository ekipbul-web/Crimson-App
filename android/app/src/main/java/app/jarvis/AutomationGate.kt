package app.jarvis

import org.json.JSONObject

/**
 * Shared policy for every foreground tool call. Voice input and typed prompts both reach
 * MainActivity.runTool(), so neither path can bypass this gate.
 */
object AutomationGate {
    private fun value(a: JSONObject, key: String, fallback: String = ""): String =
        a.optString(key, fallback).trim().take(180)

    fun confirmation(name: String, a: JSONObject, en: Boolean): String? {
        val target = when (name) {
            "smart_home" -> {
                val action = value(a, "action")
                if (action == "status") return null
                (if (en) "control smart-home device " else "akıllı ev cihazını yönet: ") +
                    value(a, "device") + " (" + action + ")"
            }
            "create_routine" -> (if (en) "create a scheduled routine: " else "zamanlanmış rutin oluştur: ") + value(a, "task")
            "delete_routine" -> (if (en) "delete routine " else "rutini sil: ") + value(a, "name")
            "toggle_routine" -> (if (en) "change routine state: " else "rutin durumunu değiştir: ") +
                value(a, "name") + " → " + (if (a.optBoolean("enabled", true)) "on" else "off")
            "delete_macro" -> (if (en) "delete saved automation " else "kayıtlı otomasyonu sil: ") + value(a, "name")
            "forget" -> (if (en) "delete saved memories matching " else "eşleşen hafıza kayıtlarını sil: ") + value(a, "text")
            "set_alarm" -> (if (en) "set an alarm for " else "alarm kur: ") +
                String.format(java.util.Locale.US, "%02d:%02d", a.optInt("hour"), a.optInt("minute"))
            "set_timer" -> (if (en) "start a timer for " else "zamanlayıcı başlat: ") +
                a.optInt("seconds").toString() + (if (en) " seconds" else " saniye")
            "whatsapp_message" -> (if (en) "open a WhatsApp draft for " else "WhatsApp mesaj taslağı aç: ") +
                value(a, "to") + " — " + value(a, "text")
            "email_compose" -> (if (en) "open an email draft for " else "e-posta taslağı aç: ") +
                value(a, "to") + " — " + value(a, "subject")
            "clipboard_set" -> (if (en) "replace the clipboard with " else "panodaki içeriği değiştir: ") + value(a, "text")
            "clipboard_get" -> if (en) "read private clipboard content" else "panodaki özel içeriği oku"
            "read_notifications" -> if (en) "read recent phone notifications" else "telefondaki son bildirimleri oku"
            "open_settings" -> (if (en) "open system settings: " else "sistem ayarlarını aç: ") + value(a, "page")
            "set_ringer" -> (if (en) "change the phone ringer mode to " else "telefon zil modunu değiştir: ") + value(a, "mode")
            "save_place" -> (if (en) "save this location as " else "bu konumu şu adla kaydet: ") + value(a, "name")
            else -> return null
        }
        return target
    }

    /** Shared risk rules used by both AI tool calls and accessibility-level screen actions. */
    fun requiresTapConfirmation(dangerousLabel: Boolean, sensitivePackage: Boolean, coordinateOnly: Boolean): Boolean =
        dangerousLabel || sensitivePackage || coordinateOnly

    fun requiresGlobalConfirmation(action: String): Boolean =
        action.lowercase(java.util.Locale.ROOT) in setOf("home", "recents", "notifications", "quick_settings", "lock_screen")

    /** These tools leave Crimson's screen and need a fresh accessibility read before another step. */
    fun needsVisibleVerification(name: String): Boolean = name in setOf(
        "open_app", "open_url", "navigate", "play_music", "open_settings",
        "whatsapp_message", "email_compose", "set_alarm", "set_timer"
    )
}
