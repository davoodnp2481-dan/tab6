package com.industrial.simulator.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.industrial.simulator.model.Project
import com.industrial.simulator.project.SampleProjects

@Composable
fun SampleDialog(onDismiss: () -> Unit, onPick: (Project) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("پروژه‌های نمونه") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SampleProjects.all.forEach { s ->
                    TextButton({ onPick(s.build()) }, Modifier.fillMaxWidth(), enabled = s.enabled) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(if (s.enabled) s.title else s.title + "  (به‌زودی)")
                            Text(s.desc, fontSize = 11.sp, color = Color.Gray)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("بستن") } },
    )
}
