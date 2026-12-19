package com.industrial.simulator.model

import kotlinx.serialization.Serializable

/** A 2D point in world coordinates. */
@Serializable
data class Pt(val x: Float, val y: Float)

@Serializable
enum class DesignMode { STANDARD, REALISTIC }

@Serializable
data class ProjectSettings(
    val snapToGrid: Boolean = true,
    val gridSize: Int = 10,
    val showGrid: Boolean = false,
    val autoRouting: Boolean = true,
)

/**
 * A placed component. Terminals are NOT stored here: they come from the
 * [com.industrial.simulator.components.ComponentDefinition] of [type], so new
 * component types never require changes to the model or the file format.
 */
@Serializable
data class Component(
    val id: String,
    val reference: String,
    val type: String,
    val x: Float,
    val y: Float,
    val rotation: Int = 0,
    val scale: Float = 1f,
    val properties: Map<String, String> = emptyMap(),
    val state: String = "OFF",
)

/** Identifies one real terminal of one component. */
@Serializable
data class TerminalRef(val componentId: String, val terminal: String)

@Serializable
data class Wire(
    val id: String,
    val start: TerminalRef,
    val end: TerminalRef,
    /** Optional manual waypoints; empty = automatic routing. */
    val points: List<Pt> = emptyList(),
    val state: String = "IDLE",
)

@Serializable
data class Project(
    val projectName: String = "Untitled",
    val description: String = "",
    val version: Int = 1,
    val mode: DesignMode = DesignMode.STANDARD,
    val components: List<Component> = emptyList(),
    val wires: List<Wire> = emptyList(),
    val settings: ProjectSettings = ProjectSettings(),
)
