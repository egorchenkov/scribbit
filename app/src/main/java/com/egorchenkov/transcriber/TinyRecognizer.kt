package com.egorchenkov.transcriber

import org.json.JSONArray

enum class UzbekMode(val code: String) {
    LATIN("uz-Latn"), CYRILLIC("uz-Cyrl"), MIXED("uz-Latin-Russian");

    companion object {
        fun fromCode(code: String?) = entries.firstOrNull { it.code == code } ?: LATIN
    }
}

// The pinned Uzbek tokenizer uses single characters for several digraphs.
internal fun uzbekLatin(text: String): String = buildString {
    text.forEachIndexed { i, c ->
        val caps = text.getOrNull(i + 1)?.isUpperCase() == true ||
            (text.getOrNull(i - 1)?.isUpperCase() == true && text.getOrNull(i + 1)?.isLowerCase() != true)
        when (c) {
            'ö' -> append("oʻ")
            'Ö' -> append("Oʻ")
            'ğ' -> append("gʻ")
            'Ğ' -> append("Gʻ")
            'ş' -> append("sh")
            'Ş' -> append(if (caps) "SH" else "Sh")
            'ç' -> append("ch")
            'Ç' -> append(if (caps) "CH" else "Ch")
            else -> append(c)
        }
    }
}

class TinyRecognizer(model: String, vad: String, private val language: String, threads: Int) : SegmentRecognizer {
    companion object {
        init { System.loadLibrary("scribbit_tiny") }
    }

    private external fun load(model: String, vad: String, threads: Int): Long
    private external fun begin(model: Long, language: String, samples: FloatArray): Long
    private external fun nextWords(file: Long): ByteArray?
    private external fun end(file: Long)
    private external fun unload(model: Long)

    private var handle = load(model, vad, threads.coerceIn(1, 2))

    @Synchronized
    override fun decode(samples: FloatArray): String {
        check(handle != 0L)
        if (samples.isEmpty()) return ""
        val file = begin(handle, language, samples)
        val text = try {
            buildString {
                while (true) {
                    val bytes = nextWords(file) ?: break
                    val words = JSONArray(bytes.toString(Charsets.UTF_8))
                    for (i in 0 until words.length()) {
                        val word = words.getJSONObject(i)
                        if (isNotEmpty() && !word.optBoolean("join")) append(' ')
                        append(word.getString("text"))
                    }
                }
            }
        } finally {
            end(file)
        }
        return when (language) {
            UzbekMode.LATIN.code, UzbekMode.MIXED.code -> uzbekLatin(text)
            else -> text
        }
    }

    @Synchronized
    override fun close() {
        if (handle != 0L) unload(handle)
        handle = 0L
    }
}
