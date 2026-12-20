package com.telesync.wifi.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import com.telesync.wifi.ui.components.CloudSheet
import com.telesync.wifi.ui.components.CloudRow
import com.telesync.wifi.ui.components.FolderArt
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.telesync.wifi.data.db.WatchedFolderEntity
import com.telesync.wifi.ui.MainViewModel
import com.telesync.wifi.ui.components.CompactBadge
import com.telesync.wifi.ui.components.HairlineDivider
import com.telesync.wifi.ui.components.HairlineGroupSurface
import com.telesync.wifi.ui.components.SheetDragHandle
import com.telesync.wifi.ui.components.VaultToggleSwitch
import com.telesync.wifi.ui.formatRelativeTime
import com.telesync.wifi.ui.friendlyFolderPath
import com.telesync.wifi.ui.theme.TeleSyncRadius
import com.telesync.wifi.ui.theme.TeleSyncSpacing
import com.telesync.wifi.ui.theme.TeleSyncThemeTokens

private data class SafFolderPreset(
    val label: String,
    val primaryDocId: String,
    val matchPathSuffix: String,
    val isVirtualGroup: Boolean = false
)

/**
 * Play-Store-compliant 1-tap folder presets using Android's official Storage Access Framework (SAF).
 * - "Download" opens the clean Download virtual group sheet where any number of Download subfolders
 *   can be managed under ONE single row (zero screen clutter).
 * - Other presets open Android's picker pre-navigated right inside that folder via EXTRA_INITIAL_URI.
 */
private val SAF_PRESETS = listOf(
    SafFolderPreset("Download", "primary:Download", "Download", isVirtualGroup = true),
    SafFolderPreset("Camera", "primary:DCIM/Camera", "DCIM / Camera"),
    SafFolderPreset("Screenshots", "primary:Pictures/Screenshots", "Pictures / Screenshots"),
    SafFolderPreset("Pictures", "primary:Pictures", "Internal / Pictures"),
    SafFolderPreset("Documents", "primary:Documents", "Internal / Documents"),
    SafFolderPreset("Movies", "primary:Movies", "Internal / Movies")
)

private sealed interface WatchedListEntry {
    data class SingleFolder(val folder: WatchedFolderEntity) : WatchedListEntry
    data class FolderGroup(
        val groupName: String,
        val initialDocId: String,
        val folders: List<WatchedFolderEntity>
    ) : WatchedListEntry
}

/**
 * Extracts the top-level parent directory key for grouping:
 * - "Download / School" -> "Download"
 * - "Internal / Download" -> "Download"
 * - "DCIM / Camera" -> "DCIM"
 * - "Internal / Documents" -> null (top-level folder, not a subfolder)
 */
private fun parentGroupKeyFor(folder: WatchedFolderEntity): String? {
    val pretty = friendlyFolderPath(folder.treeUriString, folder.displayName)
    val parts = pretty.split(" / ").map { it.trim() }.filter { it.isNotBlank() }
    if (parts.isEmpty()) return null
    if (parts.first().equals("Download", ignoreCase = true) ||
        (parts.size >= 2 && parts[0].equals("Internal", ignoreCase = true) && parts[1].equals("Download", ignoreCase = true))
    ) {
        return "Download"
    }
    // Any other non-"Internal" top-level parent (e.g. "DCIM / Camera", "Pictures / Screenshots")
    if (parts.size >= 2 && !parts.first().equals("Internal", ignoreCase = true)) {
        return parts.first()
    }
    return null
}

private fun buildGroupedEntries(folders: List<WatchedFolderEntity>): List<WatchedListEntry> {
    if (folders.isEmpty()) return emptyList()
    val byParent = LinkedHashMap<String, MutableList<WatchedFolderEntity>>()
    val singles = mutableListOf<WatchedFolderEntity>()

    for (folder in folders) {
        val key = parentGroupKeyFor(folder)
        if (key != null) {
            byParent.getOrPut(key) { mutableListOf() }.add(folder)
        } else {
            singles.add(folder)
        }
    }

    val result = mutableListOf<WatchedListEntry>()
    // Put "Download" group first whenever any Download subfolder is watched
    val downloadGroup = byParent.remove("Download")
    if (!downloadGroup.isNullOrEmpty()) {
        result.add(
            WatchedListEntry.FolderGroup(
                groupName = "Download",
                initialDocId = "primary:Download",
                folders = downloadGroup
            )
        )
    }

    // Group any other parent (e.g. DCIM, Pictures) automatically when 2+ subfolders are watched
    for ((parent, list) in byParent) {
        if (list.size >= 2) {
            result.add(
                WatchedListEntry.FolderGroup(
                    groupName = parent,
                    initialDocId = "primary:$parent",
                    folders = list
                )
            )
        } else {
            result.add(WatchedListEntry.SingleFolder(list.first()))
        }
    }

    for (single in singles) {
        result.add(WatchedListEntry.SingleFolder(single))
    }
    return result
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FoldersScreen(viewModel: MainViewModel) {
    val c = TeleSyncThemeTokens.colors
    var removing by remember { mutableStateOf<WatchedFolderEntity?>(null) }
    removing?.let { target ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Stop watching ${target.displayName}?") },
            text = { Text("Queued files and existing backups will be kept.") },
            confirmButton = { TextButton(onClick = { viewModel.removeFolder(target); removing = null }) { Text("Stop watching") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } }
        )
    }
    val ty = TeleSyncThemeTokens.typography

    val watchedFolders by viewModel.watchedFolders.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()

    var inspectedFolder by remember { mutableStateOf<WatchedFolderEntity?>(null) }
    // Name of the open Virtual Folder Group sheet (e.g., "Download" or "DCIM")
    var openedGroupName by remember { mutableStateOf<String?>(null) }

    val groupedEntries = remember(watchedFolders) { buildGroupedEntries(watchedFolders) }
    val downloadFolders = remember(watchedFolders) {
        watchedFolders.filter { parentGroupKeyFor(it) == "Download" }
    }

    var adding by rememberSaveable { mutableStateOf(false) }
    var candidate by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    var recursive by rememberSaveable { mutableStateOf(true) }
    val manualFilesPicker = rememberBackupPicker(viewModel)
    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            recursive = true
            candidate = result.data?.data
        }
    }
    fun launchSafPicker(initialPrimaryDocId: String? = null) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && initialPrimaryDocId != null) {
                val initialUri = DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    initialPrimaryDocId
                )
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
            }
        }
        safFolderLauncher.launch(intent)
    }

    if (adding) CloudSheet("Add folder", { adding = false }, "Browse phone storage", confirm = {
        adding = false
        launchSafPicker()
    }) {
        Text("Choose a folder to back up automatically.", style = ty.bodyDefault, color = c.textSecondary)
        SAF_PRESETS.forEach { preset ->
            CloudRow(if (preset.isVirtualGroup) Icons.Rounded.Download else Icons.Rounded.Folder,
                preset.label, if (preset.isVirtualGroup) "Loose files or watched subfolders"
                else preset.primaryDocId.substringAfter(':'), onClick = {
                    adding = false
                    if (preset.isVirtualGroup) openedGroupName = "Download"
                    else launchSafPicker(preset.primaryDocId)
                })
        }
    }
    candidate?.let { tree ->
        val path = runCatching { DocumentsContract.getTreeDocumentId(tree).substringAfter(':') }.getOrDefault("Selected folder")
        CloudSheet("Add folder", { candidate = null }, "Watch folder", confirm = {
            candidate = null
            viewModel.addWatchedFolder(tree, recursive)
        }) {
            Text(path, style = ty.headingSection, color = c.textPrimary)
            Text("Files in this folder will be checked for automatic backup.", style = ty.bodyCompact,
                color = c.textSecondary, modifier = Modifier.padding(vertical = 12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Include subfolders", Modifier.weight(1f), style = ty.titleRow, color = c.textPrimary)
                VaultToggleSwitch(checked = recursive, onCheckedChange = { recursive = it })
            }
            TextButton(onClick = { candidate = null; viewModel.reviewFolder(tree) }) {
                Text("Add direct files once instead", color = c.brandPrimary)
            }
        }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(watchedFolders.size) { listState.scrollToItem(0) }
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.pullToRefreshFolders() },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = listState, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = TeleSyncSpacing.Gutter,
                end = TeleSyncSpacing.Gutter,
                top = 8.dp,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            item(key = "header") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Folders", Modifier.weight(1f), style = ty.headingScreen, color = c.textPrimary)
                    TextButton(onClick = { adding = true }) {
                        Icon(Icons.Rounded.Add, null, tint = c.brandPrimary)
                        Text("Add folder", color = c.brandPrimary, style = ty.titleRow)
                    }
                }
            }
            item(key = "overview") {
                val n = watchedFolders.count { it.enabled }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(23.dp)).background(c.brandTint)
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (n == 1) "1 active folder" else "$n active folders", style = ty.headingSection, color = c.textPrimary)
                        Spacer(Modifier.height(5.dp))
                        Text(if (n == 0) "Choose a folder to get started." else "New files back up on trusted Wi‑Fi.",
                            style = ty.bodyCompact, color = c.textSecondary)
                    }
                    FolderArt()
                }
            }
            item(key = "downloads") {
                CloudRow(Icons.Rounded.Download, "Pick loose files in Downloads", "One-time backup · No subfolders",
                    onClick = { manualFilesPicker(true) }, highlighted = true)
            }
            item(key = "watched_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Watched folders", style = ty.headingSection, color = c.textPrimary)
                    TextButton(onClick = { viewModel.scanFoldersNow() }, enabled = watchedFolders.any { it.enabled }) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(17.dp))
                        Text("Scan all", style = ty.labelPill)
                    }
                }
            }

            if (groupedEntries.isEmpty()) {
                item(key = "watched_empty") {
                    HairlineGroupSurface(
                        cornerRadius = TeleSyncRadius.LG,
                        contentPadding = PaddingValues(18.dp)
                    ) {
                        Text(
                            text = "No folders watched yet",
                            style = ty.titleRow,
                            color = c.textPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Tap Add folder to choose a folder. For Downloads you can watch individual subfolders.",
                            style = ty.bodyDefault,
                            color = c.textSecondary
                        )
                    }
                }
            } else {
                item(key = "watched_list") {
                    Column {
                        groupedEntries.forEachIndexed { idx, entry ->
                            when (entry) {
                                is WatchedListEntry.FolderGroup -> {
                                    FolderGroupRow(
                                        group = entry,
                                        onTapGroup = { openedGroupName = entry.groupName },
                                        onToggleAll = { enabled ->
                                            viewModel.setFoldersEnabled(entry.folders, enabled)
                                        }
                                    )
                                }

                                is WatchedListEntry.SingleFolder -> {
                                    WatchedFolderRow(
                                        folder = entry.folder,
                                        onTapRow = { inspectedFolder = entry.folder },
                                        onToggleEnabled = { viewModel.toggleFolderEnabled(entry.folder) }
                                    )
                                }
                            }
                            if (idx < groupedEntries.lastIndex) {
                                HairlineDivider(modifier = Modifier.padding(start = 62.dp))
                            }
                        }
                    }
                }
            }

        }
    }
    // Virtual Folder Group Sheet (e.g. "Download" — add/toggle/remove subfolders inside one clean sheet!)
    openedGroupName?.let { groupName ->
        val groupFolders = watchedFolders.filter { parentGroupKeyFor(it) == groupName }
        val initialDocId = "primary:$groupName"
        val isDownloadGroup = groupName.equals("Download", ignoreCase = true)
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

        ModalBottomSheet(
            onDismissRequest = { openedGroupName = null },
            sheetState = sheetState,
            containerColor = c.bgSurface,
            shape = RoundedCornerShape(topStart = TeleSyncRadius.Sheet, topEnd = TeleSyncRadius.Sheet),
            dragHandle = { SheetDragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = groupName,
                            style = ty.headingScreen,
                            color = c.textPrimary
                        )
                        Text(
                            text = if (groupFolders.isEmpty()) {
                                "Add subfolders inside $groupName — they stay grouped here."
                            } else {
                                "${groupFolders.size} subfolder${if (groupFolders.size == 1) "" else "s"} grouped cleanly under $groupName"
                            },
                            style = ty.bodyCompact,
                            color = c.textSecondary
                        )
                    }
                    CompactBadge(
                        label = "${groupFolders.count { it.enabled }} active",
                        textColor = if (groupFolders.any { it.enabled }) c.statusSuccess else c.textTertiary,
                        backgroundColor = if (groupFolders.any { it.enabled }) c.statusSuccessTint else c.bgSubtle,
                        borderColor = if (groupFolders.any { it.enabled }) c.statusSuccessBorder else null
                    )
                }

                // Subfolders List inside the Group Sheet
                if (groupFolders.isEmpty()) {
                    HairlineGroupSurface(
                        cornerRadius = TeleSyncRadius.MD,
                        backgroundColor = c.bgSubtle,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Text(
                            text = "No $groupName subfolders added yet",
                            style = ty.titleRow,
                            color = c.textPrimary
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "Tap the button below to pick any subfolder inside $groupName (like Telegram, School, or PDFs). You can add as many as you want without cluttering the Folders screen.",
                            style = ty.bodyCompact,
                            color = c.textSecondary
                        )
                    }
                } else {
                    HairlineGroupSurface(
                        cornerRadius = TeleSyncRadius.LG,
                        modifier = Modifier.heightIn(max = 260.dp)
                    ) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            groupFolders.forEachIndexed { idx, sub ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            openedGroupName = null
                                            inspectedFolder = sub
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(c.brandTint),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Folder,
                                            contentDescription = null,
                                            tint = c.brandPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = sub.displayName,
                                            style = ty.titleRow,
                                            color = c.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val scanTxt = if (sub.lastScannedAt != null) {
                                            "Scanned ${formatRelativeTime(sub.lastScannedAt)}"
                                        } else "Not scanned yet"
                                        Text(
                                            text = "${friendlyFolderPath(sub.treeUriString, sub.displayName)} · $scanTxt",
                                            style = ty.labelCaption,
                                            color = c.textTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    VaultToggleSwitch(
                                        checked = sub.enabled,
                                        onCheckedChange = { viewModel.toggleFolderEnabled(sub) }
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove ${sub.displayName}",
                                        tint = c.textTertiary,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .clickable { openedGroupName = null; removing = sub }
                                    )
                                }
                                if (idx < groupFolders.lastIndex) {
                                    HairlineDivider(modifier = Modifier.padding(start = 54.dp))
                                }
                            }
                        }
                    }
                }

                // Primary CTA: Add another subfolder directly inside this parent folder!
                Button(
                    onClick = { openedGroupName = null; launchSafPicker(initialDocId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(TeleSyncRadius.CTA),
                    colors = ButtonDefaults.buttonColors(containerColor = c.brandPrimary),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add subfolder from $groupName", style = ty.titleRow, color = c.textInverse)
                }

                // Secondary Row: Pick loose files from root Download + Scan All
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isDownloadGroup) {
                        OutlinedButton(
                            onClick = { openedGroupName = null; manualFilesPicker(true) },
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                            border = BorderStroke(1.dp, c.borderHairline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.bgSurface,
                                contentColor = c.textPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Pick loose files", style = ty.bodyCompact, maxLines = 1)
                        }
                    }
                    if (groupFolders.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                viewModel.scanFoldersNow(groupFolders.map { it.id }.toSet())
                                openedGroupName = null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                            border = BorderStroke(1.dp, c.brandBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.brandTint,
                                contentColor = c.brandPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("Scan now", style = ty.bodyCompact, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    // Individual Folder Inspector Bottom Sheet
    inspectedFolder?.let { initialFolder ->
        val liveFolder = watchedFolders.firstOrNull { it.id == initialFolder.id } ?: initialFolder
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { inspectedFolder = null },
            sheetState = sheetState,
            containerColor = c.bgSurface,
            shape = RoundedCornerShape(topStart = TeleSyncRadius.Sheet, topEnd = TeleSyncRadius.Sheet),
            dragHandle = { SheetDragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = liveFolder.displayName,
                            style = ty.headingSection,
                            color = c.textPrimary
                        )
                        Text(
                            text = friendlyFolderPath(liveFolder.treeUriString, liveFolder.displayName),
                            style = ty.monoCompact,
                            color = c.brandPrimary
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = c.brandPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                HairlineGroupSurface(cornerRadius = TeleSyncRadius.MD) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("Include subfolders", style = ty.titleRow, color = c.textPrimary)
                            Text(
                                text = "Also scan nested folders inside ${liveFolder.displayName}",
                                style = ty.labelCaption,
                                color = c.textSecondary
                            )
                        }
                        VaultToggleSwitch(
                            checked = liveFolder.includeSubfolders,
                            onCheckedChange = { viewModel.toggleFolderSubfolders(liveFolder) }
                        )
                    }
                }
                if (liveFolder.treeUriString.startsWith("content:")) {
                    TextButton(onClick = {
                        inspectedFolder = null
                        viewModel.reviewFolder(android.net.Uri.parse(liveFolder.treeUriString))
                    }) { Text("Choose direct files once") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        enabled = liveFolder.enabled,
                        onClick = {
                            viewModel.scanFoldersNow(setOf(liveFolder.id))
                            inspectedFolder = null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(TeleSyncRadius.MD),
                        border = BorderStroke(1.dp, c.brandBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = c.brandTint,
                            contentColor = c.brandPrimary
                        )
                    ) {
                        Text("Scan now", style = ty.titleRow)
                    }
                    OutlinedButton(
                        onClick = {
                            removing = liveFolder
                            inspectedFolder = null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(TeleSyncRadius.MD),
                        border = BorderStroke(1.dp, c.statusErrorBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = c.statusErrorTint,
                            contentColor = c.statusError
                        )
                    ) {
                        Text("Stop watching", style = ty.titleRow)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun FolderGroupRow(
    group: WatchedListEntry.FolderGroup,
    onTapGroup: () -> Unit,
    onToggleAll: (Boolean) -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    val anyEnabled = group.folders.any { it.enabled }
    val previewNames = group.folders.take(3).joinToString(", ") { it.displayName } +
        if (group.folders.size > 3) " +${group.folders.size - 3}" else ""
    val latestScan = group.folders.mapNotNull { it.lastScannedAt }.maxOrNull()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTapGroup)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(TeleSyncRadius.Thumb))
                .background(c.brandTint),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderCopy,
                contentDescription = null,
                tint = c.brandPrimary,
                modifier = Modifier.size(19.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = group.groupName,
                    style = ty.titleRow,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                CompactBadge(
                    label = "${group.folders.size}",
                    textColor = c.brandDeep,
                    backgroundColor = c.brandTint,
                    borderColor = c.brandBorder
                )
            }
            Text(
                text = previewNames,
                style = ty.monoCompact,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val scanLabel = if (latestScan != null) "Scanned ${formatRelativeTime(latestScan)}" else "Tap to manage subfolders"
            Text(
                text = "${group.folders.count { it.enabled }} of ${group.folders.size} active · $scanLabel",
                style = ty.labelCaption,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = c.textTertiary,
            modifier = Modifier.size(18.dp)
        )
        VaultToggleSwitch(
            checked = anyEnabled,
            onCheckedChange = { onToggleAll(it) }
        )
    }
}

@Composable
private fun WatchedFolderRow(
    folder: WatchedFolderEntity,
    onTapRow: () -> Unit,
    onToggleEnabled: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTapRow)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(TeleSyncRadius.Thumb))
                .background(c.brandTint),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = c.brandPrimary,
                modifier = Modifier.size(19.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = folder.displayName,
                style = ty.titleRow,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = friendlyFolderPath(folder.treeUriString, folder.displayName),
                style = ty.monoCompact,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subLabel = if (folder.includeSubfolders) "Subfolders" else "Direct only"
            val scanLabel = if (folder.lastScannedAt != null) "Scanned ${formatRelativeTime(folder.lastScannedAt)}" else "Not scanned yet"
            Text(
                text = "$subLabel · $scanLabel",
                style = ty.labelCaption,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        VaultToggleSwitch(
            checked = folder.enabled,
            onCheckedChange = { onToggleEnabled() }
        )
    }
}
