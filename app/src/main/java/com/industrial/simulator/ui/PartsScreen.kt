package com.industrial.simulator.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.industrial.simulator.R

private class Part(val image: Int, val name: String, val technical: String, val use: String, val terminals: String)

private val parts = listOf(
    Part(R.drawable.pic_contactor, "کنتاکتور", "Contactor", "قطع و وصل بار با فرمان بوبین", "بوبین A1-A2، قدرت 1 تا 6، کمکی 13-14 (باز) و 21-22 (بسته)"),
    Part(R.drawable.pic_mcb1, "کلید مینیاتوری تک‌پل", "MCB 1P", "حفاظت اضافه‌بار و اتصال کوتاه", "ورودی 1، خروجی 2"),
    Part(R.drawable.pic_mcb3, "کلید مینیاتوری سه‌پل", "MCB 3P", "حفاظت مدار سه‌فاز", "ورودی 1، 3، 5 و خروجی 2، 4، 6"),
    Part(R.drawable.pic_timer, "تایمر", "Time Relay", "ایجاد تأخیر در مدار فرمان", "تغذیه A1-A2، کنتاکت 15-16 (بسته) و 15-18 (باز)"),
    Part(R.drawable.pic_pb_start, "شستی استارت", "NO Push Button", "تا وقتی فشرده است مدار را وصل می‌کند", "13-14"),
    Part(R.drawable.pic_pb_stop, "شستی استپ", "NC Push Button", "با فشردن، مدار را قطع می‌کند", "11-12"),
    Part(R.drawable.motor_3ph, "موتور سه‌فاز", "3-Phase Motor", "تبدیل انرژی الکتریکی به مکانیکی", "U، V، W و اتصال زمین PE"),
)

@Composable
fun PartsScreen(onBack: () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().background(Color(0xFFF2F5F8)),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("قطعات", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        items(parts) { p ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(16.dp)) {
                    Image(painterResource(p.image), p.name, Modifier.fillMaxWidth().height(130.dp))
                    Text(p.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(p.technical, fontSize = 13.sp, color = Color(0xFF607D8B))
                    Text("کاربرد: " + p.use, fontSize = 14.sp)
                    Text("ترمینال‌ها: " + p.terminals, fontSize = 14.sp)
                }
            }
        }
    }
}
