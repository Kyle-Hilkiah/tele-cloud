package com.telesync.wifi.ui

import android.net.Uri
import android.os.Environment
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max

const val TELEGRAM_STANDARD_LIMIT_BYTES: Long = 2L * 1024L * 1024L * 1024L // 2 GiB

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return "0 B/s"
    if (bytesPerSec < 1024L) return "$bytesPerSec B/s"
    val kb = bytesPerSec / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB/s", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB/s", mb)
}

fun formatCount(value: Int): String = NumberFormat.getIntegerInstance(Locale.US).format(value)

fun formatCompactCount(value: Int): String {
    return when {
        value >= 10_000 -> String.format(Locale.US, "%.0fk", value / 1000.0)
        value >= 1_000 -> String.format(Locale.US, "%.1fk", value / 1000.0).removeSuffix(".0k").let {
            if (it.endsWith("k")) it else "${it}k"
        }
        else -> value.toString()
    }
}

fun formatRelativeTime(timestampMs: Long?, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs == null || timestampMs <= 0L) return "Never scanned"
    val diffSec = max(0L, (nowMs - timestampMs) / 1000L)
    return when {
        diffSec < 45L -> "just now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        diffSec < 86_400L -> "${diffSec / 3600L}h ago"
        diffSec < 604_800L -> "${diffSec / 86_400L}d ago"
        else -> SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMs))
    }
}

fun formatTimeShort(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.US).format(Date(timestampMs))
}

fun formatDateTimeCompact(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Unknown"
    val label = formatDateGroupHeader(timestampMs)
    return "$label at ${formatTimeShort(timestampMs)}"
}

fun formatDateGroupHeader(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs <= 0L) return "Earlier"
    val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
    val calItem = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val datePart = SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMs))

    val sameYear = calNow.get(Calendar.YEAR) == calItem.get(Calendar.YEAR)
    val dayDiff = calNow.get(Calendar.DAY_OF_YEAR) - calItem.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> "Today, $datePart"
        sameYear && dayDiff == 1 -> "Yesterday, $datePart"
        sameYear -> datePart
        else -> SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(timestampMs))
    }
}

fun formatDurationMs(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSec = durationMs / 1000L
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}

fun formatCountdown(seconds: Int): String {
    val clamped = seconds.coerceAtLeast(0)
    val mins = clamped / 60
    val secs = clamped % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

/**
 * Formats file:// or SAF tree URIs into clean friendly paths like "DCIM / Camera"
 * or "Internal / Download", never leaking raw "/storage/emulated/0/...".
 */
fun friendlyFolderPath(treeUriString: String, fallbackName: String): String {
    val root = runCatching { Environment.getExternalStorageDirectory().absolutePath }
        .getOrDefault("/storage/emulated/0")
    val uri = runCatching { Uri.parse(treeUriString) }.getOrNull()
    val raw = when {
        uri?.scheme == "file" -> {
            val path = uri.path.orEmpty()
            val rel = path.removePrefix(root).removePrefix("/storage/emulated/0").trim('/')
            if (rel.isBlank()) "Internal" else rel
        }
        treeUriString.contains("primary%3A", ignoreCase = true) || treeUriString.contains("primary:", ignoreCase = true) -> {
            val decoded = Uri.decode(treeUriString)
            decoded.substringAfter("primary:", "").trim('/')
        }
        else -> fallbackName
    }
    val segments = raw.split('/').filter { it.isNotBlank() }
    return when {
        segments.isEmpty() -> "Internal / $fallbackName"
        segments.size == 1 -> "Internal / ${segments[0]}"
        else -> segments.joinToString(" / ")
    }
}

fun friendlyFolderBadge(folderName: String?): String {
    if (folderName.isNullOrBlank()) return "Manual pick"
    return folderName
        .removePrefix("/storage/emulated/0/")
        .substringAfterLast('/')
        .ifBlank { folderName }
}
