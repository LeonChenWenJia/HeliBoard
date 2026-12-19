// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

/** Source of 16 kHz mono float audio. [read] blocks and returns the number of samples, or -1 at the end. */
interface PcmSource {
    fun start()
    fun read(buf: FloatArray): Int
    fun close()
}

/** Microphone via [AudioRecord] (16 kHz mono PCM16). */
class MicSource : PcmSource {
    private var record: AudioRecord? = null
    private val shorts = ShortArray(1600)

    override fun start() {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE / 2 * 2))
        check(r.state == AudioRecord.STATE_INITIALIZED) { "Cannot open the microphone" }
        r.startRecording()
        record = r
    }

    override fun read(buf: FloatArray): Int {
        val n = record?.read(shorts, 0, minOf(buf.size, shorts.size)) ?: return -1
        if (n < 0) return -1
        for (i in 0 until n) buf[i] = shorts[i] / 32768f
        return n
    }

    override fun close() { record?.run { runCatching { stop() }; release() }; record = null }

    companion object { const val RATE = 16000 }
}

/** Plays a 16 kHz mono 16-bit WAV file in real time; used to test the engine on a device without speaking. */
class WavSource(private val file: File) : PcmSource {
    private var samples = FloatArray(0)
    private var pos = 0

    override fun start() {
        val b = file.readBytes()
        val n = (b.size - 44) / 2
        samples = FloatArray(n) { ((b[44 + 2 * it].toInt() and 0xff) or (b[45 + 2 * it].toInt() shl 8)).toShort() / 32768f }
    }

    override fun read(buf: FloatArray): Int {
        if (pos >= samples.size) return -1
        val n = minOf(buf.size, samples.size - pos)
        System.arraycopy(samples, pos, buf, 0, n)
        pos += n
        Thread.sleep(n * 1000L / MicSource.RATE) // real time
        return n
    }

    override fun close() {}
}

/** Streaming zipformer recognizer (sherpa-onnx), endpoints split the session into segments. */
class SherpaAsrEngine(
    private val context: Context,
    private val hotwords: List<String> = emptyList(),
    private val source: () -> PcmSource = { MicSource() },
) : AsrEngine {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stopRequested = false
    @Volatile private var cancelled = false
    private var thread: Thread? = null
    private var focus: AudioFocus? = null

    override fun start(listener: AsrEngine.Listener) {
        stopRequested = false; cancelled = false
        focus = AudioFocus(context) { main.post { stop() } }.also { it.request() }
        thread = Thread({ run(listener) }, "voice-sherpa").also { it.start() }
    }

    override fun stop() { stopRequested = true }

    override fun cancel() { cancelled = true; stopRequested = true }

    override fun destroy() { cancelled = true; stopRequested = true }

    private fun emit(f: () -> Unit) { main.post { if (!cancelled) f() } }

    private fun run(listener: AsrEngine.Listener) {
        var recognizer: OnlineRecognizer? = null
        val src = source()
        try {
            val t0 = SystemClock.elapsedRealtime()
            recognizer = OnlineRecognizer(null, config())
            val stream = recognizer.createStream("")
            Log.i(TAG, "recognizer loaded in ${SystemClock.elapsedRealtime() - t0} ms, hotwords=${hotwords.size}")
            src.start()
            val chunk = FloatArray(1600)
            var lastText = ""
            var segmentStart = SystemClock.elapsedRealtime()
            var firstPartialLogged = false
            var audioSamples = 0L
            var decodeNanos = 0L
            var lastSpeech = SystemClock.elapsedRealtime()

            fun decodeAvailable(final: Boolean) {
                val d0 = System.nanoTime()
                while (recognizer.isReady(stream)) recognizer.decode(stream)
                decodeNanos += System.nanoTime() - d0
                val text = recognizer.getResult(stream).text.trim().lowercase()
                if (text.isNotEmpty()) lastSpeech = SystemClock.elapsedRealtime()
                if (text.isNotEmpty() && text != lastText) {
                    if (!firstPartialLogged) {
                        Log.i(TAG, "first partial after ${SystemClock.elapsedRealtime() - segmentStart} ms: $text")
                        firstPartialLogged = true
                    }
                    lastText = text
                    emit { listener.onPartial(text) }
                }
                if (final || recognizer.isEndpoint(stream)) {
                    if (text.isNotEmpty()) {
                        Log.i(TAG, "final: $text (RTF ${"%.2f".format(decodeNanos / 1e9 / (audioSamples / 16000.0).coerceAtLeast(0.001))})")
                        if (!cancelled) emit { listener.onFinal(text) }
                    }
                    if (!final) recognizer.reset(stream)
                    lastText = ""; firstPartialLogged = false; segmentStart = SystemClock.elapsedRealtime()
                    decodeNanos = 0; audioSamples = 0
                }
            }

            while (!stopRequested) {
                val n = src.read(chunk)
                if (n < 0) break
                stream.acceptWaveform(chunk.copyOf(n), MicSource.RATE)
                audioSamples += n
                decodeAvailable(false)
                if (SystemClock.elapsedRealtime() - lastSpeech > IDLE_TIMEOUT_MS) { Log.i(TAG, "idle timeout"); break }
            }
            if (!cancelled) {
                stream.acceptWaveform(FloatArray(MicSource.RATE / 2), MicSource.RATE) // flush the tail
                stream.inputFinished()
                decodeAvailable(true)
            }
            stream.release()
        } catch (e: Throwable) {
            Log.e(TAG, "engine failed", e)
            emit { listener.onError(e.message ?: e.javaClass.simpleName) }
        } finally {
            src.close()
            recognizer?.release()
            focus?.abandon()
            // onEnded also after cancel is intentionally not delivered
            if (!cancelled) main.post { listener.onEnded() }
        }
    }

    private fun config(): OnlineRecognizerConfig {
        val dir = ModelManager.dir(context)
        fun p(n: String) = File(dir, n).absolutePath
        val model = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(encoder = p(ModelManager.ENCODER), decoder = p(ModelManager.DECODER), joiner = p(ModelManager.JOINER)),
            tokens = p(ModelManager.TOKENS), numThreads = 2, provider = "cpu",
        )
        val cfg = OnlineRecognizerConfig(featConfig = FeatureConfig(sampleRate = MicSource.RATE, featureDim = 80), modelConfig = model,
            endpointConfig = EndpointConfig(), enableEndpoint = true)
        if (hotwords.isNotEmpty()) {
            val file = File(context.cacheDir, "voice-hotwords.txt")
            file.writeText(hotwords.joinToString("\n") { it.uppercase() })
            model.modelingUnit = "bpe"
            model.bpeVocab = p(ModelManager.BPE_VOCAB)
            cfg.decodingMethod = "modified_beam_search"
            cfg.maxActivePaths = 4
            cfg.hotwordsFile = file.absolutePath
            cfg.hotwordsScore = 1.5f
        }
        return cfg
    }

    companion object {
        private const val TAG = "VoiceAsr"
        private const val IDLE_TIMEOUT_MS = 60_000L
    }
}

/** Transient audio focus while dictating; [onLost] is called when another app takes over. */
class AudioFocus(context: Context, private val onLost: () -> Unit) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val listener = AudioManager.OnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS) onLost() }
    private var request: android.media.AudioFocusRequest? = null

    @Suppress("DEPRECATION")
    fun request() {
        if (Build.VERSION.SDK_INT >= 26) {
            val r = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setOnAudioFocusChangeListener(listener).build()
            request = r
            am.requestAudioFocus(r)
        } else am.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
    }

    @Suppress("DEPRECATION")
    fun abandon() {
        if (Build.VERSION.SDK_INT >= 26) request?.let { am.abandonAudioFocusRequest(it) } else am.abandonAudioFocus(listener)
    }
}
