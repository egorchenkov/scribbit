package check

import com.egorchenkov.transcriber.*
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64

/** No keys or model files from the developer's account are needed. */
fun checkModels(assets: File, sources: String?) {
    val bytes = File(assets, "catalog-v1.json").readBytes()
    val key = File(assets, "catalog-v1.der").readBytes()
    val current = ModelCatalog.verify(bytes, key, 18)
    check(ModelCatalog.verify(bytes, key, 19) == current)
    check(current.releases.size == 6)
    check(runCatching { ModelCatalog.verify(bytes, key, 17) }.exceptionOrNull() is AppUpdateRequired)
    val env = JSONObject(bytes.decodeToString())
    val payload = Base64.getDecoder().decode(env.getString("payload"))
    fun reject(action: () -> Unit) = check(runCatching(action).isFailure)
    reject { ModelCatalog.verify(env.put("payload", "AQID").toString().toByteArray(), key, 18) }
    reject { ModelCatalog.verify(ByteArray(ModelCatalog.LIMIT + 1), key, 18) }

    val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
    fun signed(change: (JSONObject) -> Unit): ModelCatalog {
        val data = JSONObject(payload.decodeToString()).apply(change).toString().toByteArray()
        val sig = Signature.getInstance("SHA256withECDSA").apply { initSign(pair.private); update(data) }.sign()
        val test = JSONObject().put("payload", Base64.getEncoder().encodeToString(data))
            .put("signature", Base64.getEncoder().encodeToString(sig))
        return ModelCatalog.verify(test.toString().toByteArray(), pair.public.encoded, 18)
    }
    fun model(data: JSONObject) = data.getJSONObject("models").getJSONObject("tinyasr_ru")
    fun first(data: JSONObject) = model(data).getJSONArray("files").getJSONObject(0)
    signed { it.put("sequence", current.sequence + 1) }.checkAfter(current)
    reject { current.checkAfter(current.copy(sequence = current.sequence + 1)) }
    reject { signed { first(it).put("name", "../outside") } }
    reject { signed { first(it).put("url", "https://example.org/x") } }
    reject { signed { first(it).put("size", -1) } }
    reject { signed { model(it).put("contract", "other") } }
    reject { signed { model(it).put("date", "2026-02-31") } }
    reject { signed { first(it).put("sha256", "a".repeat(64)) }.checkAfter(current) }
    println("Signed catalog, sequence, runtime, paths and limits OK")

    val dir = Files.createTempDirectory("scribbit-models").toFile()
    try {
        val downloads = dir.resolve("downloads").apply { mkdir() }
        val id = "tinyasr_ru"
        val legacy = dir.resolve("legacy").apply { mkdir() }
        fun storage() = ModelStorage(dir, legacy, id, byteArrayOf())
        fun sample(version: Int): ModelRelease {
            val files = current.releases.getValue(id).files.map { file ->
                val content = ("test-" + version + file.name).toByteArray()
                val hash = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
                downloads.resolve(file.name + ".part").writeBytes(content)
                file.copy(decoded = TinyPackage(content.size.toLong(), hash))
            }
            return ModelRelease("2026-01-0$version", files, emptyMap())
        }
        val original = sample(1)
        original.files.forEach { downloads.resolve(it.name + ".part").copyTo(legacy.resolve(it.name)) }
        legacy.resolve(".complete").writeText(original.files.joinToString("") { "${it.name}\t${it.decoded.size}\n" })
        check(storage().identify(legacy, listOf(original))?.date == original.date)
        val v2 = sample(2)
        check(!v2.fits(0L, Long.MAX_VALUE) && !v2.fits(Long.MAX_VALUE, 0L))
        check(v2.fits(Long.MAX_VALUE, Long.MAX_VALUE))
        val token = ModelStorage.newToken()
        val badFile = downloads.resolve(v2.files.last().name + ".part")
        badFile.writeBytes(badFile.readBytes().apply { this[0] = 0 })
        reject { storage().prepare(token, downloads, v2) }
        reject { storage().activate(token) }
        check(storage().active == legacy && storage().installed(legacy))
        storage().discard(token)
        sample(2)
        storage().prepare(token, downloads, v2)
        check(storage().active == legacy)
        storage().prepare(token, downloads, v2)
        // A failed atomic write must leave the previous slot usable.
        val obstruction = File(dir, "$id/slots.tmp").apply { mkdir() }
        reject { storage().activate(token) }
        check(storage().active == legacy && storage().installed(legacy))
        check(obstruction.delete())
        storage().activate(token)
        storage().cleanUnused()
        storage().discard(token)
        check(storage().previous == legacy && storage().active.name == token)
        reject { storage().rollback { error("active transcription") } }
        check(storage().active.name == token)
        storage().rollback()
        check(storage().active == legacy && storage().previous?.name == token)
        val backup = checkNotNull(storage().previous)
        val info = backup.resolve("release.info")
        val known = listOf(v2, original)
        for (bad in listOf("", "broken", v2.identity + "\n2026-02-31")) {
            info.writeText(bad)
            check(storage().identify(backup, known) == LocalModel(v2.identity, v2.date))
            check(info.readText() == v2.identity + "\n" + v2.date)
        }
        // Polling and repeated rollback must not bless a damaged copy with its own checksum.
        val weights = backup.resolve("model.tzf")
        val good = weights.readBytes()
        val activeBefore = legacy.resolve("model.tzf").readBytes()
        check(info.delete())
        weights.writeBytes(good.copyOf().apply { this[0] = 0 })
        repeat(2) {
            check(storage().identify(backup, known) == null)
            reject { storage().rollback(known) }
            check(!info.exists() && storage().active == legacy)
            check(legacy.resolve("model.tzf").readBytes().contentEquals(activeBefore))
        }
        weights.writeBytes(good)
        storage().rollback(known)
        check(storage().active == backup && storage().previous == legacy)
        val oldInfo = dir.resolve("$id/legacy.info")
        check(oldInfo.delete())
        reject { storage().rollback(listOf(v2)) }
        check(!oldInfo.exists() && storage().active == backup)
        storage().rollback(known)
        storage().rollback()
        legacy.resolve("model.tzf").writeBytes(legacy.resolve("model.tzf").readBytes().apply { this[0] = 0 })
        reject { storage().rollback() }
        check(storage().active.name == token && storage().previous == null)
        val next = ModelStorage.newToken()
        storage().prepare(next, downloads, sample(3))
        storage().activate(next)
        check(storage().previous?.name == token && !legacy.exists())
        storage().active.resolve("model.tzf").delete()
        check(!storage().installed(storage().active))
        storage().rollback()
        check(storage().active.name == token && storage().previous == null)
        val altered = storage().active.resolve("model.tzf")
        val oldSize = altered.length()
        altered.writeBytes(altered.readBytes().apply { this[0] = 0 })
        check(altered.length() == oldSize && storage().installed(storage().active))
        check(storage().identify(storage().active, known, verify = true) == null)
        check(!storage().installed(storage().active) && altered.exists())
        println("Explicit verification detects same-size changes with a valid version stamp OK")
        storage().delete()
        check(!storage().installed(storage().active))
        // Unknown pre-catalog files can still be imported once and restored by their pinned hash.
        legacy.mkdirs()
        original.files.forEach { legacy.resolve(it.name).writeText("legacy-" + it.name) }
        legacy.resolve(".complete").writeText("")
        val pinned = checkNotNull(storage().identify(legacy, known))
        check(pinned.date == null && storage().identify(legacy, known) == pinned)
        storage().prepare(token, downloads, sample(2))
        storage().activate(token)
        storage().rollback()
        check(storage().active == legacy)
        storage().delete()
        val multi = ModelStorage(dir, legacy, "gigaam_multi", OnnxMeta.multi)
        legacy.mkdirs()
        val model = legacy.resolve("model.int8.onnx")
        model.writeBytes(byteArrayOf(1) + ByteArray(OnnxMeta.multi.size))
        legacy.resolve("tokens.txt").writeText("test")
        legacy.resolve(".complete").writeText("model.int8.onnx\t${model.length()}\n")
        check(multi.identify(legacy, emptyList()) == null && !multi.installed(legacy))
        check(model.exists())
        multi.delete()
        println("Damaged stamps, missing checksums, same-size corruption and legacy metadata OK")
        println("Migration, corruption, interruption, cancellation, switch, offline rollback and cleanup OK")

        if (sources == "--live") {
            val live = ModelCatalog.verify(ModelCatalog.fetch(), key, 18)
            live.checkAfter(current)
            println("Live catalog OK, sequence ${live.sequence}")
        } else if (sources != null) {
            for ((name, release) in current.releases) {
                val meta = if (name == "gigaam_multi") OnnxMeta.multi else byteArrayOf()
                val old = File(dir, "old-$name")
                val store = ModelStorage(dir, old, name, meta)
                val input = File(dir, "incoming-$name").apply { mkdir() }
                release.files.forEach {
                    val raw = File(sources, "$name/${it.name}").absoluteFile
                    check(raw.length() == it.bytes)
                    Files.createSymbolicLink(input.resolve(it.name + ".part").toPath(), raw.toPath())
                }
                val slot = ModelStorage.newToken()
                store.prepare(slot, input, release)
                store.activate(slot)
                check(store.active.renameTo(old))
                old.resolve("release.info").delete()
                check(store.identify(old, listOf(release))?.date == release.date)
                store.delete()
                println("$name: installation + byte identification OK")
            }
        }
    } finally {
        dir.deleteRecursively()
    }
}
