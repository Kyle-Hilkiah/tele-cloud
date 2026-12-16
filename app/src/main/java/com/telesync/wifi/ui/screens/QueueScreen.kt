package com.telesync.wifi.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.telesync.wifi.data.db.UploadItemEntity
import com.telesync.wifi.data.db.UploadStatus
import com.telesync.wifi.ui.MainViewModel
import com.telesync.wifi.ui.TELEGRAM_STANDARD_LIMIT_BYTES
import com.telesync.wifi.ui.components.CompactBadge
import com.telesync.wifi.ui.components.HairlineDivider
import com.telesync.wifi.ui.components.HairlineGroupSurface
import com.telesync.wifi.ui.components.MediaPreview16x9
import com.telesync.wifi.ui.components.MediaThumbnail
import com.telesync.wifi.ui.components.SegmentedTabTrack
import com.telesync.wifi.ui.components.SheetDragHandle
import com.telesync.wifi.ui.components.bouncyClickable
import com.telesync.wifi.ui.formatBytes
import com.telesync.wifi.ui.formatCompactCount
import com.telesync.wifi.ui.formatCount
import com.telesync.wifi.ui.formatDateGroupHeader
import com.telesync.wifi.ui.formatDateTimeCompact
import com.telesync.wifi.ui.formatTimeShort
import com.telesync.wifi.ui.friendlyFolderBadge
import com.telesync.wifi.ui.theme.TeleSyncRadius
import com.telesync.wifi.ui.theme.TeleSyncSpacing
import com.telesync.wifi.ui.theme.TeleSyncThemeTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun QueueScreen(
    viewModel: MainViewModel,
    requestedFilterTab: Int = -1,
    onFilterConsumed: () -> Unit = {},
    onMultiSelectChanged: (Boolean) -> Unit = {}
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    val haptic = LocalHapticFeedback.current

    val settings by viewModel.settings.collectAsState()
    val accountProfile by viewModel.accountProfile.collectAsState()
    val syncState by viewModel.syncState.collectAsState()
    val counts by viewModel.counts.collectAsState()
    val pendingItems by viewModel.pendingItems.collectAsState()
    val completedItems by viewModel.completedItems.collectAsState()
    val failedItems by viewModel.failedItems.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var isGridMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var inspectedItem by remember { mutableStateOf<UploadItemEntity?>(null) }
    var showBulkMenuSheet by remember { mutableStateOf(false) }

    LaunchedEffect(requestedFilterTab) {
        if (requestedFilterTab in 0..2) {
            selectedTab = requestedFilterTab
            selectedIds = emptySet()
            onFilterConsumed()
        }
    }

    val isMultiSelect = selectedIds.isNotEmpty()
    LaunchedEffect(isMultiSelect) {
        onMultiSelectChanged(isMultiSelect)
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addManualFiles(uris)
    }

    val totalPending = counts.pending + counts.uploading
    val rawList = when (selectedTab) {
        0 -> pendingItems
        1 -> completedItems
        else -> failedItems
    }
    val filteredList = remember(rawList, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) rawList
        else rawList.filter {
            it.displayName.contains(q, ignoreCase = true) ||
                (it.folderName?.contains(q, ignoreCase = true) == true)
        }
    }

    val groupedByDate = remember(filteredList) {
        filteredList.groupBy { item ->
            val ts = if (item.status == UploadStatus.COMPLETED) item.completedAt ?: item.lastModified else item.lastModified
            formatDateGroupHeader(ts)
        }.toList()
    }

    val maxUploadLimit = if (accountProfile?.isPremium == true) {
        TELEGRAM_STANDARD_LIMIT_BYTES * 2L
    } else {
        TELEGRAM_STANDARD_LIMIT_BYTES
    }

    val selectedBytes = remember(selectedIds, rawList) {
        rawList.filter { it.id in selectedIds }.sumOf { it.sizeBytes }
    }

    fun toggleSelection(id: Long) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = TeleSyncSpacing.Gutter)
        ) {
            Spacer(Modifier.height(8.dp))

            // 1. Header — Switches seamlessly between Normal & Multi-Select mode
            if (isMultiSelect) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel selection",
                            tint = c.textPrimary,
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .clickable { selectedIds = emptySet() }
                        )
                        Text(
                            text = "${selectedIds.size} selected",
                            style = ty.headingScreen,
                            color = c.textPrimary
                        )
                    }
                    Text(
                        text = if (selectedIds.size == filteredList.size) "Clear" else "Select all",
                        style = ty.titleRow,
                        color = c.brandPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(TeleSyncRadius.SM))
                            .clickable {
                                selectedIds = if (selectedIds.size == filteredList.size) {
                                    emptySet()
                                } else {
                                    filteredList.map { it.id }.toSet()
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Queue", style = ty.headingScreen, color = c.textPrimary)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.bouncyClickable { filePicker.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(TeleSyncRadius.Pill),
                            color = c.brandTint,
                            border = BorderStroke(1.dp, c.brandBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = c.brandPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Add Files",
                                    style = ty.labelPill,
                                    color = c.brandPrimary
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .size(32.dp)
                                .bouncyClickable { showBulkMenuSheet = true },
                            shape = CircleShape,
                            color = c.bgSurface,
                            border = BorderStroke(1.dp, c.borderHairline)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreHoriz,
                                    contentDescription = "Queue options",
                                    tint = c.textPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 2. Segmented Switcher (Pending / Uploaded / Failed)
            SegmentedTabTrack(
                options = listOf(
                    "Pending ${formatCompactCount(totalPending)}",
                    "Uploaded ${formatCompactCount(counts.completed)}",
                    "Failed ${counts.failed}"
                ),
                selectedIndex = selectedTab,
                onSelect = { idx ->
                    selectedTab = idx
                    selectedIds = emptySet()
                },
                highlightColorAtIndex = { idx ->
                    if (idx == 2 && counts.failed > 0) c.statusError else null
                }
            )

            Spacer(Modifier.height(10.dp))

            // 3. Search + List/Grid Switcher Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isMultiSelect) {
                    val datePreview = groupedByDate.firstOrNull()?.first.orEmpty()
                    Text(
                        text = listOf(datePreview, "${formatBytes(selectedBytes)} selected")
                            .filter { it.isNotBlank() }
                            .joinToString("  ·  "),
                        style = ty.bodyCompact,
                        color = c.textSecondary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp),
                        shape = RoundedCornerShape(TeleSyncRadius.MD),
                        color = c.bgSurface,
                        border = BorderStroke(1.dp, c.borderHairline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = c.textTertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (searchQuery.isEmpty()) {
                                    val tabWord = when (selectedTab) {
                                        0 -> "pending"
                                        1 -> "uploaded"
                                        else -> "failed"
                                    }
                                    Text(
                                        text = "Search ${rawList.size} $tabWord files…",
                                        style = ty.bodyCompact,
                                        color = c.textTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = ty.bodyCompact.copy(color = c.textPrimary),
                                    cursorBrush = SolidColor(c.brandPrimary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    tint = c.textTertiary,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { searchQuery = "" }
                                )
                            }
                        }
                    }
                }

                // List / Grid View Switcher
                Surface(
                    shape = RoundedCornerShape(TeleSyncRadius.MD),
                    color = c.bgSurface,
                    border = BorderStroke(1.dp, c.borderHairline)
                ) {
                    Row(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        ViewModeIconButton(
                            icon = Icons.Rounded.ViewAgenda,
                            selected = !isGridMode,
                            contentDescription = "List view",
                            onClick = { isGridMode = false }
                        )
                        ViewModeIconButton(
                            icon = Icons.Rounded.GridView,
                            selected = isGridMode,
                            contentDescription = "Grid view",
                            onClick = { isGridMode = true }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 4. Content Feed (Pull-to-Refresh + List OR 3x3 Photo Grid)
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { viewModel.pullToRefreshDashboard() },
                modifier = Modifier.weight(1f)
            ) {
                if (filteredList.isEmpty()) {
                    QueueEmptyState(
                        selectedTab = selectedTab,
                        hasSearchQuery = searchQuery.isNotBlank(),
                        skippedCount = counts.skipped,
                        onAddFiles = { filePicker.launch(arrayOf("*/*")) },
                        onRestoreSkipped = { viewModel.restoreSkipped() },
                        onClearSearch = { searchQuery = "" }
                    )
                } else if (isGridMode) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = if (isMultiSelect) 84.dp else 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        groupedByDate.forEach { (dateLabel, itemsInGroup) ->
                            item(span = { GridItemSpan(3) }, key = "gh_$dateLabel") {
                                Text(
                                    text = dateLabel,
                                    style = ty.labelCaption,
                                    color = c.textTertiary,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                )
                            }
                            items(itemsInGroup, key = { it.id }) { item ->
                                val isChecked = item.id in selectedIds
                                QueueGridTile(
                                    item = item,
                                    isMultiSelect = isMultiSelect,
                                    isSelected = isChecked,
                                    isOversized = item.sizeBytes > maxUploadLimit,
                                    onTap = {
                                        if (isMultiSelect) toggleSelection(item.id)
                                        else inspectedItem = item
                                    },
                                    onLongPress = {
                                        if (selectedTab != 1) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            toggleSelection(item.id)
                                        }
                                    }
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = if (isMultiSelect) 84.dp else 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        groupedByDate.forEach { (dateLabel, itemsInGroup) ->
                            item(key = "lh_$dateLabel") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = dateLabel,
                                        style = ty.labelCaption,
                                        color = c.textTertiary,
                                        modifier = Modifier.padding(start = 2.dp)
                                    )
                                    HairlineGroupSurface(cornerRadius = TeleSyncRadius.LG) {
                                        itemsInGroup.forEachIndexed { idx, item ->
                                            val liveBytes = if (item.status == UploadStatus.UPLOADING) {
                                                syncState.activeItemUploadedBytes[item.id] ?: item.uploadedBytes
                                            } else {
                                                item.uploadedBytes
                                            }
                                            QueueMediaRow(
                                                item = item,
                                                liveUploadedBytes = liveBytes,
                                                isMultiSelect = isMultiSelect,
                                                isSelected = item.id in selectedIds,
                                                isOversized = item.sizeBytes > maxUploadLimit,
                                                onTap = {
                                                    if (isMultiSelect) toggleSelection(item.id)
                                                    else inspectedItem = item
                                                },
                                                onLongPress = {
                                                    if (selectedTab != 1) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        toggleSelection(item.id)
                                                    }
                                                }
                                            )
                                            if (idx < itemsInGroup.lastIndex) {
                                                HairlineDivider(modifier = Modifier.padding(start = 66.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (rawList.size >= 300) {
                            item(key = "cap_note") {
                                Text(
                                    text = "Showing latest 300 items for smooth scrolling. All ${formatCount(totalPending)} pending files remain safely queued.",
                                    style = ty.labelCaption,
                                    color = c.textTertiary,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Floating Dark Bulk Bar (Screen 05 — Multi-Select)
        AnimatedVisibility(
            visible = isMultiSelect,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = TeleSyncSpacing.Gutter, vertical = 12.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(TeleSyncRadius.LG),
                color = c.bulkBarBg,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${selectedIds.size} file${if (selectedIds.size == 1) "" else "s"} · ${formatBytes(selectedBytes)}",
                        style = ty.monoCompact.copy(fontSize = 12.sp),
                        color = c.bulkBarText,
                        maxLines = 1
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.bouncyClickable {
                                viewModel.skipSelectedItems(selectedIds)
                                selectedIds = emptySet()
                            },
                            shape = RoundedCornerShape(TeleSyncRadius.Pill),
                            color = Color.White.copy(alpha = 0.12f)
                        ) {
                            Text(
                                text = "Skip",
                                style = ty.labelPill,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                        Surface(
                            modifier = Modifier.bouncyClickable {
                                viewModel.syncSelectedNow(selectedIds)
                                selectedIds = emptySet()
                            },
                            shape = RoundedCornerShape(TeleSyncRadius.Pill),
                            color = c.brandPrimary
                        ) {
                            Text(
                                text = "Sync now",
                                style = ty.labelPill,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Sheet 1 — File Inspector Modal Bottom Sheet
    inspectedItem?.let { item ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val isOversized = item.sizeBytes > maxUploadLimit
        ModalBottomSheet(
            onDismissRequest = { inspectedItem = null },
            sheetState = sheetState,
            containerColor = c.bgSurface,
            shape = RoundedCornerShape(topStart = TeleSyncRadius.Sheet, topEnd = TeleSyncRadius.Sheet),
            dragHandle = { SheetDragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MediaPreview16x9(
                    uriString = item.uriString,
                    fileName = item.displayName,
                    mimeType = item.mimeType
                )

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = item.displayName,
                        style = ty.headingSection,
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val ts = if (item.status == UploadStatus.COMPLETED) item.completedAt ?: item.lastModified else item.lastModified
                    Text(
                        text = "${friendlyFolderBadge(item.folderName)} · ${formatBytes(item.sizeBytes)} · ${formatDateTimeCompact(ts)}",
                        style = ty.labelCaption,
                        color = c.textSecondary
                    )
                }

                // Diagnostic callout (oversized or explicit error or uploaded confirmation)
                if (isOversized || !item.errorMessage.isNullOrBlank()) {
                    HairlineGroupSurface(
                        cornerRadius = TeleSyncRadius.MD,
                        backgroundColor = c.statusErrorTint,
                        borderColor = c.statusErrorBorder,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Text(
                            text = if (isOversized) "Exceeds ${if (accountProfile?.isPremium == true) "4 GB" else "2 GB"} Telegram upload limit" else "Upload diagnostic",
                            style = ty.titleRow,
                            color = c.statusError
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.errorMessage?.takeIf { it.isNotBlank() }
                                ?: "Telegram caps standard accounts at 2 GB (4 GB with Premium). Skip this file or trim it below 2 GB.",
                            style = ty.bodyCompact,
                            color = c.textPrimary
                        )
                    }
                } else if (item.telegramMessageId != null) {
                    HairlineGroupSurface(
                        cornerRadius = TeleSyncRadius.MD,
                        backgroundColor = c.statusSuccessTint,
                        borderColor = c.statusSuccessBorder,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Text(
                            text = "Archived in Private Channel · msg #${formatCount(item.telegramMessageId.toInt())}",
                            style = ty.bodyCompact,
                            color = c.statusSuccess
                        )
                    }
                }

                // Metadata Key/Value Table
                HairlineGroupSurface(cornerRadius = TeleSyncRadius.MD) {
                    InspectorMetaRow("Folder", friendlyFolderBadge(item.folderName))
                    HairlineDivider()
                    InspectorMetaRow(
                        "Destination",
                        settings.targetChannelTitle.takeIf { it.isNotBlank() }?.let { "Private Channel: $it" } ?: "Not configured"
                    )
                    HairlineDivider()
                    InspectorMetaRow(
                        "Transfer mode",
                        if (settings.sendAsOriginalDocument) "Uncompressed File" else "Smart Media Preview"
                    )
                    HairlineDivider()
                    InspectorMetaRow(
                        "Telegram ID",
                        item.telegramMessageId?.let { "#${formatCount(it.toInt())}" } ?: "Not uploaded yet",
                        monoValue = true
                    )
                }

                // Footer Actions
                if (item.status != UploadStatus.COMPLETED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.skipQueueItem(item.id)
                                inspectedItem = null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                            border = BorderStroke(1.dp, c.borderHairline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.bgSurface,
                                contentColor = c.textPrimary
                            )
                        ) {
                            Text("Skip file", style = ty.titleRow)
                        }
                        Button(
                            onClick = {
                                viewModel.retrySingleItem(item.id)
                                inspectedItem = null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.brandPrimary,
                                contentColor = Color.White
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (item.status == UploadStatus.FAILED) "Retry upload" else "Sync now",
                                style = ty.titleRow,
                                color = Color.White
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // Bulk Actions Menu Sheet
    if (showBulkMenuSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showBulkMenuSheet = false },
            sheetState = sheetState,
            containerColor = c.bgSurface,
            shape = RoundedCornerShape(topStart = TeleSyncRadius.Sheet, topEnd = TeleSyncRadius.Sheet),
            dragHandle = { SheetDragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Queue actions", style = ty.headingScreen, color = c.textPrimary)
                HairlineGroupSurface(cornerRadius = TeleSyncRadius.LG) {
                    BulkMenuRow(
                        icon = Icons.Rounded.Refresh,
                        tint = c.brandPrimary,
                        title = "Retry all failed (${counts.failed})",
                        subtitle = "Requeue failed files and start sync on trusted Wi-Fi",
                        enabled = counts.failed > 0,
                        onClick = {
                            showBulkMenuSheet = false
                            viewModel.retryFailed()
                        }
                    )
                    HairlineDivider()
                    BulkMenuRow(
                        icon = Icons.Rounded.FastForward,
                        tint = c.textSecondary,
                        title = "Skip all pending (${formatCount(totalPending)})",
                        subtitle = "Mark current backlog skipped so only future files upload",
                        enabled = totalPending > 0,
                        onClick = {
                            showBulkMenuSheet = false
                            viewModel.skipAllPending()
                        }
                    )
                    HairlineDivider()
                    BulkMenuRow(
                        icon = Icons.Rounded.Restore,
                        tint = c.brandPrimary,
                        title = "Restore skipped (${counts.skipped})",
                        subtitle = "Return skipped items back to the pending queue",
                        enabled = counts.skipped > 0,
                        onClick = {
                            showBulkMenuSheet = false
                            viewModel.restoreSkipped()
                        }
                    )
                    HairlineDivider()
                    BulkMenuRow(
                        icon = Icons.Rounded.DeleteSweep,
                        tint = c.statusError,
                        title = "Clear uploaded history",
                        subtitle = "Hide completed items here without re-uploading them",
                        enabled = completedItems.isNotEmpty(),
                        onClick = {
                            showBulkMenuSheet = false
                            viewModel.hideCompletedHistory()
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun ViewModeIconButton(
    icon: ImageVector,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) c.brandTint else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) c.brandPrimary else c.textTertiary,
            modifier = Modifier.size(17.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QueueMediaRow(
    item: UploadItemEntity,
    liveUploadedBytes: Long,
    isMultiSelect: Boolean,
    isSelected: Boolean,
    isOversized: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    val isUploading = item.status == UploadStatus.UPLOADING
    val progressFrac = if (isUploading && item.sizeBytes > 0L) {
        (liveUploadedBytes.toFloat() / item.sizeBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val pct = (progressFrac * 100f).toInt()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) c.brandTint.copy(alpha = 0.55f) else Color.Transparent)
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(modifier = Modifier.size(42.dp)) {
            MediaThumbnail(
                uriString = item.uriString,
                fileName = item.displayName,
                mimeType = item.mimeType,
                size = 42.dp,
                cornerRadius = TeleSyncRadius.Thumb
            )
            if (isMultiSelect) {
                SelectionCircleOverlay(
                    selected = isSelected,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.displayName,
                style = ty.bodyCompact.copy(fontSize = 12.5.sp),
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val ts = if (item.status == UploadStatus.COMPLETED) item.completedAt ?: item.lastModified else item.lastModified
            Text(
                text = "${friendlyFolderBadge(item.folderName)} · ${formatBytes(item.sizeBytes)} · ${formatTimeShort(ts)}",
                style = ty.labelCaption,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isUploading) {
                Spacer(Modifier.height(2.dp))
                LinearProgressIndicator(
                    progress = { progressFrac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(TeleSyncRadius.Pill)),
                    color = c.brandPrimary,
                    trackColor = c.bgSubtle,
                    strokeCap = StrokeCap.Round
                )
            }
        }

        // Right Status Pill
        when {
            isUploading -> CompactBadge(
                label = "$pct%",
                textColor = c.brandPrimary,
                backgroundColor = c.brandTint,
                borderColor = c.brandBorder
            )
            isOversized && item.status != UploadStatus.COMPLETED -> CompactBadge(
                label = "> 2 GB",
                textColor = c.statusPaused,
                backgroundColor = c.statusPausedTint,
                borderColor = c.statusPausedBorder
            )
            item.status == UploadStatus.FAILED -> CompactBadge(
                label = "Failed",
                textColor = c.statusError,
                backgroundColor = c.statusErrorTint,
                borderColor = c.statusErrorBorder
            )
            item.status == UploadStatus.PAUSED_WRONG_WIFI -> CompactBadge(
                label = "Paused",
                textColor = c.statusPaused,
                backgroundColor = c.statusPausedTint,
                borderColor = c.statusPausedBorder
            )
            item.status == UploadStatus.COMPLETED -> CompactBadge(
                label = "Saved",
                textColor = c.statusSuccess,
                backgroundColor = c.statusSuccessTint,
                borderColor = c.statusSuccessBorder
            )
            else -> CompactBadge(
                label = "Queued",
                textColor = c.textSecondary,
                backgroundColor = c.bgSubtle
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QueueGridTile(
    item: UploadItemEntity,
    isMultiSelect: Boolean,
    isSelected: Boolean,
    isOversized: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(TeleSyncRadius.Thumb))
            .then(
                if (isSelected) Modifier.border(2.dp, c.brandPrimary, RoundedCornerShape(TeleSyncRadius.Thumb))
                else Modifier
            )
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
    ) {
        MediaThumbnail(
            uriString = item.uriString,
            fileName = item.displayName,
            mimeType = item.mimeType,
            size = null,
            cornerRadius = TeleSyncRadius.Thumb,
            showDurationOverlay = true,
            modifier = Modifier.fillMaxSize()
        )
        // Always pin selection ring cleanly to TopEnd (fixes PDF/ZIP dot placement from Figma)
        if (isMultiSelect) {
            SelectionCircleOverlay(
                selected = isSelected,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            )
        } else if (isOversized && item.status != UploadStatus.COMPLETED) {
            CompactBadge(
                label = "> 2 GB",
                textColor = c.statusPaused,
                backgroundColor = c.statusPausedTint,
                borderColor = c.statusPausedBorder,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
            )
        } else if (item.status == UploadStatus.FAILED) {
            CompactBadge(
                label = "Failed",
                textColor = c.statusError,
                backgroundColor = c.statusErrorTint,
                borderColor = c.statusErrorBorder,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
            )
        }
    }
}

@Composable
private fun SelectionCircleOverlay(
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val c = TeleSyncThemeTokens.colors
    Box(
        modifier = modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(if (selected) c.brandPrimary else Color(0x660B0F14))
            .border(1.5.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Selected",
                tint = Color.White,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun InspectorMetaRow(
    label: String,
    value: String,
    monoValue: Boolean = false
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = ty.labelCaption, color = c.textTertiary)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = if (monoValue) ty.monoCompact else ty.bodyCompact,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BulkMenuRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) tint else c.textTertiary,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                style = ty.titleRow,
                color = if (enabled) c.textPrimary else c.textTertiary
            )
            Text(
                text = subtitle,
                style = ty.labelCaption,
                color = if (enabled) c.textSecondary else c.textTertiary
            )
        }
    }
}

@Composable
private fun QueueEmptyState(
    selectedTab: Int,
    hasSearchQuery: Boolean,
    skippedCount: Int,
    onAddFiles: () -> Unit,
    onRestoreSkipped: () -> Unit,
    onClearSearch: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 36.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        HairlineGroupSurface(
            cornerRadius = TeleSyncRadius.LG,
            contentPadding = PaddingValues(20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudDone,
                    contentDescription = null,
                    tint = c.statusSuccess,
                    modifier = Modifier.size(32.dp)
                )
                val (title, copy) = when {
                    hasSearchQuery -> "No matching files" to "Try a different filename or clear the search filter."
                    selectedTab == 0 -> "Nothing waiting to upload" to "New photos, videos, and files from your watched folders will appear here."
                    selectedTab == 1 -> "No upload history shown" to "Completed backups appear here with their Telegram message ID."
                    else -> "Zero failed uploads" to "All attempted transfers completed cleanly."
                }
                Text(text = title, style = ty.headingSection, color = c.textPrimary)
                Text(text = copy, style = ty.bodyDefault, color = c.textSecondary)
                Spacer(Modifier.height(4.dp))
                if (hasSearchQuery) {
                    OutlinedButton(
                        onClick = onClearSearch,
                        shape = RoundedCornerShape(TeleSyncRadius.MD),
                        border = BorderStroke(1.dp, c.borderHairline)
                    ) {
                        Text("Clear search", style = ty.bodyCompact, color = c.textPrimary)
                    }
                } else if (selectedTab == 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onAddFiles,
                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                            border = BorderStroke(1.dp, c.brandBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.brandTint,
                                contentColor = c.brandPrimary
                            )
                        ) {
                            Text("+ Add Files", style = ty.bodyCompact)
                        }
                        if (skippedCount > 0) {
                            OutlinedButton(
                                onClick = onRestoreSkipped,
                                shape = RoundedCornerShape(TeleSyncRadius.MD),
                                border = BorderStroke(1.dp, c.borderHairline)
                            ) {
                                Text("Restore $skippedCount skipped", style = ty.bodyCompact, color = c.textPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}
