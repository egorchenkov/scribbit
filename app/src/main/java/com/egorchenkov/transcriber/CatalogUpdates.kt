package com.egorchenkov.transcriber

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class CatalogStatus(
    val auto: Boolean, val lastCheck: Long, val checking: Boolean,
    val failed: Boolean, val requiredApp: Boolean,
)

/** The app uses the embedded snapshot until a complete, signed replacement is available. */
internal class CatalogUpdates(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("model-catalog", Context.MODE_PRIVATE)
    private val key = ctx.assets.open("catalog-v1.der").use { it.readBytes() }
    private val cache = File(ctx.filesDir, "catalog-v1.json")
    private fun verified(bytes: ByteArray) = ModelCatalog.verify(bytes, key, BuildConfig.VERSION_CODE)
    val bundled = verified(ctx.assets.open("catalog-v1.json").use { it.readBytes() })
    @Volatile var current = runCatching {
        require(cache.length() in 1..ModelCatalog.LIMIT.toLong())
        verified(cache.readBytes()).also { it.checkAfter(bundled) }
    }.getOrDefault(bundled)
        private set
    private val checking = AtomicBoolean()
    private val auto get() = prefs.getBoolean("auto", true)
    private val week = TimeUnit.DAYS.toMillis(7)

    fun status() = CatalogStatus(auto, prefs.getLong("checked", 0), checking.get(),
        prefs.getBoolean("failed", false), prefs.getInt("needs", 0) == BuildConfig.VERSION_CODE)

    fun check(manual: Boolean = false) {
        if (!checking.compareAndSet(false, true)) return
        try {
            val now = System.currentTimeMillis()
            if (!manual && (!auto || now - status().lastCheck in 0 until week ||
                    now - prefs.getLong("attempt", 0) in 0 until TimeUnit.HOURS.toMillis(6))) return
            prefs.edit().putLong("attempt", now).apply()
            val bytes = ModelCatalog.fetch()
            val newer = verified(bytes)
            newer.checkAfter(current)
            if (newer != current) {
                atomicWrite(cache, bytes)
                current = newer
            }
            prefs.edit().putLong("checked", now).putBoolean("failed", false).remove("needs").apply()
        } catch (_: AppUpdateRequired) {
            prefs.edit().putLong("checked", System.currentTimeMillis()).putBoolean("failed", false)
                .putInt("needs", BuildConfig.VERSION_CODE).apply()
        } catch (_: Exception) {
            prefs.edit().putBoolean("failed", true).apply()
        } finally {
            checking.set(false)
        }
    }

    fun setAuto(enabled: Boolean) {
        prefs.edit().putBoolean("auto", enabled).apply()
        schedule()
        if (enabled) check()
    }

    /** An OEM may defer jobs. Opening the app also checks the same due time. */
    fun schedule() = runCatching {
        val scheduler = ctx.getSystemService(JobScheduler::class.java)
        val id = 1051
        if (!auto) scheduler.cancel(id)
        else if (scheduler.getPendingJob(id) == null) {
            scheduler.schedule(JobInfo.Builder(id, ComponentName(ctx, CatalogJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true).setPeriodic(week).build())
        }
    }

    companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var instance: CatalogUpdates? = null
        fun get(ctx: Context): CatalogUpdates = instance ?: synchronized(this) {
            instance ?: CatalogUpdates(ctx.applicationContext).also { instance = it }
        }
    }
}

class CatalogJob : JobService() {
    private var task: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        task = CatalogUpdates.scope.launch {
            CatalogUpdates.get(this@CatalogJob).check()
            ensureActive()
            withContext(Dispatchers.Main) { jobFinished(params, false) }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        task?.cancel()
        return false
    }
}
