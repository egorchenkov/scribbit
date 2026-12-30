package com.egorchenkov.transcriber

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig

enum class Engine { NEMO_CTC, WHISPER, TINY_ASR, DIARIZATION }

data class ModelSpec(
    val id: String,
    /** Короткое имя без перевода — пишется в результат (Transcript.model). */
    val shortName: String,
    val titleRes: Int,
    val descriptionRes: Int,
    val engine: Engine,
    /** Дописать ONNX-метаданные после скачивания (модель без метаданных sherpa-onnx). */
    val metadata: ByteArray = byteArrayOf(),
    /** Максимальная длина куска для распознавания, секунды. */
    val maxChunkSec: Float = 20f,
) {
    fun title(ctx: Context): String = ctx.getString(titleRes)
    fun description(ctx: Context): String = ctx.getString(descriptionRes)
}

object Models {
    const val TINY_UZ = "tinyasr_uz"
    const val TINY_RU = "tinyasr_ru"

    val asr = listOf(
        ModelSpec(
            id = "gigaam_v3_ru",
            shortName = "GigaAM v3",
            titleRes = R.string.model_gigaam_title,
            descriptionRes = R.string.model_gigaam_desc,
            engine = Engine.NEMO_CTC,
        ),
        ModelSpec(
            id = "gigaam_multi",
            shortName = "GigaAM Multilingual",
            titleRes = R.string.model_gml_title,
            descriptionRes = R.string.model_gml_desc,
            engine = Engine.NEMO_CTC,
            metadata = OnnxMeta.multi,
        ),
        ModelSpec(
            id = TINY_UZ,
            shortName = "TinyASR UZ",
            titleRes = R.string.model_tiny_uz_title,
            descriptionRes = R.string.model_tiny_uz_desc,
            engine = Engine.TINY_ASR,
        ),
        ModelSpec(
            id = TINY_RU,
            shortName = "TinyASR RU",
            titleRes = R.string.model_tiny_ru_title,
            descriptionRes = R.string.model_tiny_ru_desc,
            engine = Engine.TINY_ASR,
        ),
        ModelSpec(
            id = "whisper_small",
            shortName = "Whisper Small",
            titleRes = R.string.model_whisper_title,
            descriptionRes = R.string.model_whisper_desc,
            engine = Engine.WHISPER,
            maxChunkSec = 25f,
        ),
    )

    val diarization = ModelSpec(
        id = "diarization",
        shortName = "pyannote + TitaNet",
        titleRes = R.string.model_diar_title,
        descriptionRes = R.string.model_diar_desc,
        engine = Engine.DIARIZATION,
    )

    val all = asr + diarization

    fun byId(id: String?) = all.firstOrNull { it.id == id }
}

internal fun ModelManager.asrConfig(spec: ModelSpec, language: String, threads: Int): OfflineModelConfig {
    val d = dir(spec).absolutePath
    return when (spec.engine) {
        Engine.NEMO_CTC -> OfflineModelConfig(
            nemo = OfflineNemoEncDecCtcModelConfig(model = "$d/model.int8.onnx"),
            tokens = "$d/tokens.txt",
            numThreads = threads,
        )
        Engine.WHISPER -> OfflineModelConfig(
            whisper = OfflineWhisperModelConfig(
                encoder = "$d/encoder.int8.onnx",
                decoder = "$d/decoder.int8.onnx",
                language = language,
                tailPaddings = 1000,
            ),
            tokens = "$d/tokens.txt",
            modelType = "whisper",
            numThreads = threads,
        )
        Engine.TINY_ASR -> error("TinyASR uses its own runtime")
        Engine.DIARIZATION -> error("not an ASR model")
    }
}
