package com.egorchenkov.transcriber

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

internal fun atomicWrite(file: File, bytes: ByteArray) {
    file.parentFile!!.mkdirs()
    val tmp = File(file.path + ".tmp")
    FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
    check(tmp.renameTo(file))
}

internal data class LocalModel(val identity: String, val date: String?)

/**
 * Only the tiny 'slots' file switches the live version. Never unpack over a live file.
 * The first slot can be a pre-1.2 installation in external app storage. New slots are private.
 */
internal class ModelStorage(
    root: File, private val legacy: File, id: String, private val metadata: ByteArray,
) {
    private val base = File(root, id)
    private val names = ModelLayouts.all.getValue(id).names
    private val pointer = File(base, "slots")
    private val validSlot = Regex("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")
    private fun slot(name: String): File {
        if (name == "legacy") return legacy
        require(validSlot.matches(name))
        return File(base, name)
    }
    private fun label(dir: File) = if (dir == legacy) "legacy" else dir.name
    private fun slots() = if (!pointer.isFile) listOf(legacy) else pointer.readLines().map(::slot)
    val active: File get() = slots().first()
    val previous: File? get() = slots().getOrNull(1)?.takeIf(::installed)
    val checkpoint: String get() = active.let { if (it == legacy) "" else "|" + it.name }

    fun installed(dir: File): Boolean = runCatching {
        val marker = File(dir, ".complete")
        if (!marker.isFile) return false
        val sizes = marker.readLines().mapNotNull { l ->
            l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1].toLong() }
        }.toMap()
        names.all { name ->
            val file = File(dir, name)
            file.isFile && file.length() > 0 && (sizes[name] == null || file.length() == sizes[name])
        }
    }.getOrDefault(false)

    fun markBroken() { File(active, ".complete").delete() }

    private fun stamp(dir: File) = if (dir == legacy) File(base, "legacy.info") else File(dir, "release.info")
    private fun save(dir: File, info: LocalModel) {
        atomicWrite(stamp(dir), (info.identity + "\n" + info.date.orEmpty()).toByteArray())
    }

    private fun readStamp(dir: File): LocalModel? {
        val file = stamp(dir)
        if (!file.isFile || file.length() !in 1..256) return null
        val lines = file.readLines()
        if (lines.size !in 1..2) return null
        val hashes = lines.first().split('-')
        if (hashes.size != names.size || hashes.any { !digest.matches(it) }) return null
        val date = lines.getOrNull(1)
        // Only a pre-catalog installation may have a pinned hash with no release date.
        if (date == null && dir != legacy) return null
        if (date != null && runCatching { LocalDate.parse(date) }.isFailure) return null
        return LocalModel(lines.first(), date)
    }

    /** Never turn a saved copy's own unchecked bytes into its expected checksum. */
    fun identify(dir: File, known: List<ModelRelease>, verify: Boolean = false): LocalModel? {
        if (!installed(dir)) return null
        val saved = readStamp(dir)
        if (saved != null && !verify) return saved
        val firstImport = dir == legacy && !pointer.exists() && !stamp(dir).exists()
        val identity = try {
            fingerprint(dir)
        } catch (_: IllegalArgumentException) {
            // Invalid ONNX suffix or truncated file. Keep the files until a clean install succeeds.
            File(dir, ".complete").delete()
            return null
        }
        if (saved?.identity == identity) return saved
        val date = known.firstOrNull { it.identity == identity }?.date
        if (date == null && !firstImport) {
            // A missing reference is inconclusive. A mismatch with a pinned hash is not.
            if (saved != null) File(dir, ".complete").delete()
            return null
        }
        val info = LocalModel(identity, date)
        save(dir, info)
        return info
    }

    private fun fingerprint(dir: File): String = names.mapIndexed { i, name ->
        val file = File(dir, name)
        val suffix = if (i == 0) metadata else byteArrayOf()
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            var left = file.length() - suffix.size
            require(left > 0)
            val buffer = ByteArray(65536)
            while (left > 0) {
                val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                require(n > 0)
                digest.update(buffer, 0, n)
                left -= n
            }
            for (b in suffix) require(input.read() == (b.toInt() and 255))
            require(input.read() == -1)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.joinToString("-")

    /** Restart from immutable .part inputs after interruption, including metadata append. */
    fun prepare(token: String, downloads: File, release: ModelRelease) {
        val dir = slot(token)
        check(dir != legacy && dir !in slots())
        dir.mkdirs()
        File(dir, ".complete").delete()
        for (file in release.files) {
            val dest = File(dir, file.name)
            file.decoded.unpack(File(downloads, file.name + ".part"), dest)
            if (file.name == names.first() && metadata.isNotEmpty()) dest.appendBytes(metadata)
        }
        save(dir, LocalModel(release.identity, release.date))
        val marker = names.joinToString("") { "$it\t${File(dir, it).length()}\n" }
        atomicWrite(File(dir, ".complete"), marker.toByteArray())
    }

    fun activate(token: String) {
        val next = slot(token)
        require(next != legacy && next !in slots() && installed(next))
        val backup = active.takeIf { installed(it) && readStamp(it) != null } ?: previous
        swap(next, backup)
    }

    fun rollback(known: List<ModelRelease> = emptyList(), guard: (() -> Unit) -> Unit = { it() }) {
        val backup = checkNotNull(previous)
        val info = checkNotNull(identify(backup, known))
        try {
            require(fingerprint(backup) == info.identity)
        } catch (e: IllegalArgumentException) {
            // A corrupt saved copy must not hide the option to download a clean release.
            File(backup, ".complete").delete()
            throw e
        }
        guard {
            check(backup == previous)
            swap(backup, active.takeIf(::installed))
        }
    }

    private fun swap(next: File, backup: File?) {
        val keep = listOfNotNull(next, backup)
        atomicWrite(pointer, keep.joinToString("\n", transform = ::label).toByteArray())
        cleanUnused()
    }

    /** Also runs on recovery when the process died just after publishing the pointer. */
    fun cleanUnused() {
        val keep = slots()
        if (legacy !in keep) legacy.deleteRecursively()
        base.listFiles().orEmpty().filter { validSlot.matches(it.name) && it !in keep }
            .forEach { it.deleteRecursively() }
    }

    fun discard(token: String) {
        val dir = slot(token)
        if (dir != legacy && dir !in slots()) dir.deleteRecursively()
    }

    fun delete() {
        check(legacy.deleteRecursively())
        check(base.deleteRecursively())
    }

    companion object {
        private val digest = Regex("[0-9a-f]{64}")
        fun newToken(): String = UUID.randomUUID().toString()
    }
}
