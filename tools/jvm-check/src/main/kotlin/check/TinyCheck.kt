package check

import com.egorchenkov.transcriber.TinyPackage
import com.egorchenkov.transcriber.TinyRecognizer
import com.egorchenkov.transcriber.UzbekMode
import com.egorchenkov.transcriber.uzbekLatin
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

/** Offline checks with local model downloads and two public speech clips. */
fun checkTiny(dir: File, uzClip: File, ruClip: File) {
    check(uzbekLatin("Özbekça Şahar Ğ ozğina AŞ Çoy öş") == "Oʻzbekcha Shahar Gʻ ozgʻina ASH Choy oʻsh")
    check(uzbekLatin("Ўзбекистон — Россия") == "Ўзбекистон — Россия")
    check(UzbekMode.fromCode(null) == UzbekMode.LATIN)
    fun audio(clip: File): FloatArray {
        val p = ProcessBuilder("ffmpeg", "-v", "error", "-i", clip.absolutePath, "-t", "20",
            "-ac", "1", "-ar", "16000", "-f", "f32le", "-").start()
        val raw = p.inputStream.readBytes()
        check(p.waitFor() == 0 && raw.isNotEmpty())
        val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(b.remaining()).also { b.get(it) }
    }
    val uz = audio(uzClip)
    val ru = audio(ruClip)
    val tmp = Files.createTempDirectory("tiny-check").toFile()
    try {
        val vad = File(tmp, "tiny-vad.onnx")
        val a = File(tmp, "uz.tzf")
        val b = File(tmp, "en-ru-uk.tzf")
        TinyPackage.VAD.unpack(File(dir, "tiny-vad.gz"), vad)
        TinyPackage.UZ.unpack(File(dir, "uz.tzf.gz"), a)
        TinyPackage.RU.unpack(File(dir, "en-ru-uk.tzf.gz"), b)
        val bad = File(tmp, "invalid")
        bad.writeText("broken download")
        check(runCatching { TinyPackage.UZ.unpack(bad, a) }.isFailure)
        check(runCatching { TinyPackage.VAD.copy(sha256 = "0").unpack(vad, bad) }.isFailure)
        check(runCatching { TinyPackage.VAD.unpack(a, bad) }.isFailure)
        check(tmp.listFiles()!!.none { it.name.endsWith(".unpacking") })
        check(runCatching { TinyRecognizer(bad.path, vad.path, "ru", 1) }.isFailure)
        fun test(file: File, code: String, sample: FloatArray, chars: Regex) {
            val model = TinyRecognizer(file.path, vad.path, code, 2)
            model.use {
                val result = it.decode(sample)
                check(chars.containsMatchIn(result)) { "No expected script for $code" }
                check(result.none { c -> c in "şçöğŞÇÖĞ" })
                check(it.decode(FloatArray(16000)).isBlank())
                check(it.decode(sample) == result)
            }
            model.close()
            check(runCatching { model.decode(sample) }.isFailure)
            println("$code OK")
        }
        test(a, "uz-Latn", uz, Regex("[A-Za-z]"))
        test(a, "uz-Cyrl", uz, Regex("[А-Яа-я]"))
        test(a, "uz-Latin-Russian", uz, Regex("[A-Za-z]"))
        test(b, "ru", ru, Regex("[А-Яа-я]"))
        println("TinyASR checks passed")
    } finally {
        tmp.deleteRecursively()
    }
}
