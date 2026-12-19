package com.industrial.simulator

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import com.industrial.simulator.editor.EditorViewModel
import com.industrial.simulator.ui.*

class MainActivity : ComponentActivity() {
    private val vm: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.industrial.simulator.editor.RealisticAssets.load(applicationContext)
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { App(vm) }
            }
        }
    }
}

@Composable
private fun App(vm: EditorViewModel) {
    val ctx = LocalContext.current
    var screen by rememberSaveable { mutableStateOf("start") }
    var recents by remember { mutableStateOf(vm.repo.recents()) }
    var confirmNew by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.repo.clearRecovery() }   // no restore prompt any more
    var splash by rememberSaveable { mutableStateOf(true) }
    var confirmExit by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var leaveAfterSave by remember { mutableStateOf(false) }
    val toast = { t: String -> Toast.makeText(ctx, t, Toast.LENGTH_SHORT).show() }

    fun persist(uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    fun openUri(uri: Uri) {
        try {
            persist(uri)
            vm.loadFromText(vm.repo.read(uri), uri.toString())
            vm.repo.addRecent(vm.state.value.project.projectName, uri.toString())
            recents = vm.repo.recents()
            screen = "editor"
        } catch (e: Exception) {
            toast("فایل پروژه معتبر نیست")
        }
    }

    fun writeTo(uri: Uri) {
        try {
            persist(uri)
            vm.repo.write(uri, vm.serialize())
            vm.markSaved(uri.toString())
            vm.repo.addRecent(vm.state.value.project.projectName, uri.toString())
            recents = vm.repo.recents()
            Toast.makeText(ctx, "ذخیره شد در: " + com.industrial.simulator.project.describeLocation(uri.toString()), Toast.LENGTH_LONG).show()
            if (leaveAfterSave) { leaveAfterSave = false; screen = "start" }
        } catch (e: Exception) {
            leaveAfterSave = false
            toast("ذخیره ناموفق بود")
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::openUri) }
    val saveAsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")) { if (it == null) leaveAfterSave = false else writeTo(it) }

    val doOpen = { openLauncher.launch(arrayOf("*/*")) }
    val doSaveAs = { saveAsLauncher.launch(vm.state.value.project.projectName + ".industrial") }
    val doSave = {
        val u = vm.state.value.fileUri
        if (u != null) writeTo(Uri.parse(u)) else doSaveAs()
    }

    if (splash) {
        SplashScreen()
        LaunchedEffect(Unit) { delay(2200); splash = false }
        return
    }

    // Back on the start page: ask before leaving the app
    BackHandler(enabled = screen == "start") { confirmExit = true }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("خروج از برنامه") },
        text = { Text("می‌خواهید از برنامه خارج شوید؟") },
        confirmButton = { TextButton({ confirmExit = false; ctx.findActivity()?.finish() }) { Text("خروج") } },
        dismissButton = { TextButton({ confirmExit = false }) { Text("ماندن") } },
    )
    // Back in the editor: unsaved project -> ask whether to save
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("پروژه ذخیره نشده است") },
        text = { Text("می‌خواهید قبل از خروج، پروژه ذخیره شود؟") },
        confirmButton = {
            Row {
                TextButton({ confirmLeave = false; leaveAfterSave = true; doSave() }) { Text("ذخیره") }
                TextButton({ confirmLeave = false; screen = "start" }) { Text("ذخیره نکن") }
            }
        },
        dismissButton = { TextButton({ confirmLeave = false }) { Text("انصراف") } },
    )

    if (screen == "start") {
        StartScreen(
            recents = recents,
            onNew = { n, m -> vm.newProject(n, m); screen = "editor" },
            onOpen = doOpen,
            onOpenRecent = { openUri(Uri.parse(it.uri)) },
            onSample = { vm.loadProject(it); screen = "editor" },
        )
    } else {
        EditorScreen(
            vm = vm,
            onBack = { if (vm.state.value.dirty) confirmLeave = true else screen = "start" },
            onSave = doSave,
            onSaveAs = doSaveAs,
            onOpen = doOpen,
            onNew = { confirmNew = true },
        )
        if (confirmNew) NewProjectDialog({ confirmNew = false }) { n, m -> confirmNew = false; vm.newProject(n, m) }
    }
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var c = this
    while (c is android.content.ContextWrapper) { if (c is android.app.Activity) return c; c = c.baseContext }
    return null
}
