package com.industrial.simulator.cabinet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonsScreen(onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<Lesson?>(null) }
    val lesson = open
    if (lesson != null) {
        BackHandler { open = null }
        CabinetScreen(lesson, bench = true) { open = null }
        return
    }
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("cabinet", android.content.Context.MODE_PRIVATE)
    LazyColumn(
        Modifier.fillMaxSize().background(Color(0xFFF2F5F8)),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("پروژه‌های آموزشی", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        items(Lesson.values().toList()) { l ->
            Card({ open = l }, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(16.dp)) {
                    Text(l.title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(l.problem, fontSize = 13.sp, color = Color(0xFF607D8B))
                    // last assessment: competency
                    prefs.getString("report_${l.name}", null)?.let {
                        Text(it.lines().drop(1).take(1).joinToString(" | "), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
