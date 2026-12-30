package com.egorchenkov.transcriber

import android.content.Context
import android.net.Uri
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.Vad
import java.io.File

/** Android-обвязка: модели из настроек + декодер аудио → Pipeline. */
class Transcriber(
    private val ctx: Context,
    private val spec: ModelSpec,
    language: String,
    diarize: Boolean,
    numSpeakers: Int,
) : AutoCloseable {
    private val mm = ModelManager(ctx)
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

    private val recognizer: SegmentRecognizer = if (spec.engine == Engine.TINY_ASR) {
        TinyRecognizer(
            mm.file(spec, "model.tzf").absolutePath,
            mm.file(spec, "silero_vad.onnx").absolutePath,
            language, threads,
        )
    } else {
        SherpaRecognizer(OfflineRecognizer(
            null,
            OfflineRecognizerConfig(modelConfig = mm.asrConfig(spec, language, threads)),
        ))
    }

    private val vad = Vad(ctx.assets, vadConfig("silero_vad.onnx", spec.maxChunkSec))

    // Диаризация: несколько однопоточных экземпляров — окна считаются параллельно.
    // Не загрузилась (файлы модели пропали/испорчены) — распознаём без говорящих, а не роняем задачу.
    private val diarizers: List<OfflineSpeakerDiarization> = if (!diarize) emptyList() else try {
        List(diarParallel()) {
            OfflineSpeakerDiarization(
                null,
                diarizationConfig(
                    mm.file(Models.diarization, "segmentation.int8.onnx").absolutePath,
                    mm.file(Models.diarization, "embedding.onnx").absolutePath,
                    1,
                ),
            )
        }
    } catch (e: Exception) {
        BgLog.log("диаризация не загрузилась (${e.message}) — без разделения говорящих, модель помечена к повторной загрузке")
        mm.markBroken(Models.diarization)
        emptyList()
    }

    // Сшивка говорящих между окнами диаризации
    private val embedder: SpeakerEmbeddingExtractor? = if (diarizers.isEmpty()) null else SpeakerEmbeddingExtractor(
        null,
        SpeakerEmbeddingExtractorConfig(mm.file(Models.diarization, "embedding.onnx").absolutePath, threads),
    )

    private val pipeline = Pipeline(recognizer, vad, diarizers, embedder, spec.maxChunkSec, numSpeakers).also { it.note = BgLog::log }

    fun transcribe(
        name: String,
        file: File,
        onProgress: (Float, String) -> Unit,
        cancelled: () -> Boolean,
        resume: Checkpoint? = null,
        onCheckpoint: (Checkpoint) -> Unit = {},
    ): Transcript {
        val uri = Uri.fromFile(file)
        val duration = AudioDecoder.durationSec(ctx, uri)
        val pieces = pipeline.run({ cb -> AudioDecoder.decode(ctx, uri, cb) }, duration, onProgress, cancelled, resume, onCheckpoint)
        return Transcript(name, duration, spec.shortName, pieces, pipeline.diarized)
    }

    override fun close() {
        recognizer.close()
        vad.release()
        diarizers.forEach { it.release() }
        embedder?.release()
    }
}
