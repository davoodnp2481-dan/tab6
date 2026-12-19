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
    Column(
        Modifier.fillMaxSize().background(Color(0xFFF2F5F8)).systemBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().weight(1.5f).background(Color.Black, RoundedCornerShape(22.dp)).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(R.drawable.logo_app), null, Modifier.weight(1f, fill = false).aspectRatio(1f))
            Text(AppInfo.NAME, color = Color(0xFFFFC107), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("آزمایشگاه آموزشی برق", color = Color(0xFFD5E6F2), fontSize = 14.sp)
        }
        HomeCard(Icons.Filled.Dashboard, "کارگاه برق", "تابلو برق یا میز کار", Color(0xFF6A4C93), Modifier.weight(1f)) { showCabinet = true }
        HomeCard(Icons.Filled.School, "پروژه‌های کارگاهی", "آموزش و ارزیابی روی میز کار", Color(0xFFB23A48), Modifier.weight(1f)) { showLessons = true }
        HomeCard(Icons.Filled.Add, "طراحی و شبیه‌سازی", "ساخت مدار فرمان و قدرت", Color(0xFFE67E00), Modifier.weight(1f)) { showNew = true }
        HomeCard(Icons.Filled.Description, "پروژه‌های آموزشی", "مدارهای آمادهٔ راه‌اندازی موتور", Color(0xFF135D8C), Modifier.weight(1f)) { showSamples = true }
        HomeCard(Icons.Filled.FolderOpen, "باز کردن پروژه", if (recents.isEmpty()) "ادامهٔ کار ذخیره‌شده" else "ادامهٔ کار ذخیره‌شده و پروژه‌های اخیر", Color(0xFF546E7A), Modifier.weight(1f)) {
            if (recents.isEmpty()) onOpen() else showOpen = true
        }
        HomeCard(Icons.Filled.Info, "راهنمایی", "معرفی ساده‌ی همه‌ی بخش‌ها و روش کار با آن‌ها", Color(0xFF2E7D32), Modifier.weight(1f)) { showParts = true }
        TextButton({ showAbout = true }, Modifier.fillMaxWidth()) { Text("درباره برنامه") }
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
private fun HomeCard(icon: ImageVector, title: String, desc: String, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(onClick, modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1C2B36), maxLines = 1)
                Text(desc, fontSize = 12.sp, color = Color(0xFF607D8B), maxLines = 1)
            }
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
