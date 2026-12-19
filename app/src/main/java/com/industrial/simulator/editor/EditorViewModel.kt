package com.industrial.simulator.editor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.industrial.simulator.components.Category
import com.industrial.simulator.components.CoilTypes
import com.industrial.simulator.components.InputKind
import com.industrial.simulator.components.ComponentRegistry
import com.industrial.simulator.components.ReferenceAllocator
import com.industrial.simulator.model.*
import com.industrial.simulator.project.ProjectRepository
import com.industrial.simulator.project.ProjectSerializer
import com.industrial.simulator.simulation.SimResult
import com.industrial.simulator.simulation.SimulationEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

enum class SimMode { OFF, RUNNING, PAUSED }

private object ZOOM

data class EditorState(
    val project: Project = Project(),
    val selected: Set<String> = emptySet(),
    val selectedWire: String? = null,
    val placeType: String? = null,
    val multiSelect: Boolean = false,
    val zoom: Float = 1f,
    val offsetX: Float = 300f,
    val offsetY: Float = 250f,
    val wireStart: TerminalRef? = null,
    val message: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val dirty: Boolean = false,
    val fileUri: String? = null,
    val simMode: SimMode = SimMode.OFF,
    val pressed: Set<String> = emptySet(),
    val latched: Set<String> = emptySet(),
    val positions: Map<String, Int> = emptyMap(),
    val burnt: Set<String> = emptySet(),
    /** True while the display is switching between IEC and animated (loading screen). */
    val modeLoading: Boolean = false,
    val soundOn: Boolean = true,
    val sim: SimResult? = null,
)

/**
 * Editor logic (selection, placement, wiring, undo/redo). It only edits the
 * [Project] model; electrical simulation lives in the independent `simulation` package.
 * Undo/redo uses immutable project snapshots (memento) which is simple and safe.
 */
class EditorViewModel(app: Application) : AndroidViewModel(app) {
    val repo = ProjectRepository(app)

    private val _state = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private val undoStack = ArrayDeque<Project>()
    private val redoStack = ArrayDeque<Project>()
    var viewW = 0f
    var viewH = 0f
    private val density = app.resources.displayMetrics.density

    private var dragMode = 0 // 0 none, 1 pan, 2 move
    private var dragBase: Project? = null
    private var dragOrigins = mapOf<String, Pt>()
    private var accX = 0f
    private var accY = 0f

    init {
        // sounds only exist in the animated view while the simulation is running
        viewModelScope.launch {
            _state.collect {
                if (it.simMode != SimMode.RUNNING || !it.soundOn || it.project.mode != DesignMode.REALISTIC) SoundFx.stopLoops()
            }
        }
        // Auto Save every 30 s into a recovery file.
        viewModelScope.launch {
            while (true) {
                delay(30_000)
                val s = _state.value
                if (s.dirty) runCatching { repo.writeRecovery(ProjectSerializer.encode(s.project)) }
            }
        }
        // Simulation clock for timers (TON/TOF): 100 ms ticks, only while running.
        viewModelScope.launch {
            while (true) {
                delay(100)
                val s = _state.value
                if (s.simMode == SimMode.RUNNING) evaluate(0.1f)   // physics clock: speed, brightness, heat, timers
            }
        }
    }

    // ---------- helpers ----------
    private val project get() = _state.value.project

    fun showMessage(t: String) = _state.update { it.copy(message = t) }
    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun snap(v: Float): Float {
        val s = project.settings
        if (!s.snapToGrid) return v
        val g = s.gridSize.toFloat()
        return (v / g).roundToInt() * g
    }

    private fun newId() = UUID.randomUUID().toString().take(8)

    private fun commit(p: Project, extra: (EditorState) -> EditorState = { it }) {
        if (_state.value.simMode != SimMode.OFF) return
        val cur = project
        if (p == cur) return
        undoStack.addLast(cur)
        if (undoStack.size > 200) undoStack.removeFirst()
        redoStack.clear()
        _state.update { extra(it.copy(project = p, dirty = true, canUndo = true, canRedo = false)) }
    }

    private fun prune(s: EditorState, p: Project): EditorState {
        val ids = p.components.map { it.id }.toSet()
        return s.copy(project = p, selected = s.selected.filter { it in ids }.toSet(),
            selectedWire = s.selectedWire?.takeIf { w -> p.wires.any { it.id == w } },
            wireStart = null, dirty = true, canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty())
    }

    fun undo() {
        if (_state.value.simMode != SimMode.OFF) return
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(project)
        _state.update { prune(it, prev) }
    }

    fun redo() {
        if (_state.value.simMode != SimMode.OFF) return
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(project)
        _state.update { prune(it, next) }
    }

    // ---------- coordinates / hit testing ----------
    private fun toWorld(sx: Float, sy: Float): Pt {
        val s = _state.value
        return Pt((sx - s.offsetX) / s.zoom, (sy - s.offsetY) / s.zoom)
    }

    /** Source lines: only the solid circle at the left end selects / moves them. */
    private fun hitBusHandle(sx: Float, sy: Float): String? {
        val w = toWorld(sx, sy)
        val tol = 22f / _state.value.zoom
        for (c in project.components.asReversed()) {
            val def = ComponentRegistry.get(c.type) ?: continue
            if (!def.bus) continue
            for (h in def.handles) {
                val r = Geometry.rotate(h.x * c.scale, h.y * c.scale, c.rotation)
                if (kotlin.math.hypot(w.x - (c.x + r.x), w.y - (c.y + r.y)) <= tol) return c.id
            }
        }
        return null
    }

    fun hitComponent(sx: Float, sy: Float): String? {
        hitBusHandle(sx, sy)?.let { return it }
        val w = toWorld(sx, sy)
        for (c in project.components.asReversed()) {
            val def = ComponentRegistry.get(c.type) ?: continue
            if (def.bus) continue
            val l = Geometry.rotate(w.x - c.x, w.y - c.y, 360 - c.rotation)
            if (kotlin.math.abs(l.x) <= def.halfW * c.scale && kotlin.math.abs(l.y) <= def.halfH * c.scale) return c.id
        }
        return null
    }

    /** Terminals around the touch point, nearest first (distance in screen pixels). Generous radius: a finger is much bigger than a terminal. */
    private fun terminalsNear(sx: Float, sy: Float, radiusPx: Float): List<Pair<TerminalRef, Float>> {
        val s = _state.value
        val out = ArrayList<Pair<TerminalRef, Float>>()
        for (c in project.components) {
            val def = ComponentRegistry.get(c.type) ?: continue
            // source bus taps keep a small radius so the bus itself can still be selected
            val rad = if (def.bus) 18f else radiusPx
            for (t in def.terminals) {
                val p = Geometry.terminalWorld(c, t)
                val d = kotlin.math.hypot(p.x * s.zoom + s.offsetX - sx, p.y * s.zoom + s.offsetY - sy)
                if (d <= rad) out += TerminalRef(c.id, t.name) to d
            }
        }
        return out.sortedBy { it.second }
    }

    private fun isBusTerminal(r: TerminalRef): Boolean =
        project.components.firstOrNull { it.id == r.componentId }?.let { ComponentRegistry.get(it.type)?.bus } == true

    /**
     * Touch -> terminal. Radius ~16 dp (30 dp while a wire is being drawn); the nearest terminal wins.
     * Returns [ZOOM] when two terminals are about equally near: the view then zooms in so the next tap is exact.
     */
    private fun pickTerminal(sx: Float, sy: Float): Any? {
        val wiring = _state.value.wireStart != null
        val near = terminalsNear(sx, sy, (if (wiring) 30f else 16f) * density)
        if (near.isEmpty()) return null
        if (near.size >= 2 && _state.value.zoom < 3.5f && !isBusTerminal(near[0].first) && !isBusTerminal(near[1].first) &&
            near[1].second - near[0].second < 6f * density) return ZOOM
        return near[0].first
    }

    private fun hitWire(sx: Float, sy: Float): String? {
        val w = toWorld(sx, sy)
        val tol = 14f / _state.value.zoom
        for ((id, pts) in Wiring.routes(project)) {
            for (i in 0 until pts.size - 1) if (Geometry.distToSegment(w, pts[i], pts[i + 1]) < tol) return id
        }
        return null
    }

    // ---------- gestures ----------
    /**
     * One-tap workflow (no tool modes):
     * terminal -> starts/finishes a wire; component -> selects it (properties card);
     * wire -> selects it; empty space -> places the armed component, otherwise clears selection.
     */
    fun tap(sx: Float, sy: Float) {
        val s = _state.value
        if (s.simMode != SimMode.OFF) return
        val picked = pickTerminal(sx, sy)
        if (picked === ZOOM) {                       // terminals too close to tell apart: zoom in around the finger
            transform(sx, sy, 2f, 0f, 0f)
            showMessage("ترمینال‌ها نزدیک‌اند؛ تصویر بزرگ شد — دوباره ترمینال را لمس کنید")
            return
        }
        val term = picked as TerminalRef?
        val start = s.wireStart
        if (start != null) {
            when {
                term == null || term == start -> _state.update { it.copy(wireStart = null) }
                else -> connect(start, term)
            }
            return
        }
        val busHandle = hitBusHandle(sx, sy)
        if (busHandle != null) {
            _state.update { it.copy(selected = setOf(busHandle), selectedWire = null) }
            return
        }
        if (term != null) {
            _state.update { it.copy(wireStart = term, selected = emptySet(), selectedWire = null) }
            return
        }
        val c = hitComponent(sx, sy)
        if (c != null) {
            _state.update {
                it.copy(selectedWire = null, selected = when {
                    !it.multiSelect -> setOf(c)
                    c in it.selected -> it.selected - c
                    else -> it.selected + c
                })
            }
            return
        }
        val w = hitWire(sx, sy)
        if (w != null) {
            _state.update { it.copy(selected = emptySet(), selectedWire = w) }
            return
        }
        if (s.placeType != null) place(toWorld(sx, sy))
        else if (!s.multiSelect) _state.update { it.copy(selected = emptySet(), selectedWire = null) }
    }

    fun beginDrag(hit: String?) {
        val s = _state.value
        if (hit != null && s.simMode == SimMode.OFF && s.wireStart == null) {
            if (hit !in s.selected)
                _state.update { it.copy(selected = if (it.multiSelect) it.selected + hit else setOf(hit), selectedWire = null) }
            dragBase = s.project; accX = 0f; accY = 0f
            val sel = _state.value.selected
            dragOrigins = s.project.components.filter { it.id in sel }.associate { it.id to Pt(it.x, it.y) }
            dragMode = 2
        } else dragMode = 1
    }

    fun dragBy(dx: Float, dy: Float) {
        when (dragMode) {
            1 -> _state.update { it.copy(offsetX = it.offsetX + dx, offsetY = it.offsetY + dy) }
            2 -> {
                accX += dx; accY += dy
                val st = _state.value
                val moved = st.project.components.map { c ->
                    val o = dragOrigins[c.id]
                    if (o == null) c else c.copy(x = snap(o.x + accX / st.zoom), y = snap(o.y + accY / st.zoom))
                }
                val fixed = moved.filter { it.id !in dragOrigins }
                // Components may not be dragged on top of each other.
                val blocked = moved.filter { it.id in dragOrigins }.any { overlapsOthers(it, fixed) }
                if (!blocked) _state.update { it.copy(dirty = true, project = it.project.copy(components = moved)) }
            }
        }
    }

    fun endDrag() {
        if (dragMode == 2) {
            val base = dragBase
            if (base != null && base != project) {
                undoStack.addLast(base); redoStack.clear()
                _state.update { it.copy(canUndo = true, canRedo = false) }
            }
        }
        dragMode = 0; dragBase = null
    }

    fun transform(cx: Float, cy: Float, zoomChange: Float, panX: Float, panY: Float) {
        _state.update { s ->
            val nz = (s.zoom * zoomChange).coerceIn(0.2f, 6f)
            val k = nz / s.zoom
            s.copy(zoom = nz, offsetX = cx - (cx - s.offsetX) * k + panX, offsetY = cy - (cy - s.offsetY) * k + panY)
        }
    }

    fun zoomBy(f: Float) = transform(viewW / 2, viewH / 2, f, 0f, 0f)

    fun fitToScreen() {
        val comps = project.components
        if (comps.isEmpty() || viewW == 0f) {
            _state.update { it.copy(zoom = 1f, offsetX = 300f, offsetY = 250f) }; return
        }
        val boxes = comps.map { Geometry.bounds(it) }
        val l = boxes.minOf { it.l }; val r = boxes.maxOf { it.r }
        val t = boxes.minOf { it.t }; val b = boxes.maxOf { it.b }
        val z = minOf(viewW / (r - l + 100), viewH / (b - t + 100)).coerceIn(0.2f, 3f)
        _state.update {
            it.copy(zoom = z, offsetX = viewW / 2 - (l + r) / 2 * z, offsetY = viewH / 2 - (t + b) / 2 * z)
        }
    }

    // ---------- tools ----------
    /** Tapping the armed component again leaves placing mode. */
    fun selectPlaceType(type: String) = _state.update { it.copy(placeType = if (it.placeType == type) null else type, wireStart = null) }
    fun disarm() = _state.update { it.copy(placeType = null, wireStart = null) }
    fun toggleMultiSelect() = _state.update { it.copy(multiSelect = !it.multiSelect) }

    /** Source lines are long and wires may cross them, so they never block placing or moving parts. */
    private fun overlapsOthers(c: Component, others: List<Component>): Boolean {
        if (ComponentRegistry.get(c.type)?.bus == true) return false
        val b = Geometry.bounds(c)
        return others.any { o ->
            o.id != c.id && ComponentRegistry.get(o.type)?.bus != true && b.overlaps(Geometry.bounds(o))
        }
    }

    private fun place(w: Pt) {
        val type = _state.value.placeType ?: return
        val def = ComponentRegistry.get(type) ?: return
        val c = Component(newId(), ReferenceAllocator.next(def, project), type, snap(w.x), snap(w.y),
            properties = def.defaultProps)
        if (overlapsOthers(c, project.components)) { showMessage("⚠ قطعات نمی‌توانند روی هم قرار بگیرند"); return }
        commit(project.copy(components = project.components + c))
    }

    private fun connect(a: TerminalRef, b: TerminalRef) {
        val p = project
        if (a == b) { showMessage("ترمینال مبدا و مقصد یکسان است"); return }
        if (p.wires.any { (it.start == a && it.end == b) || (it.start == b && it.end == a) }) {
            showMessage("این اتصال قبلاً وجود دارد"); return
        }
        val da = p.components.firstOrNull { it.id == a.componentId }?.let { ComponentRegistry.get(it.type) }
        val db = p.components.firstOrNull { it.id == b.componentId }?.let { ComponentRegistry.get(it.type) }
        if (da?.category == Category.POWER && db?.category == Category.POWER &&
            a.terminal.substringBefore(':') != b.terminal.substringBefore(':')) {
            showMessage("⚠ اتصال نامعتبر منبع"); return
        }
        commit(p.copy(wires = p.wires + Wire(newId(), a, b))) { it.copy(wireStart = null) }
    }

    fun deleteSelection() {
        val s = _state.value
        val p = s.project
        if (s.selected.isEmpty() && s.selectedWire == null) return
        val np = p.copy(
            components = p.components.filter { it.id !in s.selected },
            wires = p.wires.filter { it.id != s.selectedWire && it.start.componentId !in s.selected && it.end.componentId !in s.selected },
        )
        commit(np) { it.copy(selected = emptySet(), selectedWire = null) }
    }

    fun rotateSelection() {
        val sel = _state.value.selected
        if (sel.isEmpty()) return
        val rotated = project.components.map { if (it.id in sel) it.copy(rotation = (it.rotation + 90) % 360) else it }
        if (rotated.filter { it.id in sel }.any { overlapsOthers(it, rotated) }) {
            showMessage("⚠ با چرخش، قطعه روی قطعه دیگر قرار می‌گیرد"); return
        }
        commit(project.copy(components = rotated))
    }

    fun duplicateSelection() {
        val sel = _state.value.selected
        if (sel.isEmpty()) return
        var p = project
        val newIds = mutableSetOf<String>()
        for (c in project.components.filter { it.id in sel }) {
            val def = ComponentRegistry.get(c.type) ?: continue
            var n: Component? = null
            search@ for (k in 1..12) for (j in 1..12) {
                val cand = c.copy(id = newId(), reference = ReferenceAllocator.next(def, p), x = c.x + 40f * k, y = c.y + 40f * j)
                if (!overlapsOthers(cand, p.components)) { n = cand; break@search }
            }
            if (n == null) { showMessage("جای خالی برای کپی پیدا نشد"); continue }
            p = p.copy(components = p.components + n); newIds += n.id
        }
        commit(p) { it.copy(selected = newIds, selectedWire = null) }
    }

    fun updateComponent(id: String, newRef: String, props: Map<String, String>) {
        val ref = newRef.trim()
        val c = project.components.firstOrNull { it.id == id } ?: return
        if (ref.isEmpty()) { showMessage("شناسه نمی‌تواند خالی باشد"); return }
        val shared = ComponentRegistry.get(c.type)?.sharesReference == true
        // only a CHANGED reference is checked (editing the current / other values keeps the same reference)
        if (ref != c.reference && !shared && !ReferenceAllocator.isFree(ref, id, project)) {
            showMessage("⚠ شناسه «$ref» قبلاً استفاده شده است"); return
        }
        commit(project.copy(components = project.components.map {
            if (it.id == id) it.copy(reference = ref, properties = props) else it
        }))
    }

    // ---------- simulation (logic lives in the simulation package) ----------
    private fun evaluate(dt: Float = 0f) {
        val s = _state.value
        val r = SimulationEngine.step(s.project, s.pressed, s.latched, s.positions, s.burnt, s.sim, dt)
        val fatal = r.faults.firstOrNull { it.fatal }
        if (fatal != null) {
            _state.update { it.copy(simMode = SimMode.OFF, sim = null, pressed = emptySet(), latched = emptySet(), positions = emptyMap(), burnt = emptySet(), message = fatal.message) }
        } else {
            _state.update {
                it.copy(sim = r, latched = r.latched, burnt = r.burnt,
                    message = if (r.events.isNotEmpty()) r.events.joinToString("\n") else it.message)
            }
            playFx(s.sim, r)
        }
    }

    fun runSimulation() {
        val s = _state.value
        if (s.simMode == SimMode.PAUSED) { _state.update { it.copy(simMode = SimMode.RUNNING) }; return }
        if (s.simMode == SimMode.RUNNING) return
        if (s.project.components.isEmpty()) { showMessage("مداری برای شبیه‌سازی وجود ندارد"); return }
        _state.update {
            it.copy(simMode = SimMode.RUNNING, pressed = emptySet(), latched = emptySet(), positions = emptyMap(), burnt = emptySet(), sim = null, placeType = null,
                wireStart = null, selected = emptySet(), selectedWire = null)
        }
        evaluate()
    }

    fun pauseSimulation() = _state.update {
        if (it.simMode == SimMode.RUNNING) it.copy(simMode = SimMode.PAUSED) else it
    }

    fun stopSimulation() = _state.update { it.copy(simMode = SimMode.OFF, sim = null, pressed = emptySet(), latched = emptySet(), positions = emptyMap(), burnt = emptySet()) }

    fun resetSimulation() {
        if (_state.value.simMode == SimMode.OFF) return
        _state.update { it.copy(pressed = emptySet(), latched = emptySet(), positions = emptyMap(), burnt = emptySet(), sim = null) }
        evaluate()
    }

    /** Momentary push button: pressed while the finger is down. Returns true if a button was pressed. */
    fun beginPress(id: String): Boolean {
        val s = _state.value
        if (s.simMode != SimMode.RUNNING) return false
        val c = s.project.components.firstOrNull { it.id == id } ?: return false
        val def = ComponentRegistry.get(c.type)
        when (def?.input) {
            InputKind.CYCLE -> {
                val n = def?.positionSymbols?.size ?: 2
                _state.update { it.copy(positions = it.positions + (id to (((it.positions[id] ?: 0) + 1) % n))) }
            }
            InputKind.MOMENTARY -> _state.update { it.copy(pressed = it.pressed + id) }
            InputKind.LATCH -> _state.update { it.copy(latched = if (id in it.latched) it.latched - id else it.latched + id) }
            else -> return false
        }
        if (animatedSound()) { if (def?.input == InputKind.MOMENTARY) SoundFx.click() else SoundFx.thunk() }
        evaluate()
        return true
    }

    fun endPress(id: String) {
        if (_state.value.simMode == SimMode.OFF) return
        val was = id in _state.value.pressed
        _state.update { it.copy(pressed = it.pressed - id) }
        if (was && animatedSound()) SoundFx.click()
        evaluate()
    }

    // ---------- project lifecycle ----------
    private fun reset(p: Project, uri: String?) {
        undoStack.clear(); redoStack.clear()
        _state.update {
            // only the IEC (standard) view exists; older saved projects are switched to it
            EditorState(project = p.copy(mode = DesignMode.STANDARD), fileUri = uri, zoom = 1f, offsetX = 300f, offsetY = 250f)
        }
    }

    fun newProject(name: String, mode: DesignMode) {
        reset(Project(projectName = name.ifBlank { "Untitled" }, mode = mode), null)
        repo.clearRecovery()
    }

    fun loadFromText(text: String, uri: String?) {
        reset(ProjectSerializer.decode(text), uri)
        fitToScreen()
    }

    fun restoreRecovery() {
        loadFromText(repo.readRecovery(), null)
        _state.update { it.copy(dirty = true) }
    }

    /** Switch the SAME diagram between IEC symbols and realistic components. */
    fun toggleMode() {
        if (_state.value.modeLoading) return
        _state.update { it.copy(modeLoading = true) }
        viewModelScope.launch {
            delay(750)                                  // loading screen while the other view is prepared
            _state.update {
                val m = if (it.project.mode == DesignMode.STANDARD) DesignMode.REALISTIC else DesignMode.STANDARD
                it.copy(project = it.project.copy(mode = m), dirty = true, modeLoading = false)
            }
        }
    }

    fun toggleSound() = _state.update { it.copy(soundOn = !it.soundOn) }

    override fun onCleared() { SoundFx.stopLoops() }

    private fun animatedSound(): Boolean =
        _state.value.let { it.soundOn && it.project.mode == DesignMode.REALISTIC && it.simMode == SimMode.RUNNING }

    /** Sound effects that match what just happened (animated view only). */
    private fun playFx(prev: SimResult?, next: SimResult) {
        if (!animatedSound()) { SoundFx.stopLoops(); return }
        if (prev != null) {
            if (next.coilsOn != prev.coilsOn) SoundFx.clack()
            if (next.burnt.size > prev.burnt.size) SoundFx.pop()
            else if (next.events.isNotEmpty()) SoundFx.thunk()
        }
        SoundFx.setMotor(next.speed.values.maxOrNull() ?: 0f)
        val loud = setOf("buzzer", "horn")
        SoundFx.setBuzz(_state.value.project.components.any { it.id in next.active && it.type in loud })
    }

    fun loadProject(p: Project) {
        reset(p, null)
        fitToScreen()
        repo.clearRecovery()
    }

    fun serialize(): String = ProjectSerializer.encode(project)
    fun markSaved(uri: String) {
        _state.update { it.copy(dirty = false, fileUri = uri) }
        repo.clearRecovery()
    }
}
