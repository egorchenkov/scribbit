package com.egorchenkov.transcriber

/**
 * Дописывает metadata_props (поле 14 ModelProto) в конец ONNX-файла. Protobuf склеивает
 * повторяющиеся поля, поэтому файл не нужно перепаковывать — достаточно добавить байты.
 */
object OnnxMeta {
    val multi = bytes(linkedMapOf(
        "vocab_size" to "71",
        "normalize_type" to "",
        "subsampling_factor" to "4",
        "model_type" to "EncDecCTCModel",
        "version" to "1",
        "is_giga_am" to "1",
    ))

    private fun bytes(meta: Map<String, String>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        meta.forEach { (k, v) ->
            val entry = field(0x0A, k.toByteArray()) + field(0x12, v.toByteArray())
            out.write(field(0x72, entry))
        }
        return out.toByteArray()
    }

    private fun field(tag: Int, data: ByteArray): ByteArray {
        val b = java.io.ByteArrayOutputStream()
        b.write(tag)
        var n = data.size
        while (true) {
            val x = n and 0x7f
            n = n ushr 7
            if (n != 0) b.write(x or 0x80) else { b.write(x); break }
        }
        b.write(data)
        return b.toByteArray()
    }
}
