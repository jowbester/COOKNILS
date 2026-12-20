package de.hko.kochbuch.server

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Meldet geänderte Bereiche an verbundene Clients (Server-Sent Events), damit Weboberfläche
 * und App neu laden, wenn jemand anderes etwas ändert.
 */
class Events {
    /** [userId] = null: betrifft alle, sonst nur diese Person. */
    data class Change(val topic: String, val userId: Long?)

    private val _flow = MutableSharedFlow<Change>(extraBufferCapacity = 256)
    val flow: SharedFlow<Change> = _flow

    fun emit(vararg topics: String, userId: Long? = null) {
        topics.forEach { _flow.tryEmit(Change(it, userId)) }
    }

    companion object {
        const val RECIPES = "recipes"
        const val CATEGORIES = "categories"
        const val PLAN = "plan"
        const val SHOPPING = "shopping"
        const val FOODS = "foods"
        const val LOG = "log"
        const val BATCH = "batch"
    }
}
