package com.industrial.simulator.cabinet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.industrial.simulator.R

/** Electrical workshop: choose an enclosure or an open work bench. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkshopScreen(onBack: () -> Unit) {
    var choice by rememberSaveable { mutableStateOf(0) }
    if (choice != 0) {
        BackHandler { choice = 0 }
        key(choice) { CabinetScreen(bench = choice == 2) { choice = 0 } }
        return
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFFF2F5F8)).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("کارگاه برق", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        listOf(Triple(1, "تابلو برق", R.drawable.cab_closed), Triple(2, "میز کار", R.drawable.cab_bench)).forEach { (n, title, image) ->
            Card({ choice = n }, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(16.dp)) {
                    Image(painterResource(image), title, Modifier.fillMaxWidth().height(200.dp))
                    Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
