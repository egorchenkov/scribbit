package com.egorchenkov.transcriber

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.launch
import java.io.File

data class ModelState(
    val installed: Boolean, val version: String?, val available: String, val sizeMb: Int,
    val notes: String, val update: Boolean, val rollback: Boolean, val previous: String?,
    val cached: Boolean, val progress: Float?, val error: String?, val busy: Boolean,
)

/** A queue keeps the same ASR and diarization slots until both native runtimes close. */
internal object ModelUse {
    private var readers = 0
    val busy get() = synchronized(this) { readers > 0 }
    fun during(block: () -> Unit) {
        synchronized(this) { readers++ }
        try { block() } finally { synchronized(this) { readers-- } }
    }
}

class ModelManager(context: Context) {
    private val ctx = context.applicationContext
    private val dm = ctx.getSystemService(DownloadManager::class.java)
    private val prefs = ctx.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val catalog get() = CatalogUpdates.get(ctx)
    fun catalogStatus() = catalog.status()
    fun checkCatalog() {
        catalog.check(manual = true)
        // Only an explicit check reads all installed weights. The weekly job stays lightweight.
        for (spec in Models.all) synchronized(spec) {
            runCatching {
                val storage = store(spec)
                val dir = storage.active
                if (storage.installed(dir) && inspect(storage, dir, known(spec), poll = false) == null &&
                    !storage.installed(dir)) error(spec, R.string.model_corrupt)
            }
        }
    }
    fun setAuto(enabled: Boolean) = catalog.setAuto(enabled)

    private fun store(spec: ModelSpec) = ModelStorage(
        File(ctx.filesDir, "models"), File(ctx.getExternalFilesDir("models"), spec.id),
        spec.id, spec.metadata,
    )
    fun dir(spec: ModelSpec) = store(spec).active
    fun file(spec: ModelSpec, name: String) = File(dir(spec), name)
    fun checkpoint(spec: ModelSpec) = store(spec).checkpoint
    fun isInstalled(spec: ModelSpec) = runCatching { store(spec).run { installed(active) } }.getOrDefault(false)
    fun markBroken(spec: ModelSpec) = store(spec).markBroken()

    private fun latest(spec: ModelSpec) = catalog.current.releases.getValue(spec.id)
    private fun known(spec: ModelSpec, release: ModelRelease = latest(spec)) =
        listOf(release, catalog.bundled.releases.getValue(spec.id))

    // A failed recovery can involve hundreds of MB. Don't repeat it on every UI poll.
    // Never use this cache to approve a slot. Explicit actions always retry identification.
    private val unknown = java.util.concurrent.ConcurrentHashMap<File, ModelRelease>()
    private fun inspect(storage: ModelStorage, dir: File, known: List<ModelRelease>, poll: Boolean): LocalModel? {
        if (poll && unknown[dir] == known.first()) return null
        val info = storage.identify(dir, known, verify = !poll)
        if (info == null && storage.installed(dir)) unknown[dir] = known.first()
        else unknown.remove(dir)
        return info
    }

    private fun pending(spec: ModelSpec) = prefs.getString("token/${spec.id}", null)
    private fun ids(spec: ModelSpec) = prefs.getString(spec.id, "").orEmpty()
        .split(',').mapNotNull { it.toLongOrNull() }.toLongArray()
    private fun staging(token: String): File {
        require(token == java.util.UUID.fromString(token).toString())
        return File(checkNotNull(ctx.getExternalFilesDir("models")), "incoming-$token")
    }
    private fun error(spec: ModelSpec, message: Int?) {
        val key = "error/${spec.id}"
        // Store the translated message, never persist resource IDs across APK updates.
        prefs.edit().putString(key, message?.let { ctx.getString(it) }).apply()
    }

    /** Serialize actions for a single model. DownloadManager is never pointed at a live slot. */
    fun download(spec: ModelSpec) = synchronized(spec) {
        if (pending(spec) != null) return@synchronized
        val release = latest(spec)
        val storage = store(spec)
        try {
            error(spec, null)
            val known = known(spec, release)
            if (inspect(storage, storage.active, known, poll = false)?.identity == release.identity) return@synchronized
            if (storage.previous?.let { inspect(storage, it, known, poll = false)?.identity } == release.identity) {
                rollback(spec)
                return@synchronized
            }
            // Remove only unfinished 1.1 downloads, never the old installation.
            clearPending(spec)
            val token = ModelStorage.newToken()
            val tmp = staging(token)
            if (!release.fits(ctx.filesDir.usableSpace, tmp.parentFile!!.usableSpace)) {
                error(spec, R.string.model_no_space)
                return@synchronized
            }
            check(prefs.edit().putString("token/${spec.id}", token)
                .putString("target/${spec.id}", release.identity).commit())
            check(tmp.mkdirs())
            val jobs = mutableListOf<Long>()
            for (file in release.files) {
                val req = DownloadManager.Request(Uri.parse(file.url))
                    .setTitle("${spec.title(ctx)} · ${file.name}")
                    .addRequestHeader("Accept-Encoding", "identity")
                    .setDestinationInExternalFilesDir(ctx, "models", "${tmp.name}/${file.name}.part")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                jobs += dm.enqueue(req)
                check(prefs.edit().putString(spec.id, jobs.joinToString(",")).commit())
            }
        } catch (_: Exception) {
            fail(spec)
        }
    }

    private fun clearPending(spec: ModelSpec) {
        val token = pending(spec)
        val jobs = ids(spec)
        if (jobs.isNotEmpty()) runCatching { dm.remove(*jobs) }
        if (token != null) {
            runCatching { staging(token).deleteRecursively() }
            runCatching { store(spec).discard(token) }
        }
        prefs.edit().remove(spec.id).remove("token/${spec.id}").remove("target/${spec.id}").commit()
    }

    private fun fail(spec: ModelSpec) {
        clearPending(spec)
        error(spec, R.string.install_error)
    }

    fun cancel(spec: ModelSpec) = synchronized(spec) {
        clearPending(spec)
        error(spec, null)
    }

    fun delete(spec: ModelSpec) = synchronized(spec) {
        if (pending(spec) != null) return@synchronized
        try {
            synchronized(ModelUse) {
                check(!ModelUse.busy)
                store(spec).delete()
            }
            clearPending(spec)
            error(spec, null)
        } catch (_: Exception) {
            error(spec, R.string.model_change_failed)
        }
    }

    fun rollback(spec: ModelSpec) = synchronized(spec) {
        if (pending(spec) != null || ModelUse.busy) return@synchronized
        try {
            val storage = store(spec)
            storage.rollback(known(spec)) { switch ->
                synchronized(ModelUse) {
                    check(!ModelUse.busy)
                    switch()
                }
            }
            error(spec, null)
        } catch (_: Exception) {
            error(spec, R.string.model_change_failed)
        }
    }

    private fun poll(spec: ModelSpec, storage: ModelStorage, release: ModelRelease): Float? {
        val token = pending(spec) ?: return null
        if (storage.active.name == token) {
            // Process stopped just after committing the new slots.
            storage.cleanUnused()
            clearPending(spec)
            return null
        }
        if (token in verifying) return 1f
        val jobs = ids(spec)
        require(jobs.size == release.files.size && release.identity == prefs.getString("target/${spec.id}", null))
        var done = 0L
        var completed = 0
        checkNotNull(dm.query(DownloadManager.Query().setFilterById(*jobs))).use { c ->
            require(c.count == jobs.size)
            while (c.moveToNext()) {
                when (c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                    DownloadManager.STATUS_FAILED -> error("download failed")
                    DownloadManager.STATUS_SUCCESSFUL -> completed++
                }
                done += c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            }
        }
        if (completed != jobs.size) {
            return (done.toFloat() / release.files.sumOf { it.bytes }).coerceIn(0f, 0.99f)
        }
        if (!ModelUse.busy && verifying.add(token)) {
            CatalogUpdates.scope.launch {
                try {
                    storage.prepare(token, staging(token), release)
                    synchronized(spec) {
                        if (pending(spec) != token) return@synchronized
                        require(latest(spec).identity == release.identity)
                        synchronized(ModelUse) {
                            if (ModelUse.busy) return@launch
                            storage.activate(token)
                        }
                        clearPending(spec)
                        error(spec, null)
                    }
                } catch (_: Exception) {
                    synchronized(spec) { if (pending(spec) == token) fail(spec) }
                } finally {
                    synchronized(spec) {
                        verifying.remove(token)
                        if (pending(spec) != token) runCatching { storage.discard(token) }
                    }
                }
            }
        }
        return 1f
    }

    fun state(spec: ModelSpec): ModelState = synchronized(spec) {
        val release = latest(spec)
        val storage = store(spec)
        val known = known(spec, release)
        val progress = try { poll(spec, storage, release) } catch (_: Exception) {
            fail(spec)
            null
        }
        val active = runCatching { inspect(storage, storage.active, known, poll = true) }.getOrNull()
        val backup = runCatching { storage.previous?.let { inspect(storage, it, known, poll = true) } }.getOrNull()
        val locale = ctx.resources.configuration.locales[0].language
        val installed = active != null || isInstalled(spec)
        ModelState(
            installed, active?.date, release.date, release.sizeMb,
            release.notes[locale] ?: release.notes.getValue("en"),
            installed && active?.identity != release.identity && (active?.date ?: "") <= release.date,
            backup != null, backup?.date, backup?.identity == release.identity,
            progress, prefs.getString("error/${spec.id}", null), ModelUse.busy,
        )
    }

    companion object {
        private val verifying = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    }
}
