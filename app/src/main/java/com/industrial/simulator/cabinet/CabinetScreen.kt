package com.industrial.simulator.cabinet

import android.content.Context
import android.widget.Toast
import com.industrial.simulator.R
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import com.industrial.simulator.components.ComponentRegistry
import com.industrial.simulator.editor.RealisticAssets
import com.industrial.simulator.editor.drawRealistic
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Undo
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.industrial.simulator.cabinet.teacher.TeacherRuntime
import com.industrial.simulator.cabinet.teacher.TeacherController
import com.industrial.simulator.cabinet.teacher.TeacherPanel
import com.industrial.simulator.cabinet.teacher.TeacherSettingsDialog
import com.industrial.simulator.cabinet.teacher.CircuitSnapshot
import com.industrial.simulator.cabinet.teacher.teacherReadMs
import com.industrial.simulator.cabinet.teacher.ActiveHighlight
import com.industrial.simulator.cabinet.teacher.drawTeacherHighlights
import com.industrial.simulator.cabinet.teacher.rememberHighlightPulse
import com.industrial.simulator.cabinet.teacher.toTeacherParts
import com.industrial.simulator.cabinet.teacher.toTeacherWires
import com.industrial.simulator.cabinet.teacher.toTeacherChecks
import com.industrial.simulator.cabinet.teacher.toTeacherSim
import com.industrial.simulator.cabinet.teacher.SimSnap
import com.industrial.simulator.simulation.SimResult
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalView
import com.industrial.simulator.simulation.SimulationEngine

/** Phase tester picture: 730 px tall = [TESTER_H_MM] mm; blade tip at picture px (2, 8), red end cap at (443, 681). */
private const val TESTER_H_MM = 140f
private val LIVE_PHASES = setOf("L", "L1", "L2", "L3")
/** The tester lamp lights only on a phase conductor, never on neutral or earth. */
private fun carriesPhase(labels: Set<String>?) = labels?.any { it in LIVE_PHASES } == true
private val TESTER_TIP_OFFSET_MM = Offset(-(443f - 2f) * TESTER_H_MM / 730f, -(681f - 8f) * TESTER_H_MM / 730f)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun CabinetScreen(lesson: Lesson? = null, bench: Boolean = false, onBack: () -> Unit) {
    val context = LocalContext.current
    var closedDoors by remember { mutableStateOf(emptySet<Int>()) }
    var tester by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var probeAt by remember { mutableStateOf<Offset?>(null) }
    var lastTesterUse by remember { mutableStateOf(0L) }
    var dockBox by remember { mutableStateOf(Offset.Zero) }   // top-left of the tester dock, in canvas-box pixels
    var panelMenu by remember { mutableStateOf(false) }
    var voltTick by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    // The smart teacher: built off the main thread, loaded lazily, closed when the screen leaves.
    val teacherScope = rememberCoroutineScope()
    val teacherRuntime = remember { TeacherRuntime.get(context) }
    var teacher by remember { mutableStateOf<TeacherController?>(null) }
    val earlySpeech = remember { mutableListOf<String>() }
    var teacherSettings by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (lesson == null) return@LaunchedEffect   // the teacher is only part of the workshop projects
        val c = withContext(Dispatchers.IO) { teacherRuntime.newController(teacherScope, greet = false).also { it.start() } }
        teacher = c
        earlySpeech.forEach { c.say(it) }
        earlySpeech.clear()
    }
    val liveTeacher by rememberUpdatedState(teacher)
    DisposableEffect(Unit) { onDispose { liveTeacher?.close() } }
    fun speak(text: String) {
        val t = teacher
        if (t != null) t.say(text) else earlySpeech.add(text)
    }
    var cat by remember { mutableStateOf(0) }
    var spin by remember { mutableStateOf(0f) }
    var lastTouch by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    var library by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var canvasBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var savesOpen by remember { mutableStateOf(false) }
    val rootView = LocalView.current
    var touch by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    val haptic = LocalHapticFeedback.current
    // each lesson is saved on its own, so the free design is never overwritten
    val key = if (lesson != null) "lessonb_${lesson.name}" else if (bench) "bench" else "c3"
    var report by remember { mutableStateOf<List<Check>?>(null) }
    val prefs = context.getSharedPreferences("cabinet", Context.MODE_PRIVATE)
    var cab by remember {
        mutableStateOf(runCatching { Json.decodeFromString<Cabinet>(prefs.getString(key, "")!!) }.getOrElse { lesson?.start() ?: if (bench) Cabinet(width = 1000, height = 480, bench = true) else Cabinet() })
    }
    var sel by remember { mutableStateOf<Int?>(null) }
    var wireFrom by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var picked by remember { mutableStateOf<Link?>(null) }
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var view by remember { mutableStateOf(IntSize.Zero) }
    var menu by remember { mutableStateOf<Int?>(null) }
    var live by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(emptySet<String>()) }
    var latched by remember { mutableStateOf(emptySet<String>()) }
    var stopped by remember { mutableStateOf(emptySet<Int>()) }
    var level by remember { mutableStateOf(0) }
    var result by remember { mutableStateOf<SimResult?>(null) }
    // how far the cloth has dropped over each photocell (0 = open, 1 = covered)
    val cloth = remember { mutableStateMapOf<Int, Float>() }
    LaunchedEffect(latched, cab) {
        while (true) {
            var moving = false
            cab.items.filter { it.kind == Kind.PHOTO }.forEach {
                val t = if ("${it.id}" in latched) 1f else 0f
                val c = cloth[it.id] ?: 0f
                if (c != t) { cloth[it.id] = if (t > c) minOf(t, c + 0.06f) else maxOf(t, c - 0.06f); moving = true }
            }
            if (!moving) break
            delay(16)
        }
    }
    // undo / redo of every change to the board; quick successive changes (a drag) count as one step
    val undoStack = remember { mutableStateListOf<Cabinet>() }
    val redoStack = remember { mutableStateListOf<Cabinet>() }
    var committed by remember { mutableStateOf(cab) }
    LaunchedEffect(cab) {
        if (cab == committed) return@LaunchedEffect
        delay(350)
        undoStack.add(committed); if (undoStack.size > 60) undoStack.removeAt(0)
        redoStack.clear(); committed = cab
    }
    fun undo() {
        if (cab != committed) { undoStack.add(committed); committed = cab }
        if (undoStack.isEmpty()) return
        redoStack.add(cab)
        val p = undoStack.removeAt(undoStack.lastIndex)
        committed = p; cab = p; sel = null; picked = null; wireFrom = null
    }
    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(cab)
        val n = redoStack.removeAt(redoStack.lastIndex)
        committed = n; cab = n; sel = null; picked = null; wireFrom = null
    }
    // the voltmeter steps through its six measurements once a second
    LaunchedEffect(live) { while (live) { delay(1000); voltTick++ } }
    // smooth turning of motor shafts while the simulation is on
    LaunchedEffect(live) {
        var t0 = 0L
        while (live) withFrameNanos { t -> if (t0 != 0L) spin = (spin + 400f * (t - t0) / 1_000_000_000f) % 360f; t0 = t }
    }
    var burntSet by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(live) { result = null; burntSet = emptySet() }
    // restarted on every touch of a button, so the circuit reacts at once instead of waiting for the next tick
    LaunchedEffect(live, pressed, stopped) {
        var last = System.nanoTime()
        while (live) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0.02f, 0.1f)
            last = now
            val r = SimulationEngine.step(cab.toProject(stopped), pressed, latched, emptyMap(), burntSet, result, dt)
            latched = r.latched
            burntSet = r.burnt
            result = r
            delay(100)
        }
    }
    var settings by remember { mutableStateOf(false) }
    // motor sound: pitch and loudness follow the same speed that turns the picture (start-up, running, coasting)
    var soundOn by remember { mutableStateOf(true) }
    val motorSpeed = if (live && soundOn) (result?.speed?.values?.maxOrNull() ?: 0f) else 0f
    LaunchedEffect(motorSpeed) { com.industrial.simulator.editor.SoundFx.setMotor(motorSpeed) }
    val ringing = live && soundOn && cab.items.any { it.kind == Kind.ALARM && result?.coilsOn?.contains("${it.id}") == true }
    LaunchedEffect(ringing) { com.industrial.simulator.editor.SoundFx.setBell(ringing) }
    val rt = remember { IntercomRuntime() }
    val icPlan = if (live && cab.items.any { it.kind.isIntercom }) IntercomPlan(cab, result?.coilsOn ?: emptySet()) else null
    // the indoor screen shows the user's own face from the front camera while it is on
    val selfie = remember { SelfieCamera() }
    var camWanted by remember { mutableStateOf(false) }
    var camGranted by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    var camAsked by remember { mutableStateOf(false) }
    val camPermission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        camGranted = ok
        if (!ok) Toast.makeText(context, "بدون اجازهٔ دوربین، به‌جای تصویر شما یک تصویر نمونه نشان داده می‌شود", Toast.LENGTH_LONG).show()
    }
    val lifecycleOwner = context as? androidx.lifecycle.LifecycleOwner
    val orientation = androidx.compose.ui.platform.LocalConfiguration.current.orientation
    LaunchedEffect(camWanted, camGranted, orientation) {
        if (camWanted && camGranted && lifecycleOwner != null) selfie.start(context, lifecycleOwner) else selfie.stop()
    }
    DisposableEffect(Unit) { onDispose { selfie.stop() } }
    LaunchedEffect(live) {
        rt.reset()
        while (live) {
            kotlinx.coroutines.delay(120)
            val now = System.currentTimeMillis()
            if (rt.lockClosed(now) && soundOn) CabSound.play(CabSfx.LOCK_CLOSE)
            val pl = IntercomPlan(cab, result?.coilsOn ?: emptySet())
            camWanted = cab.items.any { u ->
                u.kind == Kind.VIN && rt.awake(u.id, now) && rt.caller[u.id].let { c -> c != null && c !in rt.covered && pl.links.any { it.unit == u.id && it.outdoor == c && it.video } }
            }
            if (camWanted && !camGranted && !camAsked) {
                camAsked = true
                Toast.makeText(context, "تصویر دوربین فقط روی صفحهٔ پنل نمایش داده می‌شود و ذخیره یا ارسال نمی‌شود", Toast.LENGTH_LONG).show()
                camPermission.launch(android.Manifest.permission.CAMERA)
            }
        }
        camWanted = false
    }
    DisposableEffect(Unit) { onDispose { com.industrial.simulator.editor.SoundFx.stopLoops() } }
    // ---- feed the teacher (read-only: it never changes the cabinet) ----
    val tParts = remember(cab) { cab.toTeacherParts() }
    val tWires = remember(cab) { cab.toTeacherWires() }
    val tFault = remember(cab) { cab.wires.any { it.broken } || cab.items.any { it.dead } }
    val teacherHighlights: List<ActiveHighlight> = teacher?.highlights?.collectAsState()?.value.orEmpty()
    val highlightPulse = rememberHighlightPulse(teacherHighlights.isNotEmpty())
    LaunchedEffect(cab) { prefs.edit().putString(key, Json.encodeToString(cab)).apply() }
    fun load(n: String) = ImageBitmap.imageResource(context.resources, context.resources.getIdentifier("cab_$n", "drawable", context.packageName))
    val art = remember { load(if (bench) "bench" else "open") }
    val closed = remember { load("closed") }
    val extra = remember { listOf("lampf0", "lampf1", "lampf2", "lampb", "voltf", "voltb", "self", "selb", "mcb1on", "mcb1off", "mcb3on", "mcb3off", "relay", "bulb", "swa", "swb", "swc", "swd", "mccbon", "mccboff", "rcdon", "rcdoff").associateWith { load(it) } }
    val doors = (0 until cab.panels).map { n -> key(n) { animateFloatAsState(if (n in closedDoors) 0f else 1f, tween(800)).value } }
    fun dr(n: Int) = doors.getOrElse(n) { 1f }
    val press by animateFloatAsState(if (touch != null) 1f else 0f, tween(90))
    LaunchedEffect(touch) { if (touch != null) lastTouch = touch }
    // mounting area inside the background picture: x, y, width, height as fractions of the picture
    val plate = if (bench) floatArrayOf(173f / 1536, 42f / 1024, 1191f / 1536, 573f / 1024) else floatArrayOf(100f / 1498, 108f / 970, 625f / 1498, 742f / 970)
    val railImg = ImageBitmap.imageResource(R.drawable.cab_rail)
    val ductImg = ImageBitmap.imageResource(R.drawable.cab_duct)
    val pictures = remember { listOf("contactor", "aux", "thermal", "ebar", "nbar", "term", "gland", "cable1", "cable3", "src1", "src3", "alarm", "vin", "vout", "vpsu", "vlockc", "vlocko", "copper",
        "bxlamp", "bxss", "bxstart", "bxstop", "timer2", "tester", "cap", "photo", "photocloth", "motor", "motor1", "start", "stop", "w_red", "w_brown", "w_black", "w_grey", "w_blue", "w_pe").associateWith {
        ImageBitmap.imageResource(context.resources, when (it) { "motor" -> R.drawable.motor_3ph; "motor1" -> R.drawable.motor_1ph; "start" -> R.drawable.pic_pb_start; "stop" -> R.drawable.pic_pb_stop; else -> context.resources.getIdentifier("cab_$it", "drawable", context.packageName) })
    } }

    // the mounting plate inside the enclosure picture spans x 195..1043, y 156..1087 px
    // size of the background picture in millimetres
    fun picW() = cab.width / plate[2]
    fun picH() = cab.height / plate[3]
    // room left of the enclosure for the motor, and the floor below it
    fun leftPad() = if (bench) 0f else 280f
    fun extraH() = 0f
    fun pxPerMm() = minOf(view.width / (picW() + (cab.panels - 1) * cab.step + leftPad()), view.height / (picH() + extraH())) * zoom
    fun origin(): Offset {
        val s = pxPerMm()
        val w = picW() + (cab.panels - 1) * cab.step + leftPad()
        return Offset((view.width - w * s) / 2 + (leftPad() + plate[0] * picW()) * s, (view.height - (picH() + extraH()) * s) / 2 + plate[1] * picH() * s) + pan
    }
    fun toMm(p: Offset) = (p - origin()) / pxPerMm()
    fun hit(p: Offset): Item? {
        val m = toMm(p)
        if (!bench && cab.panelOf(m.x) in closedDoors) {
            // closed door: only the parts on its face can be touched (the face is the mirrored back view)
            return cab.items.filter { it.kind.isDoor && cab.panelOf(it.x + it.w / 2f) == cab.panelOf(m.x) }.firstOrNull { i ->
                val left = cab.panelOf(i.x + i.w / 2f) * cab.step
                val fx = left + (1 - (i.x - left - cab.width * 1.19f) / (cab.width * 0.87f)) * cab.width - i.w
                m.x >= fx && m.x <= fx + i.w && m.y >= i.y && m.y <= i.y + i.h
            }
        }
        return cab.items.filter { m.x >= it.x && m.x <= it.x + it.w && m.y >= it.y && m.y <= it.y + it.h }
            .maxByOrNull { if (it.kind == Kind.AUX) 5 else if (it.kind == Kind.CONTACTOR) 4 else if (it.kind == Kind.DUCT) 0 else if (it.kind == Kind.RAIL) 1 else 3 }
    }

    fun pin(p: Offset): Pair<Int, String>? {
        if (!bench && cab.panelOf(toMm(p).x) in closedDoors) return null
        val m = toMm(p)
        return cab.items.flatMap { i -> cab.names(i).map { i.id to it } }
            .mapNotNull { k -> cab.point(k.first, k.second)?.let { k to kotlin.math.hypot(it.x - m.x, it.y - m.y) } }
            .filter { it.second < maxOf(if (cab.item(it.first.first)?.kind?.isMotor == true) 16f else 5f, 20f / pxPerMm()) }.minByOrNull { it.second }?.first
    }

    // The phase tester is held by its END (red cap) under the finger; the blade tip, which touches the terminal, sits up-left of the finger
    // so the finger never covers the terminal. Wherever the finger touches, the end jumps to that place.
    fun tipFor(finger: Offset): Offset {
        // the end cap sits a little above the finger, so the finger never rests on the tool
        val px = finger + TESTER_TIP_OFFSET_MM * pxPerMm() + Offset(0f, -18f * context.resources.displayMetrics.density)
        return toMm(Offset(px.x.coerceIn(0f, view.width.toFloat()), px.y.coerceIn(0f, view.height.toFloat())))
    }
    fun centreTip() = tipFor(Offset(view.width / 2f, view.height / 2f))
    androidx.activity.compose.BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(Color(0xFFF2F5F8))) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            if (lesson != null) {
                TextButton({
                    live = false
                    val checks = cab.assess(lesson)
                    prefs.edit().putString("report_${lesson.name}", competencyReport(lesson, checks,
                        prefs.getInt("hint_${lesson.name}", 0), prefs.getInt("wrong_${lesson.name}", 0))).apply()
                    report = checks
                    speak(if (checks.all { it.passed }) "آفرین، مدارت کاملاً درست کار می‌کنه. می‌تونی بری سراغ حالت عیب‌یابی." else "هنوز یه مورد برقرار نیست: ${checks.first { !it.passed }.title}. یه بار دیگه مدار رو بررسی کن.")
                }) { Text("ارزیابی") }
                TextButton({
                    val next = if (cab.wires.any { it.broken } || cab.items.any { it.dead }) cab else cab.injectFault(lesson)
                    if (next == null) Toast.makeText(context, "ابتدا مدار را کامل و بدون خطا ببندید", Toast.LENGTH_LONG).show()
                    else {
                        cab = next; level = 1
                        prefs.edit().putInt("hint_${lesson.name}", maxOf(1, prefs.getInt("hint_${lesson.name}", 0))).apply()
                    }
                }) { Text("عیب‌یابی") }
            }
        }
        // wire routes are computed off the main thread so that dragging parts never waits for the router
        var pathsCache by remember { mutableStateOf(cab to cab.layout()) }
        LaunchedEffect(cab) { val r = withContext(Dispatchers.Default) { cab.layout() }; pathsCache = cab to r }
        val paths = if (pathsCache.first === cab) pathsCache.second
        else if (pathsCache.second.size == cab.allWires().size) {
            // until the router has finished, the old routes follow the moved parts at once: each end of a wire shifts with its part
            val old = pathsCache.first
            val shift = HashMap<Int, P>()
            for (it in cab.items) { val o = old.item(it.id) ?: continue; if (o.x != it.x || o.y != it.y) shift[it.id] = P((it.x - o.x).toFloat(), (it.y - o.y).toFloat()) }
            if (shift.isEmpty()) pathsCache.second else cab.allWires().mapIndexed { n, l ->
                val pts = pathsCache.second[n]
                val da = shift[l.a]; val db = shift[l.b]
                if (pts == null || pts.size < 2 || (da == null && db == null)) pts
                else pts.mapIndexed { k, p ->
                    when (k) {
                        0 -> if (da != null) P(p.x + da.x, p.y + da.y) else p
                        pts.lastIndex -> if (db != null) P(p.x + db.x, p.y + db.y) else p
                        else -> if (da != null && db != null && da == db) P(p.x + da.x, p.y + da.y) else p
                    }
                }
            }
        } else cab.layout()
        if (wireFrom != null) Text(
            "ترمینال ${wireFrom?.second}: ترمینال مقصد را لمس کنید",
            Modifier.padding(horizontal = 12.dp), fontSize = 13.sp,
        )
        if (live) Text(
            result?.faults?.firstOrNull()?.message ?: "شبیه‌سازی: شستی را نگه دارید؛ کلید یا بی‌متال را لمس کنید",
            Modifier.padding(horizontal = 12.dp), fontSize = 13.sp,
        )
        Surface(color = if (live) Color(0xFF2E7D32) else Color(0xFF1A2A5E), modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                fun buzz() = haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                @Composable
                fun simBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, click: () -> Unit) {
                    Column(Modifier.clickable { click() }.padding(horizontal = 12.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(icon, label, tint = tint)
                        Text(label, color = Color.White, fontSize = 10.sp)
                    }
                }
                simBtn(Icons.Filled.PlayArrow, "شروع شبیه‌سازی", if (live) Color(0xFFB9F6CA) else Color.White) { buzz(); live = true; sel = null; picked = null; wireFrom = null }
                simBtn(Icons.Filled.Stop, "توقف", if (live) Color.White else Color(0xFFFF8A80)) { buzz(); live = false; latched = emptySet() }
                simBtn(Icons.Filled.Refresh, "ریست کلیدها", Color.White) { buzz(); latched = emptySet(); if (live) result = null }
                Text(if (live) "● شبیه‌سازی روشن" else "■ حالت طراحی و سیم‌کشی", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        val groups = listOfNotNull(
            "ریل و داکت" to listOf(Kind.RAIL, Kind.DUCT),
            "اتصالات و منبع" to listOf(Kind.TERMINAL, Kind.NBAR, Kind.EBAR, Kind.GLAND),
            "حفاظت" to listOf(Kind.MCB1, Kind.MCB3, Kind.RCD, Kind.MCCB, Kind.THERMAL),
            "فرمان و قدرت" to listOf(Kind.CONTACTOR, Kind.AUX, Kind.TIMER, Kind.PHASEREL),
            "شستی و چراغ سیگنال" to listOf(Kind.BSTART, Kind.BSTOP, Kind.BSS, Kind.BLAMP),
            if (!bench) "روی درب تابلو" to listOf(Kind.LAMP, Kind.VOLT, Kind.SELECTOR) else null,
            if (bench) "کلید و لامپ ساختمانی" to listOf(Kind.SW1, Kind.BELL, Kind.SW2, Kind.SW3, Kind.SWX, Kind.BULB, Kind.ALARM, Kind.VOUT) else null,
            "بار و ابزار" to listOf(Kind.MOTOR, Kind.MOTOR1, Kind.CAP, Kind.PHOTO),
        )
        fun addPart(k: Kind, phases: Int = 0) {
            if (phases == 9) {
                if (!bench) { Toast.makeText(context, "در بازکن تصویری فقط روی میز کار قرار می‌گیرد", Toast.LENGTH_SHORT).show(); return }
                cab = cab.addIntercom(cab.panelOf(toMm(Offset(view.width / 2f, view.height / 2f)).x))
                sel = cab.items.last().id
                return
            }
            val next = cab.add(k, cab.item(sel)?.let { it.rail ?: it.id }, cab.panelOf(toMm(Offset(view.width / 2f, view.height / 2f)).x))
            val problem = when {
                bench && k.isDoor -> "${k.title} فقط روی درب تابلو نصب می‌شود"
                next == cab -> if (k.isAccessory) "ابتدا کنتاکتور آزاد روی ریل افقی بگذارید" else "ابتدا ریلی با جای خالی اضافه کنید"
                else -> null
            }
            if (problem != null) Toast.makeText(context, problem, Toast.LENGTH_SHORT).show()
            else { val newId = next.items.last().id; cab = if (k == Kind.GLAND && phases != 0) next.cable(newId, phases) else next; sel = newId }   // the library stays open for the next part
        }
        val wire = picked
        if (wire != null && wire in cab.wires) TextButton({
            val fixed = wire.broken
            if (!fixed && lesson != null && cab.wires.any { it.broken }) prefs.edit().putInt("wrong_${lesson.name}", prefs.getInt("wrong_${lesson.name}", 0) + 1).apply()
            cab = cab.copy(wires = cab.wires.map { if (it == wire) it.copy(broken = false) else it }); picked = null
            Toast.makeText(context, if (fixed) "خطا برطرف شد؛ دوباره آزمایش کنید" else "این سیم سالم بود", Toast.LENGTH_SHORT).show()
        }) { Text("تعویض سیم") }
        if (wire != null) Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ cab = cab.removeWire(wire); picked = null }) { Text("حذف سیم") }
            if (wire in cab.wires) listOf("brown" to "قهوه‌ای", "black" to "مشکی", "grey" to "خاکستری", "red" to "قرمز").forEach { (c, title) ->
                TextButton({ cab = cab.paint(wire, c); picked = wire.copy(color = c) }) { Text(title) }
            }
        }
        val motion = cab.items.filter { it.kind in listOf(Kind.CONTACTOR, Kind.MCB1, Kind.MCB3, Kind.MCCB, Kind.RCD) }.associate { i ->
            i.id to key(i.id) {
                val moved = if (i.kind == Kind.CONTACTOR) "${i.id}c" in (result?.coilsOn ?: emptySet()) else "${i.id}" in latched
                animateFloatAsState(if (moved) 1f else 0f, tween(180)).value
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { view = it }.onGloballyPositioned { canvasBounds = it.boundsInWindow() }) {
                Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val placed = probeAt
                        val onTester = placed != null && run {
                            // grab the tester only when the finger touches its body (tip to end cap), never elsewhere
                            val t0 = origin() + placed * pxPerMm()
                            val t1 = t0 - TESTER_TIP_OFFSET_MM * pxPerMm()
                            val dx = t1.x - t0.x; val dy = t1.y - t0.y
                            val q = ((down.position.x - t0.x) * dx + (down.position.y - t0.y) * dy) / (dx * dx + dy * dy)
                            val c = q.coerceIn(0f, 1f)
                            kotlin.math.hypot(down.position.x - (t0.x + dx * c), down.position.y - (t0.y + dy * c)) < 14f * pxPerMm()
                        }
                        if (onTester) {
                            lastTesterUse = System.currentTimeMillis()
                            while (true) {
                                val e = awaitPointerEvent()
                                if (e.changes.none { it.pressed }) break
                                if (e.changes.count { it.pressed } > 1) {
                                    // two fingers: zoom and pan the board as usual; the tester stays where it is on the board
                                    val c = e.calculateCentroid(useCurrent = false)
                                    val before = toMm(c)
                                    zoom = (zoom * e.calculateZoom()).coerceIn(0.5f, 8f)
                                    pan += c - (origin() + before * pxPerMm()) + e.calculatePan()
                                } else { probeAt = tipFor(e.changes.first().position); lastTesterUse = System.currentTimeMillis() }
                                e.changes.forEach { it.consume() }
                            }
                            // dropped on the dock: the tester goes home and stays there
                            val tip = probeAt
                            if (tip != null) {
                                val end = origin() + tip * pxPerMm() - TESTER_TIP_OFFSET_MM * pxPerMm()
                                val dock = Rect(dockBox, androidx.compose.ui.geometry.Size(48f * context.resources.displayMetrics.density, 64f * context.resources.displayMetrics.density))
                                if (dock.inflate(20f).contains(end)) probeAt = null
                                else probe = pin(origin() + tip * pxPerMm())
                            }
                            return@awaitEachGesture
                        }
                        val target = hit(down.position)
                        var travel = Offset.Zero
                        var multi = false
                        val start = cab
                        if (live) {
                            val hitId = target?.id
                            val kind = target?.kind
                            val key = "$hitId"
                            if (target != null) {
                                val m = toMm(down.position)
                                val fx = if (target.flipped) 1f - (m.x - target.x) / target.w else (m.x - target.x) / target.w
                                val fy = if (target.flipped) 1f - (m.y - target.y) / target.h else (m.y - target.y) / target.h
                                val spot = when {
                                    kind == Kind.START || kind == Kind.STOP -> Offset(0.5f, 0.5f)
                                    kind == Kind.THERMAL && fx > 0.75f && fy in 0.30f..0.46f -> Offset(0.86f, 0.38f)
                                    kind == Kind.THERMAL && fx > 0.75f && fy in 0.50f..0.67f -> Offset(0.86f, 0.58f)
                                    kind == Kind.RCD && fx > 0.66f && fy in 0.2f..0.34f -> Offset(0.81f, 0.265f)
                                    else -> null
                                }
                                if (spot != null) { touch = target.id to spot; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                            }
                            if (target != null && (kind == Kind.BSS || kind == Kind.BSTART || kind == Kind.BSTOP)) {
                                val fx = (toMm(down.position).x - target.x) / target.w
                                val k = (fx * 4).toInt().coerceIn(0, 3)
                                // a double button is ONE unit: pressing it moves both of its contacts (NC opens, NO closes) at once
                                pressed = when (kind) {
                                    Kind.BSS -> pressed + "${target.id}s$k" + "${target.id}g$k"
                                    Kind.BSTOP -> pressed + "${target.id}s$k"
                                    else -> pressed + "${target.id}g$k"
                                }
                                touch = target.id to Offset((k + 0.5f) / 4f, 0.52f)
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            if (target != null && (kind == Kind.VOUT || kind == Kind.VIN)) {
                                val pm = toMm(down.position)
                                val ux = (pm.x - target.x) / target.w
                                val uy = (pm.y - target.y) / target.h
                                val btn = when {
                                    kind == Kind.VOUT && Math.hypot(((ux - 0.285f) * target.w).toDouble(), ((uy - 0.531f) * target.h).toDouble()) < 9.0 -> "lens"
                                    kind == Kind.VOUT && ux in 0.14f..0.52f && uy in 0.645f..0.730f -> "o1"
                                    kind == Kind.VOUT && ux in 0.14f..0.52f && uy in 0.740f..0.825f -> "o2"
                                    kind == Kind.VIN && Math.abs(ux - 0.874f) * target.w < 7f && Math.abs(uy - 0.45f) * target.h < 5.5f -> "open"
                                    else -> null
                                }
                                if (btn == "lens") {
                                    // a hand over the lens: the indoor pictures go black until the hand is taken away
                                    rt.toggleCover(target.id)
                                    if (soundOn) CabSound.play(CabSfx.BUTTON)
                                } else if (btn != null) {
                                    pressed = pressed + "${target.id}$btn"
                                    val plan = IntercomPlan(cab, result?.coilsOn ?: emptySet())
                                    val now = System.currentTimeMillis()
                                    val sfx = if (btn == "open") rt.openPressed(plan, target.id, now) ?: CabSfx.BUTTON
                                    else rt.callPressed(plan, target.id, btn.drop(1).toInt(), now)
                                    if (soundOn) CabSound.play(sfx)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }
                            if (kind == Kind.START || kind == Kind.STOP || kind == Kind.BELL) pressed = pressed + key
                            if (kind == Kind.THERMAL && target != null) {
                                val m = toMm(down.position)
                                val fx = (m.x - target.x) / target.w
                                val fy = (m.y - target.y) / target.h
                                // RESET and STOP positions on the relay picture
                                when {
                                    fx > 0.75f && fy in 0.30f..0.46f -> latched = latched - key
                                    fx > 0.75f && fy in 0.50f..0.67f -> stopped = stopped + target.id
                                    else -> latched = latched + key
                                }
                            }
                            if (target != null && (kind == Kind.SELECTOR || kind == Kind.SW1 || kind == Kind.SW3 || kind == Kind.SWX || kind == Kind.SW2 || kind == Kind.PHOTO)) {
                                val fxm = (toMm(down.position).x - target.x) / target.w
                                val k = if (kind == Kind.SW2) (if (fxm < 0.5f) "${key}a" else "${key}b") else key
                                latched = if (k in latched) latched - k else latched + k
                                if (kind != Kind.PHOTO) CabSound.play(CabSfx.SWITCH)
                            }
                            if (kind == Kind.START || kind == Kind.STOP || kind == Kind.BELL) CabSound.play(CabSfx.BUTTON)
                            if (kind == Kind.MCB1 || kind == Kind.MCB3 || kind == Kind.MCCB || kind == Kind.RCD) {
                                CabSound.play(CabSfx.MCB)
                                val both = setOf(key, "${key}n")
                                val m = toMm(down.position)
                                // the TEST button of the RCD trips it at once
                                val tfx = if (target?.flipped == true) 1f - (m.x - target.x) / target.w else (m.x - target.x) / target.w
                                val tfy = if (target?.flipped == true) 1f - (m.y - target.y) / target.h else (m.y - target.y) / target.h
                                val test = kind == Kind.RCD && target != null && tfx > 0.66f && tfy in 0.2f..0.34f
                                latched = if (test || key !in latched) latched + both else latched - both
                            }
                        }
                        val m0 = toMm(down.position)
                        var held = 0L
                        while (true) {
                            val e = awaitPointerEvent()
                            held = e.changes.first().uptimeMillis - down.uptimeMillis
                            if (e.changes.none { it.pressed }) break
                            if (e.changes.count { it.pressed } > 1) {
                                multi = true
                                val c = e.calculateCentroid(useCurrent = false)
                                val before = toMm(c)
                                zoom = (zoom * e.calculateZoom()).coerceIn(0.5f, 8f)
                                pan += c - (origin() + before * pxPerMm()) + e.calculatePan()
                            } else if (!multi) {
                                val d = e.calculatePan()
                                travel += d
                                if (travel.getDistance() > viewConfiguration.touchSlop) {
                                    if (target != null && (target.id == sel || target.kind.isMotor || (!target.kind.isDevice && !target.kind.isDoor && !target.kind.isAccessory && target.kind != Kind.RAIL && target.kind != Kind.DUCT && target.kind != Kind.GLAND))) {
                                        if (sel != target.id) sel = target.id
                                        val m = travel / pxPerMm()
                                        cab = cab.move(target.id, ((target.x + m.x) / 5).roundToInt() * 5, ((target.y + m.y) / 5).roundToInt() * 5)
                                    } else pan += d
                                }
                            }
                            e.changes.forEach { it.consume() }
                        }
                        pressed = emptySet()
                        touch = null
                        stopped = emptySet()
                        val moved = travel.getDistance() > viewConfiguration.touchSlop
                        if (moved && target?.kind?.isAccessory == true && target.id == sel) {
                            cab = cab.drop(target.id) ?: start.also {
                                Toast.makeText(context, "این قطعه باید روی یک کنتاکتور آزاد قرار گیرد", Toast.LENGTH_SHORT).show()
                            }
                        }
                        if (!live && !multi && !moved && held > 500) menu = cab.panelOf(m0.x)
                        else if (!live && !multi && !moved) {
                            val from = wireFrom
                            val to = pin(down.position)
                            if (to != null) {
                                if (from == null) wireFrom = to
                                else { cab = cab.connect(from.first, from.second, to.first, to.second); wireFrom = null }
                                sel = null
                                picked = null
                            } else {
                                wireFrom = null
                                val m = toMm(down.position)
                                val links = cab.allWires()
                                val near = cab.layout().indexOfFirst { p ->
                                    p != null && p.zipWithNext().any { (a, b) ->
                                        val x = m.x.coerceIn(minOf(a.x, b.x), maxOf(a.x, b.x))
                                        val y = m.y.coerceIn(minOf(a.y, b.y), maxOf(a.y, b.y))
                                        kotlin.math.hypot(x - m.x, y - m.y) < maxOf(2f, 12f / pxPerMm())
                                    }
                                }
                                picked = links.getOrNull(near)
                                sel = if (picked == null) target?.id else null
                            }
                        }
                    }
                }) {
                    val u = 10 // drawing units per mm
                    val o = origin()
                    withTransform({ translate(o.x, o.y); scale(pxPerMm() / u, pxPerMm() / u, Offset.Zero) }) {
                        val kx = cab.width * u / 848f
                        val ky = cab.height * u / 931f
                        fun back(img: ImageBitmap, n: Int, from: Float, to: Float, squeeze: Float, hinge: Float) {
                            val kw = picW() * u / img.width
                            val kh = picH() * u / img.height
                            val x0 = n * cab.step * u - plate[0] * picW() * u
                            val sx = (img.width * from).toInt()
                            val sw = (img.width * to).toInt() - sx
                            val px = x0 + img.width * hinge * kw
                            withTransform({ scale(squeeze, 1f, Offset(px, 0f)) }) {
                                drawImage(img, IntOffset(sx, 0), IntSize(sw, img.height), IntOffset((x0 + sx * kw).toInt(), (-plate[1] * picH() * u).toInt()),
                                    IntSize((sw * kw).toInt(), (picH() * u).toInt()))
                            }
                        }
                        val hingeAt = 100f / 1498 + 1.129f * 625f / 1498
                        repeat(cab.panels) { n ->
                            if (bench) back(art, n, 0f, 1f, 1f, 0f)
                            else {
                                back(art, n, 0f, hingeAt, 1f, 0f)
                                if (dr(n) > 0.5f) back(art, n, hingeAt, 1f, (dr(n) * 2 - 1), hingeAt)
                            }
                        }
                        val bad = cab.conflicts() + cab.outside()
                        fun picture(name: String, cx: Float, cy: Float, w: Float, h: Float, angle: Float) =
                            withTransform({ translate(cx * u, cy * u); rotate(angle, Offset.Zero) }) {
                                drawImage(pictures.getValue(name), dstOffset = IntOffset((-w * u / 2).toInt(), (-h * u / 2).toInt()), dstSize = IntSize((w * u).toInt(), (h * u).toInt()))
                            }
                        fun layer(k: Kind) = when (k) { Kind.DUCT -> 0; Kind.RAIL -> 1; Kind.NBAR, Kind.EBAR -> 2; Kind.THERMAL -> 4; Kind.AUX -> 6; Kind.GLAND -> 7; else -> 5 }
                        var opened = false
                        var wired = false
                        val control = setOf("A1", "A2", "13", "14", "21", "22", "33", "34", "41", "42", "95", "96", "97", "98")
                        fun wires() {
                            wired = true
                            if (!opened) { openJoints(cab, u); opened = true }
                            val links = cab.allWires()
                            val colors = cab.colors(links)
                            paths.forEachIndexed { n, found ->
                                if (n >= links.size) return@forEachIndexed
                                // without a duct route the connection is still shown, dashed
                                val p = found ?: listOfNotNull(cab.point(links[n].a, links[n].at), cab.point(links[n].b, links[n].bt))
                                if (p.size < 2) return@forEachIndexed
                                val door = dr(cab.panelOf(p.first().x))
                                if (!bench && door <= 0.01f) return@forEachIndexed
                                val hingeX = cab.width * 1.129f
                                val squeeze = door * 2 - 1
                                val swung = if (bench || door >= 0.999f) p else p.map {
                                    val left = cab.panelOf(it.x) * cab.step
                                    if (it.x - left > hingeX) P(left + hingeX + (it.x - left - hingeX) * maxOf(0f, squeeze), it.y) else it
                                }
                                val shape = rounded(swung, u)
                                val dash = if (found == null) PathEffect.dashPathEffect(floatArrayOf(40f, 40f)) else null
                                fun line(color: Color, wide: Float) = drawPath(shape, color, style = Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash))
                                val l = links[n]
                                val owners = listOf(l.a to l.at, l.b to l.bt).filter { it.second in control }.flatMap { listOfNotNull(it.first, cab.item(it.first)?.takeIf { x -> x.kind == Kind.AUX }?.host) }
                                val hidden = Path()
                                cab.items.filter { (it.kind.isDevice || it.kind == Kind.MCCB || it.kind.isAccessory) && it.id !in owners }.forEach {
                                    hidden.addRect(Rect(it.x * u * 1f, it.y * u * 1f, (it.x + it.w) * u * 1f, (it.y + it.h) * u * 1f))
                                }
                                clipPath(hidden, ClipOp.Difference) {
                                // door phone leads are thin signal wires, about half the thickness of the 220 V ones
                                val thin = cab.isLowVoltage(links[n])
                                if (links[n] == picked) line(Color(0xFFFF9800), if (thin) 30f else 48f)
                                val (edge, main, shine) = insulation(colors[n])
                                line(edge, if (thin) 13f else 23f)
                                line(main, if (thin) 9.5f else 18f)
                                line(shine, if (thin) 2.5f else if (colors[n] == "pe") 8f else 4f)
                                }
                            }
                        }
                        cab.items.sortedBy { layer(it.kind) }.forEach { i ->
                            if (!opened && i.kind != Kind.DUCT) { openJoints(cab, u); opened = true }
                            val at = Offset(i.x * u * 1f, i.y * u * 1f)
                            val sz = Size(i.w * u * 1f, i.h * u * 1f)
                            val cx = i.x + i.w / 2f
                            val cy = i.y + i.h / 2f
                            val door = dr(cab.panelOf(cx))
                            val onDoor = (i.kind == Kind.DUCT || i.kind == Kind.RAIL) && cab.onDoor(cx)
                            if (onDoor && door <= 0.5f) return@forEach
                            drawContext.canvas.save()
                            if (onDoor) {
                                val hinge = (cab.panelOf(cx) * cab.step + cab.width * 1.129f) * u
                                drawContext.canvas.translate(hinge, 0f)
                                drawContext.canvas.scale(door * 2 - 1, 1f)
                                drawContext.canvas.translate(-hinge, 0f)
                            }
                            val angle = (if (i.vertical) 90f else 0f) + (if (i.flipped) 180f else 0f)
                            // parts drawn as plain pictures turn half a turn on the rail when flipped (terminals already do)
                            val motorOn = i.kind.isMotor && ("${i.id}" in (result?.active ?: emptySet()) || (result?.speed?.get("${i.id}") ?: 0f) > 0.03f)
                            val shakeX = if (motorOn) (Math.sin(spin * 0.9) * 0.35).toFloat() else 0f
                            val shakeY = if (motorOn) (Math.cos(spin * 1.3) * 0.25).toFloat() else 0f
                            val spin180 = i.flipped && !i.vertical && (i.kind == Kind.MCB1 || i.kind == Kind.MCB3 || i.kind == Kind.MCCB ||
                                i.kind == Kind.RCD || i.kind == Kind.PHASEREL || i.kind == Kind.TIMER)
                            if (spin180) {
                                drawContext.canvas.translate(cx * u, cy * u)
                                drawContext.canvas.rotate(180f)
                                drawContext.canvas.translate(-cx * u, -cy * u)
                            }
                            val art = when (i.kind) {
                                Kind.CONTACTOR -> "contactor"
                                Kind.AUX -> "aux"
                                Kind.THERMAL -> "thermal"
                                Kind.TERMINAL -> "term"
                                Kind.NBAR -> "nbar"
                                Kind.EBAR -> "ebar"
                                Kind.TIMER -> "timer2"
                                Kind.MOTOR -> "motor"
                                Kind.MOTOR1 -> "motor1"
                                Kind.BLAMP -> "bxlamp"
                                Kind.BSS -> "bxss"
                                Kind.BSTART -> "bxstart"
                                Kind.BSTOP -> "bxstop"
                                else -> null
                            }
                            if (i.kind.isDoor) {
                                if (bench || door > 0.5f) withTransform({ scale(if (bench) 1f else door * 2 - 1, 1f, Offset((cab.panelOf(cx) * cab.step + cab.width * 1.129f) * u, 0f)) }) {
                                    val back = extra.getValue(when (i.kind) { Kind.LAMP -> "lampb"; Kind.SELECTOR -> "selb"; else -> "voltb" })
                                    drawImage(back, dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()))
                                }
                            } else if (i.kind == Kind.MCB1 || i.kind == Kind.MCB3) {
                                val off = motion[i.id] ?: 0f
                                val nm = if (i.kind == Kind.MCB1) "mcb1" else "mcb3"
                                drawImage(extra.getValue("${nm}on"), dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()))
                                // only the switch area (handle, indicator and its frame) fades to the other position, not the whole picture
                                val other = extra.getValue("${nm}off")
                                val y0 = if (i.kind == Kind.MCB1) 0.26f else 0.10f
                                val y1 = if (i.kind == Kind.MCB1) 0.84f else 0.72f
                                drawImage(other, IntOffset(0, (y0 * other.height).toInt()), IntSize(other.width, ((y1 - y0) * other.height).toInt()),
                                    IntOffset(at.x.toInt(), (at.y + y0 * sz.height).toInt()), IntSize(sz.width.toInt(), ((y1 - y0) * sz.height).toInt()), alpha = off)
                            } else if (i.kind == Kind.PHASEREL || i.kind == Kind.BULB || i.kind.isWallSwitch) {
                                val nm = when (i.kind) { Kind.PHASEREL -> "relay"; Kind.BULB -> "bulb"; Kind.SW1, Kind.BELL -> "swa"; Kind.SW2 -> "swb"; Kind.SW3 -> "swc"; else -> "swd" }
                                val ox = at.x; val oy = at.y; val sw = sz.width; val sh = sz.height
                                drawImage(extra.getValue(nm), dstOffset = IntOffset(ox.toInt(), oy.toInt()), dstSize = IntSize(sw.toInt(), sh.toInt()))
                                val lit = live && result?.coilsOn?.contains("${i.id}") == true
                                if (i.kind == Kind.PHASEREL && live) {
                                    // which phases reach the relay: all three + energised = healthy, a missing phase = fault lamp
                                    val ph = listOf("R", "S", "T").map { carriesPhase(cab.simTerminal(i.id, it)?.let { k -> result?.termLabels?.get(k) }) }
                                    val any = ph.any { it }
                                    fun led(fx: Float, fy: Float, c: Color, on: Boolean) {
                                        val q = Offset(ox + sw * fx, oy + sh * fy)
                                        if (on) drawCircle(c.copy(alpha = 0.45f), sw * 0.07f, q)
                                        drawCircle(if (on) c else Color(0x33000000), sw * 0.028f, q)
                                    }
                                    led(0.89f, 0.29f, Color(0xFF00E676), any)                  // U: supply present
                                    led(0.89f, 0.35f, Color(0xFF00E676), lit)                  // ON: relay energised
                                    led(0.89f, 0.41f, Color(0xFFFF1744), any && !ph.all { it })   // phase failure
                                }
                                if (i.kind == Kind.BULB) {
                                    // the light stays inside the glass bulb: a bright disc clipped to the bulb circle
                                    if (lit) {
                                        val bc = Offset(ox + sw * 0.5f, oy + sh * 0.68f)
                                        val br = sw * 0.37f
                                        val bulb = Path().apply { addOval(Rect(bc.x - br, bc.y - br, bc.x + br, bc.y + br)) }
                                        clipPath(bulb) {
                                            drawCircle(Color(0xFFFFF176).copy(alpha = 0.85f), br, bc)
                                            drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.White, Color(0xFFFFF59D), Color(0x00FFD54F)), bc, br), br, bc)
                                        }
                                    }
                                } else if (i.kind.isWallSwitch) {
                                    // the rocker keys tilt: the pressed half darkens, the raised half brightens; the orange pilot glows when closed
                                    val keys = if (i.kind == Kind.SW2) listOf("${i.id}a" to (0.17f to 0.495f), "${i.id}b" to (0.505f to 0.84f)) else listOf("${i.id}" to (0.16f to 0.84f))
                                    for ((k, xs) in keys) {
                                        val on = if (i.kind == Kind.BELL) "${i.id}" in pressed else k in latched   // the bell push springs back when released
                                        val rx = ox + sw * xs.first; val rw = sw * (xs.second - xs.first)
                                        val ry = oy + sh * 0.33f; val rh = sh * 0.52f
                                        val top = if (on) Color.White.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.22f)
                                        val bot = if (on) Color.Black.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.25f)
                                        drawRect(top, Offset(rx, ry), Size(rw, rh / 2))
                                        drawRect(bot, Offset(rx, ry + rh / 2), Size(rw, rh / 2))
                                        drawRect(Color.Black.copy(alpha = 0.35f), Offset(rx, ry + rh / 2 - 1.5f), Size(rw, 3f))
                                        if (on) drawCircle(Color(0xFFFFB300).copy(alpha = 0.8f), rw * 0.12f, Offset(rx + rw / 2, oy + sh * 0.745f))
                                        if (i.kind == Kind.BELL) {
                                            // bell symbol on the key
                                            val bc = Offset(rx + rw / 2, ry + rh * 0.5f); val br = rw * 0.2f
                                            val bell = androidx.compose.ui.graphics.Path().apply {
                                                moveTo(bc.x - br * 1.25f, bc.y + br * 0.75f)
                                                lineTo(bc.x - br * 0.95f, bc.y + br * 0.5f)
                                                cubicTo(bc.x - br * 0.95f, bc.y - br * 0.2f, bc.x - br * 0.9f, bc.y - br * 1.3f, bc.x, bc.y - br * 1.3f)
                                                cubicTo(bc.x + br * 0.9f, bc.y - br * 1.3f, bc.x + br * 0.95f, bc.y - br * 0.2f, bc.x + br * 0.95f, bc.y + br * 0.5f)
                                                lineTo(bc.x + br * 1.25f, bc.y + br * 0.75f); close()
                                            }
                                            drawPath(bell, Color(0xFF263238))
                                            drawCircle(Color(0xFF263238), br * 0.3f, Offset(bc.x, bc.y + br * 1.05f))
                                            drawCircle(Color(0xFF263238), br * 0.16f, Offset(bc.x, bc.y - br * 1.45f))
                                        }
                                    }
                                }
                            } else if (i.kind == Kind.MCCB || i.kind == Kind.RCD) {
                                val off = motion[i.id] ?: 0f
                                val base = if (i.kind == Kind.MCCB) "mccb" else "rcd"
                                val img = extra.getValue("${base}on")
                                val other = extra.getValue("${base}off")
                                drawImage(img, dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()))
                                // only the handle area fades to its other position
                                val q = if (i.kind == Kind.MCCB) floatArrayOf(0.43f, 0.29f, 0.19f, 0.32f) else floatArrayOf(0.54f, 0.42f, 0.46f, 0.35f)
                                drawImage(other, IntOffset((q[0] * other.width).toInt(), (q[1] * other.height).toInt()), IntSize((q[2] * other.width).toInt(), (q[3] * other.height).toInt()),
                                    IntOffset((at.x + q[0] * sz.width).toInt(), (at.y + q[1] * sz.height).toInt()), IntSize((q[2] * sz.width).toInt(), (q[3] * sz.height).toInt()), alpha = off)
                            } else if (i.kind.isIntercom) {
                                val now = System.currentTimeMillis()
                                val mains = live && "${i.id}" in (result?.coilsOn ?: emptySet())
                                fun dst() = Pair(IntOffset(at.x.toInt(), at.y.toInt()), IntSize(sz.width.toInt(), sz.height.toInt()))
                                when (i.kind) {
                                    Kind.VOUT -> {
                                        drawImage(pictures.getValue("vout"), dstOffset = dst().first, dstSize = dst().second)
                                        if (live) {
                                            if (icPlan != null && i.id in icPlan.outdoorPowered) drawCircle(Color(0xFF3DDC84), sz.width * 0.014f, Offset(at.x + sz.width * 0.085f, at.y + sz.height * 0.06f))
                                            if (i.id in rt.covered) {
                                                val lc = Offset(at.x + sz.width * 0.285f, at.y + sz.height * 0.531f)
                                                drawCircle(Color(0xF2000000), sz.width * 0.095f, lc)
                                                drawRoundRect(Color(0xFFE0AC84), Offset(lc.x - sz.width * 0.05f, lc.y - sz.height * 0.03f), Size(sz.width * 0.10f, sz.height * 0.19f), androidx.compose.ui.geometry.CornerRadius(sz.width * 0.05f))
                                            }
                                            for ((top, b) in listOf(0.654f to "o1", 0.750f to "o2")) if ("${i.id}$b" in pressed)
                                                drawRect(Color(0x66FFFFFF), Offset(at.x + sz.width * 0.158f, at.y + sz.height * top), Size(sz.width * 0.339f, sz.height * 0.063f))
                                        }
                                    }
                                    Kind.VIN -> {
                                        drawImage(pictures.getValue("vin"), dstOffset = dst().first, dstSize = dst().second)
                                        if (mains) drawCircle(Color(0xFF3DDC84), sz.width * 0.008f, Offset(at.x + sz.width * 0.875f, at.y + sz.height * 0.147f))
                                        if (mains && rt.awake(i.id, now)) {
                                            val sx = at.x + sz.width * 0.508f; val sy = at.y + sz.height * 0.19f
                                            val sw = sz.width * 0.298f; val sh = sz.height * 0.307f
                                            val caller = rt.caller[i.id]
                                            val link = icPlan?.links?.firstOrNull { it.unit == i.id && it.outdoor == caller }
                                            val picture = link?.video == true && caller != null && caller !in rt.covered
                                            if (!picture) {
                                                // no picture: video wire/ground missing, or the outdoor lens is covered
                                                drawRect(Color(0xFF020304), Offset(sx, sy), Size(sw, sh))
                                            } else {
                                                drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF6C8FA3), Color(0xFF2E4655)), startY = sy, endY = sy + sh), Offset(sx, sy), Size(sw, sh))
                                                val face = selfie.frame
                                                if (face != null) {
                                                    // a hand over the phone's own lens leaves the screen black
                                                    if (selfie.dark) drawRect(Color.Black, Offset(sx, sy), Size(sw, sh))
                                                    else {
                                                        drawImage(face, dstOffset = IntOffset(sx.toInt(), sy.toInt()), dstSize = IntSize(sw.toInt(), sh.toInt()))
                                                        drawRect(Color(0x1A2E7DAF), Offset(sx, sy), Size(sw, sh))
                                                    }
                                                } else {
                                                    drawCircle(Color(0xFF16232B), sh * 0.17f, Offset(sx + sw / 2, sy + sh * 0.40f))
                                                    drawRoundRect(Color(0xFF16232B), Offset(sx + sw / 2 - sw * 0.22f, sy + sh * 0.60f), Size(sw * 0.44f, sh * 0.40f), androidx.compose.ui.geometry.CornerRadius(sh * 0.2f))
                                                }
                                            }
                                            if (link?.audio == true) {
                                                // voice line connected: little sound waves in the screen corner
                                                val wc = Offset(sx + sw * 0.90f, sy + sh * 0.12f)
                                                for (k in 1..2) drawArc(Color(0xFF7CFF9B), -45f, 90f, false, Offset(wc.x - sw * 0.03f * k, wc.y - sw * 0.03f * k),
                                                    Size(sw * 0.06f * k, sw * 0.06f * k), style = Stroke(sz.width * 0.004f, cap = StrokeCap.Round))
                                            }
                                            if (rt.ringing(i.id, now)) {
                                                val pulse = ((Math.sin(spin * 4.0) + 1) / 2).toFloat()
                                                drawRect(Color(0xFFFFB300).copy(alpha = 0.35f + 0.55f * pulse), Offset(sx - 4f, sy - 4f), Size(sw + 8f, sh + 8f), style = Stroke(sz.width * 0.012f))
                                            }
                                        }
                                        if ("${i.id}open" in pressed) drawCircle(Color(0x66FFFFFF), sz.width * 0.03f, Offset(at.x + sz.width * 0.874f, at.y + sz.height * 0.45f))
                                    }
                                    Kind.VPSU -> {
                                        drawImage(pictures.getValue("vpsu"), dstOffset = dst().first, dstSize = dst().second)
                                        if (mains) drawCircle(Color(0xFF3DDC84), sz.width * 0.016f, Offset(at.x + sz.width * 0.5f, at.y + sz.height * 0.90f))
                                    }
                                    else -> {
                                        val openNow = live && rt.open(i.id, now)
                                        drawImage(pictures.getValue(if (openNow) "vlocko" else "vlockc"), dstOffset = dst().first, dstSize = dst().second)
                                    }
                                }
                            } else if (i.kind == Kind.ALARM) {
                                // the bell shakes and sends out sound waves while it is energised (same state that drives the sound)
                                val ring = live && result?.coilsOn?.contains("${i.id}") == true
                                val jx = if (ring) (Math.sin(spin * 2.3) * sz.width * 0.012).toFloat() else 0f
                                drawImage(pictures.getValue("alarm"), dstOffset = IntOffset((at.x + jx).toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()))
                                if (ring) {
                                    val dome = Offset(at.x + sz.width * 0.5f, at.y + sz.height * 0.72f)
                                    for (k in 0..2) {
                                        val ph = ((spin * 0.9 + k * 2.1) % 6.2831853) / 6.2831853
                                        val r = sz.width * (0.55f + 0.35f * ph.toFloat())
                                        val a = (0.8f * (1f - ph.toFloat())).coerceIn(0f, 0.8f)
                                        for (side in listOf(-1f, 1f)) {
                                            drawArc(Color(0xFFFFB300).copy(alpha = a), if (side < 0) 150f else -30f, 60f, false,
                                                Offset(dome.x - r, dome.y - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r),
                                                style = androidx.compose.ui.graphics.drawscope.Stroke(sz.width * 0.018f, cap = StrokeCap.Round))
                                        }
                                    }
                                }
                            } else if (i.kind == Kind.PHOTO || i.kind == Kind.CAP) {
                                drawImage(pictures.getValue(if (i.kind == Kind.PHOTO) "photo" else "cap"), dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()))
                                if (i.kind == Kind.PHOTO) {
                                    // tapping covers the sensor: a cloth drops over it (night) and lifts again on the next tap
                                    val p = cloth[i.id] ?: 0f
                                    if (p > 0f) {
                                        val ease = 1f - (1f - p) * (1f - p)
                                        drawImage(pictures.getValue("photocloth"), dstOffset = IntOffset(at.x.toInt(), (at.y - (1f - ease) * sz.height * 0.45f).toInt()),
                                            dstSize = IntSize(sz.width.toInt(), sz.height.toInt()), alpha = (ease * 2f).coerceIn(0f, 1f))
                                    }
                                    if (live && result?.coilsOn?.contains("${i.id}") == true) drawCircle(Color(0xFF00E676).copy(alpha = 0.45f), sz.width * 0.1f, Offset(at.x + sz.width * 0.64f, at.y + sz.height * 0.69f))
                                }
                            } else if (i.kind == Kind.TERMINAL && i.tint > 0) {
                                val c = terminalColors[i.tint]
                                drawImage(pictures.getValue("term"), dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()),
                                    colorFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(0f, c.red, 0f, 0f, 0f, 0f, c.green, 0f, 0f, 0f, 0f, c.blue, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))))
                            } else when {
                                i.kind == Kind.RAIL || i.kind == Kind.DUCT -> withTransform({
                                    if (i.vertical) { translate(at.x + sz.width, at.y); rotate(90f, Offset.Zero) } else translate(at.x, at.y)
                                }) {
                                    val len = i.length * u
                                    val th = (if (i.vertical) i.w else i.h) * u
                                    if (i.kind == Kind.RAIL) strip(railImg, len, th, 190, 190, 186) else strip(ductImg, len, th, 100, 300, 78)
                                }
                                i.kind == Kind.GLAND -> {
                                    // the incoming supply: the cable picture with its terminal block, screws on the board's terminal points
                                    withTransform({ translate(cx * u, cy * u); rotate(cab.quarter(i) * 90f, Offset.Zero) }) {
                                        val n = cab.cores(i).size
                                        if (n > 0) {
                                            val three = i.cable == 3
                                            val img = pictures.getValue(if (three) "src3" else "src1")
                                            val imgW = if (three) 420f else 398f
                                            val row = if (three) 123f else 143.5f
                                            val pitchPx = if (three) 57f else 79.5f
                                            val sc = (i.w.toFloat() / (n + 1)) * u / pitchPx
                                            drawImage(img, dstOffset = IntOffset((-imgW * sc / 2f).toInt(), (-i.h / 2f * u - row * sc).toInt()),
                                                dstSize = IntSize((imgW * sc).toInt(), (img.height * sc).toInt()))
                                        }
                                    }
                                }
                                i.kind == Kind.START || i.kind == Kind.STOP -> withTransform({
                                    val pr = if (lastTouch?.first == i.id) press else 0f
                                    scale(1f - 0.18f * pr, 1f - 0.18f * pr, Offset(at.x + sz.width / 2, at.y + sz.height / 2))
                                }) {
                                    drawImage(pictures.getValue(if (i.kind == Kind.START) "start" else "stop"),
                                        dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()),
                                        colorFilter = if (lastTouch?.first == i.id && press > 0.3f) ColorFilter.tint(Color(0x55000000), BlendMode.Darken) else null)
                                }
                                art != null -> picture(art, cx + shakeX, cy + shakeY, i.kind.w * i.f, i.kind.h * i.f, if (spin180 && i.kind == Kind.TIMER) angle - 180f else angle)
                                else -> withTransform({
                                    translate(cx * u, cy * u)
                                    rotate(angle, Offset.Zero)
                                    translate(-i.kind.w * u / 2f, -i.kind.h * u / 2f)
                                }) { part(i.kind, motion[i.id] ?: 0f) }
                            }
                            if (motorOn) {
                                // working motor: the shaft end turns (blurred spokes) and light arcs sweep round the end bell
                                val dirM = (result?.motorDir?.get("${i.id}") ?: 1).let { if (it == 0) 1 else it }
                                val speedM = (result?.speed?.get("${i.id}") ?: 1f).coerceIn(0.08f, 1f)
                                val hub = Offset(at.x + sz.width * (if (i.kind == Kind.MOTOR) 0.49f else 0.505f), at.y + sz.height * 0.605f)
                                val ang = spin * dirM * speedM
                                for (k in 0 until 6) {
                                    val a = Math.toRadians(ang + k * 60.0)
                                    drawLine(Color(0xB0FFFFFF), hub + Offset((kotlin.math.cos(a) * sz.width * 0.02f).toFloat(), (kotlin.math.sin(a) * sz.width * 0.02f).toFloat()),
                                        hub + Offset((kotlin.math.cos(a) * sz.width * 0.075f).toFloat(), (kotlin.math.sin(a) * sz.width * 0.075f).toFloat()), 30f * speedM + 8f, StrokeCap.Round)
                                }
                                val ring = sz.width * 0.30f
                                for (k in 0 until 3) drawArc(Color(0x55FFFFFF), ang * 1.5f + k * 120f, 40f, false,
                                    Offset(hub.x - ring, hub.y - ring), androidx.compose.ui.geometry.Size(2 * ring, 2 * ring), style = Stroke(width = 22f * speedM + 6f, cap = StrokeCap.Round))
                            }
                            if (i.kind == Kind.TIMER) {
                                val ts = result?.timers?.get("${i.id}")
                                val minutes = cab.minutes(i.id)
                                val units = if (ts == null) 0f else if (ts.out) i.setting.toFloat() else ts.elapsed / (if (minutes) 60f else 1f)
                                fun p(fx: Float, fy: Float) = Offset(at.x + sz.width * fx, at.y + sz.height * fy)
                                // the time knob turns to the chosen number
                                val knob = p(0.683f, 0.422f)
                                val k = Math.toRadians(i.setting * 4.0)
                                drawLine(Color.White, knob, knob + Offset((kotlin.math.sin(k) * sz.width * 0.09f).toFloat(), (kotlin.math.cos(k) * sz.width * 0.09f).toFloat()), 12f, StrokeCap.Round)
                                // the printed hand is covered and a live one sweeps the 60-unit dial
                                val dial = p(0.36f, 0.626f)
                                drawLine(Color(0xFFF7F7F7), dial, p(0.286f, 0.592f), 24f, StrokeCap.Round)
                                val h = Math.toRadians(units / 60.0 * 360.0)
                                drawLine(Color(0xFFD50000), dial, dial + Offset((kotlin.math.sin(h) * sz.width * 0.12f).toFloat(), (-kotlin.math.cos(h) * sz.width * 0.12f).toFloat()), 10f, StrokeCap.Round)
                                drawCircle(Color(0xFF222222), 14f, dial)
                                val running = ts != null && (ts.out || ts.elapsed > 0f)
                                drawCircle(if (running) Color(0xFFFFEA00) else Color(0xFFB59B00), sz.width * 0.02f, p(0.273f, 0.37f))
                                if (live && ts != null) {
                                    // coil energised: green lamp under the supply terminals
                                    val coil = ts.prevIn
                                    val lc = p(0.5f, 0.19f)
                                    drawCircle(Color(0xFF00E676).copy(alpha = if (coil) 0.4f else 0f), sz.width * 0.1f, lc)
                                    drawCircle(if (coil) Color(0xFF00E676) else Color(0xFF1B3A28), sz.width * 0.045f, lc)
                                    // contacts: the moving link is drawn from 15 to 18 (operated) or to 16 (released)
                                    val c15 = cab.point(i.id, "15"); val to = cab.point(i.id, if (ts.out) "18" else "16")
                                    if (c15 != null && to != null) {
                                        drawLine(Color(0xFFFF6D00), Offset(c15.x * u, (c15.y - 4f) * u), Offset(to.x * u, (to.y - 4f) * u), 9f, StrokeCap.Round)
                                        drawCircle(Color(0xFFFF6D00).copy(alpha = 0.4f), sz.width * 0.09f, Offset(to.x * u, (to.y - 4f) * u))
                                        drawCircle(Color(0xFFFFAB40), sz.width * 0.04f, Offset(to.x * u, (to.y - 4f) * u))
                                    }
                                }
                            }
                            lastTouch?.let { (tid, spot) ->
                                if (tid == i.id && press > 0.01f && (i.kind == Kind.BSS || i.kind == Kind.BSTART || i.kind == Kind.BSTOP)) {
                                    // the pressed button sinks into its box and returns when released
                                    val rr = sz.width * (if (i.kind == Kind.BSS) 0.045f else 0.075f)
                                    val ctr = Offset(at.x + sz.width * spot.x, at.y + sz.height * spot.y)
                                    val img = pictures.getValue(art ?: "bxss")
                                    drawCircle(Color(0xAA000000), rr * 1.08f, ctr)
                                    val sc = 1f - 0.16f * press
                                    drawImage(img, IntOffset(((ctr.x - at.x - rr) / sz.width * img.width).toInt(), ((ctr.y - at.y - rr) / sz.height * img.height).toInt()),
                                        IntSize((2 * rr / sz.width * img.width).toInt(), (2 * rr / sz.height * img.height).toInt()),
                                        IntOffset((ctr.x - rr * sc).toInt(), (ctr.y - rr * sc).toInt()), IntSize((2 * rr * sc).toInt(), (2 * rr * sc).toInt()))
                                }
                            }
                            val shift = motion[i.id] ?: 0f
                            val coil = if (i.kind == Kind.AUX) motion[i.host] ?: 0f else shift
                            if (i.kind == Kind.CONTACTOR || i.kind == Kind.AUX) withTransform({ translate(cx * u, cy * u); rotate(angle, Offset.Zero) }) {
                                val aux = i.kind == Kind.AUX
                                val left = ((if (aux) 0.306f else 0.389f) - 0.5f) * sz.width
                                val top = ((if (aux) 0.449f else 0.494f) - 0.5f) * sz.height
                                sunkBlock(Offset(left, top), Size((if (aux) 0.394f else 0.222f) * sz.width, (if (aux) 0.117f else 0.092f) * sz.height), coil)
                            }
                            if (i.id in bad && i.kind != Kind.DUCT) drawRect(Color(0x66E53935), at, sz)
                            if (i.id == sel) drawRect(Color(0xFFE67E00), at, sz, style = Stroke(20f))
                            drawContext.canvas.restore()
                        }
                        if (!wired) wires()
                        repeat(cab.panels) { n ->
                            val door = dr(n)
                            if (!bench && door <= 0.5f) {
                            // the closed door swings about its right-hand hinges and covers the inside
                            val kw = cab.width * u / (808f / 1230)
                            val kh = cab.height * u / (916f / 1280)
                            val x0 = n * cab.step * u - kw * 219f / 1230
                            withTransform({ scale(1 - door * 2, 1f, Offset(x0 + kw * 1130f / 1230, 0f)) }) {
                                drawImage(closed, dstOffset = IntOffset(x0.toInt(), (-kh * 156f / 1280).toInt()), dstSize = IntSize(kw.toInt(), kh.toInt()))
                            }
                            }
                        }
                        // lamps and meters: back view on the open door, face on the closed one
                        cab.items.filter { it.kind.isDoor }.forEach { i ->
                            val door = dr(cab.panelOf(i.x + i.w / 2f))
                            val on = "${i.id}" in (result?.coilsOn ?: emptySet())
                            val vMode = (voltTick + i.id) % VOLT_MODES.size
                            val vRaw = if (i.kind == Kind.VOLT && live) cab.voltmeterReading(i.id, result?.termLabels, vMode) else 0f
                            // the instantaneous value wobbles by a volt or two, so the readings are never identical
// each measurement differs slightly from the others (a volt or two) but stays steady while it is shown
                            val vShown = if (vRaw > 1f) (vRaw + ((vMode * 7 + i.id * 3) % 5 - 2)).roundToInt().coerceIn(0, 999) else 0
                            if (!bench && door >= 0.5f) return@forEach
                            val left = cab.panelOf(i.x + i.w / 2f) * cab.step
                            // on the bench the face is shown above the part; on a door it is mirrored
                            val fx = if (bench) i.x.toFloat() else left + (1 - (i.x - left - cab.width * 1.19f) / (cab.width * 0.87f)) * cab.width - i.w
                            val fy = if (bench) i.y - i.h - 15f else i.y.toFloat()
                            val swing = if (bench) 1f else 1 - door * 2
                            val hx = left + cab.width * 1.05f
                            val at = Offset((if (bench) fx else hx + (fx - hx) * swing) * u, fy * u)
                            val w = i.w * u * swing
                            val h = i.h * u * 1f
                            val shade = lampColors[i.tint % lampColors.size]
                            if (i.kind == Kind.LAMP && on) drawCircle(shade.copy(alpha = 0.6f), w * 0.8f, at + Offset(w / 2, h / 2))
                            drawImage(extra.getValue(when (i.kind) { Kind.LAMP -> "lampf${i.tint % 3}"; Kind.SELECTOR -> "self"; else -> "voltf" }),
                                dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(w.toInt(), h.toInt()))
                            if (i.kind == Kind.LAMP && on) {
                                // lit glass lens: bright saturated colour, white hot centre and a glossy highlight
                                val c0 = at + Offset(w * 0.5f, h * 0.5f); val r0 = w * 0.34f
                                drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(
                                    listOf(Color.White.copy(alpha = 0.95f), shade.copy(alpha = 0.95f), shade.copy(alpha = 0.75f)), c0, r0), r0, c0)
                                drawCircle(shade.copy(alpha = 0.25f), r0 * 1.35f, c0)
                                drawOval(Color.White.copy(alpha = 0.55f), c0 + Offset(-r0 * 0.5f, -r0 * 0.62f), Size(r0 * 0.75f, r0 * 0.4f))
                            }
                            if (i.kind == Kind.SELECTOR) {
                                // the maintained switch: the active position number lights up
                                val one = "${i.id}" in latched
                                val c = if (one) Color(0xFF00E676) else Color(0xFFFF9100)
                                val p = if (one) at + Offset(w * 0.86f, h * 0.35f) else at + Offset(w * 0.5f, h * 0.12f)
                                drawCircle(c.copy(alpha = 0.35f), w * 0.11f, p)
                                drawCircle(c, w * 0.045f, p)
                            }
                            if (i.kind == Kind.VOLT) {
                                val dx = at.x + w * 0.12f; val dy = at.y + h * 0.07f; val dw = w * 0.76f; val dh = h * 0.30f
                                drawRect(Color.Black, Offset(dx, dy), Size(dw, dh))
                                // three seven-segment digits, no decimal point; unlit segments stay faintly visible
                                val text = if (live && vRaw > 1f) vShown.toString().padStart(3, ' ') else "  0"
                                val gw = dw * 0.2f; val gh = dh * 0.56f
                                for (d in 0..2) sevenSegment(text[d], dx + dw * 0.16f + d * (gw + dw * 0.07f), dy + dh * 0.08f, gw, gh)
                                // indicator row: which measurement is shown right now
                                VOLT_MODES.forEachIndexed { m, label ->
                                    val cx = dx + dw * (0.1f + 0.16f * m)
                                    val active = m == vMode && live
                                    if (active) drawCircle(Color(0xFFFFC107).copy(alpha = 0.35f), dh * 0.12f, Offset(cx, dy + dh * 0.82f))
                                    drawCircle(if (active) Color(0xFFFFC107) else Color(0xFF4A3A00), dh * 0.05f, Offset(cx, dy + dh * 0.82f))
                                    drawContext.canvas.nativeCanvas.drawText(label, cx + dh * 0.01f, dy + dh * 0.98f, android.graphics.Paint().apply {
                                        color = if (active) android.graphics.Color.rgb(255, 213, 79) else android.graphics.Color.rgb(110, 90, 30)
                                        textAlign = android.graphics.Paint.Align.CENTER; textSize = dh * 0.15f; isFakeBoldText = active
                                    })
                                }
                            }
                        }
                        cab.items.filter { it.kind == Kind.BLAMP }.forEach { i ->
                            val tones = listOf(Color(0xFFFF1744), Color(0xFFFFC400), Color(0xFF00E676))
                            for (k in 0..2) if (live && "${i.id}l${k + 1}" in (result?.coilsOn ?: emptySet())) {
                                val p = Offset((i.x + i.w * (0.23f + 0.273f * k)) * u, (i.y + i.h * 0.5f) * u)
                                drawCircle(tones[k].copy(alpha = 0.35f), i.w * 0.17f * u, p)
                                drawCircle(tones[k].copy(alpha = 0.85f), i.w * 0.1f * u, p)
                            }
                        }
                        probeAt?.let { tip ->
                            // lit only when the tip touches a screw that carries voltage
                            val near = cab.items.flatMap { i -> cab.names(i).map { i.id to it } }
                                .mapNotNull { k -> cab.point(k.first, k.second)?.let { k to kotlin.math.hypot(it.x - tip.x, it.y - tip.y) } }
                                .filter { it.second < 7f }.minByOrNull { it.second }?.first
                            // phase is read from the screw itself, so a free screw under a live breaker lights the lamp too
                            val hot = near != null && carriesPhase(cab.simTerminal(near.first, near.second)?.let { result?.termLabels?.get(it) })
                            withTransform({ translate(tip.x * u, tip.y * u) }) {
                                val k = TESTER_H_MM * u / 730f
                                drawImage(pictures.getValue("tester"), dstOffset = IntOffset((-2 * k).toInt(), (-8 * k).toInt()), dstSize = IntSize((498 * k).toInt(), (730 * k).toInt()))
                                if (hot) {   // the neon lamp inside the handle lights up brightly
                                    val c = Offset(272 * k, 408 * k)
                                    drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xCCFFE082), Color(0x88FF9800), Color(0x00FF6D00)), c, 190 * k), 190 * k, c)
                                    drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.White, Color(0xFFFFD54F), Color(0x00FF9800)), c, 60 * k), 60 * k, c)
                                    drawCircle(Color(0xAAFF1744), 55 * k, Offset(443 * k, 681 * k))
                                }
                            }
                        }
                        drawTeacherHighlights(cab, paths, teacherHighlights, highlightPulse.value, u)
                        touch?.let { (id, spot) ->
                            cab.item(id)?.let { i ->
                                val p = Offset((i.x + spot.x * i.w) * u, (i.y + spot.y * i.h) * u)
                                val radius = (if (i.kind == Kind.START || i.kind == Kind.STOP) i.w * 0.36f else 5f) * u
                                drawCircle(Color(0x73000000), radius, p)
                                drawCircle(Color(0xCC000000), radius, p, style = Stroke(12f))
                            }
                        }
                        if (wireFrom != null) cab.items.forEach { i ->
                            if (bench || dr(cab.panelOf(i.x + i.w / 2f)) > 0.95f) cab.names(i).forEach { name ->
                                cab.point(i.id, name)?.let { drawCircle(if (wireFrom == i.id to name) Color(0xFFE67E00) else Color(0x8800C853), 25f, Offset(it.x * u, it.y * u)) }
                            }
                        }
                    }
                }
                if (!bench && !capturing) repeat(cab.panels) { n ->
                    val below = origin() + Offset((n * cab.step + cab.width / 2f) * pxPerMm(), cab.height * 1.13f * pxPerMm())
                    FilledTonalIconButton(
                        { haptic.performHapticFeedback(HapticFeedbackType.LongPress); CabSound.play(if (n in closedDoors) CabSfx.DOOR_OPEN else CabSfx.DOOR_CLOSE); closedDoors = if (n in closedDoors) closedDoors - n else closedDoors + n; sel = null; wireFrom = null; picked = null },
                        Modifier.absoluteOffset { IntOffset((below.x - 22.dp.toPx()).roundToInt(), below.y.roundToInt()) }.size(44.dp),
                    ) { Icon(if (n in closedDoors) Icons.Filled.DoorFront else Icons.Filled.MeetingRoom, "درب تابلو ${n + 1}") }
                }
                if (library && !capturing) Surface(
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(132.dp),
                    tonalElevation = 8.dp, shadowElevation = 8.dp, shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                    color = Color(0xF2FFFFFF),
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().background(Color(0xFF1A2A5E)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("قطعات", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text("✕", color = Color.White, fontSize = 18.sp, modifier = Modifier.clickable { library = false }.padding(4.dp))
                        }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            groups.forEach { (name, kinds) ->
                                Text(name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF455A64), modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                                kinds.flatMap { if (it == Kind.GLAND) listOf(it to 3, it to 1) else if (it == Kind.VOUT) listOf(it to 9) else listOf(it to 0) }.forEach { (k, phases) ->
                                    val label = when (phases) { 3 -> "منبع ورودی سه‌فاز"; 1 -> "منبع ورودی تک‌فاز"; 9 -> "در بازکن تصویری"; else -> k.title }
                                    Surface(
                                        Modifier.fillMaxWidth().clickable { addPart(k, phases) },
                                        shape = RoundedCornerShape(10.dp), color = Color(0xFFF2F5F8), tonalElevation = 1.dp,
                                    ) {
                                        Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            val res = context.resources.getIdentifier(if (phases == 1) "cab_cable1" else thumbnail(k), "drawable", context.packageName)
                                            if (res != 0) Image(painterResource(res), label, Modifier.size(54.dp))
                                            Text(label, fontSize = 11.sp, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (!capturing) teacher?.let { t ->
                    TeacherPanel(
                        controller = t, selectedPart = sel,
                        external = null,
                        onGuide = {
                            if (lesson != null) {
                                val g = cab.guide(lesson)
                                t.highlightController.show(g.targets, null, true, 25_000L)
                                t.say(g.text)
                            }
                        },
                        modifier = Modifier.align(Alignment.TopStart),
                    )
                }
                if (!capturing) {
                    val dens = context.resources.displayMetrics.density
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(end = if (library) 142.dp else 10.dp, top = 8.dp).size(48.dp, 64.dp)
                            .onGloballyPositioned { c -> dockBox = c.positionInWindow() - (canvasBounds?.topLeft ?: Offset.Zero) }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    if (probeAt != null) return@awaitEachGesture   // already out of its dock: the board gesture handles it
                                    if (!live) live = true
                                    sel = null; wireFrom = null; picked = null
                                    lastTesterUse = System.currentTimeMillis()
                                    probeAt = tipFor(dockBox + down.position)
                                    while (true) {
                                        val e = awaitPointerEvent()
                                        val c = e.changes.first()
                                        if (!c.pressed) break
                                        probeAt = tipFor(dockBox + c.position); lastTesterUse = System.currentTimeMillis()
                                        c.consume()
                                    }
                                    val tip = probeAt
                                    if (tip != null) {
                                        val end = origin() + tip * pxPerMm() - TESTER_TIP_OFFSET_MM * pxPerMm()
                                        val dock = Rect(dockBox, Size(48f * dens, 64f * dens))
                                        if (dock.inflate(20f).contains(end)) probeAt = null else probe = pin(origin() + tip * pxPerMm())
                                    }
                                }
                            }
                            .background(Color(0x22000000), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (probeAt == null) Canvas(Modifier.fillMaxSize().padding(4.dp)) {
                            val img = pictures.getValue("tester")
                            val sc = minOf(size.width / img.width, size.height / img.height)
                            drawImage(img, dstOffset = IntOffset(((size.width - img.width * sc) / 2).toInt(), 0), dstSize = IntSize((img.width * sc).toInt(), (img.height * sc).toInt()))
                        }
                    }
                }
                val item = cab.item(sel)
                if (item != null && view.width > 0 && !live && !capturing) {
                    val under = origin() + Offset(item.x.toFloat(), (item.y + item.h).toFloat()) * pxPerMm()
                    Surface(
                        Modifier.absoluteOffset {
                            IntOffset(under.x.roundToInt().coerceIn(0, view.width / 3), under.y.roundToInt().coerceIn(0, maxOf(0, view.height - 130)))
                        },
                        shadowElevation = 4.dp,
                    ) {
                        Row {
                            if (item.kind.isDevice || item.kind == Kind.MCCB || item.kind == Kind.GLAND || item.kind == Kind.RAIL || item.kind == Kind.DUCT)
                                TextButton({ cab = cab.rotate(item.id) }) { Text("چرخش") }
                            TextButton({ editing = true }) { Text("ویرایش") }
                            TextButton({ cab = cab.remove(item.id); sel = null }) { Text("حذف") }
                        }
                    }
                    if (editing) Surface(
                        Modifier.absoluteOffset {
                            IntOffset(under.x.roundToInt().coerceIn(0, view.width / 3), (under.y + 44.dp.toPx()).roundToInt().coerceIn(0, maxOf(0, view.height - 240)))
                        }.widthIn(max = 230.dp),
                        shadowElevation = 6.dp, shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp), color = Color(0xF5FFFFFF),
                    ) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("ویرایش ${item.kind.title}", fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                TextButton({ editing = false }) { Text("تأیید") }
                            }
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 220.dp)) {
                                fun change(f: (Item) -> Item) { cab = cab.copy(items = cab.items.map { if (it.id == item.id) f(it) else it }) }
                                when (item.kind) {
                                    Kind.TIMER -> {
                                        Text("زمان: ${item.setting}" + if (cab.minutes(item.id)) " دقیقه" else " ثانیه")
                                        Slider(item.setting.toFloat(), { v -> change { it.copy(setting = v.roundToInt()) } }, valueRange = 1f..60f)
                                        Text("برای دقیقه، پایهٔ SEL را به PH وصل کنید.", fontSize = 12.sp)
                                    }
                                    Kind.TERMINAL, Kind.LAMP -> {
                                        Text("رنگ را انتخاب کنید")
                                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                                            (if (item.kind == Kind.LAMP) lampColors else terminalColors).forEachIndexed { n, color ->
                                                Box(Modifier.padding(4.dp).size(40.dp).background(color, androidx.compose.foundation.shape.CircleShape).clickable { change { it.copy(tint = n) } })
                                            }
                                        }
                                    }
                                    Kind.GLAND -> Row {
                                        TextButton({ cab = cab.cable(item.id, 3) }) { Text("منبع سه‌فاز") }
                                        TextButton({ cab = cab.cable(item.id, 1) }) { Text("منبع تک‌فاز") }
                                    }
                                    Kind.RAIL, Kind.DUCT -> Row {
                                        TextButton({ cab = cab.resize(item.id, 25) }) { Text("بلندتر") }
                                        TextButton({ cab = cab.resize(item.id, -25) }) { Text("کوتاه‌تر") }
                                    }
                                    else -> Text("برای این قطعه تنظیم دیگری لازم نیست.")
                                }
                                if (item.dead) TextButton({ change { it.copy(dead = false) } }) { Text("تعویض قطعهٔ معیوب") }
                                TextButton({ cab = cab.cut(item.id) }) { Text("قطع سیم‌های این قطعه") }
                            }
                        }
                    }
                }
            }
        }
        Surface(color = Color(0xFF1A2A5E), shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                @Composable
                fun tool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean = false, click: () -> Unit) {
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) Color(0x33FFFFFF) else Color.Transparent).clickable { click() }.padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(icon, label, tint = Color.White)
                        Text(label, color = Color.White, fontSize = 11.sp)
                    }
                }
                tool(Icons.Filled.Widgets, "قطعات", library) { library = !library }
                if (!bench) Box {
                    tool(Icons.Filled.Add, "تابلو") { panelMenu = true }
                    DropdownMenu(panelMenu, { panelMenu = false }) {
                        DropdownMenuItem(text = { Text("افزودن یک تابلوی کنار این تابلو") }, leadingIcon = { Icon(Icons.Filled.Add, null) },
                            onClick = { panelMenu = false; cab = cab.addPanel(); zoom = 1f; pan = Offset.Zero })
                        if (cab.panels > 1) DropdownMenuItem(text = { Text("حذف آخرین تابلو (${cab.panels})") }, leadingIcon = { Icon(Icons.Filled.Remove, null) },
                            onClick = { panelMenu = false; cab = cab.removeLastPanel(); zoom = 1f; pan = Offset.Zero })
                    }
                }
                tool(Icons.Filled.Save, "ذخیره") { savesOpen = true }
                Box(Modifier.alpha(if (undoStack.isNotEmpty() || cab != committed) 1f else 0.4f)) { tool(Icons.Filled.Undo, "واگرد") { undo() } }
                Box(Modifier.alpha(if (redoStack.isNotEmpty()) 1f else 0.4f)) { tool(Icons.Filled.Redo, "تکرار") { redo() } }
                tool(Icons.Filled.Fullscreen, "نمای کامل") { zoom = 1f; pan = Offset.Zero }
                tool(Icons.Filled.Settings, "تنظیمات") { settings = true }
                tool(Icons.Filled.PhotoCamera, "عکس") {
                    sel = null; picked = null; wireFrom = null; capturing = true
                }
            }
        }
    }
    // the tester goes back to its dock after a while without being used
    LaunchedEffect(probeAt != null, lastTesterUse) { if (probeAt != null) { delay(14000); probeAt = null } }
    LaunchedEffect(level) { if (level > 0 && lesson != null) speak(cab.hint(lesson, level)) }
    // photo of the board: hide the overlays for a moment, grab the canvas area of the window and share it as a PNG
    LaunchedEffect(capturing) {
        if (!capturing) return@LaunchedEffect
        delay(250)
        try {
            val r = canvasBounds
            val full = android.graphics.Bitmap.createBitmap(rootView.width, rootView.height, android.graphics.Bitmap.Config.ARGB_8888)
            rootView.draw(android.graphics.Canvas(full))
            val shot = if (r != null) android.graphics.Bitmap.createBitmap(full,
                r.left.toInt().coerceIn(0, full.width - 1), r.top.toInt().coerceIn(0, full.height - 1),
                r.width.toInt().coerceAtMost(full.width - r.left.toInt().coerceIn(0, full.width - 1)).coerceAtLeast(1),
                r.height.toInt().coerceAtMost(full.height - r.top.toInt().coerceIn(0, full.height - 1)).coerceAtLeast(1)) else full
            val file = withContext(Dispatchers.IO) {
                val dir = java.io.File(context.cacheDir, "shared").apply { mkdirs() }
                java.io.File(dir, "madarestan_${if (bench) "bench" else "cabinet"}_${System.currentTimeMillis()}.png").also { f ->
                    java.io.FileOutputStream(f).use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "image/png"; putExtra(android.content.Intent.EXTRA_STREAM, uri); addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, if (bench) "ارسال تصویر میز کار" else "ارسال تصویر تابلو"))
        } catch (e: Throwable) {
            Toast.makeText(context, "ساخت تصویر ممکن نشد", Toast.LENGTH_SHORT).show()
        }
        capturing = false
    }
    if (savesOpen) {
        val slotsKey = "slots_$key"
        fun readSlots(): Map<String, String> = runCatching { Json.decodeFromString<Map<String, String>>(prefs.getString(slotsKey, "{}")!!) }.getOrDefault(emptyMap())
        var slots by remember { mutableStateOf(readSlots()) }
        var name by remember { mutableStateOf("") }
        fun store(m: Map<String, String>) { slots = m; prefs.edit().putString(slotsKey, Json.encodeToString(m)).apply() }
        AlertDialog(
            onDismissRequest = { savesOpen = false },
            confirmButton = { TextButton({ savesOpen = false }) { Text("بستن") } },
            title = { Text(if (bench) "ذخیره‌های میز کار" else if (lesson != null) "ذخیره‌های این درس" else "ذخیره‌های تابلو") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("نام ذخیره") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button({
                        val n = name.trim().ifEmpty { "ذخیره ${slots.size + 1}" }
                        store(slots + (n to Json.encodeToString(cab))); name = ""
                        Toast.makeText(context, "ذخیره شد: $n", Toast.LENGTH_SHORT).show()
                    }, Modifier.fillMaxWidth()) { Text("ذخیره وضعیت فعلی") }
                    Text("محل ذخیره: داخل حافظهٔ خود برنامه (بخش «${if (bench) "میز کار" else if (lesson != null) "این درس" else "تابلو"}»). برای داشتن فایل جداگانه از دکمهٔ «عکس» استفاده کن.", fontSize = 12.sp, color = Color(0xFF546E7A))
                    if (slots.isEmpty()) Text("هنوز چیزی ذخیره نشده است", fontSize = 12.sp)
                    slots.forEach { (n, json) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(n, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            TextButton({
                                runCatching { Json.decodeFromString<Cabinet>(json) }.onSuccess { cab = it; sel = null; picked = null; wireFrom = null; live = false; latched = emptySet(); savesOpen = false }
                                    .onFailure { Toast.makeText(context, "این ذخیره خراب است", Toast.LENGTH_SHORT).show() }
                            }) { Text("باز کردن") }
                            TextButton({ store(slots - n) }) { Text("حذف") }
                        }
                    }
                }
            },
        )
    }
    // the teacher introduces the lesson: the goal first, then the parts needed for this circuit
    LaunchedEffect(Unit) {
        if (lesson != null) {
            // three separate messages: welcome, then the goal, then the parts needed for this circuit
            val steps = listOf(
                "سلام، به این پروژه خوش اومدی.",
                "${lesson.problem} هدفمون اینه که ${lesson.goal} رو یاد بگیریم.",
                "برای این مدار این قطعات رو لازم داریم: ${lesson.parts}. وقتی آماده شدی سیم‌کشی رو شروع کن، من کنارتم.",
            )
            steps.forEachIndexed { n, t -> speak(t); if (n < steps.lastIndex) delay(teacherReadMs(t) + 600) }
        }
    }
    if (level > 0 && lesson != null) AlertDialog(
        onDismissRequest = { level = 0 },
        confirmButton = { TextButton({ level = 0 }) { Text("خودم پیدا می‌کنم") } },
        // the teacher also says it aloud
        dismissButton = { if (level < 3) TextButton({ level++; prefs.edit().putInt("hint_${lesson.name}", maxOf(level, prefs.getInt("hint_${lesson.name}", 0))).apply() }) { Text("راهنمایی بیشتر") } },
        title = { Text("استاد: راهنمایی $level از ۳") },
        text = { Text(cab.hint(lesson, level)) },
    )
    report?.let { checks ->
        AlertDialog(
            onDismissRequest = { report = null },
            confirmButton = { TextButton({ report = null }) { Text("ادامه") } },
            dismissButton = {
                Row {
                    TextButton({
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, prefs.getString("report_${lesson!!.name}", ""))
                        context.startActivity(android.content.Intent.createChooser(send, "ارسال گزارش"))
                    }) { Text("ارسال گزارش") }
                    TextButton({
                        prefs.edit().remove("hint_${lesson!!.name}").remove("wrong_${lesson.name}").apply()
                        cab = lesson.start(); report = null
                        teacher?.memory?.resetLessonHints(lesson.name)
                    }) { Text("شروع دوباره") }
                }
            },
            title = { Text("نتیجهٔ ارزیابی") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    checks.forEach { Text((if (it.passed) "✅ " else "❌ ") + it.title) }
                    Text(prefs.getString("report_${lesson!!.name}", "").orEmpty(), fontWeight = FontWeight.Bold)
                }
            },
        )
    }
    menu?.let { k ->
        AlertDialog(
            onDismissRequest = { menu = null },
            confirmButton = { TextButton({ menu = null }) { Text("بستن") } },
            title = { Text("تابلوی ${k + 1}") },
            text = {
                Column {
                    TextButton({ cab = cab.movePanel(k, -1); menu = null }) { Text("جابه‌جایی به چپ") }
                    TextButton({ cab = cab.movePanel(k, 1); menu = null }) { Text("جابه‌جایی به راست") }
                    TextButton({ cab = cab.removePanel(k); sel = null; menu = null }) { Text("حذف این تابلو و قطعاتش") }
                }
            },
        )
    }
    val target = cab.item(sel)
    if (teacherSettings) TeacherSettingsDialog(teacherRuntime, teacher) { teacherSettings = false }
    if (settings) AlertDialog(
        onDismissRequest = { settings = false },
        confirmButton = { TextButton({ settings = false }) { Text("بستن") } },
        title = { Text("تنظیمات تابلو") },
        text = {
            Column {
                Stepper("عرض", cab.width, 50, 200..1200) { cab = cab.copy(width = it) }
                Stepper("ارتفاع", cab.height, 50, 200..2000) { cab = cab.copy(height = it) }
                Stepper("فاصلهٔ قطعات", cab.deviceGap, 1, 0..50) { cab = cab.copy(deviceGap = it) }
                TextButton({ cab = cab.copy(wires = emptyList()) }) { Text("حذف همهٔ سیم‌ها") }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("صدای موتور، زنگ و در بازکن", Modifier.weight(1f))
                    Switch(soundOn, { soundOn = it })
                }
                Text("ابعاد قطعات تقریبی و آموزشی است.", fontSize = 12.sp)
            }
        },
    )
}

/** One continuous wire with a small bend radius at every corner. */
private fun rounded(p: List<P>, u: Int) = Path().apply {
    moveTo(p[0].x * u, p[0].y * u)
    for (n in 1 until p.size - 1) {
        val c = p[n]
        fun toward(o: P): P {
            val len = kotlin.math.hypot(o.x - c.x, o.y - c.y)
            val k = if (len == 0f) 0f else minOf(5f, len / 2) / len
            return P(c.x + (o.x - c.x) * k, c.y + (o.y - c.y) * k)
        }
        val a = toward(p[n - 1])
        val b = toward(p[n + 1])
        lineTo(a.x * u, a.y * u)
        quadraticBezierTo(c.x * u, c.y * u, b.x * u, b.y * u)
    }
    lineTo(p.last().x * u, p.last().y * u)
}

/** Edge, body and highlight (or stripe) colours, matched to the supplied wire photo. */
private fun insulation(name: String): Triple<Color, Color, Color> = when (name) {
    "brown" -> Triple(Color(0xFF4A260F), Color(0xFF91501E), Color(0xFFB9773F))
    "black" -> Triple(Color(0xFF000000), Color(0xFF2B2B2F), Color(0xFF606066))
    "grey" -> Triple(Color(0xFF5E6166), Color(0xFFA5A8AC), Color(0xFFD6D8DB))
    "blue" -> Triple(Color(0xFF083A80), Color(0xFF1469E1), Color(0xFF5A9CF5))
    "orange" -> Triple(Color(0xFF8A3B00), Color(0xFFFF8F00), Color(0xFFFFC04D))
    "yellow" -> Triple(Color(0xFF8A7400), Color(0xFFFFD600), Color(0xFFFFF176))
    "white" -> Triple(Color(0xFF6E6E6E), Color(0xFFEDEDED), Color(0xFFFFFFFF))
    "green" -> Triple(Color(0xFF0B4D14), Color(0xFF1FA03A), Color(0xFF6FD98A))
    "purple" -> Triple(Color(0xFF3B1A6B), Color(0xFF8A4FE0), Color(0xFFC3A0F5))
    "pe" -> Triple(Color(0xFF1B5A1E), Color(0xFFFAD700), Color(0xFF1E9632))
    else -> Triple(Color(0xFF8A0009), Color(0xFFE60A14), Color(0xFFFF5A60))
}

/** Moves one lever of a breaker picture by [dy] (fraction of the height). */
private fun DrawScope.lever(img: ImageBitmap, w: Int, h: Int, x: Float, y: Float, lw: Float, lh: Float, dy: Float, label: String?) {
    if (dy == 0f && label == null) return
    val at = Offset(x * w, y * h)
    val size = Size(lw * w, lh * h)
    drawRect(Color(0xFF3A4046), at, size)
    drawImage(img, IntOffset((x * img.width).toInt(), (y * img.height).toInt()), IntSize((lw * img.width).toInt(), (lh * img.height).toInt()),
        IntOffset(at.x.toInt(), (at.y + dy * h).toInt()), IntSize(size.width.toInt(), size.height.toInt()))
    if (label == null) return
    val top = at.y + dy * h + size.height * 0.18f
    drawRect(Color(0xFF1565D8), Offset(at.x + size.width * 0.08f, top), Size(size.width * 0.84f, size.height * 0.36f))
    val paint = android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE
        textAlign = android.graphics.Paint.Align.CENTER
        textSize = size.height * 0.3f
        isFakeBoldText = true
    }
    drawContext.canvas.nativeCanvas.drawText(label, at.x + size.width / 2, top + size.height * 0.29f, paint)
}

/** The blue armature indicator: pushed into the housing it looks smaller, darker and shadowed. */
private fun DrawScope.sunkBlock(at: Offset, size: Size, depth: Float) {
    drawRect(Color(0xFF0B0D10), at, size)
    val inset = Offset(size.width * 0.12f * depth, size.height * 0.18f * depth)
    val face = Size(size.width - 2 * inset.x, size.height - 2 * inset.y)
    drawRect(lerp(Color(0xFF2461C4), Color(0xFF0F2C5E), depth), at + inset, face)
    drawRect(lerp(Color(0xFF8DB4F2), Color(0xFF1B3D78), depth), at + inset, Size(face.width, face.height * 0.14f))
}

/** Terminal block colours: original green, grey, blue (neutral), yellow, beige, red. */
private val terminalColors = listOf(Color.Green, Color(0xFFB0B4B8), Color(0xFF2979FF), Color(0xFFFFD600), Color(0xFFE0C9A6), Color(0xFFE53935))

/** Signal lamps: red (original), green, yellow, blue, white. */
private val lampColors = listOf(Color(0xFFFF1744), Color(0xFF00E676), Color(0xFFFF9100))

private fun recolor(c: Color) = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(c.red, 0f, 0f, 0f, 0f, c.green, 0f, 0f, 0f, 0f, c.blue, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))

private fun thumbnail(k: Kind) = when (k) {
    Kind.RAIL -> "cab_rail"; Kind.DUCT -> "cab_duct"; Kind.MCB1 -> "cab_mcb1on"; Kind.MCB3 -> "cab_mcb3on"; Kind.PHASEREL -> "cab_relay"; Kind.SELECTOR -> "cab_self"; Kind.SW1, Kind.BELL -> "cab_swa"; Kind.SW2 -> "cab_swb"; Kind.SW3 -> "cab_swc"; Kind.SWX -> "cab_swd"; Kind.BULB -> "cab_bulb"; Kind.RCD -> "cab_rcdon"
    Kind.MCCB -> "cab_mccbon"; Kind.THERMAL -> "cab_thermal"; Kind.CONTACTOR -> "cab_contactor"; Kind.AUX -> "cab_aux"; Kind.TIMER -> "cab_timer2"; Kind.MOTOR -> "motor_3ph"; Kind.MOTOR1 -> "motor_1ph"; Kind.PROBE -> "cab_tester"; Kind.CAP -> "cab_cap"; Kind.PHOTO -> "cab_photo"; Kind.BLAMP -> "cab_bxlamp"; Kind.BSS -> "cab_bxss"; Kind.BSTART -> "cab_bxstart"; Kind.BSTOP -> "cab_bxstop"
    Kind.START -> "pic_pb_start"; Kind.STOP -> "pic_pb_stop"; Kind.LAMP -> "cab_lampf1"; Kind.VOLT -> "cab_voltf"; Kind.TERMINAL -> "cab_term"
    Kind.NBAR -> "cab_nbar"; Kind.EBAR -> "cab_ebar"; Kind.GLAND -> "cab_cable3"; Kind.ALARM -> "cab_alarm"; Kind.VOUT -> "cab_vout"; else -> "cab_contactor"
}

/** Component art from the animated view, fitted to the footprint (drawing units = 0.1 mm). */
private fun DrawScope.part(kind: Kind, off: Float) {
    val w = kind.w * 10
    val h = kind.h * 10
    val key = when (kind) {
        Kind.MCB1 -> "mcb1"
        Kind.MCB3 -> "mcb3"
                Kind.TIMER -> "timer"
        else -> null
    }
    val img = key?.let { RealisticAssets.pic(it) }
    if (img != null) {
        drawImage(img, dstSize = IntSize(w, h))
        // the real blue levers of the picture move: up = on, down = off
        if (kind == Kind.MCB1) lever(img, w, h, 36f / 233, 266f / 640, 160f / 233, 182f / 640, off * 48f / 640, null)
        if (kind == Kind.MCB3) for (x in listOf(22f, 147f, 262f))
            lever(img, w, h, x / 384, 213f / 400, 86f / 384, 86f / 400, (off - 1) * 42f / 400, if (off < 0.5f) "I-ON" else null)
        return
    }
    val thermal = kind == Kind.THERMAL
    val def = ComponentRegistry.get(if (thermal) "thermal_unit" else "terminal") ?: return
    withTransform({
        scale(w / (if (thermal) 144f else 18f), h / (if (thermal) 104f else 40f), Offset.Zero)
        translate(if (thermal) 34f else 9f, if (thermal) 52f else 20f)
    }) { drawRealistic(def, active = false, operated = false) }
}

/** Removes the walls where two ducts meet, so wires can pass from one into the other. */
private fun DrawScope.openJoints(cab: Cabinet, u: Int) {
    val wall = 8
    val cap = 11
    val floor = Color(0xFFA7ACB1)
    fun fill(x1: Int, y1: Int, x2: Int, y2: Int) {
        if (x2 > x1 && y2 > y1) drawRect(floor, Offset(x1 * u * 1f, y1 * u * 1f), Size((x2 - x1) * u * 1f, (y2 - y1) * u * 1f))
    }
    val ducts = cab.items.filter { it.kind == Kind.DUCT }
    for (m in ducts) for (n in ducts) {
        if (m.id == n.id || !m.near(n, 5)) continue
        if (!m.vertical && n.vertical) {
            val x1 = n.x + wall
            val x2 = n.x + n.w - wall
            val y1 = m.y + wall
            val y2 = m.y + m.h - wall
            fill(if (m.x + m.w - cap <= x2) minOf(x1, m.x + m.w - cap) else x1, y1, if (m.x + cap >= x1) maxOf(x2, m.x + cap) else x2, y2)
            fill(x1, if (n.y + n.h - cap <= y2) minOf(y1, n.y + n.h - cap) else y1, x2, if (n.y + cap >= y1) maxOf(y2, n.y + cap) else y2)
        } else if (!m.vertical && !n.vertical && m.y == n.y && m.x < n.x) {
            fill(m.x + m.w - cap, m.y + wall, n.x + cap, m.y + m.h - wall)
        } else if (m.vertical && n.vertical && m.x == n.x && m.y < n.y) {
            fill(m.x + wall, m.y + m.h - cap, m.x + m.w - wall, n.y + cap)
        }
    }
}

/** Draws a rail or duct of any length: fixed end caps and a repeated middle section, so slots never stretch. */
private fun DrawScope.strip(img: ImageBitmap, len: Int, th: Int, cap: Int, mid: Int, period: Int) {
    val k = th.toFloat() / img.height
    val end = (cap * k).toInt()
    fun part(srcX: Int, srcW: Int, x: Int, w: Int) = drawImage(
        img, IntOffset(srcX, 0), IntSize(srcW, img.height), IntOffset(x, 0), IntSize(w, th))
    var x = end
    while (x < len - end) {
        val w = minOf((period * k).toInt(), len - end - x)
        part(mid, maxOf(1, (w / k).toInt()), x, w)
        x += w
    }
    part(0, cap, 0, end)
    part(img.width - cap, cap, len - end, end)
}

@Composable
private fun Stepper(label: String, value: Int, step: Int, range: IntRange, set: (Int) -> Unit) {
    Row {
        Text("$label: $value mm", Modifier.weight(1f).padding(top = 12.dp))
        TextButton({ set((value - step).coerceIn(range)) }) { Text("−") }
        TextButton({ set((value + step).coerceIn(range)) }) { Text("+") }
    }
}

private val SEGMENTS = mapOf('0' to "abcdef", '1' to "bc", '2' to "abdeg", '3' to "abcdg", '4' to "bcfg", '5' to "acdfg", '6' to "acdefg", '7' to "abc", '8' to "abcdefg", '9' to "abcdfg")

/** One slanted seven-segment digit with hexagonal segments and a soft glow; [ch] = ' ' leaves every segment dark. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.sevenSegment(ch: Char, x: Float, y: Float, w: Float, h: Float) {
    val t = w * 0.17f
    val slant = h * 0.08f
    val lit = SEGMENTS[ch].orEmpty()
    val on = Color(0xFFFF2D2D); val off = Color(0xFF2E0A0C)
    fun px(fx: Float, fy: Float) = Offset(x + fx + slant * (1f - fy / h), y + fy)
    fun hor(c: Char, cy: Float) {
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(px(t * 0.5f, cy).x, y + cy); lineTo(px(t, cy - t / 2).x, y + cy - t / 2); lineTo(px(w - t, cy - t / 2).x, y + cy - t / 2)
            lineTo(px(w - t * 0.5f, cy).x, y + cy); lineTo(px(w - t, cy + t / 2).x, y + cy + t / 2); lineTo(px(t, cy + t / 2).x, y + cy + t / 2); close()
        }
        if (c in lit) drawPath(p, on.copy(alpha = 0.35f), style = androidx.compose.ui.graphics.drawscope.Stroke(t * 0.9f))
        drawPath(p, if (c in lit) on else off)
    }
    fun ver(c: Char, cx: Float, y0: Float, y1: Float) {
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(px(cx, y0 + t * 0.5f).x, y + y0 + t * 0.5f); lineTo(px(cx + t / 2, y0 + t).x, y + y0 + t); lineTo(px(cx + t / 2, y1 - t).x, y + y1 - t)
            lineTo(px(cx, y1 - t * 0.5f).x, y + y1 - t * 0.5f); lineTo(px(cx - t / 2, y1 - t).x, y + y1 - t); lineTo(px(cx - t / 2, y0 + t).x, y + y0 + t); close()
        }
        if (c in lit) drawPath(p, on.copy(alpha = 0.35f), style = androidx.compose.ui.graphics.drawscope.Stroke(t * 0.9f))
        drawPath(p, if (c in lit) on else off)
    }
    hor('a', t / 2); hor('g', h / 2); hor('d', h - t / 2)
    ver('f', t / 2, 0f, h / 2 + t / 2); ver('b', w - t / 2, 0f, h / 2 + t / 2)
    ver('e', t / 2, h / 2 - t / 2, h); ver('c', w - t / 2, h / 2 - t / 2, h)
}
