package com.industrial.simulator.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.industrial.simulator.R
import com.industrial.simulator.cabinet.Kind
import com.industrial.simulator.components.ComponentRegistry

// ---------------------------------------------------------------- what a step can show

sealed interface HelpVisual

/** Mock of the home screen cards; [hl] is the highlighted card (0..6) or -1. */
class VHome(val hl: Int = -1) : HelpVisual
/** The two choices of the electrical workshop. */
class VChoose(val hl: Int = -1) : HelpVisual
/** A mock tool bar: "cab", "bench", "sim", "simlive", "edtop", "edbot", "edsim". */
class VBar(val kind: String, val hl: String? = null) : HelpVisual
/** A small mock menu / button row: "part", "wire", "props", "editmenu". */
class VMenu(val kind: String, val hl: Int = -1) : HelpVisual
/** The side library of the workshop. */
class VLibrary(val bench: Boolean = false, val hl: String? = null) : HelpVisual
class VScene(
    val view: Rect, val items: List<SItem>, val wires: List<SWire> = emptyList(), val bg: SBg? = null,
    val marks: List<SMark> = emptyList(), val rings: Set<String> = emptySet(), val callouts: List<SCallout> = emptyList(),
) : HelpVisual
class VParts(val parts: List<PartSpec>, val only: Set<String>? = null, val hl: Set<String> = emptySet()) : HelpVisual
class VColors : HelpVisual
class VGoodBad(val good: List<String>, val bad: List<String>) : HelpVisual
class VDialog(val title: String, val lines: List<String>, val buttons: List<String>, val hl: Int = -1) : HelpVisual
class VImage(val res: Int, val ratio: Float = 1.6f) : HelpVisual
class VStack(val items: List<HelpVisual>) : HelpVisual

/** A real part picture (workshop) or an IEC symbol (design editor) for [PartsRow]. */
class PartSpec(val kind: Kind? = null, val res: Int = 0, val symbol: String? = null, val stretch: Boolean = true)

// ---------------------------------------------------------------- helpers

/** A pulsing orange frame around whatever the step is talking about. */
@Composable
fun Modifier.helpRing(active: Boolean, shape: Shape = RoundedCornerShape(10.dp)): Modifier {
    if (!active) return this
    val t = rememberInfiniteTransition(label = "ring")
    val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "ringAlpha")
    return this.border(3.dp, HelpOrange.copy(alpha = a), shape)
}

private class Tool(val id: String, val icon: ImageVector, val label: String)

@Composable
private fun MockBar(tools: List<Tool>, hl: String?, bg: Color) {
    Row(Modifier.fillMaxWidth().background(bg, RoundedCornerShape(12.dp)).padding(horizontal = 4.dp, vertical = 6.dp)) {
        tools.forEach { t ->
            Column(
                Modifier.weight(1f).padding(horizontal = 1.dp).helpRing(hl == t.id).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(t.icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
                Text(t.label, color = Color.White, fontSize = 8.sp, lineHeight = 10.sp, maxLines = 2, textAlign = TextAlign.Center)
            }
        }
    }
}

private fun cabTools(bench: Boolean) = listOfNotNull(
    Tool("parts", Icons.Filled.Widgets, "قطعات"),
    if (bench) null else Tool("panel", Icons.Filled.Add, "تابلو"),
    Tool("save", Icons.Filled.Save, "ذخیره"),
    Tool("undo", Icons.Filled.Undo, "واگرد"),
    Tool("redo", Icons.Filled.Redo, "تکرار"),
    Tool("fit", Icons.Filled.Fullscreen, "نمای کامل"),
    Tool("settings", Icons.Filled.Settings, "تنظیمات"),
    Tool("photo", Icons.Filled.PhotoCamera, "عکس"),
)

@Composable
private fun SimBarMock(live: Boolean, hl: String?) {
    Row(
        Modifier.fillMaxWidth().background(if (live) Color(0xFF2E7D32) else HelpNavy, RoundedCornerShape(12.dp)).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            Triple("play", Icons.Filled.PlayArrow, "شروع شبیه‌سازی"),
            Triple("stop", Icons.Filled.Stop, "توقف"),
            Triple("reset", Icons.Filled.Refresh, "ریست کلیدها"),
        ).forEach { (id, icon, label) ->
            Column(Modifier.padding(horizontal = 2.dp).helpRing(hl == id).padding(horizontal = 6.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, tint = if (id == "play" && live) Color(0xFFB9F6CA) else if (id == "stop" && !live) Color(0xFFFF8A80) else Color.White)
                Text(label, color = Color.White, fontSize = 8.sp, maxLines = 1)
            }
        }
        Text(if (live) "● شبیه‌سازی روشن" else "■ حالت طراحی و سیم‌کشی", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp), textAlign = TextAlign.Center)
    }
}

@Composable
private fun BarVisual(kind: String, hl: String?) {
    when (kind) {
        "cab" -> MockBar(cabTools(false), hl, HelpNavy)
        "bench" -> MockBar(cabTools(true), hl, HelpNavy)
        "sim" -> SimBarMock(false, hl)
        "simlive" -> SimBarMock(true, hl)
        "edtop" -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            MockBar(listOf(
                Tool("undo", Icons.Filled.Undo, "Undo"), Tool("redo", Icons.Filled.Redo, "Redo"),
                Tool("run", Icons.Filled.PlayArrow, "Run"), Tool("pause", Icons.Filled.Pause, "Pause"),
                Tool("stop", Icons.Filled.Stop, "Stop"), Tool("more", Icons.Filled.MoreVert, "بیشتر"),
            ), hl, Navy)
        }
        "edbot" -> MockBar(listOf(
            Tool("select", Icons.Filled.TouchApp, "انتخاب"), Tool("part", Icons.Filled.Widgets, "قطعه"),
            Tool("multi", Icons.Filled.DoneAll, "چندتایی"), Tool("rotate", Icons.Filled.RotateRight, "چرخش"),
            Tool("copy", Icons.Filled.ContentCopy, "کپی"), Tool("delete", Icons.Filled.Delete, "حذف"),
            Tool("fit", Icons.Filled.CenterFocusStrong, "Fit"),
        ), hl, NavyDark)
        else -> Box(Modifier.fillMaxWidth().background(NavyDark, RoundedCornerShape(12.dp)).padding(12.dp)) {
            Text("▶ اجرا — شستی: لمس و نگه‌داشتن | سلکتور و رله حرارتی: یک لمس = تغییر وضعیت", color = Color.White, fontSize = 11.sp)
        }
    }
}

private class HomeRow(val icon: ImageVector, val title: String, val desc: String, val color: Color)

@Composable
private fun HomeVisual(hl: Int) {
    val rows = listOf(
        HomeRow(Icons.Filled.Dashboard, "کارگاه برق", "تابلو برق یا میز کار", Color(0xFF6A4C93)),
        HomeRow(Icons.Filled.School, "پروژه‌های کارگاهی", "آموزش و ارزیابی روی میز کار", Color(0xFFB23A48)),
        HomeRow(Icons.Filled.Add, "طراحی و شبیه‌سازی", "ساخت مدار فرمان و قدرت", Color(0xFFE67E00)),
        HomeRow(Icons.Filled.Description, "پروژه‌های آموزشی", "مدارهای آمادهٔ راه‌اندازی موتور", Color(0xFF135D8C)),
        HomeRow(Icons.Filled.FolderOpen, "باز کردن پروژه", "ادامهٔ کار ذخیره‌شده", Color(0xFF546E7A)),
        HomeRow(Icons.Filled.Description, "پروژه‌های اخیر", "هر پروژه‌ای که اخیراً باز کرده‌اید اینجا می‌آید", Color(0xFF78909C)),
        HomeRow(Icons.Filled.Info, "راهنمایی", "معرفی ساده‌ی همه‌ی بخش‌ها", Color(0xFF2E7D32)),
    )
    Column(Modifier.fillMaxWidth().background(Color(0xFFF2F5F8), RoundedCornerShape(12.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEachIndexed { i, r ->
            Row(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(10.dp)).helpRing(hl == i).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(r.icon, null, tint = r.color, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(r.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1C2B36))
                    Text(r.desc, fontSize = 10.sp, color = Color(0xFF607D8B))
                }
            }
        }
    }
}

@Composable
private fun ChooseVisual(hl: Int) {
    Row(Modifier.fillMaxWidth().background(Color(0xFFF2F5F8), RoundedCornerShape(12.dp)).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple("تابلو برق", R.drawable.cab_closed, 0), Triple("میز کار", R.drawable.cab_bench, 1)).forEach { (title, res, i) ->
            Column(Modifier.weight(1f).background(Color.White, RoundedCornerShape(10.dp)).helpRing(hl == i).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(res), title, Modifier.fillMaxWidth().height(110.dp), contentScale = ContentScale.Fit)
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MenuVisual(kind: String, hl: Int) {
    @Composable
    fun textRow(items: List<String>) {
        Row(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            items.forEachIndexed { i, t ->
                Text(t, color = Navy, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.helpRing(hl == i).padding(horizontal = 10.dp, vertical = 8.dp))
            }
        }
    }
    when (kind) {
        "part" -> textRow(listOf("چرخش", "ویرایش", "حذف"))
        "wire" -> textRow(listOf("حذف سیم", "قهوه‌ای", "مشکی", "خاکستری", "قرمز"))
        "props" -> Row(Modifier.background(Color.White, RoundedCornerShape(28.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
            listOf(Icons.Filled.Edit to Navy, Icons.Filled.RotateRight to Navy, Icons.Filled.Delete to Color(0xFFC62828)).forEachIndexed { i, (ic, c) ->
                Box(Modifier.padding(4.dp).helpRing(hl == i, CircleShape).padding(8.dp)) { Icon(ic, null, tint = c) }
            }
        }
        else -> Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(vertical = 4.dp)) {
            listOf("پروژه‌های نمونه", "ریست شبیه‌سازی", "پروژه جدید", "باز کردن پروژه", "ذخیره پروژه", "ذخیره با نام", "کتابخانه قطعات", "درباره برنامه").forEachIndexed { i, t ->
                Text(t, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().helpRing(hl == i, RoundedCornerShape(6.dp)).padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }
}

private class Tile(val id: String, val label: String, val res: Int)

@Composable
private fun LibraryVisual(bench: Boolean, hl: String?) {
    val groups = listOf(
        "ریل و داکت" to listOf(Tile("rail", "ریل DIN", R.drawable.cab_rail), Tile("duct", "داکت", R.drawable.cab_duct)),
        "حفاظت" to listOf(Tile("mcb1", "مینیاتوری ۱پل", R.drawable.cab_mcb1on), Tile("mcb3", "مینیاتوری ۳پل", R.drawable.cab_mcb3on), Tile("rcd", "محافظ جان", R.drawable.cab_rcdon)),
        "فرمان و قدرت" to listOf(Tile("contactor", "کنتاکتور", R.drawable.cab_contactor)),
        "شستی و چراغ سیگنال" to listOf(Tile("bstart", "شستی‌های استارت", R.drawable.cab_bxstart), Tile("bstop", "شستی‌های استپ", R.drawable.cab_bxstop)),
        (if (bench) "کلید و لامپ ساختمانی" else "بار و ابزار") to
            (if (bench) listOf(Tile("sw1", "کلید تک‌پل", R.drawable.cab_swa), Tile("bulb", "لامپ و سرپیچ", R.drawable.cab_bulb))
            else listOf(Tile("motor", "موتور سه‌فاز", R.drawable.motor_3ph), Tile("cap", "خازن", R.drawable.cab_cap))),
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.fillMaxWidth().height(270.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFEAF0F5))) {
            Image(painterResource(if (bench) R.drawable.cab_bench else R.drawable.cab_open), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.55f)
            Column(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(150.dp).background(Color(0xF2FFFFFF), RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))) {
                Row(Modifier.fillMaxWidth().background(HelpNavy).padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text("قطعات", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text("✕", color = Color.White, fontSize = 14.sp)
                }
                Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    groups.forEach { (name, tiles) ->
                        Text(name, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF455A64))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            tiles.forEach { t ->
                                Column(Modifier.weight(1f).background(Color(0xFFF2F5F8), RoundedCornerShape(8.dp)).helpRing(t.id in (hl ?: "").split(","), RoundedCornerShape(8.dp)).padding(3.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    Image(painterResource(t.res), t.label, Modifier.size(34.dp), contentScale = ContentScale.Fit)
                                    Text(t.label, fontSize = 7.sp, lineHeight = 8.sp, maxLines = 2, textAlign = TextAlign.Center)
                                }
                            }
                            // keep every row the same width
                            repeat(3 - tiles.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorsVisual() {
    val rows = listOf(
        Triple("brown", "فاز اول (L1)", "قهوه‌ای"), Triple("black", "فاز دوم (L2)", "مشکی"), Triple("grey", "فاز سوم (L3)", "طوسی"),
        Triple("blue", "نول (N)", "آبی"), Triple("pe", "ارت (PE)", "سبز و زرد"), Triple("red", "فرمان", "قرمز"), Triple("orange", "کنتاکت کمکی", "نارنجی"),
    )
    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { (c, what, name) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (edge, main, _) = helpInsulation(c)
                Box(Modifier.width(90.dp).height(12.dp).background(main, RoundedCornerShape(6.dp)).border(2.dp, edge, RoundedCornerShape(6.dp)))
                Spacer(Modifier.width(12.dp))
                Text("$what — $name", fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun GoodBadVisual(good: List<String>, bad: List<String>) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(good to true, bad to false).forEach { (lines, ok) ->
            val tint = if (ok) Color(0xFF2E7D32) else Color(0xFFC62828)
            Column(Modifier.fillMaxWidth().background(tint.copy(alpha = 0.08f), RoundedCornerShape(12.dp)).border(1.5.dp, tint.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Cancel, null, tint = tint, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (ok) "درست" else "نادرست", color = tint, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                lines.forEach { Text("• $it", fontSize = 13.sp, lineHeight = 20.sp) }
            }
        }
    }
}

@Composable
private fun DialogVisual(v: VDialog) {
    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).border(1.dp, Color(0xFFCFD8DC), RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(v.title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        v.lines.forEach { Text(it, fontSize = 13.sp, color = Color(0xFF455A64)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            v.buttons.forEachIndexed { i, b ->
                Text(b, color = Navy, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.helpRing(v.hl == i).padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
    }
}

/** Real parts (or IEC symbols) side by side with their real terminals named. */
@Composable
private fun PartsRowVisual(v: VParts) {
    var x = 0f
    val unitH = 100f
    val items = ArrayList<SItem>()
    val marks = ArrayList<SMark>()
    var top = 0f
    var bottom = unitH
    v.parts.forEachIndexed { i, p ->
        val item: SItem
        val names: List<String>
        if (p.symbol != null) {
            val d = ComponentRegistry.get(p.symbol) ?: return@forEachIndexed
            item = SItem("p$i", x, 0f, d.halfW * 2, d.halfH * 2, symbol = p.symbol)
            names = d.terminals.map { it.name }
            top = minOf(top, 0f); bottom = maxOf(bottom, d.halfH * 2)
        } else {
            val k = p.kind ?: return@forEachIndexed
            item = SItem("p$i", x, 0f, unitH * k.w / k.h, unitH, kind = k, res = p.res, stretch = p.stretch)
            names = k.terminals.map { it.first }
        }
        items.add(item)
        names.forEach { n ->
            if (v.only == null || n in v.only) {
                val on = n in v.hl
                marks.add(SMark("p$i", n, if (on) HelpOrange else Color(0xFF1565C0), n, big = on))
            }
        }
        x += item.w + 34f
    }
    SceneView(Rect(-14f, top - 24f, x - 20f, bottom + 24f), items, marks = marks)
}

@Composable
fun HelpVisualView(v: HelpVisual, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth()) {
        when (v) {
            is VHome -> HomeVisual(v.hl)
            is VChoose -> ChooseVisual(v.hl)
            is VBar -> BarVisual(v.kind, v.hl)
            is VMenu -> MenuVisual(v.kind, v.hl)
            is VLibrary -> LibraryVisual(v.bench, v.hl)
            is VScene -> SceneView(v.view, v.items, wires = v.wires, bg = v.bg, marks = v.marks, rings = v.rings, callouts = v.callouts)
            is VParts -> PartsRowVisual(v)
            is VColors -> ColorsVisual()
            is VGoodBad -> GoodBadVisual(v.good, v.bad)
            is VDialog -> DialogVisual(v)
            is VImage -> Image(painterResource(v.res), null, Modifier.fillMaxWidth().aspectRatio(v.ratio), contentScale = ContentScale.Fit)
            is VStack -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { v.items.forEach { HelpVisualView(it) } }
        }
    }
}
