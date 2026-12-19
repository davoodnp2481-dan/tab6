package com.industrial.simulator.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.industrial.simulator.components.ComponentRegistry
import com.industrial.simulator.editor.*
import com.industrial.simulator.model.Component
import com.industrial.simulator.model.DesignMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    vm: EditorViewModel,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
    onOpen: () -> Unit,
    onNew: () -> Unit,
) {
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var menu by remember { mutableStateOf(false) }
    var showPalette by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var editId by remember { mutableStateOf<String?>(null) }
    val simActive = state.simMode != SimMode.OFF
    val realistic = state.project.mode == DesignMode.REALISTIC
    var showSamples by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            // Fixed left-to-right bar: left arrow = undo, right arrow = redo. No title / menu icon (system Back returns to the start page).
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            TopAppBar(
                title = {},
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Navy, titleContentColor = Color.White,
                    actionIconContentColor = Color.White, navigationIconContentColor = Color.White),
                actions = {
                    IconButton(onClick = vm::undo, modifier = Modifier.size(40.dp), enabled = state.canUndo && !simActive) { Icon(Icons.Filled.Undo, "Undo") }
                    IconButton(onClick = vm::redo, modifier = Modifier.size(40.dp), enabled = state.canRedo && !simActive) { Icon(Icons.Filled.Redo, "Redo") }
                    IconButton(onClick = vm::runSimulation, modifier = Modifier.size(40.dp), enabled = state.simMode != SimMode.RUNNING) {
                        Icon(Icons.Filled.PlayArrow, "Run", tint = Color(0xFF66BB6A))
                    }
                    IconButton(onClick = vm::pauseSimulation, modifier = Modifier.size(40.dp), enabled = state.simMode == SimMode.RUNNING) { Icon(Icons.Filled.Pause, "Pause") }
                    IconButton(onClick = vm::stopSimulation, modifier = Modifier.size(40.dp), enabled = simActive) { Icon(Icons.Filled.Stop, "Stop", tint = Color(0xFFEF5350)) }
                    Box {
                        IconButton({ menu = true }, Modifier.size(40.dp)) { Icon(Icons.Filled.MoreVert, "بیشتر") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("پروژه‌های نمونه") }, { menu = false; showSamples = true })
                            DropdownMenuItem({ Text("ریست شبیه‌سازی") }, { menu = false; vm.resetSimulation() })
                            DropdownMenuItem({ Text("پروژه جدید") }, { menu = false; onNew() })
                            DropdownMenuItem({ Text("باز کردن پروژه") }, { menu = false; onOpen() })
                            DropdownMenuItem({ Text("ذخیره پروژه") }, { menu = false; onSave() })
                            DropdownMenuItem({ Text("ذخیره با نام") }, { menu = false; onSaveAs() })
                            DropdownMenuItem({ Text("کتابخانه قطعات") }, { menu = false; if (showPalette) vm.disarm(); showPalette = !showPalette })
                            DropdownMenuItem({ Text("درباره برنامه") }, { menu = false; showAbout = true })
                        }
                    }
                },
            )
            }
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(NavyDark).navigationBarsPadding()
                    .horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (simActive) {
                    Text(
                        if (state.simMode == SimMode.PAUSED) "⏸ متوقف — برای ادامه ▶ را بزنید"
                        else "▶ اجرا — شستی: لمس و نگه‌داشتن | سلکتور و رله حرارتی: یک لمس = تغییر وضعیت",
                        color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(12.dp),
                    )
                } else {
                    ToolBtn(Icons.Filled.TouchApp, "انتخاب", state.placeType == null) { vm.disarm() }
                    ToolBtn(Icons.Filled.Widgets, "قطعه", showPalette) { if (showPalette) vm.disarm(); showPalette = !showPalette }
                    ToolBtn(Icons.Filled.DoneAll, "چندتایی", state.multiSelect) { vm.toggleMultiSelect() }
                    ToolBtn(Icons.Filled.RotateRight, "چرخش", false) { vm.rotateSelection() }
                    ToolBtn(Icons.Filled.ContentCopy, "کپی", false) { vm.duplicateSelection() }
                    ToolBtn(Icons.Filled.Delete, "حذف", false) { vm.deleteSelection() }
                    ToolBtn(Icons.Filled.CenterFocusStrong, "Fit", false) { vm.fitToScreen() }
                }
            }
        },
    ) { pad ->
        Row(Modifier.padding(pad).fillMaxSize()) {
        if (showPalette && !simActive) SidePalette(state.placeType, realistic, vm::selectPlaceType) { showPalette = false; vm.disarm() }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            EditorCanvas(vm, state)

            val hint = when {
                simActive -> null
                state.wireStart != null -> "سیم‌کشی: ترمینال مقصد را لمس کنید (لمس فضای خالی = لغو)"
                state.placeType != null -> "قطعه فعال: " + (ComponentRegistry.get(state.placeType!!)?.title ?: "") +
                    " — فضای خالی را لمس کنید"
                else -> null
            }
            if (hint != null) Text(
                hint, color = Color.White, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    .background(Color(0xFF1F3A4D), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
            )

            val warnings = state.sim?.faults?.filter { !it.fatal }.orEmpty()
            if (warnings.isNotEmpty()) Column(
                Modifier.align(Alignment.TopStart).padding(8.dp)
                    .background(Color(0xFFFFF3CD), RoundedCornerShape(8.dp)).padding(8.dp)
            ) { warnings.forEach { Text(it.message, fontSize = 12.sp, color = Color(0xFF7A5A00)) } }

            val sel = if (!simActive && state.selected.size == 1)
                state.project.components.firstOrNull { it.id == state.selected.first() } else null
            if (sel != null) PropertiesCard(
                sel, onEdit = { editId = sel.id }, onRotate = vm::rotateSelection, onDelete = vm::deleteSelection,
                modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
            )
        }
        }
    }

    if (state.modeLoading) ModeLoadingOverlay()
    if (showAbout) AboutDialog { showAbout = false }
    if (showSamples) SampleDialog({ showSamples = false }) { vm.loadProject(it); showSamples = false }
    editId?.let { id ->
        val c = state.project.components.firstOrNull { it.id == id }
        if (c == null) editId = null
        else EditDialog(c, realistic, { editId = null }) { ref, props -> vm.updateComponent(id, ref, props); editId = null }
    }
}

/** Selection menu: only edit, rotate and delete. */
@Composable
private fun PropertiesCard(c: Component, onEdit: () -> Unit, onRotate: () -> Unit, onDelete: () -> Unit, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(28.dp), shadowElevation = 8.dp, color = Color.White) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onEdit) { Icon(Icons.Filled.Edit, "ویرایش", tint = Navy) }
            IconButton(onRotate) { Icon(Icons.Filled.RotateRight, "چرخش", tint = Navy) }
            IconButton(onDelete) { Icon(Icons.Filled.Delete, "حذف", tint = Color(0xFFC62828)) }
        }
    }
}

@Composable
private fun EditDialog(c: Component, realistic: Boolean, onDismiss: () -> Unit, onOk: (String, Map<String, String>) -> Unit) {
    val def = ComponentRegistry.get(c.type)
    var ref by remember(c.id) { mutableStateOf(c.reference) }
    // ordinary properties (the terminal-number entries "tn:..." are edited in their own section)
    var props by remember(c.id) { mutableStateOf(c.properties.filterKeys { !it.startsWith("tn:") }) }
    val terms = remember(c.id) { if (def == null || def.bus) emptyList() else def.terminals.map { it.name } }
    fun defaultText(t: String) = if (realistic && hasPicLabels(c.type)) defaultTerminalText(c.type, t) else t
    var tn by remember(c.id) { mutableStateOf(terms.associateWith { c.properties["tn:$it"] ?: defaultText(it) }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(def?.title ?: c.type) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(ref, { ref = it }, label = { Text("شناسه (Reference)") }, singleLine = true)
                props.forEach { (k, v) ->
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(v, { nv -> props = props + (k to nv) }, label = { Text(k) }, singleLine = true)
                }
                if (def?.sharesReference == true)
                    Text("شناسه کنتاکت باید با شناسه بوبین (مثلاً K1) یکسان باشد.", fontSize = 12.sp, color = Color.Gray)
                if (terms.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text("شماره ترمینال‌ها", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text("فقط نوشته‌ی روی ترمینال عوض می‌شود؛ عملکرد قطعه تغییری نمی‌کند.", fontSize = 12.sp, color = Color.Gray)
                    terms.forEach { t ->
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(tn[t] ?: t, { nv -> tn = tn + (t to nv.take(8)) },
                            label = { Text("ترمینال $t") }, singleLine = true)
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                val merged = HashMap(props)
                terms.forEach { t ->
                    val v = (tn[t] ?: "").trim()
                    if (v.isNotEmpty() && v != defaultText(t)) merged["tn:$t"] = v
                }
                onOk(ref, merged)
            }) { Text("تأیید") }
        },
        dismissButton = { TextButton(onDismiss) { Text("انصراف") } },
    )
}

@Composable
private fun ToolBtn(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.padding(2.dp)
            .background(if (active) Color(0x55FFC107) else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (active) Amber else Color.White, modifier = Modifier.size(24.dp))
        Text(label, color = Color.White, fontSize = 10.sp)
    }
}

/** Side tool strip: stays next to the canvas (the canvas shrinks instead of being covered). */
@Composable
private fun SidePalette(armed: String?, realistic: Boolean, onPick: (String) -> Unit, onClose: () -> Unit) {
    val groups = ComponentRegistry.all().filter { !it.hidden }.groupBy { it.category }
    Column(Modifier.width(112.dp).fillMaxHeight().shadow(6.dp).background(Color(0xFFEFF3F6))) {
        Row(Modifier.fillMaxWidth().background(Navy).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("قطعات", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            IconButton(onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Close, "بستن", tint = Color.White) }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            groups.forEach { (cat, defs) ->
                item { Text(cat.title, fontSize = 11.sp, color = Navy, modifier = Modifier.padding(8.dp, 10.dp, 8.dp, 2.dp)) }
                defs.forEach { d ->
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)
                                .background(if (d.type == armed) Color(0x66FFC107) else Color.White, RoundedCornerShape(8.dp))
                                .clickable { onPick(d.type) }.padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            // the motor pictures are taller than the symbol: bigger preview box, fitted and clipped so the name stays below
                            val pic = realistic && RealisticAssets.hasImages && (d.type == "motor1" || d.type == "motor3")
                            Canvas(Modifier.size(if (pic) 66.dp else 54.dp).clipToBounds()) {
                                val half = if (pic) 74f else maxOf(d.halfW, d.halfH)
                                val cy = if (pic) 14f else 0f
                                val s = size.minDimension / (half * 2f + 8f)
                                withTransform({
                                    translate(size.width / 2, size.height / 2 - cy * s); scale(s, s, Offset.Zero)
                                }) { if (realistic) drawRealistic(d, false, false) else drawOps(d.symbol, Color(0xFF263238), 1.4f) }
                            }
                            Text(d.title, fontSize = 10.sp, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

/** Shown while the display switches between IEC and animated. */
@Composable
private fun ModeLoadingOverlay() {
    Box(
        Modifier.fillMaxSize().background(Color(0xF00A1F4D))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Color(0xFFFFC107), strokeWidth = 4.dp)
            Spacer(Modifier.height(16.dp))
            Text("در حال تغییر نمایش…", color = Color.White, fontSize = 16.sp)
        }
    }
}
