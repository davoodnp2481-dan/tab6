package com.industrial.simulator.project

import android.content.Context
import android.net.Uri
import java.io.File

data class Recent(val name: String, val uri: String)

/** File access (Storage Access Framework), recent list and crash-recovery file. */
class ProjectRepository(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("industrial", Context.MODE_PRIVATE)
    private val recoveryFile get() = File(ctx.filesDir, "recovery.industrial")
    private val sep = '\u0001'

    fun read(uri: Uri): String =
        ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }

    fun write(uri: Uri, text: String) {
        ctx.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(text) }
    }

    fun recents(): List<Recent> =
        (prefs.getString("recents", "") ?: "").split("\n").filter { it.contains(sep) }.map {
            val parts = it.split(sep, limit = 2); Recent(parts[0], parts[1])
        }

    fun addRecent(name: String, uri: String) {
        val list = listOf(Recent(name.replace("\n", " "), uri)) + recents().filter { it.uri != uri }
        prefs.edit().putString("recents", list.take(8).joinToString("\n") { "${it.name}$sep${it.uri}" }).apply()
    }

    fun removeRecent(uri: String) {
        prefs.edit().putString("recents", recents().filter { it.uri != uri }
            .joinToString("\n") { "${it.name}$sep${it.uri}" }).apply()
    }

    fun writeRecovery(text: String) { recoveryFile.writeText(text) }
    fun hasRecovery() = recoveryFile.exists()
    fun readRecovery(): String = recoveryFile.readText()
    fun clearRecovery() { recoveryFile.delete() }
}
