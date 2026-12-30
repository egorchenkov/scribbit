package com.egorchenkov.transcriber

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Shared by the home and settings screens. Model state also advances pending installs. */
internal class ModelPanel(private val manager: ModelManager, private val scope: CoroutineScope) {
    var states by mutableStateOf(emptyMap<String, ModelState>())
        private set
    var catalog by mutableStateOf<CatalogStatus?>(null)
        private set
    private var pending by mutableStateOf(emptySet<String>())
    private val reading = Mutex()

    val updates get() = states.values.count { it.installed && it.update && it.progress == null }
    val checking get() = "check" in pending || catalog?.checking == true
    val toggling get() = "auto" in pending
    fun pending(spec: ModelSpec) = spec.id in pending

    suspend fun poll() {
        while (true) {
            refresh()
            delay(if (checking || states.values.any { it.progress != null }) 700L else 2_500L)
        }
    }

    // Serialize snapshots so that an older poll cannot overwrite the result of a button tap.
    private suspend fun refresh() = reading.withLock {
        val (status, models) = withContext(Dispatchers.IO) {
            manager.catalogStatus() to Models.all.associate { it.id to manager.state(it) }
        }
        catalog = status
        states = models
    }

    fun check() = run("check") { manager.checkCatalog() }
    fun setAuto(enabled: Boolean) = run("auto") { manager.setAuto(enabled) }
    fun download(spec: ModelSpec) = run(spec.id) { manager.download(spec) }
    fun cancel(spec: ModelSpec) = run(spec.id) { manager.cancel(spec) }
    fun restore(spec: ModelSpec) = run(spec.id) { manager.rollback(spec) }
    fun delete(spec: ModelSpec) = run(spec.id) { manager.delete(spec) }

    private fun run(key: String, action: () -> Unit) {
        if (key in pending) return
        pending += key
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                refresh()
            } finally {
                pending -= key
            }
        }
    }
}
