package app.jarvis

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** Optional offline speech pack (Turkish, about 35 MB). It is downloaded only when the user asks for it. */
object OfflinePack {
    const val URL_TR = "https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip"

    fun dir(ctx: Context): File = File(File(ctx.filesDir, "vosk"), "model_tr")

    fun installed(ctx: Context): Boolean = File(dir(ctx), ".ok").exists()

    fun delete(ctx: Context) {
        dir(ctx).deleteRecursively()
    }

    /** Blocking. onProgress gets 0..100, or -1 when the size is unknown. Throws on failure or cancel. */
    fun install(ctx: Context, onProgress: (Int) -> Unit, isCancelled: () -> Boolean) {
        val root = File(ctx.filesDir, "vosk")
        root.mkdirs()
        val zip = File(ctx.cacheDir, "vosk-tr.zip")
        try {
            download(zip, onProgress, isCancelled)
            val tmp = File(root, "tmp_tr")
            tmp.deleteRecursively()
            tmp.mkdirs()
            unzip(zip, tmp)
            val inner = tmp.listFiles()?.firstOrNull { it.isDirectory && File(it, "am").exists() }
                ?: (if (File(tmp, "am").exists()) tmp else null)
            if (inner == null) {
                tmp.deleteRecursively()
                throw IOException("unexpected model layout")
            }
            val target = dir(ctx)
            target.deleteRecursively()
            if (!inner.renameTo(target)) throw IOException("cannot move the model")
            File(target, ".ok").writeText("ok")
            tmp.deleteRecursively()
        } finally {
            zip.delete()
        }
    }

    private fun download(dest: File, onProgress: (Int) -> Unit, isCancelled: () -> Boolean) {
        val c = URL(URL_TR).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP " + code)
            val total = c.contentLength.toLong()
            c.inputStream.use { ins ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(65536)
                    var done = 0L
                    var last = -2
                    while (true) {
                        if (isCancelled()) throw IOException("cancelled")
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else -1
                        if (pct != last) {
                            last = pct
                            onProgress(pct)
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
                if (!f.canonicalPath.startsWith(base)) throw IOException("invalid zip entry")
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
}

/** Records the microphone and turns Turkish speech into text on the device, using the offline pack. */
class OfflineDictation(
    private val ctx: Context,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    @Volatile
    private var running = false

    fun start() {
        if (running) return
        running = true
        Thread {
            var model: Model? = null
            var rec: Recognizer? = null
            var record: AudioRecord? = null
            val sb = StringBuilder()
            try {
                val m = Model(OfflinePack.dir(ctx).absolutePath)
                model = m
                val r = Recognizer(m, 16000.0f)
                rec = r
                val minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val ar = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf, 8192)
                )
                record = ar
                if (ar.state != AudioRecord.STATE_INITIALIZED) throw IOException("microphone is busy")
                ar.startRecording()
                val buf = ByteArray(4096)
                while (running) {
                    val n = ar.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    if (r.acceptWaveForm(buf, n)) {
                        val t = JSONObject(r.result).optString("text")
                        if (t.isNotBlank()) {
                            if (sb.isNotEmpty()) sb.append(' ')
                            sb.append(t)
                        }
                        onPartial(sb.toString())
                    } else {
                        val p = JSONObject(r.partialResult).optString("partial")
                        onPartial((sb.toString() + " " + p).trim())
                    }
                }
                val last = JSONObject(r.finalResult).optString("text")
                if (last.isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(last)
                }
                onFinal(sb.toString().trim())
            } catch (e: Exception) {
                onError(e.message ?: "error")
            } finally {
                try {
                    record?.stop()
                } catch (e: Exception) {
                }
                try {
                    record?.release()
                } catch (e: Exception) {
                }
                try {
                    rec?.close()
                } catch (e: Exception) {
                }
                try {
                    model?.close()
                } catch (e: Exception) {
                }
                running = false
            }
        }.start()
    }

    fun stop() {
        running = false
    }
}
