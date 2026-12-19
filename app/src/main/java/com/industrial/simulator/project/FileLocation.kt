package com.industrial.simulator.project

import android.net.Uri

/** Human readable place of a saved project file, e.g. "حافظهٔ داخلی › Download › مدار.industrial". */
fun describeLocation(uriText: String): String {
    val uri = runCatching { Uri.parse(uriText) }.getOrNull() ?: return uriText
    val seg = Uri.decode(uri.lastPathSegment ?: return uriText)
    val parts = seg.substringAfter(':', seg).split('/').filter { it.isNotBlank() }
    val volume = seg.substringBefore(':', "")
    val root = when {
        !seg.contains(':') -> "پوشهٔ انتخاب‌شده"
        volume == "primary" -> "حافظهٔ داخلی"
        volume == "home" -> "اسناد"
        volume.isBlank() -> "حافظه"
        else -> "کارت حافظه"
    }
    return (listOf(root) + parts).joinToString(" › ")
}
