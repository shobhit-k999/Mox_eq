package dev.mox.eq.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The control being turned right now, so its value can be shown large where it is easy to read. */
object Adjust {
    var label by mutableStateOf<String?>(null)
    var value by mutableStateOf("")
    /** True while the Home graph is on screen and can show the readout itself. */
    var graphVisible by mutableStateOf(false)
}

/** Finger-drawing mode of the response graph, shared by every graph and its undo and redo buttons. */
object Draw {
    var on by mutableStateOf(false)
    /** Where the graph being drawn on is, and keys that belong to drawing (undo, redo). Screen coordinates. */
    var area: androidx.compose.ui.geometry.Rect? = null
    val keys = HashMap<Int, androidx.compose.ui.geometry.Rect>()

    /** A touch away from the graph and its keys ends drawing; the touch itself still does its job. */
    fun touched(x: Float, y: Float, margin: Float) {
        val graph = area ?: return
        val at = androidx.compose.ui.geometry.Offset(x, y)
        if (!graph.inflate(margin).contains(at) && keys.values.none { it.inflate(margin / 2).contains(at) }) on = false
    }
}
