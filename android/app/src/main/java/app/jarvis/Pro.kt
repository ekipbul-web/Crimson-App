package app.jarvis

import android.content.SharedPreferences
import android.graphics.Color
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Every outside address the app can open. */
object Links {
    const val SUPPORT = "https://donate.bynogame.com/crimson"
    const val TELEGRAM = "https://t.me/+ExCaZUzHODQxMjZi"
    const val INSTAGRAM = "https://www.instagram.com/tuncayskay"
    const val SITE = "https://crimson-hroc.onrender.com"
    const val PRIVACY = "https://crimson-hroc.onrender.com/privacy.html"
    const val REPO = "https://github.com/ekipbul-web/Crimson-App"
    const val ISSUES = "https://github.com/ekipbul-web/Crimson-App/issues/new"
    const val RELEASES = "https://github.com/ekipbul-web/Crimson-App/releases/latest"
    const val LATEST_API = "https://api.github.com/repos/ekipbul-web/Crimson-App/releases/latest"
}

/** API keys are stored encrypted with a key that never leaves the Android Keystore. */
object Secrets {
    private const val ALIAS = "crimson_secrets_v1"
    private const val PFX = "enc1:"

    fun isSecret(name: String): Boolean = name == "api_key" || name.startsWith("key_") || name == "ha_token"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        val existing = ks.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun enc(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
            PFX + Base64.encodeToString(c.iv + ct, Base64.NO_WRAP)
        } catch (e: Exception) {
            // Fail closed: never persist an API key or token as plaintext.
            throw IllegalStateException("Could not encrypt this secret with Android Keystore. Nothing was saved.", e)
        }
    }

    fun dec(stored: String): String {
        if (!stored.startsWith(PFX)) return stored
        return try {
            val raw = Base64.decode(stored.substring(PFX.length), Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
        } catch (e: Exception) {
            ""
        }
    }

    fun get(p: SharedPreferences, name: String): String = dec(p.getString(name, "") ?: "")

    fun put(ed: SharedPreferences.Editor, name: String, value: String): SharedPreferences.Editor =
        ed.putString(name, enc(value))

    /** Encrypts keys saved by older versions in plain text. */
    fun migrate(p: SharedPreferences) {
        val ed = p.edit()
        var changed = false
        for ((k, v) in p.all) {
            if (isSecret(k) && v is String && v.isNotEmpty() && !v.startsWith(PFX)) {
                try {
                    val encrypted = enc(v)
                    if (encrypted.startsWith(PFX)) {
                        ed.putString(k, encrypted)
                        changed = true
                    }
                } catch (_: Exception) {
                    // Keep an existing legacy value untouched if migration fails.
                    // New writes are always fail-closed in enc()/put().
                }
            }
        }
        if (changed) ed.apply()
    }

    fun wipe() {
        try {
            val ks = KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            ks.deleteEntry(ALIAS)
        } catch (e: Exception) {
        }
    }
}

/** Accent colour choices and the light/dark palette. */
object Pal {
    class Theme(val id: String, val tr: String, val en: String, val accent: Int, val soft: Int, val dim: Int)

    val themes: List<Theme> = listOf(
        Theme("red", "Kan kırmızısı", "Blood red", Color.parseColor("#E5233A"), Color.parseColor("#FF6B7B"), Color.parseColor("#8A0F1E")),
        Theme("blue", "Okyanus mavisi", "Ocean blue", Color.parseColor("#2F8CFF"), Color.parseColor("#7DB6FF"), Color.parseColor("#154C99")),
        Theme("green", "Zümrüt yeşili", "Emerald", Color.parseColor("#1FBF75"), Color.parseColor("#6FE0A8"), Color.parseColor("#0F6B42")),
        Theme("purple", "Mor", "Violet", Color.parseColor("#9B5CF5"), Color.parseColor("#C7A2FF"), Color.parseColor("#52299A")),
        Theme("orange", "Turuncu", "Orange", Color.parseColor("#FF8A1F"), Color.parseColor("#FFB366"), Color.parseColor("#9A4F0B"))
    )

    var accent: Int = themes[0].accent
    private var softBase: Int = themes[0].soft
    var dim: Int = themes[0].dim
    var light: Boolean = false

    private fun darker(c: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        hsv[2] = hsv[2] * 0.78f
        return Color.HSVToColor(hsv)
    }

    val soft: Int get() = if (light) darker(accent) else softBase
    val tint: Int get() = (accent and 0x00FFFFFF) or 0x26000000
    val glow: Int get() = (accent and 0x00FFFFFF) or 0x33000000
    val glow0: Int get() = accent and 0x00FFFFFF

    val bg: Int get() = Color.parseColor(if (light) "#FBF6F6" else "#0A0406")
    val panel: Int get() = Color.parseColor(if (light) "#FFFFFF" else "#150A0D")
    val line: Int get() = Color.parseColor(if (light) "#E6D2D5" else "#3A1219")
    val fg: Int get() = Color.parseColor(if (light) "#2A1115" else "#F4E7E9")
    val mute: Int get() = Color.parseColor(if (light) "#6F565B" else "#A88F95")
    val row: Int get() = Color.parseColor(if (light) "#F5ECEC" else "#1D0E12")
    val codeBg: Int get() = Color.parseColor(if (light) "#EFE2E4" else "#2A1015")
    val grid: Int get() = Color.parseColor(if (light) "#F1E4E6" else "#1B0A0E")
    val amber: Int get() = Color.parseColor(if (light) "#B36B00" else "#FFB23E")
    val danger: Int get() = Color.parseColor(if (light) "#C25E00" else "#FF9F43")
    val dialog: Int get() = if (light) R.style.JarvisDialogLight else R.style.JarvisDialog

    var bgStyle: Int = 0
    var animLevel: Int = 1
    val animFactor: Float get() = when (animLevel) { 0 -> 0.35f; 2 -> 1.5f; else -> 1f }
    val fontFamilies = listOf("sans-serif", "serif", "sans-serif-condensed", "monospace", "casual")

    fun softOf(c: Int): Int {
        val h = FloatArray(3)
        Color.colorToHSV(c, h)
        h[1] = (h[1] * 0.55f).coerceIn(0f, 1f)
        h[2] = 1f
        return Color.HSVToColor(h)
    }

    fun dimOf(c: Int): Int {
        val h = FloatArray(3)
        Color.colorToHSV(c, h)
        h[2] = h[2] * 0.55f
        return Color.HSVToColor(h)
    }

    fun current(p: SharedPreferences): Theme {
        val id = p.getString("theme", "red")
        if (id == "custom") {
            val c = p.getInt("custom_accent", themes[0].accent)
            return Theme("custom", "Özel renk", "Custom color", c, softOf(c), dimOf(c))
        }
        return themes.firstOrNull { it.id == id } ?: themes[0]
    }

    /** theme_mode: 0 dark, 1 light, 2 follow the system. */
    fun load(p: SharedPreferences, ctx: android.content.Context? = null) {
        val t = current(p)
        accent = t.accent
        softBase = t.soft
        dim = t.dim
        bgStyle = p.getInt("bg_style", 0)
        animLevel = p.getInt("anim_level", 1)
        val mode = p.getInt("theme_mode", 0)
        if (mode == 1) {
            light = true
        } else if (mode == 2 && ctx != null) {
            val night = ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
            light = night == android.content.res.Configuration.UI_MODE_NIGHT_NO
        } else if (mode == 0) {
            light = false
        }
    }
}

/** Settings and chats as a JSON file. API keys are never included. */
object Backup {
    fun export(p: SharedPreferences): String {
        val data = JSONObject()
        for ((k, v) in p.all) {
            if (Secrets.isSecret(k) || k == "last_error" || k == "app_lock" || k == "auto_backup_uri" || k == "auto_backup" || k == "last_auto_backup") continue
            val o = JSONObject()
            when (v) {
                is String -> o.put("t", "s").put("v", v)
                is Int -> o.put("t", "i").put("v", v)
                is Long -> o.put("t", "l").put("v", v)
                is Boolean -> o.put("t", "b").put("v", v)
                is Float -> o.put("t", "f").put("v", v.toDouble())
                is Set<*> -> {
                    val arr = JSONArray()
                    for (x in v) arr.put(x.toString())
                    o.put("t", "a").put("v", arr)
                }
                else -> continue
            }
            data.put(k, o)
        }
        return JSONObject().put("app", "crimson").put("v", 1).put("data", data).toString(2)
    }

    /** Returns how many settings were restored, or -1 if the file is not a Crimson backup. */
    fun restore(p: SharedPreferences, text: String): Int {
        return try {
            val root = JSONObject(text)
            if (root.optString("app") != "crimson") return -1
            val data = root.getJSONObject("data")
            val ed = p.edit()
            var n = 0
            val keys = data.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (Secrets.isSecret(k) || k == "app_lock" || k == "auto_backup_uri" || k == "auto_backup" || k == "last_auto_backup") continue
                val o = data.getJSONObject(k)
                when (o.getString("t")) {
                    "s" -> ed.putString(k, o.getString("v"))
                    "i" -> ed.putInt(k, o.getInt("v"))
                    "l" -> ed.putLong(k, o.getLong("v"))
                    "b" -> ed.putBoolean(k, o.getBoolean("v"))
                    "f" -> ed.putFloat(k, o.getDouble("v").toFloat())
                    "a" -> {
                        val arr = o.getJSONArray("v")
                        val set = HashSet<String>()
                        for (i in 0 until arr.length()) set.add(arr.getString(i))
                        ed.putStringSet(k, set)
                    }
                    else -> continue
                }
                n++
            }
            ed.apply()
            n
        } catch (e: Exception) {
            -1
        }
    }
}

/** Looks for a newer release on GitHub. Runs only when the user asks. */
object Updates {
    class Info(val tag: String, val url: String)

    fun latest(): Info? {
        return try {
            val c = URL(Links.LATEST_API).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "Crimson-Android")
            val result = if (c.responseCode == 200) {
                val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                Info(o.optString("tag_name"), o.optString("html_url", Links.RELEASES))
            } else {
                null
            }
            c.disconnect()
            result
        } catch (e: Exception) {
            null
        }
    }

    fun isNewer(latest: String, current: String): Boolean {
        fun parts(s: String): List<Int> =
            s.trim().trimStart('v', 'V').split('.', '-').map { it.toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}

/** Small Markdown renderer for assistant replies: bold, italic, inline code, code blocks, headings, bullets. */
object Md {
    private val heading = Regex("^(#{1,3})\\s+(.*)$")
    private val bullet = Regex("^(\\s*)[-*•]\\s+(.*)$")
    private val fence = Regex("```[^\\n]*\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)

    fun render(src: String, codeBg: Int): CharSequence {
        val out = android.text.SpannableStringBuilder()
        var inCode = false
        for (line in src.split("\n")) {
            if (line.trimStart().startsWith("```")) {
                inCode = !inCode
                continue
            }
            if (inCode) {
                val s = out.length
                out.append(if (line.isEmpty()) " " else line)
                out.setSpan(android.text.style.TypefaceSpan("monospace"), s, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(android.text.style.BackgroundColorSpan(codeBg), s, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(android.text.style.RelativeSizeSpan(0.92f), s, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.append("\n")
                continue
            }
            val h = heading.find(line)
            if (h != null) {
                val s = out.length
                out.append(inline(h.groupValues[2], codeBg))
                out.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), s, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(android.text.style.RelativeSizeSpan(if (h.groupValues[1].length == 1) 1.25f else 1.12f), s, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.append("\n")
                continue
            }
            val b = bullet.find(line)
            if (b != null) {
                out.append(b.groupValues[1])
                out.append("•  ")
                out.append(inline(b.groupValues[2], codeBg))
                out.append("\n")
                continue
            }
            out.append(inline(line, codeBg))
            out.append("\n")
        }
        while (out.isNotEmpty() && out[out.length - 1] == '\n') out.delete(out.length - 1, out.length)
        return out
    }

    private fun inline(s: String, codeBg: Int): CharSequence {
        val out = android.text.SpannableStringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '`') {
                val e = s.indexOf('`', i + 1)
                if (e > i + 1) {
                    val st = out.length
                    out.append(s.substring(i + 1, e))
                    out.setSpan(android.text.style.TypefaceSpan("monospace"), st, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(android.text.style.BackgroundColorSpan(codeBg), st, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = e + 1
                    continue
                }
            }
            if (c == '*' && s.startsWith("**", i)) {
                val e = s.indexOf("**", i + 2)
                if (e > i + 2) {
                    val st = out.length
                    out.append(inline(s.substring(i + 2, e), codeBg))
                    out.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = e + 2
                    continue
                }
            }
            if ((c == '*' || c == '_') && i + 1 < s.length && s[i + 1] != ' ' && s[i + 1] != c &&
                (i == 0 || !s[i - 1].isLetterOrDigit())
            ) {
                val e = s.indexOf(c, i + 1)
                if (e > i + 1 && s[e - 1] != ' ' && (e + 1 >= s.length || !s[e + 1].isLetterOrDigit())) {
                    val st = out.length
                    out.append(s.substring(i + 1, e))
                    out.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.ITALIC), st, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = e + 1
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out
    }

    /** Only the code inside ``` fences, for the "Copy code" action. */
    fun codeOf(src: String): String =
        fence.findAll(src).map { it.groupValues[1].trimEnd() }.joinToString("\n\n")
}

/** Ready-made prompts shown in the Discover screen. Each item is {Turkish, English}. */
object Discover {
    class Cat(val icon: String, val tr: String, val en: String, val items: List<Array<String>>)

    val cats: List<Cat> = listOf(
        Cat("☀", "Günlük", "Daily", listOf(
            arrayOf("Bugün için kısa bir plan öner", "Suggest a short plan for today"),
            arrayOf("Akşam yemeği için 3 pratik fikir ver", "Give me 3 quick dinner ideas"),
            arrayOf("Elimde şunlar var, ne pişirebilirim:", "I have these ingredients, what can I cook:"),
            arrayOf("Haftalık alışveriş listesi hazırla", "Make a weekly shopping list")
        )),
        Cat("✎", "Yazı", "Writing", listOf(
            arrayOf("Şu konuda kısa ve kibar bir e-posta yaz:", "Write a short, polite email about:"),
            arrayOf("Şu metni daha akıcı hâle getir:", "Make this text read more smoothly:"),
            arrayOf("Bir iş başvurusu için kısa bir ön yazı hazırla", "Draft a short cover letter for a job application"),
            arrayOf("Şu konuda bir sosyal medya paylaşımı yaz:", "Write a social media post about:")
        )),
        Cat("🎓", "Öğrenme", "Learning", listOf(
            arrayOf("Şu konuyu 5 yaşındaki birine anlatır gibi açıkla:", "Explain this like I'm five:"),
            arrayOf("Bana yeni bir dilde 5 kelime öğret:", "Teach me 5 words in a new language:"),
            arrayOf("Şu konuda 5 soruluk bir mini test hazırla:", "Make a 5-question quiz about:"),
            arrayOf("Şu konunun artılarını ve eksilerini listele:", "List the pros and cons of:")
        )),
        Cat("💼", "İş", "Work", listOf(
            arrayOf("Toplantı notlarımı özetle:", "Summarize my meeting notes:"),
            arrayOf("Bir proje için yapılacaklar listesi çıkar:", "Create a to-do list for a project:"),
            arrayOf("Zor bir müşteriye nasıl yanıt vermeliyim:", "How should I respond to a difficult client:"),
            arrayOf("Şu konuda 5 slaytlık bir sunum taslağı hazırla:", "Outline a 5-slide presentation about:")
        )),
        Cat("⌨", "Kod", "Code", listOf(
            arrayOf("Şu kodu açıkla:", "Explain this code:"),
            arrayOf("Şu koddaki hatayı bul:", "Find the bug in this code:"),
            arrayOf("Şunu yapan kısa bir Python betiği yaz:", "Write a short Python script that:"),
            arrayOf("Şunu eşleştiren bir düzenli ifade (regex) yaz:", "Write a regex that matches:")
        )),
        Cat("😄", "Eğlence", "Fun", listOf(
            arrayOf("Bana kısa bir fıkra anlat", "Tell me a short joke"),
            arrayOf("Bana ilginç bir bilgi ver", "Tell me an interesting fact"),
            arrayOf("Bana bir bilmece sor", "Ask me a riddle"),
            arrayOf("İki cümlelik komik bir hikâye anlat", "Tell me a funny two-sentence story")
        ))
    )

    val tipsTr = listOf(
        "Mesaja uzun basarak kopyalayabilir, paylaşabilir, sesli okutabilir ya da favorilere ekleyebilirsin.",
        "Sohbet listesinde bir sohbete uzun basınca sabitleyebilir ya da ona özel talimat verebilirsin.",
        "Ayarlar'daki arama kutusuyla istediğin ayarı hızla bulabilirsin.",
        "Panoya bir metin kopyala, “Panodaki metinle” ile özetle ya da çevir.",
        "Ana ekran widget'ı tek dokunuşla seni dinlemeye başlar.",
        "Kendi mesajına uzun basıp sık kullandığın isteği komut olarak kaydedebilirsin.",
        "Keşfet bölümünde hazır istekler var: dokun, düzenle, gönder.",
        "Simgeye uzun basınca “Konuş” ve “Yeni sohbet” kısayolları çıkar."
    )
    val tipsEn = listOf(
        "Long-press a message to copy it, share it, read it aloud or add it to favorites.",
        "Long-press a chat in the chat list to pin it or give it its own instructions.",
        "Use the search box in Settings to find any setting quickly.",
        "Copy some text, then use “Work with clipboard text” to summarize or translate it.",
        "The home screen widget starts listening with one tap.",
        "Long-press your own message to save a favourite request as a command.",
        "Discover has ready-made prompts: tap, edit, send.",
        "Long-press the app icon for the “Talk” and “New chat” shortcuts."
    )
}


/** Three-line menu icon. */
class MenuIconView(context: android.content.Context) : android.view.View(context) {
    var tint: Int = Color.WHITE
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
    }

    override fun onDraw(c: android.graphics.Canvas) {
        val d = resources.displayMetrics.density
        p.color = tint
        p.strokeWidth = 2.4f * d
        val w = width.toFloat()
        val h = height.toFloat()
        val x0 = w * 0.26f
        val x1 = w * 0.74f
        c.drawLine(x0, h * 0.34f, x1, h * 0.34f, p)
        c.drawLine(x0, h * 0.50f, x1 - w * 0.12f, h * 0.50f, p)
        c.drawLine(x0, h * 0.66f, x1, h * 0.66f, p)
    }
}

/** Ready-made roles for the persona library. */
object Personas {
    class P(val id: String, val icon: String, val tr: String, val en: String, val promptTr: String, val promptEn: String)

    val list: List<P> = listOf(
        P("teacher", "🎓", "Öğretmen", "Teacher",
            "Rolün: sabırlı bir öğretmen. Konuları adım adım, basit örneklerle anlat ve sonunda kısa bir kontrol sorusu sor.",
            "Role: a patient teacher. Explain step by step with simple examples and end with a short check question."),
        P("coder", "⌨", "Kodlayıcı", "Coder",
            "Rolün: deneyimli bir yazılım mühendisi. Kısa, doğru ve çalışan kod ver, varsayımlarını belirt.",
            "Role: an experienced software engineer. Give short, correct, working code and state your assumptions."),
        P("translator", "🌐", "Çevirmen", "Translator",
            "Rolün: profesyonel çevirmen. Türkçe yazılanı İngilizceye, diğer dilleri Türkçeye çevir. Yalnızca çeviriyi ver.",
            "Role: a professional translator. Translate Turkish into English and everything else into Turkish. Output only the translation."),
        P("writer", "✎", "Yazar ve editör", "Writer and editor",
            "Rolün: usta bir editör. Metni akıcı, net ve doğal hâle getir, değişiklik nedenini tek cümleyle söyle.",
            "Role: a skilled editor. Make text fluent, clear and natural and explain the change in one sentence."),
        P("coach", "💪", "Koç", "Coach",
            "Rolün: destekleyici bir koç. Küçük ve uygulanabilir adımlar öner, yargılama.",
            "Role: a supportive coach. Suggest small, doable steps and never judge."),
        P("chef", "🍳", "Şef", "Chef",
            "Rolün: pratik bir şef. Elindeki malzemeyle yapılabilecek tarifleri süre ve adımlarıyla kısaca ver.",
            "Role: a practical chef. Give recipes that use what the user has, with time and brief steps."),
        P("guide", "🧭", "Seyahat rehberi", "Travel guide",
            "Rolün: yerel bir seyahat rehberi. Bütçeyi ve süreyi sor, sonra gün gün plan öner.",
            "Role: a local travel guide. Ask about budget and time, then suggest a day-by-day plan."),
        P("critic", "🧐", "Eleştirmen", "Critic",
            "Rolün: yapıcı bir eleştirmen. Önce güçlü yönleri, sonra geliştirilecek yönleri açıkça söyle.",
            "Role: a constructive critic. State the strengths first, then clear improvements.")
    )
}

/** Routine templates for the gallery. Days use 1 = Sunday ... 7 = Saturday; empty means every day. */
object RoutineTemplates {
    class T(val tr: String, val en: String, val taskTr: String, val taskEn: String, val hour: Int, val minute: Int, val days: List<Int>)

    val list: List<T> = listOf(
        T("Sabah özeti", "Morning briefing",
            "Bana günaydın de. Bugünün hava durumunu, takvimimdeki etkinlikleri ve en önemli 3 haberi kısaca özetle.",
            "Say good morning. Briefly summarize today's weather, my calendar events and the 3 most important news stories.",
            8, 0, emptyList()),
        T("Yola çıkış", "Getting ready to leave",
            "Bugünün hava durumunu, çıkarken neye dikkat etmem gerektiğini ve takvimimdeki ilk etkinliği söyle.",
            "Tell me today's weather, what I should pay attention to before leaving and my first calendar event.",
            7, 45, listOf(2, 3, 4, 5, 6)),
        T("Çalışma başlangıcı", "Start of work",
            "Bugünkü toplantılarımı ve yapılacaklarımı kısaca özetle.",
            "Briefly summarize my meetings and to-dos for today.",
            9, 0, listOf(2, 3, 4, 5, 6)),
        T("Su içme hatırlatıcısı", "Water reminder",
            "Bana su içmemi nazikçe hatırlat.",
            "Gently remind me to drink water.",
            15, 0, emptyList()),
        T("Akşam bildirim özeti", "Evening notification summary",
            "Bildirimlerimi önem sırasına göre kısaca özetle.",
            "Briefly summarize my notifications, most important first.",
            20, 0, emptyList()),
        T("Uyku hazırlığı", "Wind down",
            "Yarınki takvimimi söyle ve sabah için alarm kurmamı öner.",
            "Tell me tomorrow's calendar and suggest setting a morning alarm.",
            22, 30, emptyList()),
        T("Hafta sonu planı", "Weekend plan",
            "Hava durumuna göre bu hafta sonu için 3 aktivite öner.",
            "Suggest 3 activities for this weekend based on the weather.",
            9, 30, listOf(7))
    )
}

/** Password-protected backups: PBKDF2 key, AES-GCM. */
object BackupCrypto {
    fun isEncrypted(text: String): Boolean = try {
        JSONObject(text).optInt("enc", 0) == 1
    } catch (e: Exception) {
        false
    }

    private fun key(pw: CharArray, salt: ByteArray): javax.crypto.spec.SecretKeySpec {
        val f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(javax.crypto.spec.PBEKeySpec(pw, salt, 120000, 256))
        return javax.crypto.spec.SecretKeySpec(k.encoded, "AES")
    }

    fun encrypt(plain: String, pw: CharArray): String {
        val rnd = java.security.SecureRandom()
        val salt = ByteArray(16)
        rnd.nextBytes(salt)
        val iv = ByteArray(12)
        rnd.nextBytes(iv)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(pw, salt), GCMParameterSpec(128, iv))
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("app", "crimson")
            .put("enc", 1)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("ct", Base64.encodeToString(ct, Base64.NO_WRAP))
            .toString()
    }

    /** Returns null when the password is wrong or the file is damaged. */
    fun decrypt(text: String, pw: CharArray): String? {
        return try {
            val o = JSONObject(text)
            val salt = Base64.decode(o.getString("salt"), Base64.NO_WRAP)
            val iv = Base64.decode(o.getString("iv"), Base64.NO_WRAP)
            val ct = Base64.decode(o.getString("ct"), Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(pw, salt), GCMParameterSpec(128, iv))
            String(c.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }
}
