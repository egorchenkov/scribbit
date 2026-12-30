package check

import com.egorchenkov.transcriber.Checkpoint
import com.egorchenkov.transcriber.Formatter
import com.egorchenkov.transcriber.Pipeline
import com.egorchenkov.transcriber.SherpaRecognizer
import com.egorchenkov.transcriber.TinyRecognizer
import com.egorchenkov.transcriber.Resampler
import com.egorchenkov.transcriber.Transcript
import com.egorchenkov.transcriber.diarParallel
import com.egorchenkov.transcriber.diarizationConfig
import com.egorchenkov.transcriber.vadConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.Vad
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Аргументы: <каталог моделей> <gigaam|gml|whisper[:lang]|tiny:lang> <аудио> [diar[:N[:окно_с[:порог]]]]
 * Звук декодируется ffmpeg в 44.1 кГц — чтобы заодно проверить ресэмплер приложения.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "--check-models") return checkModels(File(args[1]), args.getOrNull(2))
    if (args.firstOrNull() == "--check-tiny") return checkTiny(File(args[1]), File(args[2]), File(args[3]))
    val m = args[0]
    val (kind, lang) = args[1].split(":").let { it[0] to it.getOrElse(1) { "ru" } }
    val audio = args[2]
    val diar = args.getOrNull(3)?.startsWith("diar") == true
    val dargs = args.getOrNull(3)?.split(":").orEmpty()
    val speakers = dargs.getOrNull(1)?.toIntOrNull() ?: 0
    val window = dargs.getOrNull(2)?.toFloatOrNull() ?: 300f
    val same = dargs.getOrNull(3)?.toFloatOrNull() ?: 0.6f

    val model = when (kind) {
        "gigaam" -> OfflineModelConfig(nemo = OfflineNemoEncDecCtcModelConfig("$m/gigaam/model.int8.onnx"), tokens = "$m/gigaam/tokens.txt", numThreads = 4)
        "gml" -> OfflineModelConfig(nemo = OfflineNemoEncDecCtcModelConfig("$m/gml/appended.onnx"), tokens = "$m/gml/tokens.txt", numThreads = 4)
        else -> OfflineModelConfig(
            whisper = OfflineWhisperModelConfig("$m/wsmall/small-encoder.int8.onnx", "$m/wsmall/small-decoder.int8.onnx", language = lang),
            tokens = "$m/wsmall/small-tokens.txt", modelType = "whisper", numThreads = 4,
        )
    }
    val maxChunk = if (kind.startsWith("whisper")) 25f else 20f
    val t0 = System.currentTimeMillis()
    val recognizer = if (kind == "tiny") {
        val pack = if (lang.startsWith("uz")) "uz" else "en-ru-uk"
        TinyRecognizer("$m/$pack.tzf", "$m/tiny-vad.onnx", lang, 1)
    } else SherpaRecognizer(OfflineRecognizer(null, OfflineRecognizerConfig(modelConfig = model)))
    val vad = Vad(null, vadConfig("$m/silero_vad.onnx", maxChunk))
    val par = System.getenv("DIAR_PAR")?.toIntOrNull() ?: diarParallel()
    val diarizers = if (diar) List(par) {
        OfflineSpeakerDiarization(
            null,
            diarizationConfig("$m/sherpa-onnx-pyannote-segmentation-3-0/model.int8.onnx", "$m/nemo_en_titanet_small.onnx", 1, System.getenv("DIAR_THR")?.toFloatOrNull() ?: 0.9f),
        )
    } else emptyList()
    val embedder = if (diar) SpeakerEmbeddingExtractor(null, SpeakerEmbeddingExtractorConfig("$m/nemo_en_titanet_small.onnx", 4)) else null
    val pipeline = Pipeline(recognizer, vad, diarizers, embedder, maxChunk, speakers, window, same)

    val inRate = 44100
    val pcm = ProcessBuilder("ffmpeg", "-v", "quiet", "-i", audio, "-ac", "1", "-ar", "$inRate", "-f", "f32le", "-")
        .start().inputStream.readBytes()
    val fb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
    val all = FloatArray(fb.remaining()).also { fb.get(it) }
    val duration = all.size / inRate.toFloat()
    var lastPct = -1
    // KILL_AFTER=k: «убить» после k готовых окон и продолжить с точки продолжения (проверка возобновления)
    val killAfter = System.getenv("KILL_AFTER")?.toIntOrNull()
    var ckpt: Checkpoint? = null
    if (killAfter != null) {
        runCatching {
            pipeline.run({ cb -> feed(all, inRate, cb) }, duration, { _, _ -> }, { (ckpt?.windows ?: 0) >= killAfter }, null, { ckpt = it })
        }
        System.err.println("  прервано: окон ${ckpt?.windows}, до ${"%.0f".format((ckpt?.nextSample ?: 0) / 16000f)} с, кусков ${ckpt?.pieces?.size}")
    }
    val pieces = pipeline.run({ cb -> feed(all, inRate, cb) }, duration, { p, stage ->
        val pct = (p * 10).toInt()
        if (pct != lastPct) { lastPct = pct; System.err.println("  $stage ${pct * 10}%") }
    }, { System.getenv("CANCEL_AFTER")?.toLongOrNull()?.let { System.currentTimeMillis() - t0 > it * 1000 } ?: false }, ckpt)
    recognizer.close()
    val sec = (System.currentTimeMillis() - t0) / 1000.0
    // Разметка говорящих для подсчёта DER (tools/bench/der.py)
    System.getenv("RTTM_OUT")?.let { path ->
        File(path).writeText(pieces.joinToString("") { "SPEAKER x 1 %.2f %.2f <NA> <NA> s%d <NA> <NA>\n".format(it.start, it.end - it.start, it.speaker) })
    }
    println(Formatter.document(listOf(Transcript(File(audio).name, duration, kind, pieces, pipeline.diarized)), true))
    System.err.println("время: %.1f с на %.0f с аудио; стадии: %s".format(sec, duration,
        pipeline.timings.entries.joinToString { "${it.key} %.1f с".format(it.value / 1000.0) }))
}

private fun feed(all: FloatArray, inRate: Int, cb: (FloatArray, Float) -> Boolean) {
    val rs = Resampler(inRate, 16000)
    var i = 0
    while (i < all.size) {
        val n = minOf(4096, all.size - i)
        if (!cb(rs.process(all.copyOfRange(i, i + n)), (i + n) / inRate.toFloat())) break
        i += n
    }
}
