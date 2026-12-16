package com.telesync.wifi.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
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
import com.telesync.wifi.ui.components.HeroSyncRing
import com.telesync.wifi.ui.components.MediaThumbnail
import com.telesync.wifi.ui.components.SegmentedTabTrack
import com.telesync.wifi.ui.components.SheetDragHandle
import com.telesync.wifi.ui.components.StatusPill
import com.telesync.wifi.ui.components.TeleSyncBrandMark
import com.telesync.wifi.ui.components.TrustDestinationPill
import com.telesync.wifi.ui.components.bouncyClickable
import com.telesync.wifi.ui.formatBytes
import com.telesync.wifi.ui.formatCount
import com.telesync.wifi.ui.formatCountdown
import com.telesync.wifi.ui.formatRelativeTime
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
    val haptic = LocalHapticFeedback.current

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

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addManualFiles(uris)
    }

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
            // 1. Top Header Bar ("TeleSync" + "Tools" pill)
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TeleSyncBrandMark()
                        Text(
                            text = "Tele Cloud",
                            style = ty.headingScreen,
                            color = c.textPrimary
                        )
                    }
                    Surface(
                        modifier = Modifier.bouncyClickable { showToolsSheet = true },
                        shape = RoundedCornerShape(TeleSyncRadius.Pill),
                        color = c.bgSurface,
                        border = BorderStroke(1.dp, c.borderHairline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = null,
                                tint = c.textPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Tools",
                                style = ty.labelPill,
                                color = c.textPrimary
                            )
                        }
                    }
                }
            }

            // 2. Trust Strip (Live Wi-Fi status pill + Verified Channel Destination pill)
            item(key = "trust_strip") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (heroState) {
                        HeroVisualState.ERROR_HALTED -> StatusPill(
                            label = "Upload Halted",
                            textColor = c.statusError,
                            backgroundColor = c.statusErrorTint,
                            borderColor = c.statusErrorBorder,
                            dotColor = c.statusError,
                            isPulsing = false
                        )

                        HeroVisualState.CAPTIVE_PORTAL -> StatusPill(
                            label = "$targetSsidLabel · No Internet",
                            textColor = c.statusPaused,
                            backgroundColor = c.statusPausedTint,
                            borderColor = c.statusPausedBorder,
                            dotColor = c.statusPaused,
                            isPulsing = false
                        )

                        HeroVisualState.WRONG_WIFI -> {
                            val wrongLabel = when {
                                wifiState.isConnectedToWifi && !wifiState.currentSsid.isNullOrBlank() ->
                                    "On ${wifiState.currentSsid} — Paused"
                                wifiState.isConnectedToWifi ->
                                    "Wi-Fi Connected — Name hidden"
                                else ->
                                    "No Wi-Fi — Paused"
                            }
                            StatusPill(
                                label = wrongLabel,
                                textColor = c.statusPaused,
                                backgroundColor = c.statusPausedTint,
                                borderColor = c.statusPausedBorder,
                                dotColor = c.statusPaused,
                                isPulsing = false
                            )
                        }

                        else -> {
                            if (onTrustedWifi) {
                                StatusPill(
                                    label = "Connected to $targetSsidLabel",
                                    textColor = c.statusSuccess,
                                    backgroundColor = c.statusSuccessTint,
                                    borderColor = c.statusSuccessBorder,
                                    dotColor = c.statusSuccess,
                                    isPulsing = true
                                )
                            } else {
                                StatusPill(
                                    label = if (trustedSsids.isEmpty()) "Set Trusted Wi-Fi" else "Waiting for $targetSsidLabel",
                                    textColor = c.statusPaused,
                                    backgroundColor = c.statusPausedTint,
                                    borderColor = c.statusPausedBorder,
                                    dotColor = c.statusPaused,
                                    isPulsing = false
                                )
                            }
                        }
                    }

                    TrustDestinationPill(
                        channelTitle = channelTitle,
                        isVerified = channelTitle.isNotBlank() && authState == TelegramAuthState.Ready,
                        onClick = { onOpenSetup(true) },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }

            // 3. Unboxed Editorial Hero directly on bgCanvas (Zero outer card clutter)
            item(key = "hero") {
                AnimatedContent(
                    targetState = heroState,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "heroState"
                ) { state ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        when (state) {
                            HeroVisualState.READY -> {
                                HeroSyncRing(
                                    progress = if (settings.isFullyConfigured) 1f else 0.35f,
                                    isIndeterminate = false,
                                    indicatorColor = if (settings.isFullyConfigured) c.statusSuccess else c.brandPrimary,
                                    haloColor = if (settings.isFullyConfigured) c.statusSuccess else c.brandPrimary
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Rounded.VerifiedUser,
                                            contentDescription = null,
                                            tint = if (settings.isFullyConfigured) c.statusSuccess else c.brandPrimary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = if (settings.isFullyConfigured) "Ready" else "Setup",
                                            style = ty.labelPill,
                                            color = if (settings.isFullyConfigured) c.statusSuccess else c.brandPrimary
                                        )
                                    }
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = if (settings.isFullyConfigured) {
                                            "Ready on $targetSsidLabel"
                                        } else {
                                            "Finish setup to back up"
                                        },
                                        style = ty.headingScreen,
                                        color = c.textPrimary,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = if (settings.isFullyConfigured) {
                                            "${formatCount(totalPending)} item${if (totalPending == 1) "" else "s"} waiting · ${formatBytes(counts.pendingBytes)}"
                                        } else {
                                            "Connect your trusted Wi-Fi, Telegram account, and private channel."
                                        },
                                        style = ty.bodyDefault,
                                        color = c.textSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                PrimaryHeroButton(
                                    label = if (settings.isFullyConfigured) "Sync Now on $targetSsidLabel" else "Open Setup",
                                    icon = Icons.Rounded.Sync,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (settings.isFullyConfigured) viewModel.syncNow() else onOpenSetup(false)
                                    }
                                )
                            }

                            HeroVisualState.ACTIVE_UPLOAD -> {
                                val filePct = if (syncState.currentTotalBytes > 0L) {
                                    (syncState.currentUploadedBytes.toFloat() / syncState.currentTotalBytes.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                val pctInt = (filePct * 100f).toInt()
                                val indeterminate = syncState.phase != SyncPhase.UPLOADING || syncState.currentTotalBytes <= 0L

                                HeroSyncRing(
                                    progress = if (indeterminate) 0f else filePct,
                                    isIndeterminate = indeterminate,
                                    indicatorColor = c.brandPrimary,
                                    haloColor = c.brandPrimary
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = if (indeterminate) "•••" else "$pctInt%",
                                            style = ty.displayHero,
                                            color = c.brandPrimary
                                        )
                                        val countLabel = if (syncState.sessionTotalCount > 0) {
                                            "${(syncState.sessionUploadedCount + 1).coerceAtMost(syncState.sessionTotalCount)} of ${syncState.sessionTotalCount}"
                                        } else {
                                            "Syncing"
                                        }
                                        Text(
                                            text = countLabel,
                                            style = ty.monoCompact,
                                            color = c.textSecondary
                                        )
                                    }
                                }

                                // Live transfer telemetry
                                if (c.isDark) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = syncState.currentFileName ?: syncState.statusDetail,
                                            style = ty.headingSection,
                                            color = c.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val detail = if (syncState.currentTotalBytes > 0L) {
                                            val spd = if (syncState.currentSpeedBytesPerSec > 0L) {
                                                "   ${formatSpeed(syncState.currentSpeedBytesPerSec)}"
                                            } else ""
                                            "${formatBytes(syncState.currentUploadedBytes)} / ${formatBytes(syncState.currentTotalBytes)}$spd"
                                        } else {
                                            syncState.statusDetail
                                        }
                                        Text(
                                            text = detail,
                                            style = ty.monoCompact,
                                            color = c.brandDeep,
                                            maxLines = 1
                                        )
                                    }
                                } else {
                                    HairlineGroupSurface(
                                        cornerRadius = TeleSyncRadius.CTA,
                                        contentPadding = PaddingValues(12.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            if (currentItemThumb != null) {
                                                MediaThumbnail(
                                                    uriString = currentItemThumb.uriString,
                                                    fileName = currentItemThumb.displayName,
                                                    mimeType = currentItemThumb.mimeType,
                                                    size = 38.dp,
                                                    cornerRadius = 9.dp
                                                )
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Text(
                                                    text = syncState.currentFileName ?: syncState.statusDetail,
                                                    style = ty.bodyCompact,
                                                    color = c.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = if (syncState.currentTotalBytes > 0L) {
                                                            "${formatBytes(syncState.currentUploadedBytes)} / ${formatBytes(syncState.currentTotalBytes)}"
                                                        } else if (syncState.currentFileName != null) {
                                                            syncState.statusDetail
                                                        } else {
                                                            "Preparing upload to ${channelTitle.ifBlank { "Telegram" }}…"
                                                        },
                                                        style = ty.monoCompact,
                                                        color = c.brandPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (syncState.currentSpeedBytesPerSec > 0L) {
                                                        Text(
                                                            text = formatSpeed(syncState.currentSpeedBytesPerSec),
                                                            style = ty.monoCompact,
                                                            color = c.brandPrimary,
                                                            maxLines = 1,
                                                            softWrap = false
                                                        )
                                                    }
                                                }
                                                if (!indeterminate) {
                                                    LinearProgressIndicator(
                                                        progress = { filePct },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(4.dp)
                                                            .clip(RoundedCornerShape(TeleSyncRadius.Pill)),
                                                        color = c.brandPrimary,
                                                        trackColor = c.bgSubtle,
                                                        strokeCap = StrokeCap.Round
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Tonal Stop Sync button
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .bouncyClickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            viewModel.stopSync()
                                        },
                                    shape = RoundedCornerShape(TeleSyncRadius.CTA),
                                    color = c.statusErrorTint,
                                    border = BorderStroke(1.dp, c.statusErrorBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Stop,
                                            contentDescription = null,
                                            tint = c.statusError,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Stop Sync",
                                            style = ty.titleRow,
                                            color = c.statusError
                                        )
                                    }
                                }
                            }

                            HeroVisualState.WRONG_WIFI -> {
                                val currentSsid = wifiState.currentSsid
                                val hasWifi = wifiState.isConnectedToWifi
                                val canUploadIfManual = settings.hasTelegramApiCredentials && settings.targetChannelId != 0L

                                HeroSyncRing(
                                    progress = 0.65f,
                                    isIndeterminate = false,
                                    indicatorColor = if (hasWifi) c.brandPrimary else c.statusPaused,
                                    haloColor = if (hasWifi) c.brandPrimary else c.statusPaused
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = if (hasWifi) Icons.Rounded.Wifi else Icons.Rounded.Pause,
                                            contentDescription = null,
                                            tint = if (hasWifi) c.brandPrimary else c.statusPaused,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = if (hasWifi) "Wi-Fi" else "Paused",
                                            style = ty.labelPill,
                                            color = if (hasWifi) c.brandPrimary else c.statusPaused
                                        )
                                    }
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = when {
                                            hasWifi && !currentSsid.isNullOrBlank() -> "On $currentSsid"
                                            hasWifi -> "Wi-Fi connected"
                                            else -> "Waiting for $targetSsidLabel"
                                        },
                                        style = ty.headingScreen,
                                        color = c.textPrimary,
                                        textAlign = TextAlign.Center
                                    )
                                    val subCopy = when {
                                        hasWifi && !currentSsid.isNullOrBlank() ->
                                            "Currently on \"$currentSsid\". Use it right now to upload immediately, or wait for $targetSsidLabel."
                                        hasWifi ->
                                            "Connected to Wi-Fi, but Android hid its name (turn on Location/GPS for auto-matching). You can still upload on this Wi-Fi right now."
                                        else ->
                                            "Not connected to Wi-Fi. Uploads stay paused to protect your mobile data."
                                    }
                                    Text(
                                        text = subCopy,
                                        style = ty.bodyDefault,
                                        color = c.textSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                }

                                if (hasWifi && canUploadIfManual) {
                                    if (!currentSsid.isNullOrBlank()) {
                                        PrimaryHeroButton(
                                            label = "Trust \"$currentSsid\" & Upload Now",
                                            icon = Icons.Rounded.Sync,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                viewModel.useCurrentWifiAndUploadNow(saveAsTrusted = true)
                                            }
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                viewModel.useCurrentWifiAndUploadNow(saveAsTrusted = false)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(42.dp),
                                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                                            border = BorderStroke(1.dp, c.borderHairline),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = c.bgSurface,
                                                contentColor = c.textSecondary
                                            )
                                        ) {
                                            Text(
                                                text = "Upload once on $currentSsid (don't save)",
                                                style = ty.bodyCompact,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    } else {
                                        PrimaryHeroButton(
                                            label = "Upload on this Wi-Fi now",
                                            icon = Icons.Rounded.Sync,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                viewModel.useCurrentWifiAndUploadNow(saveAsTrusted = false)
                                            }
                                        )
                                    }
                                } else {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(46.dp)
                                            .bouncyClickable { viewModel.refreshWifi() },
                                        shape = RoundedCornerShape(TeleSyncRadius.CTA),
                                        color = c.bgSurface,
                                        border = BorderStroke(1.dp, c.borderHairline)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Wifi,
                                                contentDescription = null,
                                                tint = c.textSecondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(7.dp))
                                            Text(
                                                text = if (!canUploadIfManual) "Finish Setup first" else "Waiting for $targetSsidLabel",
                                                style = ty.titleRow,
                                                color = c.textSecondary
                                            )
                                        }
                                    }
                                }
                            }

                            HeroVisualState.CAPTIVE_PORTAL, HeroVisualState.RATE_LIMITED -> {
                                val isPortal = state == HeroVisualState.CAPTIVE_PORTAL
                                HeroSyncRing(
                                    progress = if (isPortal) 0.55f else {
                                        val tot = syncState.rateLimitTotalSeconds.coerceAtLeast(1)
                                        1f - (syncState.rateLimitSecondsRemaining.toFloat() / tot.toFloat())
                                    },
                                    isIndeterminate = false,
                                    indicatorColor = c.statusPaused,
                                    haloColor = c.statusPaused
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = if (isPortal) Icons.Rounded.Language else Icons.Rounded.Schedule,
                                            contentDescription = null,
                                            tint = c.statusPaused,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = if (isPortal) "Waiting" else formatCountdown(syncState.rateLimitSecondsRemaining),
                                            style = if (isPortal) ty.labelPill else ty.monoCompact,
                                            color = c.statusPaused
                                        )
                                    }
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = if (isPortal) "Sign in to $targetSsidLabel portal" else "Telegram cooldown active",
                                        style = ty.headingScreen,
                                        color = c.textPrimary,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = if (isPortal) {
                                            "Connected to $targetSsidLabel, but internet is blocked by campus login. Queue is held safely."
                                        } else {
                                            "Telegram temporarily asked Tele Cloud to pause. Uploads resume automatically."
                                        },
                                        style = ty.bodyDefault,
                                        color = c.textSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                if (isPortal) {
                                    PrimaryHeroButton(
                                        label = "Open campus login",
                                        icon = Icons.Rounded.LockOpen,
                                        onClick = { viewModel.openCaptivePortalLogin() }
                                    )
                                }
                                if (syncState.phase == SyncPhase.RATE_LIMITED) {
                                    val tot = syncState.rateLimitTotalSeconds.coerceAtLeast(1)
                                    val frac = ((tot - syncState.rateLimitSecondsRemaining).toFloat() / tot.toFloat()).coerceIn(0f, 1f)
                                    HairlineGroupSurface(
                                        cornerRadius = TeleSyncRadius.CTA,
                                        backgroundColor = c.statusPausedTint,
                                        borderColor = c.statusPausedBorder,
                                        contentPadding = PaddingValues(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Schedule,
                                                    contentDescription = null,
                                                    tint = c.statusPaused,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Text(
                                                    text = "Telegram rate limit (FLOOD_WAIT)",
                                                    style = ty.bodyCompact,
                                                    color = c.textPrimary
                                                )
                                            }
                                            Text(
                                                text = formatCountdown(syncState.rateLimitSecondsRemaining),
                                                style = ty.monoCompact,
                                                color = c.statusPaused
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "Auto-resuming upload once cooldown expires. No action needed.",
                                            style = ty.labelCaption,
                                            color = c.textSecondary
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        LinearProgressIndicator(
                                            progress = { frac },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(TeleSyncRadius.Pill)),
                                            color = c.statusPaused,
                                            trackColor = c.statusPausedBorder.copy(alpha = 0.5f),
                                            strokeCap = StrokeCap.Round
                                        )
                                    }
                                }
                            }

                            HeroVisualState.ERROR_HALTED -> {
                                val errorMsg = syncState.lastError
                                    ?: (authState as? TelegramAuthState.Error)?.message
                                    ?: "Upload stopped unexpectedly."
                                val isAuthIssue = errorMsg.contains("AUTH", ignoreCase = true) ||
                                    errorMsg.contains("sign in", ignoreCase = true) ||
                                    errorMsg.contains("channel", ignoreCase = true) ||
                                    authState != TelegramAuthState.Ready

                                HeroSyncRing(
                                    progress = 1f,
                                    isIndeterminate = false,
                                    indicatorColor = c.statusError,
                                    haloColor = c.statusError
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = c.statusError,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = "Halted",
                                            style = ty.labelPill,
                                            color = c.statusError
                                        )
                                    }
                                }

                                HairlineGroupSurface(
                                    cornerRadius = TeleSyncRadius.CTA,
                                    backgroundColor = c.statusErrorTint,
                                    borderColor = c.statusErrorBorder,
                                    contentPadding = PaddingValues(14.dp)
                                ) {
                                    Text(
                                        text = if (isAuthIssue) "Telegram check failed" else "Sync halted — action needed",
                                        style = ty.titleRow,
                                        color = c.statusError
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = errorMsg,
                                        style = ty.bodyCompact,
                                        color = c.textPrimary
                                    )
                                }

                                PrimaryHeroButton(
                                    label = if (isAuthIssue) "Re-verify Telegram" else "Retry Sync",
                                    icon = if (isAuthIssue) Icons.Rounded.VerifiedUser else Icons.Rounded.Refresh,
                                    onClick = {
                                        if (isAuthIssue) onOpenSetup(false) else viewModel.retryFailed()
                                    }
                                )

                                OutlinedButton(
                                    onClick = {
                                        if (counts.failed > 0) onOpenQueue(2) else viewModel.dismissSyncError()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    shape = RoundedCornerShape(TeleSyncRadius.MD),
                                    border = BorderStroke(1.dp, c.borderHairline),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = c.bgSurface,
                                        contentColor = c.textPrimary
                                    )
                                ) {
                                    Text(
                                        text = if (counts.failed > 0) {
                                            "Inspect ${counts.failed} failed file${if (counts.failed == 1) "" else "s"}"
                                        } else {
                                            "Dismiss error"
                                        },
                                        style = ty.bodyCompact
                                    )
                                }
                            }

                            HeroVisualState.ALL_CAUGHT_UP -> {
                                HeroSyncRing(
                                    progress = 1f,
                                    isIndeterminate = false,
                                    indicatorColor = c.statusSuccess,
                                    haloColor = c.statusSuccess
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = c.statusSuccess,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = "100%",
                                            style = ty.monoMetric,
                                            color = c.statusSuccess
                                        )
                                    }
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "All caught up",
                                        style = ty.headingScreen,
                                        color = c.textPrimary
                                    )
                                    val syncedTail = syncState.lastSyncedTimestamp?.let { ts ->
                                        " Last synced ${formatRelativeTime(ts)} on ${syncState.lastSyncedSsid ?: targetSsidLabel}."
                                    }.orEmpty()
                                    Text(
                                        text = "${formatCount(counts.completed)} files safely archived in Private Channel: ${channelTitle.ifBlank { "Telegram" }}.$syncedTail",
                                        style = ty.bodyDefault,
                                        color = c.textSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                OutlinedButton(
                                    onClick = { viewModel.scanFoldersNow() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(46.dp),
                                    shape = RoundedCornerShape(TeleSyncRadius.CTA),
                                    border = BorderStroke(1.dp, c.borderHairline),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = c.bgSurface,
                                        contentColor = c.textPrimary
                                    )
                                ) {
                                    Text("Scan folders for new files", style = ty.titleRow)
                                }
                            }
                        }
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

            // 5. Contextual Permission / GPS / XOS 14 Battery Banner (ALWAYS shown even on WRONG_WIFI!)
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
            val stripItems = if (showRecentlyBackedUp) completedItems.take(4) else pendingItems.take(4)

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
                                text = if (showRecentlyBackedUp) "Open library" else "View all ${formatCount(totalPending)}",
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
                                UpNextPhotoTile(
                                    item = item,
                                    showCaption = !showRecentlyBackedUp,
                                    onClick = { onOpenQueue(if (showRecentlyBackedUp) 1 else 0) },
                                    modifier = Modifier.weight(1f)
                                )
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
                            text = "Enable Camera, Download, Screenshots, or Documents in Folders — or pick files manually in Tools.",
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
                    .navigationBarsPadding()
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
                            filePicker.launch(arrayOf("*/*"))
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
                    Text("Continue", style = ty.bodyCompact, color = Color.White)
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
            .height(48.dp),
        shape = RoundedCornerShape(TeleSyncRadius.CTA),
        colors = ButtonDefaults.buttonColors(
            containerColor = c.brandPrimary,
            contentColor = Color.White
        ),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(7.dp))
        Text(text = label, style = ty.titleRow, color = Color.White, maxLines = 1)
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
