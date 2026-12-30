package com.egorchenkov.transcriber

import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** Limit expansion and verify the actual bytes the native loader will read. */
data class TinyPackage(val size: Long, val sha256: String) {
    fun unpack(source: File, destination: File) {
        val tmp = File(destination.path + ".unpacking")
        val hash = MessageDigest.getInstance("SHA-256")
        try {
            source.inputStream().buffered().use { input ->
                input.mark(2)
                val gzip = input.read() == 0x1f && input.read() == 0x8b
                input.reset()
                // Some download clients already decode Content-Encoding: gzip.
                (if (gzip) GZIPInputStream(input) else input).use { stream ->
                    tmp.outputStream().buffered().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = stream.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= size)
                            hash.update(buffer, 0, n)
                            out.write(buffer, 0, n)
                        }
                        require(total == size)
                    }
                }
            }
            require(hash.digest().joinToString("") { "%02x".format(it) } == sha256)
            check(tmp.renameTo(destination))
        } finally {
            tmp.delete()
        }
    }

    companion object {
        const val BASE = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models"
        val UZ = TinyPackage(39151265, "1d792a998e99f902e9fb5222efcbf9c0672bcd933f7b547f796dc5e29586058a")
        val RU = TinyPackage(38257705, "78ab8bfdf294829dcc804ec9403283bb9ce4e69483ea59812c49ea5934b7ee69")
        val VAD = TinyPackage(2204103, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31")
    }
}
