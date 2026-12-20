// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Download-on-demand storage of the streaming zipformer model (sherpa-onnx-streaming-zipformer-en-2023-06-26, int8,
 * Apache-2.0, https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26). About 73 MB in files/voice-models.
 */
object ModelManager {
    private const val TAG = "VoiceModel"
    private const val BASE = "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/main/"
    const val ENCODER = "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx"
    const val DECODER = "decoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx"
    const val JOINER = "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx"
    const val TOKENS = "tokens.txt"
    const val BPE_MODEL = "bpe.model"
    const val BPE_VOCAB = "bpe.vocab" // generated from bpe.model, needed by sherpa for hotwords
    private val DOWNLOADS = listOf(TOKENS, BPE_MODEL, DECODER, JOINER, ENCODER)
    const val SIZE_MB = 73

    fun dir(context: Context) = File(context.filesDir, "voice-models/zipformer-en-2023-06-26")

    fun isInstalled(context: Context) = (DOWNLOADS + BPE_VOCAB).all { File(dir(context), it).length() > 0 }

    @Volatile var downloading = false
        private set

    fun delete(context: Context) { dir(context).deleteRecursively() }

    /**
     * Downloads the missing files on a background thread. [progress] (0..1) and [done] (null on success, else an error message)
     * are called on the main thread.
     */
    fun download(context: Context, progress: (Float) -> Unit, done: (String?) -> Unit) {
        if (downloading) return
        downloading = true
        val main = Handler(Looper.getMainLooper())
        val dir = dir(context).apply { mkdirs() }
        Thread({
            val error = try {
                var total = 0L
                var last = 0L
                val conns = DOWNLOADS.filter { !File(dir, it).exists() }
                for (name in conns) {
                    val c = URL(BASE + name).openConnection() as HttpURLConnection
                    c.connectTimeout = 15000; c.readTimeout = 30000
                    total += c.contentLengthLong.coerceAtLeast(0)
                    c.disconnect()
                }
                for (name in conns) {
                    val target = File(dir, name)
                    val tmp = File(dir, "$name.part")
                    val c = URL(BASE + name).openConnection() as HttpURLConnection
                    c.connectTimeout = 15000; c.readTimeout = 30000
                    check(c.responseCode == 200) { "HTTP ${c.responseCode} for $name" }
                    c.inputStream.use { i -> tmp.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = i.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            last += n
                            if (total > 0) main.post { progress((last.toFloat() / total).coerceAtMost(1f)) }
                        }
                    } }
                    check(tmp.renameTo(target)) { "cannot save $name" }
                    Log.i(TAG, "downloaded $name (${target.length()} bytes)")
                }
                val vocab = File(dir, BPE_VOCAB)
                if (!vocab.exists()) vocab.writeText(SentencePiece.vocabFromModel(File(dir, BPE_MODEL).readBytes()))
                null
            } catch (e: Exception) {
                Log.e(TAG, "download failed", e)
                e.message ?: e.javaClass.simpleName
            }
            downloading = false
            main.post { done(error) }
        }, "voice-model-download").start()
    }
}

/** Minimal reader for the sentencepiece ModelProto: only the repeated `pieces` field (piece string, score). */
object SentencePiece {
    fun vocabFromModel(bytes: ByteArray): String {
        val sb = StringBuilder()
        var pos = 0
        fun varint(): Long {
            var shift = 0; var r = 0L
            while (true) { val b = bytes[pos++].toInt(); r = r or ((b and 0x7f).toLong() shl shift); if (b and 0x80 == 0) return r; shift += 7 }
        }
        fun skip(wire: Int) { when (wire) { 0 -> varint(); 1 -> pos += 8; 2 -> { val l = varint().toInt(); pos += l }; // not "pos += varint()": pos would be read before varint() advances it
                 5 -> pos += 4; else -> error("wire $wire") } }
        while (pos < bytes.size) {
            val tag = varint().toInt()
            if (tag shr 3 == 1 && tag and 7 == 2) { // pieces
                val len = varint().toInt()
                val end = pos + len
                var piece = ""; var score = 0f
                while (pos < end) {
                    val t = varint().toInt()
                    when {
                        t shr 3 == 1 && t and 7 == 2 -> { val l = varint().toInt(); piece = String(bytes, pos, l, Charsets.UTF_8); pos += l }
                        t shr 3 == 2 && t and 7 == 5 -> {
                            score = java.lang.Float.intBitsToFloat((bytes[pos].toInt() and 0xff) or ((bytes[pos + 1].toInt() and 0xff) shl 8) or
                                ((bytes[pos + 2].toInt() and 0xff) shl 16) or ((bytes[pos + 3].toInt() and 0xff) shl 24)); pos += 4
                        }
                        else -> skip(t and 7)
                    }
                }
                sb.append(piece).append('\t').append(score).append('\n')
            } else skip(tag and 7)
        }
        return sb.toString()
    }
}
