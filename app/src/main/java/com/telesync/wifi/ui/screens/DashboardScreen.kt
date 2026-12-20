package com.telesync.wifi.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import com.telesync.wifi.ui.components.BackupCardGradient
import com.telesync.wifi.ui.components.CloudRow
import com.telesync.wifi.ui.components.TeleSyncBrandMark
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.telesync.wifi.data.db.UploadItemEntity
import com.telesync.wifi.data.prefs.AppThemeMode
import com.telesync.wifi.sync.SyncPhase
import com.telesync.wifi.telegram.TelegramAuthState
import com.telesync.wifi.ui.MainViewModel
import com.telesync.wifi.ui.components.AnimatedStatNumber
import com.telesync.wifi.ui.components.HairlineDivider
import com.telesync.wifi.ui.components.HairlineGroupSurface
import com.telesync.wifi.ui.components.MediaThumbnail
import com.telesync.wifi.ui.components.SegmentedTabTrack
import com.telesync.wifi.ui.components.SheetDragHandle
import com.telesync.wifi.ui.components.bouncyClickable
import com.telesync.wifi.ui.formatBytes
import com.telesync.wifi.ui.formatCount
import com.telesync.wifi.ui.formatCountdown
import com.telesync.wifi.ui.formatSpeed
import com.telesync.wifi.ui.theme.TeleSyncRadius
import com.telesync.wifi.ui.theme.TeleSyncSpacing
import com.telesync.wifi.ui.theme.TeleSyncThemeTokens

private enum class HeroVisualState {
    ERROR_HALTED,
    CAPTIVE_PORTAL,
    ACTIVE_UPLOAD,
    RATE_LIMITED,
    WRONG_WIFI,
    ALL_CAUGHT_UP,
    READY
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    onOpenQueue: (Int) -> Unit,
    onOpenFolders: () -> Unit,
    onOpenSetup: (Boolean) -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    val context = LocalContext.current

    val settings by viewModel.settings.collectAsState()
    val wifiState by viewModel.wifiState.collectAsState()
    val authState by viewModel.authState.collectAsState()
    val syncState by viewModel.syncState.collectAsState()
    val counts by viewModel.counts.collectAsState()
    val pendingItems by viewModel.pendingItems.collectAsState()
    val completedItems by viewModel.completedItems.collectAsState()
    val watchedFolders by viewModel.watchedFolders.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val lastTestReceipt by viewModel.lastTestReceipt.collectAsState()

    var showToolsSheet by remember { mutableStateOf(false) }
    var showSkipAllDialog by remember { mutableStateOf(false) }
    var locationBannerDismissed by remember { mutableStateOf(false) }
    LaunchedEffect(wifiState.isLocationEnabled) {
        if (wifiState.isLocationEnabled) locationBannerDismissed = false
    }
    // Mandatory Google Play Prominent Disclosure before requesting Foreground or Background Location
    var pendingLocationDisclosureForBackground by remember { mutableStateOf<Boolean?>(null) }

    val trustedSsids = settings.allTrustedSsids
    val matchedSsid = wifiState.matchedTrustedSsid(trustedSsids)
    val onTrustedWifi = matchedSsid != null
    val totalPending = counts.pending + counts.uploading
    val targetSsidLabel = matchedSsid ?: settings.primarySsidLabel
    val channelTitle = syncState.verifiedChannelTitle
        ?.takeIf { it.isNotBlank() }
        ?: settings.targetChannelTitle

    val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else true
    val batteryUnrestricted = remember(isRefreshing) {
        viewModel.isBatteryOptimizationIgnored()
    }

    val filePicker = rememberBackupPicker(viewModel)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshWifi()
    }

    val hasAuthError = authState is TelegramAuthState.Error
    val heroState = when {
        syncState.phase == SyncPhase.STOPPED_WITH_ERROR || hasAuthError -> HeroVisualState.ERROR_HALTED
        syncState.phase == SyncPhase.RATE_LIMITED -> HeroVisualState.RATE_LIMITED
        syncState.isActive -> HeroVisualState.ACTIVE_UPLOAD
        onTrustedWifi && wifiState.needsCaptivePortalLogin -> HeroVisualState.CAPTIVE_PORTAL
        !onTrustedWifi && trustedSsids.isNotEmpty() -> HeroVisualState.WRONG_WIFI
        settings.isFullyConfigured && totalPending == 0 && counts.failed == 0 -> HeroVisualState.ALL_CAUGHT_UP
        else -> HeroVisualState.READY
    }

    val currentItemThumb = remember(syncState.currentFileName, pendingItems) {
        syncState.currentFileName?.let { name -> pendingItems.firstOrNull { it.displayName == name } }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.pullToRefreshDashboard() },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = TeleSyncSpacing.Gutter,
                end = TeleSyncSpacing.Gutter,
                top = 8.dp,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "header") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TeleSyncBrandMark()
                    Spacer(Modifier.width(8.dp))
                    Text("Tele Cloud", style = ty.headingScreen, color = c.textPrimary)
                    Spacer(Modifier.width(8.dp))
                    val tint = if (onTrustedWifi) c.statusSuccess else c.textSecondary
                    Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable { onOpenSetup(false) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                        Icon(if (wifiState.isConnectedToWifi) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                            null, tint = tint, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(matchedSsid ?: wifiState.currentSsid ?: if (wifiState.isConnectedToWifi) "Wi-Fi" else "Offline",
                            style = ty.labelCaption, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { showToolsSheet = true }) {
                        Icon(Icons.Outlined.Tune, "Quick tools", tint = c.textPrimary)
                    }
                }
            }
            item(key = "backup_summary") {
                val running = syncState.isActive
                val complete = heroState == HeroVisualState.ALL_CAUGHT_UP
                val halted = heroState == HeroVisualState.ERROR_HALTED
                val waiting = heroState == HeroVisualState.WRONG_WIFI
                val limited = heroState == HeroVisualState.RATE_LIMITED
                val portal = heroState == HeroVisualState.CAPTIVE_PORTAL
                val ready = settings.hasTelegramApiCredentials && settings.targetChannelId != 0L
                val error = syncState.lastError ?: (authState as? TelegramAuthState.Error)?.message
                val verify = authState != TelegramAuthState.Ready || error?.contains("channel", true) == true
                val session = running && syncState.sessionTotalCount > 0
                val total = if (session) syncState.sessionTotalCount else counts.completed + totalPending + counts.failed
                val done = if (session) syncState.sessionUploadedCount else counts.completed
                val fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                val title = when {
                    halted -> "Needs attention"
                    limited -> "Telegram cooldown"
                    running -> "Backing up"
                    !ready -> "Finish setup"
                    portal -> "Sign in to Wi-Fi"
                    waiting -> "Waiting for Wi-Fi"
                    counts.failed > 0 && totalPending == 0 -> "Review failed files"
                    complete && total > 0 -> "All caught up"
                    else -> "Ready to back up"
                }
                val action = when {
                    running -> "Stop sync"
                    halted && verify || !ready -> "Open setup"
                    portal -> "Open Wi-Fi login"
                    waiting -> "Wi-Fi settings"
                    halted || (totalPending == 0 && counts.failed > 0) -> "Retry failed"
                    complete -> "Scan for files"
                    else -> "Sync now"
                }
                val go: () -> Unit = {
                    when {
                        running -> viewModel.stopSync()
                        halted && verify || !ready -> onOpenSetup(false)
                        portal -> viewModel.openCaptivePortalLogin()
                        waiting -> onOpenSetup(false)
                        halted || (totalPending == 0 && counts.failed > 0) -> viewModel.retryFailed()
                        complete -> viewModel.scanFoldersNow()
                        else -> viewModel.syncNow()
                    }
                }
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(23.dp))) {
                    BackupCardGradient(Modifier.matchParentSize())
                    Column(Modifier.fillMaxWidth().padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CloudUpload, null, tint = c.brandDeep, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(title, Modifier.fillMaxWidth(.70f), style = ty.titleRow, color = c.brandDeep)
                        }
                        Spacer(Modifier.height(7.dp))
                        val number = when {
                            limited -> formatCountdown(syncState.rateLimitSecondsRemaining)
                            total == 0 -> if (ready) "Ready" else "Setup"
                            else -> "${(fraction * 100).toInt()}%"
                        }
                        Text(number, style = ty.displayHero.copy(fontSize = if (number.length > 4) 36.sp else 48.sp,
                            lineHeight = 58.sp, letterSpacing = (-1.6).sp), color = c.textPrimary)
                        Text(if (total == 0) "No files queued" else "${formatCount(done)} of ${formatCount(total)} files",
                            style = ty.bodyCompact, color = c.textPrimary)
                        Spacer(Modifier.height(20.dp))
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(7.dp)
                            .clip(RoundedCornerShape(8.dp)), color = c.brandPrimary, trackColor = c.bgSurface.copy(alpha = .65f))
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val speed = syncState.currentSpeedBytesPerSec
                            val remaining = (counts.pendingBytes - syncState.activeItemUploadedBytes.values.sum()).coerceAtLeast(0)
                            val detail = when {
                                limited -> "Resumes automatically"
                                running && speed > 0 && remaining > 0 -> "About ${(remaining / speed / 60).coerceAtLeast(1)} min left"
                                running && !session -> syncState.statusDetail
                                session -> "This backup"
                                else -> "All backups"
                            }
                            Text(detail, Modifier.weight(1f), style = ty.labelCaption, color = c.textPrimary, maxLines = 2)
                            Text("${formatCount(totalPending)} pending", style = ty.labelPill, color = c.textPrimary)
                        }
                    }
                    IconButton(onClick = go, modifier = Modifier.align(Alignment.TopEnd).padding(14.dp)
                        .background(c.bgSurface, CircleShape)) {
                        Icon(when {
                            running -> Icons.Rounded.Pause
                            complete || halted -> Icons.Rounded.Refresh
                            else -> Icons.Rounded.PlayArrow
                        }, action, tint = c.brandPrimary)
                    }
                }
                if (!running) {
                    Spacer(Modifier.height(8.dp))
                    if (halted && !error.isNullOrBlank()) {
                        Text(error, style = ty.bodyCompact, color = c.statusError)
                    }
                    if (waiting && ready && wifiState.isConnectedToWifi) {
                        wifiState.currentSsid?.takeIf { it.isNotBlank() }?.let { ssid ->
                            PrimaryHeroButton("Trust $ssid & upload", Icons.Rounded.Wifi) {
                                viewModel.useCurrentWifiAndUploadNow(true)
                            }
                        }
                        TextButton(onClick = { viewModel.useCurrentWifiAndUploadNow(false) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Upload once on this Wi-Fi", style = ty.titleRow, color = c.brandPrimary)
                        }
                    } else if (!complete || totalPending > 0) {
                        PrimaryHeroButton(action, Icons.Rounded.Sync, go)
                    }
                }
            }
            // 4. Hairline-Open 3-Column Telemetry Strip
            item(key = "telemetry") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HairlineDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val firstLabel = when (heroState) {
                            HeroVisualState.ACTIVE_UPLOAD -> "Remaining"
                            HeroVisualState.CAPTIVE_PORTAL -> "Held"
                            HeroVisualState.WRONG_WIFI -> "Queued"
                            else -> "Pending"
                        }
                        val firstColor = when (heroState) {
                            HeroVisualState.CAPTIVE_PORTAL, HeroVisualState.WRONG_WIFI -> c.statusPaused
                            else -> c.brandPrimary
                        }
                        TelemetryColumn(
                            label = firstLabel,
                            count = totalPending,
                            subtitle = formatBytes(counts.pendingBytes),
                            numberColor = firstColor,
                            onClick = { onOpenQueue(0) },
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryColumn(
                            label = "Uploaded",
                            count = counts.completed,
                            subtitle = formatBytes(counts.completedBytes),
                            numberColor = c.statusSuccess,
                            onClick = { onOpenQueue(1) },
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryColumn(
                            label = "Failed",
                            count = counts.failed,
                            subtitle = if (counts.failed > 0) "Action needed" else "All clear",
                            numberColor = if (counts.failed > 0) c.statusError else c.textPrimary,
                            onClick = { onOpenQueue(2) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HairlineDivider()
                }
            }

            if (syncState.isActive && syncState.currentFileName != null) {
                item(key = "current_upload") {
                    val bytes = syncState.currentTotalBytes
                    val sent = syncState.currentUploadedBytes
                    val progress = if (bytes > 0) (sent.toFloat() / bytes).coerceIn(0f, 1f) else 0f
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Uploading now", style = ty.headingSection, color = c.textPrimary)
                            Text(formatSpeed(syncState.currentSpeedBytesPerSec), style = ty.labelPill, color = c.brandPrimary)
                        }
                        Row(Modifier.fillMaxWidth().clickable { onOpenQueue(0) }, verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            currentItemThumb?.let {
                                MediaThumbnail(uriString = it.uriString, fileName = it.displayName, mimeType = it.mimeType,
                                    size = 62.dp, cornerRadius = 14.dp)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row {
                                    Text(syncState.currentFileName.orEmpty(), Modifier.weight(1f), style = ty.titleRow,
                                        color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (bytes > 0) Text("${(100 * progress).toInt()}%", style = ty.labelPill, color = c.brandPrimary)
                                }
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(),
                                    color = c.brandPrimary, trackColor = c.borderHairline)
                                Text("${formatBytes(sent)} of ${formatBytes(bytes)}", style = ty.labelCaption, color = c.textSecondary)
                            }
                        }
                    }
                }
            }
            item(key = "contextual_banner") {
                when {
                    settings.autoSyncEnabled && !syncState.isActive && !wifiState.locationPermissionGranted -> {
                        PermissionNoticeBanner(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Location permission required",
                            subtitle = "Android requires Location permission to read your Wi-Fi name for auto-sync.",
                            actionLabel = "Grant",
                            onAction = {
                                pendingLocationDisclosureForBackground = false
                            }
                        )
                    }

                    settings.autoSyncEnabled &&
                        !syncState.isActive &&
                        !wifiState.isLocationEnabled &&
                        wifiState.currentSsid.isNullOrBlank() &&
                        !locationBannerDismissed -> {
                        PermissionNoticeBanner(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Turn on Location for automatic sync",
                            subtitle = "Android hides Wi-Fi names while Location is off. Manual uploads still work.",
                            actionLabel = "Enable",
                            onAction = {
                                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                            },
                            onDismiss = { locationBannerDismissed = true }
                        )
                    }

                    settings.autoSyncEnabled && !syncState.isActive && !wifiState.backgroundLocationGranted -> {
                        PermissionNoticeBanner(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Background Location off",
                            subtitle = "Allow all the time for silent $targetSsidLabel sync.",
                            actionLabel = "Fix",
                            onAction = {
                                pendingLocationDisclosureForBackground = true
                            }
                        )
                    }

                    !notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                        PermissionNoticeBanner(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Notifications disabled",
                            subtitle = "Enable notifications to track live $targetSsidLabel uploads.",
                            actionLabel = "Allow",
                            onAction = {
                                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                            }
                        )
                    }

                    !batteryUnrestricted -> {
                        PermissionNoticeBanner(
                            icon = Icons.Rounded.BatteryChargingFull,
                            title = "Allow unrestricted background battery",
                            subtitle = "Recommended on Infinix XOS 14 so background $targetSsidLabel sync stays alive.",
                            actionLabel = "Allow",
                            onAction = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                }
                            }
                        )
                    }

                    heroState == HeroVisualState.WRONG_WIFI && !wifiState.isConnectedToWifi -> {
                        HairlineGroupSurface(
                            cornerRadius = TeleSyncRadius.CTA,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WifiOff,
                                    contentDescription = null,
                                    tint = c.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Auto-sync resumes automatically as soon as your phone joins $targetSsidLabel.",
                                    style = ty.bodyCompact,
                                    color = c.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            // 6. Photographic Strip ("Up next" or "Recently backed up")
            // Fixed 4-slot Row (zero nested horizontal scroll so swiping Home <-> Queue is 100% buttery)
            val showRecentlyBackedUp = heroState == HeroVisualState.ALL_CAUGHT_UP && completedItems.isNotEmpty()
            val stripItems = if (showRecentlyBackedUp) completedItems.take(4)
                else pendingItems.filterNot { it.id in syncState.activeItemUploadedBytes || it.id == currentItemThumb?.id }.take(4)

            if (stripItems.isNotEmpty()) {
                item(key = "media_strip") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (showRecentlyBackedUp) "Recently backed up" else "Up next",
                                style = ty.headingSection,
                                color = c.textPrimary
                            )
                            Text(
                            text = if (showRecentlyBackedUp) "Open library" else "View queue  →",
                                style = ty.bodyCompact,
                                color = c.brandPrimary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(TeleSyncRadius.SM))
                                    .clickable { onOpenQueue(if (showRecentlyBackedUp) 1 else 0) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            stripItems.forEach { item ->
                                key(item.id) {
                                    UpNextPhotoTile(
                                        item = item,
                                        showCaption = false,
                                        onClick = { onOpenQueue(if (showRecentlyBackedUp) 1 else 0) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            repeat((4 - stripItems.size).coerceAtLeast(0)) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else if (watchedFolders.isEmpty()) {
                item(key = "empty_folders_nudge") {
                    HairlineGroupSurface(
                        cornerRadius = TeleSyncRadius.LG,
                        contentPadding = PaddingValues(16.dp)
                    ) {
                        Text(
                            text = "Choose folders to auto-back up",
                            style = ty.titleRow,
                            color = c.textPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                        text = "Add a folder to automatically back up new files, or choose files once.",
                            style = ty.bodyDefault,
                            color = c.textSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onOpenFolders,
                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                            border = BorderStroke(1.dp, c.brandBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.brandTint,
                                contentColor = c.brandPrimary
                            )
                        ) {
                            Text("Configure Folders", style = ty.bodyCompact)
                        }
                    }
                }
            }
            item(key = "destination") {
                CloudRow(Icons.AutoMirrored.Rounded.Send, channelTitle.ifBlank { "Choose a channel" },
                    if (settings.targetChannelId == 0L) "Set up Telegram backups" else "Telegram backup destination",
                    onClick = { onOpenSetup(true) }, highlighted = true)
            }
        }
    }

    // Sheet 3 — Quick Tools Modal Bottom Sheet
    if (showToolsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showToolsSheet = false },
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
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Quick tools", style = ty.headingScreen, color = c.textPrimary)
                    Text(
                        "Manual actions & queue maintenance without cluttering Home.",
                        style = ty.bodyDefault,
                        color = c.textSecondary
                    )
                }

                HairlineGroupSurface(cornerRadius = TeleSyncRadius.LG) {
                    QuickToolRow(
                        icon = Icons.Rounded.Add,
                        iconTint = c.brandPrimary,
                        title = "Pick files manually",
                        subtitle = "Add individual photos, videos, or PDFs",
                        onClick = {
                            showToolsSheet = false
                        filePicker(false)
                        }
                    )
                    HairlineDivider()
                    QuickToolRow(
                        icon = Icons.Rounded.Refresh,
                        iconTint = c.brandPrimary,
                        title = "Scan watched folders",
                        subtitle = "Check ${watchedFolders.size} folder${if (watchedFolders.size == 1) "" else "s"} for newly added media",
                        onClick = {
                            showToolsSheet = false
                            viewModel.scanFoldersNow()
                        }
                    )
                    HairlineDivider()
                    val receiptSub = lastTestReceipt?.let {
                        "Delivered to ${it.channelTitle} · msg #${formatCount(it.messageId.toInt())} ✓"
                    } ?: "Verify uploads land in your private Telegram channel"
                    QuickToolRow(
                        icon = Icons.AutoMirrored.Rounded.Send,
                        iconTint = c.statusSuccess,
                        title = "Send test message",
                        subtitle = receiptSub,
                        subtitleColor = if (lastTestReceipt != null) c.statusSuccess else c.textSecondary,
                        onClick = { viewModel.sendTestMessageToChannel() }
                    )
                    HairlineDivider()
                    QuickToolRow(
                        icon = Icons.Rounded.FastForward,
                        iconTint = c.textSecondary,
                        title = if (totalPending > 0) "Skip old queue / Restore skipped" else "Restore skipped files",
                        subtitle = if (counts.skipped > 0) {
                            "Clear backlog or restore ${counts.skipped} skipped file${if (counts.skipped == 1) "" else "s"}"
                        } else {
                            "Mark existing queue as skipped so only new files upload"
                        },
                        onClick = {
                            showToolsSheet = false
                            if (totalPending > 0) showSkipAllDialog = true else viewModel.restoreSkipped()
                        }
                    )
                }

                // Appearance selector (Editorial Daylight / Obsidian Vault OLED Dark)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Appearance", style = ty.titleRow, color = c.textPrimary)
                    val themeIndex = when (settings.themeMode) {
                        AppThemeMode.SYSTEM -> 0
                        AppThemeMode.LIGHT -> 1
                        AppThemeMode.DARK -> 2
                    }
                    SegmentedTabTrack(
                        options = listOf("System", "Daylight", "Obsidian Dark"),
                        selectedIndex = themeIndex,
                        onSelect = { idx ->
                            val next = when (idx) {
                                1 -> AppThemeMode.LIGHT
                                2 -> AppThemeMode.DARK
                                else -> AppThemeMode.SYSTEM
                            }
                            viewModel.setThemeMode(next)
                        }
                    )
                }

                Spacer(Modifier.height(6.dp))
            }
        }
    }

    // Mandatory Google Play Prominent In-App Disclosure Dialog for Location / Background Location
    pendingLocationDisclosureForBackground?.let { isBg ->
        AlertDialog(
            onDismissRequest = { pendingLocationDisclosureForBackground = null },
            containerColor = c.bgSurface,
            title = {
                Text(
                    text = if (isBg) "Background Wi-Fi Detection" else "Wi-Fi Name Access Disclosure",
                    style = ty.headingSection,
                    color = c.textPrimary
                )
            },
            text = {
                Text(
                    text = if (isBg) {
                        "Tele Cloud accesses your connected Wi-Fi network name (which Android classifies under Location) in the background, even when the app is closed or not in use, solely to verify you are connected to your trusted Wi-Fi before automatically backing up files to your private Telegram channel.\n\nYour physical GPS location is never collected, stored, tracked, or shared with anyone."
                    } else {
                        "Android requires Location permission for apps to read the name (SSID) of your currently connected Wi-Fi network.\n\nTele Cloud uses this permission strictly on-device to verify your trusted Wi-Fi network and prevent mobile data usage. Your physical location is never collected, stored, or shared."
                    },
                    style = ty.bodyDefault,
                    color = c.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingLocationDisclosureForBackground = null
                        if (isBg) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                context.startActivity(intent)
                            }
                        } else {
                            val perms = buildList {
                                add(Manifest.permission.ACCESS_FINE_LOCATION)
                                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifGranted) {
                                    add(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                            permissionLauncher.launch(perms.toTypedArray())
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.brandPrimary)
                ) {
                    Text("Continue", style = ty.bodyCompact, color = c.textInverse)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLocationDisclosureForBackground = null }) {
                    Text("Not now", color = c.textSecondary)
                }
            }
        )
    }

    if (showSkipAllDialog) {
        AlertDialog(
            onDismissRequest = { showSkipAllDialog = false },
            containerColor = c.bgSurface,
            title = {
                Text("Queue maintenance", style = ty.headingSection, color = c.textPrimary)
            },
            text = {
                Text(
                    "Skip all ${formatCount(totalPending)} currently pending file(s) so only newly added files upload next — or restore ${counts.skipped} previously skipped file(s).",
                    style = ty.bodyDefault,
                    color = c.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSkipAllDialog = false
                        viewModel.skipAllPending()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.brandPrimary)
                ) {
                    Text("Skip All Pending", style = ty.bodyCompact)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (counts.skipped > 0) {
                        TextButton(onClick = {
                            showSkipAllDialog = false
                            viewModel.restoreSkipped()
                        }) {
                            Text("Restore (${counts.skipped})", color = c.brandPrimary)
                        }
                    }
                    TextButton(onClick = { showSkipAllDialog = false }) {
                        Text("Cancel", color = c.textSecondary)
                    }
                }
            }
        )
    }
}

@Composable
private fun PrimaryHeroButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        shape = RoundedCornerShape(TeleSyncRadius.CTA),
        colors = ButtonDefaults.buttonColors(
            containerColor = c.brandPrimary,
            contentColor = c.textInverse
        ),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(7.dp))
        Text(text = label, style = ty.titleRow, color = c.textInverse, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TelemetryColumn(
    label: String,
    count: Int,
    subtitle: String,
    numberColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(TeleSyncRadius.SM))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = label, style = ty.labelCaption, color = c.textTertiary, maxLines = 1)
        AnimatedStatNumber(target = count, style = ty.monoMetric, color = numberColor)
        Text(
            text = subtitle,
            style = ty.labelCaption.copy(fontSize = 10.5.sp),
            color = c.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PermissionNoticeBanner(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    onDismiss: (() -> Unit)? = null
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    HairlineGroupSurface(
        cornerRadius = TeleSyncRadius.CTA,
        backgroundColor = c.statusPausedTint,
        borderColor = c.statusPausedBorder,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = c.statusPaused,
                modifier = Modifier.size(18.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(text = title, style = ty.bodyCompact, color = c.textPrimary)
                Text(text = subtitle, style = ty.labelCaption, color = c.textSecondary)
            }
            Text(
                text = actionLabel,
                style = ty.titleRow.copy(fontSize = 12.5.sp),
                color = c.statusPaused,
                modifier = Modifier
                    .clip(RoundedCornerShape(TeleSyncRadius.SM))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            if (onDismiss != null) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                    tint = c.textTertiary,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(TeleSyncRadius.SM))
                        .clickable(onClick = onDismiss)
                        .padding(4.dp)
                )
            }
        }
    }
}

@Composable
private fun UpNextPhotoTile(
    item: UploadItemEntity,
    showCaption: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Column(
        modifier = modifier.bouncyClickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        MediaThumbnail(
            uriString = item.uriString,
            fileName = item.displayName,
            mimeType = item.mimeType,
            size = null,
            cornerRadius = TeleSyncRadius.Thumb,
            showDurationOverlay = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(if (showCaption) 86.dp else 72.dp)
        )
        if (showCaption) {
            Text(
                text = item.displayName,
                style = ty.labelCaption,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = formatBytes(item.sizeBytes),
                style = ty.monoCompact.copy(fontSize = 10.sp),
                color = c.textTertiary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickToolRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    subtitleColor: Color = TeleSyncThemeTokens.colors.textSecondary,
    onClick: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(TeleSyncRadius.Thumb))
                .background(c.bgSubtle)
                .border(1.dp, c.borderHairline, RoundedCornerShape(TeleSyncRadius.Thumb)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(text = title, style = ty.titleRow, color = c.textPrimary)
            Text(
                text = subtitle,
                style = ty.labelCaption,
                color = subtitleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
