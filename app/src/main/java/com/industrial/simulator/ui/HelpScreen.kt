package com.industrial.simulator.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val PREFS = "help_progress"

private fun Context.helpPrefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

/**
 * Interactive, step-by-step help. Index of topics -> topic -> steps (previous / next).
 * Progress (last step and "done" flag per topic) is kept in SharedPreferences.
 */
@Composable
fun HelpScreen(onBack: () -> Unit, onOpenWorkshop: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val topics = HelpContent.topics
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var openStep by rememberSaveable { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }

    fun lastOf(t: HelpTopic): Int = ctx.helpPrefs().getInt("last_" + t.id, 0).coerceIn(0, t.steps.size - 1)
    fun doneOf(t: HelpTopic): Boolean = ctx.helpPrefs().getBoolean("done_" + t.id, false)
    fun open(t: HelpTopic, step: Int) { openId = t.id; openStep = step.coerceIn(0, t.steps.size - 1) }
    fun save(t: HelpTopic, step: Int, done: Boolean = false) {
        val ed = ctx.helpPrefs().edit()
        ed.putInt("last_" + t.id, step)
        if (done) ed.putBoolean("done_" + t.id, true)
        ed.apply()
        refresh++
    }

    val topic = topics.firstOrNull { it.id == openId }
    BackHandler(enabled = topic != null) { openId = null }
    BackHandler(enabled = topic == null, onBack = onBack)

    Box(Modifier.fillMaxSize().background(Color(0xFFF2F5F8))) {
        if (topic == null) {
            // `refresh` is read so the index recomposes after progress changes
            key(refresh) {
                HelpIndex(
                    topics = topics, lastOf = ::lastOf, doneOf = ::doneOf,
                    onBack = onBack, onOpen = { t, s -> open(t, s) },
                )
            }
        } else {
            val step = openStep.coerceIn(0, topic.steps.size - 1)
            HelpTopicScreen(
                topic = topic, step = step,
                onStep = { s -> openStep = s; save(topic, s) },
                onIndex = { openId = null },
                onFinish = { save(topic, 0, done = true); openId = null },
                onOpenWorkshop = onOpenWorkshop,
            )
        }
    }
}

@Composable
private fun HelpIndex(
    topics: List<HelpTopic>, lastOf: (HelpTopic) -> Int, doneOf: (HelpTopic) -> Boolean,
    onBack: () -> Unit, onOpen: (HelpTopic, Int) -> Unit,
) {
    val doneCount = topics.count { doneOf(it) }
    val first = topics.firstOrNull { it.interactive }
    val next = topics.firstOrNull { !doneOf(it) } ?: topics.first()
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF2E7D32)).padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onBack) { Icon(Icons.Filled.ArrowForward, "بازگشت", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("راهنمای مدارستان", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("آموزش قدم‌به‌قدم، از صفر تا شبیه‌سازی", color = Color(0xFFDCEFDC), fontSize = 12.sp)
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "پیشرفت شما: ${fa(doneCount)} از ${fa(topics.size)} بخش",
                            fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        )
                        LinearProgressIndicator(
                            progress = { doneCount.toFloat() / topics.size },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = Color(0xFF2E7D32), trackColor = Color(0xFFE0E6EB),
                        )
                        Button(
                            onClick = { onOpen(next, if (doneOf(next)) 0 else lastOf(next)) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                        ) {
                            Text(if (doneCount == 0 && lastOf(next) == 0) "شروع آموزش" else "ادامه‌ی آموزش: " + next.title)
                        }
                    }
                }
            }
            if (first != null) item {
                Card(
                    Modifier.fillMaxWidth().clickable { onOpen(first, lastOf(first)) },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)),
                    border = BorderStroke(2.dp, HelpOrange),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(first.icon, null, tint = HelpOrange, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(first.title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(first.subtitle, fontSize = 13.sp, color = Color(0xFF555555), lineHeight = 20.sp)
                            Text(
                                "${fa(first.steps.size)} مرحله · همراه با تمرین عملی",
                                fontSize = 12.sp, color = HelpOrange, fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
            item { Text("همه‌ی بخش‌ها", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF455A64)) }
            items(topics.filter { !it.interactive }) { t ->
                val idx = topics.indexOf(t) + 1
                val last = lastOf(t)
                val done = doneOf(t)
                Card(
                    Modifier.fillMaxWidth().clickable { onOpen(t, if (done) 0 else last) },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(t.color.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(t.icon, null, tint = t.color, modifier = Modifier.size(26.dp)) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("${fa(idx)}. ${t.title}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(t.subtitle, fontSize = 12.sp, color = Color(0xFF607080), lineHeight = 18.sp)
                            val shown = if (done) t.steps.size else last
                            LinearProgressIndicator(
                                progress = { shown.toFloat() / t.steps.size },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                color = t.color, trackColor = Color(0xFFE0E6EB),
                            )
                            Text("${fa(t.steps.size)} مرحله", fontSize = 11.sp, color = Color(0xFF8A99A6))
                        }
                        if (done) {
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Filled.CheckCircle, "انجام شد", tint = Color(0xFF2E7D32))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun HelpTopicScreen(
    topic: HelpTopic, step: Int,
    onStep: (Int) -> Unit, onIndex: () -> Unit, onFinish: () -> Unit,
    onOpenWorkshop: (() -> Unit)?,
) {
    val n = topic.steps.size
    val st = topic.steps[step]
    val scroll = rememberScrollState()
    val chips = rememberScrollState()
    LaunchedEffect(topic.id, step) { scroll.scrollTo(0) }
    val isLast = step == n - 1

    Column(Modifier.fillMaxSize()) {
        // top bar
        Column(Modifier.fillMaxWidth().background(topic.color)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onIndex) { Icon(Icons.Filled.ArrowForward, "فهرست راهنما", tint = Color.White) }
                Text(
                    topic.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f), maxLines = 2,
                )
                Text("${fa(step + 1)} / ${fa(n)}", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(end = 12.dp))
            }
            LinearProgressIndicator(
                progress = { (step + 1).toFloat() / n },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                color = Color.White, trackColor = Color.White.copy(alpha = 0.3f),
            )
        }
        // step chips (jump to any step)
        Row(Modifier.fillMaxWidth().horizontalScroll(chips).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 0 until n) {
                val sel = i == step
                Box(
                    Modifier.size(32.dp).clip(CircleShape)
                        .background(if (sel) topic.color else if (i < step) topic.color.copy(alpha = 0.25f) else Color(0xFFDDE3E8))
                        .clickable { onStep(i) },
                    contentAlignment = Alignment.Center,
                ) { Text(fa(i + 1), fontSize = 12.sp, color = if (sel) Color.White else Color(0xFF37474F), fontWeight = FontWeight.Bold) }
            }
        }
        // content
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            key(topic.id, step) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(topic.color), contentAlignment = Alignment.Center) {
                        Text(fa(step + 1), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(st.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), lineHeight = 26.sp)
                }
                if (st.visual != null) {
                    Card(
                        Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                    ) { HelpVisualView(st.visual, Modifier.padding(8.dp)) }
                }
                Text(st.text, fontSize = 15.sp, lineHeight = 26.sp, textAlign = TextAlign.Start)
                if (st.bullets.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        st.bullets.forEach { b ->
                            Row {
                                Text("• ", fontSize = 15.sp, color = topic.color, fontWeight = FontWeight.Bold)
                                Text(b, fontSize = 14.sp, lineHeight = 24.sp, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
                st.cards.forEach { p -> PartCard(p, topic.color) }
                if (st.tip != null) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFF8E1))
                            .padding(10.dp),
                    ) {
                        Text("💡 ", fontSize = 15.sp)
                        Text(st.tip, fontSize = 13.sp, lineHeight = 22.sp, color = Color(0xFF5D4037), modifier = Modifier.weight(1f))
                    }
                }
                if (topic.interactive) {
                    Text(
                        "برنامه به‌صورت خودکار تشخیص نمی‌دهد که این مرحله را انجام داده‌اید؛ وقتی کار را کردید دکمه‌ی پایین را بزنید.",
                        fontSize = 12.sp, color = Color(0xFF78909C), lineHeight = 20.sp,
                    )
                }
                if (isLast && onOpenWorkshop != null && topic.interactive) {
                    OutlinedButton(onClick = onOpenWorkshop, modifier = Modifier.fillMaxWidth()) { Text("برو به کارگاه برق") }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        // bottom navigation
        Surface(shadowElevation = 8.dp, color = Color.White) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = { onStep(step - 1) }, enabled = step > 0, modifier = Modifier.weight(1f),
                ) { Text("مرحله‌ی قبل") }
                Button(
                    onClick = { if (isLast) onFinish() else onStep(step + 1) },
                    modifier = Modifier.weight(if (topic.interactive) 1.6f else 1f),
                    colors = ButtonDefaults.buttonColors(containerColor = topic.color),
                ) {
                    Text(
                        when {
                            isLast -> "پایان و بازگشت به فهرست"
                            topic.interactive -> "انجام شد، مرحله بعد"
                            else -> "مرحله‌ی بعد"
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PartCard(p: PartInfo, color: Color) {
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = color)
            HelpVisualView(VParts(listOf(p.spec)))
            InfoLine("کاربرد", p.use)
            InfoLine("ترمینال‌ها", p.terminals)
            InfoLine("اتصال", p.connect)
            InfoLine("در شبیه‌سازی", p.sim)
        }
    }
}

@Composable
private fun InfoLine(label: String, text: String) {
    if (text.isBlank()) return
    Column {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF607080))
        Text(text, fontSize = 14.sp, lineHeight = 22.sp)
    }
}
