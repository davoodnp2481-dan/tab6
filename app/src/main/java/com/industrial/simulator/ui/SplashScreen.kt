package com.industrial.simulator.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.industrial.simulator.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Short animated welcome screen (logo, name, copyright) shown for about two seconds before the start page. */
@Composable
fun SplashScreen() {
    val logo = remember { Animatable(0f) }
    val title = remember { Animatable(0f) }
    val copy = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { logo.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
        launch { delay(450); title.animateTo(1f, tween(600, easing = FastOutSlowInEasing)) }
        launch { delay(950); copy.animateTo(1f, tween(600)) }
    }
    val pulse by rememberInfiniteTransition(label = "pulse")
        .animateFloat(0.92f, 1.08f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "p")

    Box(Modifier.fillMaxSize()) {
        CircuitBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(230.dp)
                        .graphicsLayer { scaleX = pulse; scaleY = pulse; alpha = logo.value * 0.55f }
                        .background(Brush.radialGradient(listOf(Amber.copy(alpha = 0.55f), Color.Transparent)), CircleShape)
                )
                Image(
                    painterResource(R.drawable.logo_app), null,
                    Modifier.size(150.dp).graphicsLayer {
                        val s = 0.45f + 0.55f * logo.value
                        scaleX = s; scaleY = s; alpha = logo.value; rotationZ = (1f - logo.value) * -25f
                    },
                )
            }
            Spacer(Modifier.height(26.dp))
            Text(
                AppInfo.NAME, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.graphicsLayer { alpha = title.value; translationY = (1f - title.value) * 50f },
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "طراحی و شبیه‌سازی مدارهای برق صنعتی", color = Color(0xFFB4C3DA), fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer { alpha = title.value; translationY = (1f - title.value) * 30f },
            )
        }
        Text(
            AppInfo.COPYRIGHT, color = Color(0xFF9FB4D6), fontSize = 13.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 44.dp)
                .graphicsLayer { alpha = copy.value; translationY = (1f - copy.value) * 24f },
        )
    }
}
