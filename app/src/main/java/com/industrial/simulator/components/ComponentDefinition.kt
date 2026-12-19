package com.industrial.simulator.components

/** Data-driven symbol primitives in component-local coordinates (origin = center). */
sealed interface DrawOp
data class LineOp(
    val x1: Float, val y1: Float, val x2: Float, val y2: Float,
    val w: Float = 2f, val dash: Boolean = false,
) : DrawOp
data class RectOp(val x: Float, val y: Float, val w: Float, val h: Float, val filled: Boolean = false) : DrawOp
data class CircleOp(val cx: Float, val cy: Float, val r: Float, val filled: Boolean = false) : DrawOp

/** How the user interacts with the component while simulating. */
enum class InputKind { NONE, MOMENTARY, LATCH, CYCLE }

/** dirX/dirY (non-zero) force the wire exit direction; (0,0) = automatic. */
data class SymLabel(val text: String, val x: Float, val y: Float)

data class TerminalDef(val name: String, val dx: Float, val dy: Float, val dirX: Int = 0, val dirY: Int = 0)

enum class Category(val title: String) {
    POWER("⚡ منابع"),
    PROTECTION("🛡 حفاظت"),
    CONTROL("🔘 فرمان"),
    CONTACTORS("🔌 کنتاکتور و کنتاکت"),
    RELAYS("🔁 رله"),
    TIMERS("⏱ تایمر"),
    SENSORS("🔧 سنسور و کلید حدی"),
    INDICATORS("💡 نمایشگر"),
    MOTORS("⚙ موتور"),
    TERMINALS("🔗 ترمینال"),
}

/**
 * Everything the editor needs to know about a component type. Adding a new
 * component = registering one more definition (see [BuiltinComponents]).
 * Simulation behaviours attach to the same `type` key in later phases.
 */
data class ComponentDefinition(
    val type: String,
    val title: String,
    val category: Category,
    val prefix: String,
    val halfW: Float,
    val halfH: Float,
    val terminals: List<TerminalDef>,
    val symbol: List<DrawOp>,
    val caption: String = "",
    /** Contacts share the reference of their coil (K1 coil -> K1 contacts). */
    val sharesReference: Boolean = false,
    val defaultProps: Map<String, String> = emptyMap(),
    /** Fill color (ARGB) of the first closed shape while the component is active in simulation. */
    val activeFillArgb: Long? = null,
    /** Draws a spinning rotor while the component runs in simulation. */
    val rotor: Boolean = false,
    /** Symbol drawn while operated (button pressed / coil energized / tripped). Null = same as [symbol]. */
    val operatedSymbol: List<DrawOp>? = null,
    val captionY: Float = 5f,
    val captionX: Float = 0f,
    val input: InputKind = InputKind.NONE,
    /** Multi-position switches: symbol for each position (index = position). */
    val positionSymbols: List<List<DrawOp>>? = null,
    /** Source bus line: many terminals along the line, wires may branch from any point. */
    val bus: Boolean = false,
    /** Extra text labels drawn with the symbol (e.g. the line names of a 3-phase source). */
    val labels: List<SymLabel> = emptyList(),
    /** Solid circles (text unused): only a tap on a handle selects / moves a source line; the rest of it is for wiring. */
    val handles: List<SymLabel> = emptyList(),
    /** Hidden from the library (used only by the sample circuits). */
    val hidden: Boolean = false,
) {
    fun terminal(name: String): TerminalDef? = terminals.firstOrNull { it.name == name }
}

object ComponentRegistry {
    private val map = LinkedHashMap<String, ComponentDefinition>()

    init { BuiltinComponents.registerAll(this) }

    fun register(def: ComponentDefinition) { map[def.type] = def }
    fun get(type: String): ComponentDefinition? = map[type]
    fun all(): List<ComponentDefinition> = map.values.toList()
}
