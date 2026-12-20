package de.hko.kochbuch.server.importer

import de.hko.kochbuch.api.BatchItem
import de.hko.kochbuch.api.BatchState
import de.hko.kochbuch.server.Events
import de.hko.kochbuch.server.RecipeStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.ConcurrentHashMap

/**
 * Liest viele Links und/oder PDFs nacheinander ein und speichert sie direkt.
 * Läuft auf dem Server weiter, auch wenn App oder Browser geschlossen werden. Ein Lauf pro Person.
 */
class BatchImporter(
    private val scope: CoroutineScope,
    private val recipes: RecipeStore,
    private val web: WebImporter,
    private val pdf: PdfImporter,
    private val events: Events,
    private val aiConfig: (Long) -> AiConfig,
) {
    class Pdf(val name: String, val bytes: ByteArray)

    private class Run(val items: MutableList<BatchItem>, var job: Job? = null, @Volatile var running: Boolean = true)

    private val runs = ConcurrentHashMap<Long, Run>()

    fun state(userId: Long): BatchState {
        val run = runs[userId] ?: return BatchState(false, emptyList())
        return synchronized(run) { BatchState(run.running, run.items.toList()) }
    }

    /** Startet den Import; false, wenn für diese Person gerade schon einer läuft. */
    fun start(userId: Long, links: List<String>, pdfs: List<Pdf>, useAi: Boolean): Boolean {
        if (runs[userId]?.running == true) return false
        val cleanLinks = links.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val sources: List<Any> = cleanLinks + pdfs
        if (sources.isEmpty()) return false
        val run = Run(
            (cleanLinks.map { BatchItem(it, STATUS_WAITING) } + pdfs.map { BatchItem(it.name, STATUS_WAITING) }).toMutableList(),
        )
        runs[userId] = run
        run.job = scope.launch {
            try {
                val categories = recipes.categories().map { it.name }
                val ai = aiConfig(userId).takeIf { useAi && it.apiKey.isNotBlank() }
                for ((index, source) in sources.withIndex()) {
                    update(userId, run, index) { it.copy(status = STATUS_RUNNING) }
                    try {
                        when (source) {
                            is String -> {
                                val url = WebImporter.normalize(source)
                                val existing = recipes.findBySourceUrl(url)
                                if (existing != null) {
                                    update(userId, run, index) {
                                        it.copy(status = STATUS_SKIPPED, message = "schon vorhanden", recipeId = existing)
                                    }
                                    continue
                                }
                                if (index > 0) delay(700) // Webseite nicht überlasten
                                val draft = runInterruptible { web.import(url, categories, ai) }
                                val id = save(userId, draft)
                                update(userId, run, index) { it.copy(status = STATUS_DONE, message = draft.title, recipeId = id) }
                            }
                            is Pdf -> {
                                val draft = runInterruptible { pdf.import(source.bytes, source.name, ai, categories) }
                                val id = save(userId, draft)
                                update(userId, run, index) { it.copy(status = STATUS_DONE, message = draft.title, recipeId = id) }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        update(userId, run, index) { it.copy(status = STATUS_FAILED, message = e.message ?: e.javaClass.simpleName) }
                    }
                }
            } finally {
                synchronized(run) {
                    run.running = false
                    run.items.replaceAll {
                        if (it.status == STATUS_WAITING || it.status == STATUS_RUNNING) it.copy(status = STATUS_FAILED, message = "abgebrochen") else it
                    }
                }
                events.emit(Events.BATCH, userId = userId)
            }
        }
        events.emit(Events.BATCH, userId = userId)
        return true
    }

    private fun save(userId: Long, draft: de.hko.kochbuch.api.RecipeInput): String {
        val categoryIds = recipes.guessCategoryIds(draft.title, draft.categoryNames)
        return recipes.save(userId, null, draft.copy(categoryIds = categoryIds, categoryNames = emptyList()))
    }

    fun cancel(userId: Long) {
        runs[userId]?.job?.cancel()
    }

    fun clear(userId: Long) {
        if (runs[userId]?.running != true) runs.remove(userId)
        events.emit(Events.BATCH, userId = userId)
    }

    private fun update(userId: Long, run: Run, index: Int, change: (BatchItem) -> BatchItem) {
        synchronized(run) { run.items[index] = change(run.items[index]) }
        events.emit(Events.BATCH, userId = userId)
    }

    companion object {
        const val STATUS_WAITING = "WAITING"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_DONE = "DONE"
        const val STATUS_SKIPPED = "SKIPPED"
        const val STATUS_FAILED = "FAILED"
    }
}
