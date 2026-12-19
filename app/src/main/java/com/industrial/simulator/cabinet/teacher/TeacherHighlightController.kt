package com.industrial.simulator.cabinet.teacher

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the teacher points at. Only identifies things; it never touches the cabinet. */
sealed class HighlightTarget {
    data class Part(val id: Int) : HighlightTarget()
    data class Terminal(val id: Int, val name: String) : HighlightTarget()
    data class Wire(val a: Int, val at: String, val b: Int, val bt: String) : HighlightTarget()
}

data class ActiveHighlight(val target: HighlightTarget, val label: String?, val arrow: Boolean, val expiresAt: Long)

/**
 * Keeps the temporary highlights. They end by themselves: a little after the explanation was spoken, or at a
 * hard deadline when no speech happens. This class holds state only; CabinetScreen draws it.
 */
class TeacherHighlightController(private val clock: () -> Long = System::currentTimeMillis) {
    private val state = MutableStateFlow<List<ActiveHighlight>>(emptyList())
    val active: StateFlow<List<ActiveHighlight>> get() = state

    /** Replaces the current highlights. [ttlMs] is the hard deadline. */
    fun show(targets: List<HighlightTarget>, label: String? = null, arrow: Boolean = true, ttlMs: Long = 12_000L) {
        val end = clock() + ttlMs
        state.value = targets.distinct().take(MAX).map { ActiveHighlight(it, label, arrow && (it is HighlightTarget.Terminal || it is HighlightTarget.Part), end) }
    }

    /** Called when the explanation has been spoken: the marks stay a moment, then disappear. */
    fun speechFinished(lingerMs: Long = 1800L) {
        val end = clock() + lingerMs
        state.value = state.value.map { it.copy(expiresAt = minOf(it.expiresAt, end)) }
    }

    fun clear() { state.value = emptyList() }

    /** Drops expired marks; call from a ticker. */
    fun prune() {
        val now = clock()
        val keep = state.value.filter { it.expiresAt > now }
        if (keep.size != state.value.size) state.value = keep
    }

    companion object { const val MAX = 6 }
}
