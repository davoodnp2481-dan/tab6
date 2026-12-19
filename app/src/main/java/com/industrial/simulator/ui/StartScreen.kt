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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

    LazyColumn(
        Modifier.fillMaxSize().background(Color(0xFFF2F5F8)),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.linearGradient(listOf(Color(0xFF135D8C), Color(0xFF0B3550))), RoundedCornerShape(24.dp))
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource(R.drawable.logo), null, Modifier.size(72.dp))
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(AppInfo.NAME, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("آزمایشگاه آموزشی تابلوهای برق صنعتی", color = Color(0xFFD5E6F2), fontSize = 14.sp)
                }
            }
        }
        item { HomeCard(Icons.Filled.Dashboard, "کارگاه برق", "تابلو برق یا میز کار", Color(0xFF6A4C93)) { showCabinet = true } }
        item { HomeCard(Icons.Filled.School, "پروژه‌های کارگاهی", "آموزش و ارزیابی روی میز کار", Color(0xFFB23A48)) { showLessons = true } }
        item { HomeCard(Icons.Filled.Add, "طراحی و شبیه‌سازی", "ساخت مدار فرمان و قدرت", Color(0xFFE67E00)) { showNew = true } }
        item { HomeCard(Icons.Filled.Description, "پروژه‌های آموزشی", "مدارهای آمادهٔ راه‌اندازی موتور", Color(0xFF135D8C)) { showSamples = true } }
        item { HomeCard(Icons.Filled.FolderOpen, "باز کردن پروژه", "ادامهٔ کار ذخیره‌شده", Color(0xFF546E7A), onOpen) }
        if (recents.isNotEmpty()) {
            item { Text("پروژه‌های اخیر", fontWeight = FontWeight.Bold, color = Color(0xFF37474F)) }
            items(recents) { r -> HomeCard(Icons.Filled.Description, r.name, com.industrial.simulator.project.describeLocation(r.uri), Color(0xFF78909C)) { onOpenRecent(r) } }
        }
        item { HomeCard(Icons.Filled.Info, "راهنمایی", "معرفی ساده‌ی همه‌ی بخش‌ها و روش کار با آن‌ها", Color(0xFF2E7D32)) { showParts = true } }
        item { TextButton({ showAbout = true }, Modifier.fillMaxWidth()) { Text("درباره برنامه") } }
    }

    if (showNew) NewProjectDialog({ showNew = false }) { n, m -> showNew = false; onNew(n, m) }
    if (showAbout) AboutDialog { showAbout = false }
    if (showSamples) SampleDialog({ showSamples = false }) { showSamples = false; onSample(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeCard(icon: ImageVector, title: String, desc: String, tint: Color, onClick: () -> Unit) {
    Card(onClick, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1C2B36))
                Text(desc, fontSize = 13.sp, color = Color(0xFF607D8B))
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
