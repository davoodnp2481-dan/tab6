package com.industrial.simulator.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import com.industrial.simulator.R
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.industrial.simulator.model.DesignMode
import com.industrial.simulator.project.Recent

@Composable
fun StartScreen(
    recents: List<Recent>,
    onNew: (String, DesignMode) -> Unit,
    onOpen: () -> Unit,
    onOpenRecent: (Recent) -> Unit,
    onSample: (com.industrial.simulator.model.Project) -> Unit,
) {
    var showNew by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showSamples by remember { mutableStateOf(false) }
    var showParts by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    var showCabinet by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (showCabinet) {
        androidx.activity.compose.BackHandler { showCabinet = false }
        com.industrial.simulator.cabinet.WorkshopScreen { showCabinet = false }
        return
    }

    var showLessons by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (showLessons) {
        androidx.activity.compose.BackHandler { showLessons = false }
        com.industrial.simulator.cabinet.LessonsScreen { showLessons = false }
        return
    }

    if (showParts) {
        androidx.activity.compose.BackHandler { showParts = false }
        HelpScreen(onBack = { showParts = false }, onOpenWorkshop = { showParts = false; showCabinet = true })
        return
    }

    var showOpen by remember { mutableStateOf(false) }
    val gold = Color(0xFFF2C46B)
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl,
    ) {
        Box(Modifier.fillMaxSize().background(Color(0xFF0B0A08))) {
            Image(painterResource(R.drawable.bg_start), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Column(
                Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.fillMaxWidth().weight(1.25f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Image(painterResource(R.drawable.logo_gold), null, Modifier.weight(1f, fill = false).aspectRatio(1f))
                    Text(AppInfo.NAME, color = gold, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text("آزمایشگاه آموزشی تابلوهای برق صنعتی", color = Color(0xFFE8D9B5), fontSize = 14.sp)
                }
                HomeCard(R.drawable.home_cabinet, "کارگاه برق", "تابلو برق یا میز کار", Color(0xFFFFB300), Modifier.weight(1f)) { showCabinet = true }
                HomeCard(R.drawable.home_lessons, "پروژه‌های کارگاهی", "آموزش و ارزیابی روی میز کار", Color(0xFFE5484D), Modifier.weight(1f)) { showLessons = true }
                HomeCard(R.drawable.home_design, "طراحی و شبیه‌سازی", "ساخت مدار فرمان و قدرت", Color(0xFFFF8A00), Modifier.weight(1f)) { showNew = true }
                HomeCard(R.drawable.home_samples, "پروژه‌های آموزشی", "مدارهای آمادهٔ راه‌اندازی موتور", Color(0xFF1FB5A5), Modifier.weight(1f)) { showSamples = true }
                HomeCard(R.drawable.home_open, "باز کردن پروژه", if (recents.isEmpty()) "ادامهٔ کار ذخیره‌شده" else "ادامهٔ کار ذخیره‌شده و پروژه‌های اخیر", Color(0xFF9B5CF6), Modifier.weight(1f)) {
                    if (recents.isEmpty()) onOpen() else showOpen = true
                }
                HomeCard(R.drawable.home_help, "راهنمایی", "معرفی ساده‌ی همه‌ی بخش‌ها و روش کار با آن‌ها", Color(0xFF5CB82E), Modifier.weight(1f)) { showParts = true }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    OutlinedButton(
                        { showAbout = true }, shape = CircleShape, border = BorderStroke(1.dp, gold.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0x66000000), contentColor = Color(0xFFF5F0E6)),
                    ) { Icon(Icons.Filled.Info, null, tint = gold, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("درباره برنامه") }
                }
            }
        }
    }

    if (showOpen) AlertDialog(
        onDismissRequest = { showOpen = false },
        title = { Text("باز کردن پروژه") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("پروژه‌های اخیر", fontWeight = FontWeight.Bold, color = Color(0xFF37474F))
                recents.forEach { r ->
                    Column(Modifier.fillMaxWidth().clickable { showOpen = false; onOpenRecent(r) }.padding(vertical = 6.dp)) {
                        Text(r.name, fontWeight = FontWeight.Bold)
                        Text(com.industrial.simulator.project.describeLocation(r.uri), fontSize = 12.sp, color = Color(0xFF607D8B))
                    }
                }
            }
        },
        confirmButton = { TextButton({ showOpen = false; onOpen() }) { Text("انتخاب فایل از حافظه") } },
        dismissButton = { TextButton({ showOpen = false }) { Text("بستن") } },
    )
    if (showNew) NewProjectDialog({ showNew = false }) { n, m -> showNew = false; onNew(n, m) }
    if (showAbout) AboutDialog { showAbout = false }
    if (showSamples) SampleDialog({ showSamples = false }) { showSamples = false; onSample(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeCard(iconRes: Int, title: String, desc: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Card(
        onClick, modifier.fillMaxWidth(), shape = shape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, Brush.horizontalGradient(listOf(Color(0x33FFFFFF), accent))),
    ) {
        Row(
            Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xD9181510), Color(0xE62B2216)))).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(iconRes), null, Modifier.fillMaxHeight().aspectRatio(182f / 136f))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF7F2E8), maxLines = 1)
                Text(desc, fontSize = 12.sp, color = Color(0xFFC9BFA8), maxLines = 2)
            }
            Icon(Icons.Filled.KeyboardArrowLeft, null, tint = Color(0xFFF2C46B), modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
fun NewProjectDialog(onDismiss: () -> Unit, onCreate: (String, DesignMode) -> Unit) {
    var name by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(DesignMode.STANDARD) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("پروژه جدید") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("نام پروژه") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                Text("نمایش: Standard / IEC", fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton({ onCreate(name, mode) }) { Text("ایجاد") } },
        dismissButton = { TextButton(onDismiss) { Text("انصراف") } },
    )
}

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    var legal by remember { mutableStateOf(false) }
    if (legal) {
        AlertDialog(
            onDismissRequest = { legal = false },
            title = { Text("حریم خصوصی و شرایط استفاده", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("حریم خصوصی", fontWeight = FontWeight.Bold)
                    Text(AppInfo.PRIVACY, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("شرایط استفاده", fontWeight = FontWeight.Bold)
                    Text(AppInfo.TERMS, fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton({ legal = false }) { Text("بستن") } },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(AppInfo.NAME, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("نسخه ${AppInfo.VERSION}", textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text("طراحی و شبیه‌سازی مدارهای برق صنعتی", textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                Text("توسعه‌دهنده: ${AppInfo.DEVELOPER}", textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text("ایمیل: ${AppInfo.EMAIL}", textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                TextButton({ legal = true }) { Text("حریم خصوصی و شرایط استفاده") }
                Text(AppInfo.COPYRIGHT, textAlign = TextAlign.Center)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("بستن") } },
    )
}

@Composable
private fun PillButton(onClick: () -> Unit, icon: ImageVector, label: String, border: Color) {
    OutlinedButton(
        onClick, Modifier.fillMaxWidth().height(56.dp), shape = CircleShape,
        border = BorderStroke(1.5.dp, border),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0x44051030), contentColor = Color.White),
    ) {
        Icon(icon, null); Spacer(Modifier.width(10.dp)); Text(label, fontSize = 16.sp)
    }
}
