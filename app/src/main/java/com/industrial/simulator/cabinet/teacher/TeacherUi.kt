package com.industrial.simulator.cabinet.teacher

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.delay
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Divider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.industrial.simulator.cabinet.Cabinet
import com.industrial.simulator.cabinet.P
import kotlin.math.PI
import kotlin.math.sin

/*
 * Compose UI of the teacher. Everything here only READS controller state and sends requests
 * (speak, stop, help). Nothing in this file can change the cabinet.
 */

private fun avatarColor(s: AvatarState): Color = when (s) {
    AvatarState.LISTENING -> Color(0xFF1E88E5)
    AvatarState.ANALYZING -> Color(0xFF8E24AA)
    AvatarState.EXPLAINING -> Color(0xFF00897B)
    AvatarState.WARNING -> Color(0xFFE53935)
    AvatarState.ENCOURAGING -> Color(0xFFFB8C00)
    AvatarState.MUTED -> Color(0xFF78909C)
}

/**
 * The teacher: a fixed character (foreman with a yellow hard hat, glasses and a tie). Expression follows the state;
 * the mouth moves while the text is being presented. It is an animation matched to the presentation time, not a real lip sync.
 */
@Composable
fun TeacherAvatar(state: AvatarState, speaking: Boolean, size: androidx.compose.ui.unit.Dp = 56.dp) {
    val t = rememberInfiniteTransition(label = "avatar")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(260, easing = LinearEasing), RepeatMode.Reverse), label = "mouth")
    val ring by t.animateFloat(0.88f, 1f, infiniteRepeatable(tween(1300), RepeatMode.Reverse), label = "ring")
    val blink by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart), label = "blink")
    val dots by t.animateFloat(0f, 3f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "dots")
    val c = avatarColor(state)
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val o = Offset(this.size.width / 2f, this.size.height / 2f)
        val skin = Color(0xFFFFCC9C); val ink = Color(0xFF37474F); val lip = Color(0xFF8D1D1D)
        drawCircle(c.copy(alpha = 0.22f), r * (if (state == AvatarState.MUTED) 1f else ring), o)
        drawCircle(c, r * 0.9f, o, style = Stroke(r * 0.08f))
        // shirt, collar and tie
        drawArc(Color(0xFF1E88E5), 0f, 180f, true, Offset(o.x - r * 0.62f, o.y + r * 0.50f), Size(r * 1.24f, r * 0.9f))
        drawRect(Color.White, Offset(o.x - r * 0.18f, o.y + r * 0.56f), Size(r * 0.36f, r * 0.14f))
        val tie = Path().apply { moveTo(o.x, o.y + r * 0.58f); lineTo(o.x - r * 0.07f, o.y + r * 0.72f); lineTo(o.x, o.y + r * 0.88f); lineTo(o.x + r * 0.07f, o.y + r * 0.72f); close() }
        drawPath(tie, Color(0xFFC62828))
        // face
        drawCircle(skin, r * 0.62f, Offset(o.x, o.y + r * 0.02f))
        // hard hat with a lamp
        drawArc(Color(0xFFFFC107), 180f, 180f, true, Offset(o.x - r * 0.70f, o.y - r * 0.78f), Size(r * 1.40f, r * 1.12f))
        drawRect(Color(0xFFFFA000), Offset(o.x - r * 0.78f, o.y - r * 0.24f), Size(r * 1.56f, r * 0.11f))
        drawCircle(Color(0xFFFFF59D), r * 0.07f, Offset(o.x, o.y - r * 0.50f))
        // eyebrows: raised when encouraging, angled when warning, flat otherwise
        val by = o.y - r * 0.12f
        val tilt = when (state) { AvatarState.WARNING -> r * 0.07f; AvatarState.ENCOURAGING -> -r * 0.05f; else -> 0f }
        drawLine(ink, Offset(o.x - r * 0.38f, by + tilt), Offset(o.x - r * 0.14f, by - tilt), r * 0.05f, StrokeCap.Round)
        drawLine(ink, Offset(o.x + r * 0.14f, by - tilt), Offset(o.x + r * 0.38f, by + tilt), r * 0.05f, StrokeCap.Round)
        // eyes with glasses; a short blink every few seconds, closed when muted
        val ey = o.y + r * 0.05f
        val closed = state == AvatarState.MUTED || (blink > 0.96f)
        for (sx in listOf(-1f, 1f)) {
            val cx = o.x + sx * r * 0.26f
            if (closed) drawLine(ink, Offset(cx - r * 0.09f, ey), Offset(cx + r * 0.09f, ey), r * 0.05f, StrokeCap.Round)
            else drawCircle(ink, r * 0.065f, Offset(cx, ey))
            drawCircle(ink, r * 0.17f, Offset(cx, ey), style = Stroke(r * 0.035f))
        }
        drawLine(ink, Offset(o.x - r * 0.09f, ey), Offset(o.x + r * 0.09f, ey), r * 0.03f)
        // mouth
        val my = o.y + r * 0.36f
        when {
            speaking -> drawOval(lip, Offset(o.x - r * 0.15f, my - r * 0.05f), Size(r * 0.30f, r * (0.06f + 0.16f * phase)))
            state == AvatarState.WARNING -> drawLine(lip, Offset(o.x - r * 0.16f, my), Offset(o.x + r * 0.16f, my), r * 0.055f, StrokeCap.Round)
            state == AvatarState.ENCOURAGING -> drawArc(lip, 10f, 160f, false, Offset(o.x - r * 0.2f, my - r * 0.16f), Size(r * 0.4f, r * 0.32f), style = Stroke(r * 0.06f, cap = StrokeCap.Round))
            else -> drawArc(lip, 25f, 130f, false, Offset(o.x - r * 0.17f, my - r * 0.13f), Size(r * 0.34f, r * 0.26f), style = Stroke(r * 0.045f, cap = StrokeCap.Round))
        }
        // analysis: three pulsing dots beside the hat
        if (state == AvatarState.ANALYZING) for (i in 0..2) {
            val a = if (dots.toInt() == i) 1f else 0.3f
            drawCircle(c.copy(alpha = a), r * 0.06f, Offset(o.x + r * (0.55f + i * 0.17f), o.y - r * 0.62f))
        }
    }
}

/** Splits a message into pages of about two lines (at most [maxChars] characters), preferring sentence ends. */
internal fun teacherPages(text: String, maxChars: Int = 64): List<String> {
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val pages = ArrayList<String>(); val cur = StringBuilder()
    for (w in words) {
        if (cur.isNotEmpty() && cur.length + 1 + w.length > maxChars) { pages += cur.toString(); cur.clear() }
        if (cur.isNotEmpty()) cur.append(' ')
        cur.append(w)
        if (cur.length >= 30 && (w.endsWith(".") || w.endsWith("؟") || w.endsWith("!") || w.endsWith("؛"))) { pages += cur.toString(); cur.clear() }
    }
    if (cur.isNotEmpty()) pages += cur.toString()
    return pages
}
internal fun teacherHoldMs(page: String) = 1800L + 30L * page.length
/** Time a message needs to be typed and read, page by page (the last page is not counted as held). */
internal fun teacherReadMs(text: String): Long = teacherPages(text).let { ps -> ps.sumOf { it.length * 26L } + ps.dropLast(1).sumOf { teacherHoldMs(it) } + 1500L }

private val QUICK = listOf(
    "راهنمایی کن" to HelpKind.GUIDE,
    "علت خطا چیست؟" to HelpKind.CAUSE,
    "این قطعه چه وظیفه‌ای دارد؟" to HelpKind.PART_FUNCTION,
    "مدار را بررسی کن" to HelpKind.CHECK,
    "یک مثال بزن" to HelpKind.EXAMPLE,
    "ساده‌تر توضیح بده" to HelpKind.SIMPLER,
    "توضیح تخصصی بده" to HelpKind.EXPERT,
    "می‌دونی که ...؟" to HelpKind.QUESTION,
)

/**
 * The teacher: an avatar in the top-left corner. Only what he says is shown, in a speech rectangle that pops up with an
 * animation and "types" the sentence while the avatar's mouth moves. Under every sentence two buttons are offered:
 * "yes, I know" and "no, explain". Tapping the avatar opens the help menu. Nothing here can change the cabinet.
 * Place it with Modifier.align(Alignment.TopStart).
 */
@Composable
fun TeacherPanel(
    controller: TeacherController,
    selectedPart: Int?,
    external: ((Int) -> String?)?,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ui by controller.ui.collectAsState()
    val cfg by controller.settings.config.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var bubble by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(0) }
    var pageText by remember { mutableStateOf("") }
    var reshow by remember { mutableStateOf(0) }
    val state = if (cfg.muted) AvatarState.MUTED else ui.avatar

    // every new message: the rectangle appears and shows it in pages of at most two lines; older pages are replaced by newer ones
    LaunchedEffect(ui.seq, reshow) {
        val pages = teacherPages(ui.lastText)
        if (pages.isEmpty()) return@LaunchedEffect
        bubble = true
        pages.forEachIndexed { i, page ->
            pageText = page; shown = 0
            for (c in 1..page.length) { shown = c; delay(26) }
            if (i < pages.lastIndex) delay(teacherHoldMs(page))
        }
        delay(20000)
        bubble = false
    }

    Column(modifier.padding(8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = CircleShape, color = Color(0xF2FFFFFF), shadowElevation = 6.dp,
                    modifier = Modifier.clickable {
                        menu = !menu
                        if (ui.lastText.isNotBlank() && !bubble) reshow++
                    },
                ) { Box(Modifier.padding(3.dp)) { TeacherAvatar(state, ui.speaking, 54.dp) } }
                // small button under the teacher: removes the speech text
                if (bubble) Surface(Modifier.padding(top = 4.dp).size(26.dp).clickable { bubble = false }, shape = CircleShape, color = Color(0xE6FFFFFF), shadowElevation = 3.dp) {
                    Icon(Icons.Filled.Close, "پاک کردن متن", Modifier.padding(5.dp), tint = Color(0xFF616161))
                }
            }
            AnimatedVisibility(
                visible = bubble && pageText.isNotBlank(),
                enter = fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.7f, transformOrigin = TransformOrigin(0f, 0f)),
                exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.8f, transformOrigin = TransformOrigin(0f, 0f)),
            ) {
                val pulse = rememberInfiniteTransition(label = "bubble")
                val glow by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "glow")
                Surface(
                    modifier = Modifier.padding(start = 8.dp).width(260.dp),
                    shape = RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp),
                    color = Color(0xF7FFFFFF), shadowElevation = 6.dp,
                    border = androidx.compose.foundation.BorderStroke(if (ui.speaking) 2.dp else 1.dp, avatarColor(state).copy(alpha = if (ui.speaking) glow else 0.5f)),
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Column(Modifier.padding(10.dp)) {
                            Text(pageText.take(shown.coerceAtMost(pageText.length)), fontSize = 13.sp, lineHeight = 20.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = TextAlign.Start)
                        }
                    }
                }
            }
        }
        if (menu) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(Modifier.padding(top = 6.dp).width(310.dp), shape = RoundedCornerShape(14.dp), color = Color(0xF2FFFFFF), shadowElevation = 6.dp) {
                Column(Modifier.padding(6.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (cfg.muted) AvatarState.MUTED.fa else state.fa, fontSize = 11.sp, color = avatarColor(state), modifier = Modifier.padding(horizontal = 6.dp))
                        IconButton({ controller.stopSpeaking(); bubble = false }, Modifier.size(34.dp)) { Icon(Icons.Filled.Stop, "توقف گفتار", tint = if (ui.speaking) Color(0xFFD32F2F) else Color.Gray) }
                        IconButton({ controller.request(HelpKind.REPEAT) }, Modifier.size(34.dp)) { Icon(Icons.Filled.Replay, "تکرار توضیح") }
                        IconButton({ details = true }, Modifier.size(34.dp), enabled = ui.diagnoses.isNotEmpty()) { Icon(Icons.Filled.Info, "جزئیات خطا") }
                        IconButton({ controller.request(if (cfg.muted) HelpKind.UNMUTE else HelpKind.MUTE) }, Modifier.size(34.dp)) {
                            Icon(if (cfg.muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, "سکوت")
                        }
                        IconButton(onSettings, Modifier.size(34.dp)) { Icon(Icons.Filled.Settings, "تنظیمات استاد") }
                        IconButton({ menu = false }, Modifier.size(34.dp)) { Icon(Icons.Filled.ExpandLess, "جمع کردن") }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        QUICK.forEach { (label, kind) ->
                            AssistChip(onClick = { controller.request(kind, selectedPart, external) }, label = { Text(label, fontSize = 11.sp) })
                        }
                    }
                }
            }
        }
    }

    if (details) DiagnosisDialog(ui.diagnoses.firstOrNull(), onSolution = { controller.request(HelpKind.SOLUTION, selectedPart, external) }) { details = false }
}

@Composable
private fun DiagnosisDialog(d: Diagnosis?, onSolution: () -> Unit, onClose: () -> Unit) {
    if (d == null) return
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(d.title, fontSize = 16.sp) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("محل احتمالی: ${d.location}", fontSize = 13.sp)
                    d.partTitle?.let { Text("قطعه: $it" + (d.terminal?.let { t -> " ، ترمینال $t" } ?: ""), fontSize = 13.sp) }
                    Text("علت احتمالی: ${d.cause}", fontSize = 13.sp)
                    Text("میزان اطمینان: ${(d.confidence * 100).toInt()}٪", fontSize = 13.sp)
                    Divider()
                    Text("شواهد:", fontSize = 13.sp)
                    d.evidence.forEach { Text("• $it", fontSize = 12.sp) }
                    Divider()
                    Text("راهکار پیشنهادی (در صورت تمایل ببین): ${d.fix}", fontSize = 12.sp)
                    Text(d.lesson, fontSize = 12.sp, color = Color(0xFF455A64))
                }
            },
            confirmButton = { TextButton({ onSolution(); onClose() }) { Text("راه‌حل را بگو") } },
            dismissButton = { TextButton(onClose) { Text("بستن") } },
        )
    }
}

@Composable
fun TeacherSettingsDialog(runtime: TeacherRuntime, controller: TeacherController?, onClose: () -> Unit) {
    val cfg by runtime.settings.config.collectAsState()
    val ui = controller?.ui?.collectAsState()?.value
    var confirmClear by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    var importMsg by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val f = runtime.models.importModel(uri)
            importMsg = if (f != null) "مدل ${f.name} نصب شد" else "فایل نصب نشد (باید .gguf باشد)"
            refresh++
        }
    }

    fun upd(f: (TeacherConfig) -> TeacherConfig) = runtime.settings.update(f)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("استاد هوشمند") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    @Composable fun sw(label: String, v: Boolean, set: (Boolean) -> Unit) =
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, Modifier.weight(1f), fontSize = 14.sp); Switch(v, set)
                        }
                    sw("فعال‌سازی استاد", cfg.enabled) { b -> upd { it.copy(enabled = b) } }
                    sw("نظر خودکار استاد", cfg.autoSpeech) { b -> upd { it.copy(autoSpeech = b) } }
                    sw("خواندن با صدا (آزمایشی؛ به صدای فارسی گوشی نیاز دارد)", cfg.voiceOn) { b -> upd { it.copy(voiceOn = b) } }
                    sw("حالت سکوت", cfg.muted) { b -> upd { it.copy(muted = b) } }
                    Text("سرعت صدا: ${"%.2f".format(cfg.rate)}", fontSize = 13.sp)
                    Slider(cfg.rate, { v -> upd { it.copy(rate = v) } }, valueRange = 0.5f..1.6f)
                    Text("بلندی صدا: ${(cfg.volume * 100).toInt()}٪", fontSize = 13.sp)
                    Slider(cfg.volume, { v -> upd { it.copy(volume = v) } }, valueRange = 0f..1f)
                    Text("سطح توضیحات", fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DetailPref.values().forEach { d ->
                            FilterChip(cfg.detail == d, { upd { it.copy(detail = d) } }, { Text(d.fa, fontSize = 11.sp) })
                        }
                    }
                    Text("میزان مداخلهٔ استاد", fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Intervention.values().forEach { d ->
                            FilterChip(cfg.intervention == d, { upd { it.copy(intervention = d) } }, { Text(d.fa, fontSize = 11.sp) })
                        }
                    }
                    Text("حالت پردازش", fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        EngineMode.values().forEach { d ->
                            FilterChip(cfg.mode == d, { upd { it.copy(mode = d) } }, { Text(d.fa, fontSize = 11.sp) })
                        }
                    }
                    if (runtime.models.lowMemory) Text("حافظهٔ این گوشی کم است؛ حالت سبک پیشنهاد می‌شود.", fontSize = 11.sp, color = Color(0xFFB26A00))
                    ui?.let {
                        Text("حالت هوشمند: ${if (it.smartReady) "آماده" else "غیرفعال"} — ${it.smartNote}", fontSize = 11.sp, color = Color(0xFF455A64))
                    }
                    Divider()
                    key(refresh) {
                        Text("مدل‌های زبانی آفلاین (.gguf)", fontSize = 13.sp)
                        val models = runtime.models.models()
                        if (models.isEmpty()) Text("مدلی نصب نیست. استاد در حالت سبک (قانون‌محور) کار می‌کند.", fontSize = 11.sp, color = Color(0xFF455A64))
                        models.forEach { f ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${f.name} (${f.length() / (1024 * 1024)} مگابایت)", Modifier.weight(1f), fontSize = 12.sp)
                                IconButton({ runtime.models.delete(f); refresh++ }) { Icon(Icons.Filled.Close, "حذف مدل") }
                            }
                        }
                        TextButton({ picker.launch(arrayOf("*/*")) }) { Text("نصب فایل مدل از حافظه") }
                        importMsg?.let { Text(it, fontSize = 11.sp) }
                    }
                    Divider()
                    TextButton({ confirmClear = true }) { Text("پاک‌سازی حافظهٔ آموزشی", color = Color(0xFFD32F2F)) }
                }
            },
            confirmButton = { TextButton(onClose) { Text("بستن") } },
        )
        if (confirmClear) AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("پاک‌سازی حافظه؟") },
            text = { Text("سابقهٔ آموزشی شما (خطاهای پرتکرار، سطح، دروس انجام‌شده) برای همیشه پاک می‌شود.") },
            confirmButton = { TextButton({ if (controller != null) controller.clearMemory() else runtime.memory.clear(); confirmClear = false }) { Text("پاک کن") } },
            dismissButton = { TextButton({ confirmClear = false }) { Text("انصراف") } },
        )
    }
}

/** Pulse value 0..1 for highlights; read it only inside the draw lambda so the whole screen does not recompose. */
@Composable
fun rememberHighlightPulse(active: Boolean): androidx.compose.runtime.State<Float> {
    if (!active) return remember { mutableStateOf(0f) }
    val t = rememberInfiniteTransition(label = "hl")
    return t.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "pulse")
}

/**
 * Draws the teacher's highlights. Call it INSIDE the mm->canvas transform of the cabinet canvas
 * (units are mm * [u]). It only draws; it never touches the cabinet.
 */
fun DrawScope.drawTeacherHighlights(cab: Cabinet, paths: List<List<P>?>, list: List<ActiveHighlight>, pulse: Float, u: Int) {
    if (list.isEmpty()) return
    val gold = Color(0xFFFFC400)
    val ring = Color(0xFFFF6D00)
    val k = u.toFloat()
    val wob = 0.5f + 0.5f * sin(pulse * 2f * PI.toFloat())
    for (h in list) {
        when (val t = h.target) {
            is HighlightTarget.Part -> {
                val i = cab.item(t.id) ?: continue
                val pad = 6f * k
                drawRect(gold.copy(alpha = 0.15f + 0.2f * wob), Offset(i.x * k - pad, i.y * k - pad), Size(i.w * k + 2 * pad, i.h * k + 2 * pad))
                drawRect(ring, Offset(i.x * k - pad, i.y * k - pad), Size(i.w * k + 2 * pad, i.h * k + 2 * pad), style = Stroke(2.5f * k))
                if (h.arrow) arrowAt(Offset((i.x + i.w / 2f) * k, i.y * k - pad), k, wob, ring)
            }
            is HighlightTarget.Terminal -> {
                val p = cab.point(t.id, t.name) ?: continue
                val c = Offset(p.x * k, p.y * k)
                drawCircle(gold.copy(alpha = 0.35f), (7f + 5f * wob) * k, c)
                drawCircle(ring, (6f + 3f * wob) * k, c, style = Stroke(1.8f * k))
                if (h.arrow) arrowAt(Offset(c.x, c.y - 8f * k), k, wob, ring)
            }
            is HighlightTarget.Wire -> {
                val links = cab.allWires()
                val n = links.indexOfFirst {
                    (it.a == t.a && it.at == t.at && it.b == t.b && it.bt == t.bt) || (it.a == t.b && it.at == t.bt && it.b == t.a && it.bt == t.at)
                }
                val pts = (if (n >= 0) paths.getOrNull(n) else null)
                    ?: listOfNotNull(cab.point(t.a, t.at), cab.point(t.b, t.bt))
                if (pts.size < 2) continue
                val path = Path().apply {
                    moveTo(pts[0].x * k, pts[0].y * k)
                    for (j in 1 until pts.size) lineTo(pts[j].x * k, pts[j].y * k)
                }
                drawPath(path, gold.copy(alpha = 0.45f + 0.3f * wob), style = Stroke(6f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, ring, style = Stroke(1.6f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (h.arrow) {
                    val m = pts[pts.size / 2]
                    arrowAt(Offset(m.x * k, m.y * k - 8f * k), k, wob, ring)
                }
            }
        }
    }
}

/** A small bouncing arrow whose tip points down at [tip]. */
private fun DrawScope.arrowAt(tip: Offset, k: Float, wob: Float, color: Color) {
    val dy = -4f * k * wob
    val a = Path().apply {
        moveTo(tip.x, tip.y + dy)
        lineTo(tip.x - 5f * k, tip.y + dy - 9f * k)
        lineTo(tip.x + 5f * k, tip.y + dy - 9f * k)
        close()
    }
    drawPath(a, color)
    drawLine(color, Offset(tip.x, tip.y + dy - 9f * k), Offset(tip.x, tip.y + dy - 18f * k), 2.5f * k, StrokeCap.Round)
}
