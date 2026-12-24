package app.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import java.util.concurrent.Executors

/** Menu and dialogs for routines, documents, the interpreter, smart home, usage and image settings. */
object PlusUi {
    private val exec = Executors.newSingleThreadExecutor()

    private fun builder(act: Activity): AlertDialog.Builder =
        AlertDialog.Builder(act, Pal.dialog)

    private fun toast(act: Activity, s: String) {
        Toast.makeText(act, s, Toast.LENGTH_LONG).show()
    }

    private fun prefs(act: Activity) = act.getSharedPreferences("jarvis", Activity.MODE_PRIVATE)

    private fun dp(act: Activity, v: Int): Int = (v * act.resources.displayMetrics.density + 0.5f).toInt()

    private fun ask(
        act: Activity, title: String, hint: String, initial: String, secret: Boolean, onOk: (String) -> Unit
    ) {
        val et = EditText(act).apply {
            this.hint = hint
            setTextColor(Pal.fg)
            setHintTextColor(Pal.mute)
            inputType = if (secret) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT
            }
            setSingleLine(false)
            setText(initial)
        }
        val holder = FrameLayout(act).apply {
            setPadding(dp(act, 20), dp(act, 8), dp(act, 20), 0)
            addView(et)
        }
        val en = isEn(act)
        builder(act).setTitle(title).setView(holder)
            .setPositiveButton(tx(en, "Kaydet", "Save")) { _, _ -> onOk(et.text.toString().trim()) }
            .setNegativeButton(tx(en, "Vazgeç", "Cancel"), null)
            .show()
    }

    private fun info(act: Activity, title: String, text: String) {
        val en = isEn(act)
        builder(act).setTitle(title).setMessage(text).setPositiveButton(tx(en, "Tamam", "OK"), null).show()
    }

    // ---------- main menu ----------

    fun show(act: Activity) {
        val en = isEn(act)
        val items = arrayOf(
            tx(en, "Zamanlı rutinler", "Scheduled routines") + " (" + Routines.load(act).size + ")",
            tx(en, "Belgelerim (PDF ile sohbet)", "My documents (chat with PDFs)") + " (" + Docs.list(act).size + ")",
            tx(en, "Canlı çeviri", "Live interpreter"),
            tx(en, "Akıllı ev", "Smart home"),
            tx(en, "Kullanım ve maliyet", "Usage and cost"),
            tx(en, "Görsel üretim ayarları", "Image generation settings")
        )
        builder(act).setTitle(tx(en, "Daha fazlası", "More"))
            .setItems(items) { _, which ->
                when (which) {
                    0 -> routines(act)
                    1 -> docs(act)
                    2 -> Interpreter.show(act, null, null)
                    3 -> home(act)
                    4 -> usage(act)
                    5 -> images(act)
                }
            }
            .setNegativeButton(tx(en, "Kapat", "Close"), null)
            .show()
    }

    // ---------- routines ----------

    private fun routines(act: Activity) {
        val en = isEn(act)
        val list = Routines.load(act)
        val rows = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        rows.add("＋ " + tx(en, "Yeni rutin", "New routine"))
        acts.add { newRoutine(act) }
        for (r in list) {
            rows.add((if (r.enabled) "●  " else "○  ") + Routines.describe(r, en) + "\n     " + r.name)
            acts.add { routineActions(act, r) }
        }
        if (!Routines.canExact(act)) {
            rows.add("⚠ " + tx(en, "Tam zamanlı alarm iznini ver (yoksa rutinler geç kalır)", "Allow exact alarms (otherwise routines run late)"))
            acts.add {
                val i = Routines.exactSettingsIntent(act)
                if (i != null) {
                    try {
                        act.startActivity(i)
                    } catch (e: Exception) {
                    }
                }
            }
        }
        builder(act).setTitle(tx(en, "Zamanlı rutinler", "Scheduled routines"))
            .setItems(rows.toTypedArray()) { _, i -> acts[i]() }
            .setNegativeButton(tx(en, "Kapat", "Close"), null)
            .show()
    }

    private fun newRoutine(act: Activity) {
        val en = isEn(act)
        ask(
            act, tx(en, "Ne yapsın?", "What should it do?"),
            tx(en, "Örn. Günün özetini oku: hava, takvim, haberler", "e.g. Read my day summary: weather, calendar, news"),
            "", false
        ) { task ->
            if (task.isNotEmpty()) {
                TimePickerDialog(
                    act, Pal.dialog,
                    { _, h, m -> pickDays(act, task, h, m) }, 8, 0, true
                ).show()
            }
        }
    }

    private fun pickDays(act: Activity, task: String, hour: Int, minute: Int) {
        val en = isEn(act)
        val names = if (en) {
            arrayOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        } else {
            arrayOf("Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar")
        }
        val calDays = intArrayOf(2, 3, 4, 5, 6, 7, 1)
        val checked = BooleanArray(7)
        builder(act).setTitle(tx(en, "Hangi günler? (hiçbiri = her gün)", "Which days? (none = every day)"))
            .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(tx(en, "Kaydet", "Save")) { _, _ ->
                val days = ArrayList<Int>()
                for (i in 0 until 7) {
                    if (checked[i]) days.add(calDays[i])
                }
                val r = Routines.create(act, "", task, hour, minute, days, true)
                var msg = tx(en, "Kaydedildi: ", "Saved: ") + Routines.describe(r, en)
                if (!Routines.canExact(act)) {
                    msg += "\n" + tx(en, "Tam zamanlı alarm izni kapalı, rutin birkaç dakika geç kalabilir.", "Exact alarms are off, so it may run a few minutes late.")
                }
                toast(act, msg)
            }
            .setNegativeButton(tx(en, "Vazgeç", "Cancel"), null)
            .show()
    }

    private fun routineActions(act: Activity, r: Routine) {
        val en = isEn(act)
        val items = arrayOf(
            tx(en, "Şimdi çalıştır", "Run now"),
            if (r.enabled) tx(en, "Kapat", "Turn off") else tx(en, "Aç", "Turn on"),
            tx(en, "Sesli okuma: ", "Read aloud: ") + (if (r.speak) tx(en, "açık", "on") else tx(en, "kapalı", "off")),
            tx(en, "Son sonuç", "Last result"),
            tx(en, "Sil", "Delete")
        )
        builder(act).setTitle(r.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> try {
                        Routines.start(act, r.id)
                        toast(act, tx(en, "Çalışıyor, sonuç bildirimde.", "Running, the result will be in a notification."))
                    } catch (e: Exception) {
                        toast(act, tx(en, "Başlatılamadı.", "Could not start."))
                    }
                    1 -> {
                        Routines.setEnabled(act, r.id, !r.enabled)
                        routines(act)
                    }
                    2 -> {
                        Routines.setSpeak(act, r.id, !r.speak)
                        routines(act)
                    }
                    3 -> info(
                        act, r.name,
                        if (r.lastResult.isEmpty()) tx(en, "Henüz çalışmadı.", "Has not run yet.") else r.lastResult
                    )
                    4 -> {
                        Routines.remove(act, r.id)
                        routines(act)
                    }
                }
            }
            .setNegativeButton(tx(en, "Geri", "Back")) { _, _ -> routines(act) }
            .show()
    }

    // ---------- documents ----------

    private fun docs(act: Activity) {
        val en = isEn(act)
        val list = Docs.list(act)
        val rows = ArrayList<String>()
        rows.add("＋ " + tx(en, "Belge ekle (PDF, metin; birden fazla seçilebilir)", "Add documents (PDF, text; pick several)"))
        for (d in list) {
            rows.add("📄 " + d.name + "\n     " + d.pages + tx(en, " sayfa", " pages") + (if (d.note.isNotEmpty()) " · " + d.note else ""))
        }
        builder(act).setTitle(tx(en, "Belgelerim", "My documents"))
            .setItems(rows.toTypedArray()) { _, i ->
                if (i == 0) {
                    pickDocs(act)
                } else {
                    val d = list[i - 1]
                    builder(act).setTitle(d.name).setMessage(tx(en, "Bu belge silinsin mi?", "Delete this document?"))
                        .setPositiveButton(tx(en, "Sil", "Delete")) { _, _ ->
                            Docs.delete(act, d.id)
                            docs(act)
                        }
                        .setNegativeButton(tx(en, "Vazgeç", "Cancel"), null)
                        .show()
                }
            }
            .setNegativeButton(tx(en, "Kapat", "Close"), null)
            .show()
    }

    private fun pickDocs(act: Activity) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(
            Intent.EXTRA_MIME_TYPES,
            arrayOf("application/pdf", "text/plain", "text/markdown", "text/csv", "application/json")
        )
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            act.startActivityForResult(i, 10)
        } catch (e: Exception) {
            toast(act, tx(isEn(act), "Dosya seçici açılamadı.", "Could not open the file picker."))
        }
    }

    /** Called from onActivityResult with request code 10. */
    fun onDocsPicked(act: Activity, data: Intent) {
        val en = isEn(act)
        val uris = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        } else if (data.data != null) {
            uris.add(data.data!!)
        }
        if (uris.isEmpty()) return
        toast(act, tx(en, "Belgeler okunuyor, biraz sürebilir…", "Reading the documents, this can take a while…"))
        exec.execute {
            val lines = Docs.importAll(act, uris) { msg ->
                act.runOnUiThread { Toast.makeText(act, msg, Toast.LENGTH_SHORT).show() }
            }
            act.runOnUiThread {
                try {
                    info(act, tx(en, "Belgeler", "Documents"), lines.joinToString("\n"))
                } catch (e: Exception) {
                }
            }
        }
    }

    // ---------- smart home ----------

    private fun home(act: Activity) {
        val en = isEn(act)
        val p = prefs(act)
        val url = Home.haUrl(act)
        val items = arrayOf(
            "Home Assistant " + tx(en, "adresi: ", "address: ") + (if (url.isEmpty()) "—" else url),
            "Home Assistant token: " + (if (Home.haToken(act).isEmpty()) "—" else "●●●●●●"),
            tx(en, "Bağlantıyı dene", "Test the connection"),
            tx(en, "Webhook cihazı ekle", "Add a webhook device"),
            tx(en, "Cihazları listele", "List devices"),
            tx(en, "Webhook cihazı sil", "Delete a webhook device")
        )
        builder(act).setTitle(tx(en, "Akıllı ev", "Smart home"))
            .setItems(items) { _, which ->
                when (which) {
                    0 -> ask(act, "Home Assistant URL", "http://homeassistant.local:8123", p.getString("ha_url", "") ?: "", false) {
                        p.edit().putString("ha_url", it).apply()
                        home(act)
                    }
                    1 -> ask(act, "Long-lived access token", "eyJ...", Secrets.get(p, "ha_token"), true) {
                        try {
                            Secrets.put(p.edit(), "ha_token", it).apply()
                            home(act)
                        } catch (_: Exception) {
                            toast(
                                act,
                                if (isEn(act)) "Secure storage failed. The token was not saved."
                                else "Təhlükəsiz saxlama alınmadı. Token yadda saxlanmadı."
                            )
                        }
                    }
                    2 -> runBlocking(act) { Home.test(act) }
                    3 -> addHook(act)
                    4 -> runBlocking(act) { Home.list(act) }
                    5 -> deleteHook(act)
                }
            }
            .setNegativeButton(tx(en, "Kapat", "Close"), null)
            .show()
    }

    private fun runBlocking(act: Activity, work: () -> String) {
        val en = isEn(act)
        toast(act, tx(en, "Bekleyin…", "One moment…"))
        exec.execute {
            val out = try {
                work()
            } catch (e: Exception) {
                "error: " + e.javaClass.simpleName + " " + e.message.orEmpty().take(80)
            }
            act.runOnUiThread { info(act, tx(en, "Akıllı ev", "Smart home"), out) }
        }
    }

    private fun addHook(act: Activity) {
        val en = isEn(act)
        ask(act, tx(en, "Cihaz adı", "Device name"), tx(en, "Örn. salon lambası", "e.g. desk lamp"), "", false) { name ->
            if (name.isNotEmpty()) {
                ask(
                    act, tx(en, "Açma adresi", "Turn-on address"),
                    "http://192.168.1.50/relay/0?turn=on  (POST " + tx(en, "için başına", "needs the prefix") + " POST )", "", false
                ) { on ->
                    ask(
                        act, tx(en, "Kapatma adresi", "Turn-off address"),
                        tx(en, "http://... (boş olabilir)", "http://... (may be empty)"), "", false
                    ) { off ->
                        if (on.isNotEmpty()) {
                            val list = Home.hooks(act)
                            list.removeAll { it.name.equals(name, ignoreCase = true) }
                            list.add(Hook(name, on, off, ""))
                            Home.saveHooks(act, list)
                            toast(act, tx(en, "Eklendi: ", "Added: ") + name)
                        }
                    }
                }
            }
        }
    }

    private fun deleteHook(act: Activity) {
        val en = isEn(act)
        val list = Home.hooks(act)
        if (list.isEmpty()) {
            toast(act, tx(en, "Kayıtlı webhook cihazı yok.", "No webhook devices saved."))
            return
        }
        val names = list.map { it.name }.toTypedArray()
        builder(act).setTitle(tx(en, "Hangisi silinsin?", "Delete which one?"))
            .setItems(names) { _, i ->
                list.removeAt(i)
                Home.saveHooks(act, list)
                toast(act, tx(en, "Silindi.", "Deleted."))
            }
            .show()
    }

    // ---------- usage ----------

    private fun usage(act: Activity) {
        val en = isEn(act)
        builder(act).setTitle(tx(en, "Kullanım ve maliyet", "Usage and cost"))
            .setMessage(Usage.report(en))
            .setPositiveButton(tx(en, "Fiyatlar", "Prices")) { _, _ -> prices(act) }
            .setNeutralButton(tx(en, "Sıfırla", "Reset")) { _, _ ->
                builder(act).setMessage(tx(en, "Sayaç sıfırlansın mı?", "Reset the counter?"))
                    .setPositiveButton(tx(en, "Sıfırla", "Reset")) { _, _ -> Usage.reset() }
                    .setNegativeButton(tx(en, "Vazgeç", "Cancel"), null)
                    .show()
            }
            .setNegativeButton(tx(en, "Kapat", "Close"), null)
            .show()
    }

    private fun prices(act: Activity) {
        val en = isEn(act)
        val keys = Usage.TOKEN_KEYS + Usage.UNIT_KEYS
        val rows = keys.map { Usage.label(it, en) + "\n     " + Usage.priceLine(it, en) }.toTypedArray()
        builder(act).setTitle(tx(en, "Tahmini fiyatlar (dokun, değiştir)", "Estimated prices (tap to change)"))
            .setItems(rows) { _, i ->
                val key = keys[i]
                val hint = if (key in Usage.TOKEN_KEYS) {
                    tx(en, "girdi,çıktı  (USD / 1M token), örn. 0.30,2.50", "in,out  (USD per 1M tokens), e.g. 0.30,2.50")
                } else if (key.startsWith("tts:")) {
                    tx(en, "USD / 1000 karakter, örn. 0.18", "USD per 1000 characters, e.g. 0.18")
                } else {
                    tx(en, "USD / görsel, örn. 0.04", "USD per image, e.g. 0.04")
                }
                ask(act, Usage.label(key, en), hint, prefs(act).getString("price_" + key, "") ?: "", false) { v ->
                    val ok = if (v.isEmpty()) {
                        true
                    } else if (key in Usage.TOKEN_KEYS) {
                        v.contains(",") && v.substringBefore(",").trim().toDoubleOrNull() != null &&
                            v.substringAfter(",").trim().toDoubleOrNull() != null
                    } else {
                        v.toDoubleOrNull() != null
                    }
                    if (!ok) {
                        toast(act, tx(en, "Biçim geçersiz.", "Invalid format."))
                    } else {
                        val ed = prefs(act).edit()
                        if (v.isEmpty()) ed.remove("price_" + key) else ed.putString("price_" + key, v)
                        ed.apply()
                        prices(act)
                    }
                }
            }
            .setNegativeButton(tx(en, "Geri", "Back")) { _, _ -> usage(act) }
            .show()
    }

    // ---------- image settings ----------

    private fun images(act: Activity) {
        val en = isEn(act)
        val p = prefs(act)
        val engine = p.getString("img_engine", "") ?: ""
        val engineLabel = when (engine) {
            "gemini" -> "Gemini"
            "openai" -> "OpenAI"
            else -> tx(en, "otomatik", "automatic")
        }
        val items = arrayOf(
            tx(en, "Motor: ", "Engine: ") + engineLabel,
            "OpenAI " + tx(en, "modeli: ", "model: ") + ((p.getString("model_img_openai", "") ?: "").ifEmpty { ImageGen.DEFAULT_OPENAI }),
            "Gemini " + tx(en, "modeli: ", "model: ") + ((p.getString("model_img_gemini", "") ?: "").ifEmpty { ImageGen.DEFAULT_GEMINI })
        )
        builder(act).setTitle(tx(en, "Görsel üretim", "Image generation"))
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val next = when (engine) {
                            "" -> "gemini"
                            "gemini" -> "openai"
                            else -> ""
                        }
                        p.edit().putString("img_engine", next).apply()
                        images(act)
                    }
                    1 -> ask(act, "OpenAI " + tx(en, "görsel modeli", "image model"), ImageGen.DEFAULT_OPENAI, p.getString("model_img_openai", "") ?: "", false) {
                        p.edit().putString("model_img_openai", it).apply()
                        images(act)
                    }
                    2 -> ask(act, "Gemini " + tx(en, "görsel modeli", "image model"), ImageGen.DEFAULT_GEMINI, p.getString("model_img_gemini", "") ?: "", false) {
                        p.edit().putString("model_img_gemini", it).apply()
                        images(act)
                    }
                }
            }
            .setNegativeButton(tx(en, "Kapat", "Close"), null)
            .show()
    }
}
