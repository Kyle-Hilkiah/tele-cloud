package com.telesync.wifi.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.telesync.wifi.ui.MainViewModel
import com.telesync.wifi.ui.components.CloudSheet
import com.telesync.wifi.ui.formatBytes
import com.telesync.wifi.ui.theme.TeleSyncThemeTokens

private const val STORAGE = "com.android.externalstorage.documents"

@Composable
internal fun rememberBackupPicker(vm: MainViewModel): (Boolean) -> Unit {
    var help by rememberSaveable { mutableStateOf(false) }
    var downloads by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val chosen = buildSet {
                data.data?.let { add(it) }
                data.clipData?.let { clip ->
                    repeat(clip.itemCount) { clip.getItemAt(it).uri?.let { uri -> add(uri) } }
                }
            }
            vm.reviewFiles(chosen.toList(), downloads)
        }
    }
    fun launch(loose: Boolean) {
        downloads = loose
        picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            if (loose) putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri(STORAGE, "primary:Download"))
        })
    }
    if (help) CloudSheet("Files in Downloads", { help = false }, "Open file picker", confirm = {
        help = false
        launch(true)
    }) {
        val c = TeleSyncThemeTokens.colors
        val ty = TeleSyncThemeTokens.typography
        Text("One-time backup", style = ty.headingSection, color = c.textPrimary)
        Text("In Internal storage → Download, tap ⋮ → Select all, then Select or Open. Some phones require a long-press on one file first.",
            style = ty.bodyDefault, color = c.textSecondary, modifier = Modifier.padding(vertical = 12.dp))
        Text("No Select all? Use your Files app to select files, deselect folders, then Share → Tele Cloud. You can also choose smaller batches.",
            style = ty.bodyCompact, color = c.textSecondary)
    }
    return { loose -> if (loose) help = true else launch(false) }
}

@Composable
fun FileReview(vm: MainViewModel, onAdded: () -> Unit) {
    val review by vm.review.collectAsState()
    val data = review ?: return
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    var excluded by remember(data.items) { mutableStateOf(emptySet<Uri>()) }
    val selected = remember(data.items, excluded) { data.items.filterNot { it.uri in excluded } }
    val count = selected.size
    val title = if (data.downloads) "Review downloads" else "Review files"
    CloudSheet(title, { vm.cancelReview() },
        action = when {
            data.busy -> "Adding files…"
            data.loading -> "Checking files…"
            data.items.isEmpty() -> "Done"
            count == 0 -> "Choose files"
            else -> "Add $count to queue"
        }, enabled = !data.busy && !data.loading && (count > 0 || data.items.isEmpty()), confirm = {
            if (count == 0) vm.cancelReview() else vm.acceptReview(selected.map { it.uri }, onAdded)
        }) {
        if (data.loading || data.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$count selected · ${formatBytes(selected.sumOf { it.size })}", Modifier.weight(1f), style = ty.titleRow, color = c.textPrimary)
                if (data.items.isNotEmpty()) TextButton(onClick = {
                    excluded = if (excluded.isEmpty()) data.items.map { it.uri }.toSet() else emptySet()
                }) { Text(if (excluded.isEmpty()) "Deselect all" else "Select all") }
            }
            Text("One-time backup · Watched folders stay unchanged", style = ty.bodyCompact, color = c.textSecondary,
                modifier = Modifier.padding(bottom = 8.dp))
            if (data.excluded > 0) Text("${data.excluded} excluded (duplicates, folders, unsupported files or other locations).",
                style = ty.bodyCompact, color = c.statusPaused, modifier = Modifier.padding(top = 10.dp))
            if (data.unverified > 0) Text("Android hid the folder for ${data.unverified} file(s). Check that these are the downloads you intended to select.",
                style = ty.bodyCompact, color = c.statusPaused, modifier = Modifier.padding(top = 8.dp))
            LazyColumn(Modifier.heightIn(max = 330.dp)) {
                items(data.items, key = { it.uri.toString() }) { file ->
                    val checked = file.uri !in excluded
                    HorizontalDivider(color = c.borderHairline)
                    Row(Modifier.fillMaxWidth().clickable {
                        excluded = if (checked) excluded + file.uri else excluded - file.uri
                    }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(file.name, style = ty.titleRow, color = c.textPrimary)
                            Text(formatBytes(file.size), style = ty.labelCaption, color = c.textSecondary)
                        }
                        Checkbox(checked, onCheckedChange = null)
                    }
                }
            }
        }
    }
}
