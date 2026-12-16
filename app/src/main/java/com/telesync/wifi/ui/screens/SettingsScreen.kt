package com.telesync.wifi.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.telesync.wifi.data.prefs.AppThemeMode
import com.telesync.wifi.telegram.TelegramAuthState
import com.telesync.wifi.telegram.TelegramChannel
import com.telesync.wifi.ui.MainViewModel
import com.telesync.wifi.ui.components.CompactBadge
import com.telesync.wifi.ui.components.HairlineDivider
import com.telesync.wifi.ui.components.HairlineGroupSurface
import com.telesync.wifi.ui.components.SegmentedTabTrack
import com.telesync.wifi.ui.components.SheetDragHandle
import com.telesync.wifi.ui.components.StatusPill
import com.telesync.wifi.ui.components.VaultToggleSwitch
import com.telesync.wifi.ui.components.bouncyClickable
import com.telesync.wifi.ui.formatCount
import com.telesync.wifi.ui.theme.TeleSyncRadius
import com.telesync.wifi.ui.theme.TeleSyncSpacing
import com.telesync.wifi.ui.theme.TeleSyncThemeTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    openChannelPickerImmediately: Boolean = false,
    onConsumeChannelPickerRequest: () -> Unit = {}
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    val context = LocalContext.current

    val settings by viewModel.settings.collectAsState()
    val wifiState by viewModel.wifiState.collectAsState()
    val authState by viewModel.authState.collectAsState()
    val authError by viewModel.authError.collectAsState()
    val accountProfile by viewModel.accountProfile.collectAsState()
    val channels by viewModel.channels.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val lastTestReceipt by viewModel.lastTestReceipt.collectAsState()

    var ssidInput by remember { mutableStateOf("") }
    var showTelegramAuthSheet by remember { mutableStateOf(false) }
    var showChannelPickerSheet by remember { mutableStateOf(false) }
    var showPrivacyPolicySheet by remember { mutableStateOf(false) }

    LaunchedEffect(openChannelPickerImmediately) {
        if (openChannelPickerImmediately) {
            if (authState == TelegramAuthState.Ready) {
                viewModel.loadMyChannels()
                showChannelPickerSheet = true
            } else {
                showTelegramAuthSheet = true
            }
            onConsumeChannelPickerRequest()
        }
    }

    val trustedSsids = settings.allTrustedSsids
    val matchedSsid = wifiState.matchedTrustedSsid(trustedSsids)
    val wifiMatched = matchedSsid != null
    val step1Done = trustedSsids.isNotEmpty()
    val step2Done = authState == TelegramAuthState.Ready
    val step3Done = settings.targetChannelId != 0L && step2Done
    val vaultReady = step1Done && step2Done && step3Done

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
        // 1. Header ("Setup" + "✓ Vault Ready" pill)
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Setup", style = ty.headingScreen, color = c.textPrimary)
                if (vaultReady) {
                    StatusPill(
                        label = "✓ Vault Ready",
                        textColor = c.statusSuccess,
                        backgroundColor = c.statusSuccessTint,
                        borderColor = c.statusSuccessBorder
                    )
                } else {
                    StatusPill(
                        label = "Setup incomplete",
                        textColor = c.statusPaused,
                        backgroundColor = c.statusPausedTint,
                        borderColor = c.statusPausedBorder
                    )
                }
            }
        }

        // 2. Unified Vertical-Rail Stepper (Steps 1-3 inside ONE clean HairlineGroupSurface)
        item(key = "unified_stepper") {
            HairlineGroupSurface(
                cornerRadius = TeleSyncRadius.LG,
                contentPadding = PaddingValues(14.dp)
            ) {
                // Step 1 — Trusted Wi-Fi Networks (supports multiple instant-upload Wi-Fi SSIDs)
                StepperSectionRow(
                    stepNumber = 1,
                    isComplete = step1Done,
                    showRailBelow = true
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("1. Trusted Wi-Fi", style = ty.titleRow, color = c.textPrimary)
                        val (sLabel, sColor) = when {
                            wifiMatched -> "Matched" to c.statusSuccess
                            step1Done -> "${trustedSsids.size} saved" to c.brandPrimary
                            else -> "Required" to c.statusPaused
                        }
                        Text(sLabel, style = ty.labelPill, color = sColor)
                    }

                    Spacer(Modifier.height(4.dp))
                    val liveWifiLine = when {
                        wifiState.isConnectedToWifi && !wifiState.currentSsid.isNullOrBlank() ->
                            "Connected now: ${wifiState.currentSsid}"
                        wifiState.isConnectedToWifi ->
                            "Connected to Wi-Fi (turn on Location/GPS to read name)"
                        else ->
                            "Not connected to Wi-Fi right now"
                    }
                    Text(
                        text = liveWifiLine,
                        style = ty.labelCaption,
                        color = if (wifiState.isConnectedToWifi) c.textSecondary else c.textTertiary
                    )

                    if (trustedSsids.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            trustedSsids.forEach { ssid ->
                                val isActiveNow = ssid == matchedSsid
                                Surface(
                                    shape = RoundedCornerShape(TeleSyncRadius.Pill),
                                    color = if (isActiveNow) c.statusSuccessTint else c.brandTint,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isActiveNow) c.statusSuccessBorder else c.brandBorder
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 9.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Wifi,
                                            contentDescription = null,
                                            tint = if (isActiveNow) c.statusSuccess else c.brandPrimary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = ssid,
                                            style = ty.monoCompact,
                                            color = if (isActiveNow) c.statusSuccess else c.brandDeep,
                                            maxLines = 1
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove $ssid",
                                            tint = if (isActiveNow) c.statusSuccess else c.brandPrimary,
                                            modifier = Modifier
                                                .size(14.dp)
                                                .clip(CircleShape)
                                                .clickable { viewModel.removeTrustedSsid(ssid) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.Thumb),
                            color = c.bgSubtle,
                            border = BorderStroke(1.dp, c.borderHairline)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = c.textTertiary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    if (ssidInput.isEmpty()) {
                                        Text(
                                            text = if (trustedSsids.isEmpty()) "e.g. ACITY" else "Add another Wi-Fi…",
                                            style = ty.monoCompact,
                                            color = c.textTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BasicTextField(
                                        value = ssidInput,
                                        onValueChange = { ssidInput = it },
                                        singleLine = true,
                                        textStyle = ty.monoCompact.copy(fontSize = 12.sp, color = c.textPrimary),
                                        cursorBrush = SolidColor(c.brandPrimary),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        val hasTyped = ssidInput.trim().isNotBlank()
                        Surface(
                            modifier = Modifier
                                .height(38.dp)
                                .bouncyClickable {
                                    if (hasTyped) {
                                        viewModel.addTrustedSsid(ssidInput)
                                        ssidInput = ""
                                    } else {
                                        viewModel.addCurrentWifiToTrusted()
                                    }
                                },
                            shape = RoundedCornerShape(TeleSyncRadius.Thumb),
                            color = c.brandTint,
                            border = BorderStroke(1.dp, c.brandBorder)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (hasTyped) "+ Add" else "Add Current",
                                    style = ty.labelPill,
                                    color = c.brandPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }

                // Step 2 — Telegram Account
                StepperSectionRow(
                    stepNumber = 2,
                    isComplete = step2Done,
                    showRailBelow = true
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("2. Telegram Account", style = ty.titleRow, color = c.textPrimary)
                        val (sLabel, sColor) = when (authState) {
                            TelegramAuthState.Ready -> "Signed in" to c.statusSuccess
                            TelegramAuthState.Connecting -> "Connecting…" to c.brandPrimary
                            else -> "Sign in" to c.statusPaused
                        }
                        Text(sLabel, style = ty.labelPill, color = sColor)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = when {
                                    step2Done -> accountProfile?.displayHandle ?: "Telegram account connected"
                                    settings.hasTelegramApiCredentials -> "API ID ${settings.apiId} saved — finish login"
                                    else -> "Connect with my.telegram.org API keys"
                                },
                                style = ty.monoCompact,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (step2Done) {
                                    "TDLib verified · ${if (accountProfile?.isPremium == true) "4 GB" else "2 GB"} limit"
                                } else {
                                    "Direct MTProto upload to your private channel"
                                },
                                style = ty.labelCaption,
                                color = c.textSecondary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (step2Done) "Manage" else "Connect",
                            style = ty.bodyCompact,
                            color = c.brandPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(TeleSyncRadius.SM))
                                .clickable { showTelegramAuthSheet = true }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }

                // Step 3 — Target Channel
                StepperSectionRow(
                    stepNumber = 3,
                    isComplete = step3Done,
                    showRailBelow = false
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("3. Target Channel", style = ty.titleRow, color = c.textPrimary)
                        val (sLabel, sColor) = if (step3Done) "Can post" to c.statusSuccess else "Select" to c.statusPaused
                        Text(sLabel, style = ty.labelPill, color = sColor)
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = if (settings.targetChannelTitle.isNotBlank()) {
                            "Private Channel: ${settings.targetChannelTitle}"
                        } else {
                            "No personal channel selected yet"
                        },
                        style = ty.bodyCompact,
                        color = c.textPrimary
                    )
                    if (lastTestReceipt != null && lastTestReceipt!!.channelTitle == settings.targetChannelTitle) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Delivered test · msg #${formatCount(lastTestReceipt!!.messageId.toInt())} ✓",
                            style = ty.monoCompact,
                            color = c.statusSuccess
                        )
                    } else if (settings.targetChannelId != 0L) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "ID ${settings.targetChannelId}",
                            style = ty.monoCompact,
                            color = c.textTertiary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (step2Done) {
                                    viewModel.loadMyChannels()
                                    showChannelPickerSheet = true
                                } else {
                                    showTelegramAuthSheet = true
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.Thumb),
                            border = BorderStroke(1.dp, c.brandBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.brandTint,
                                contentColor = c.brandPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("Pick Channel", style = ty.labelPill, maxLines = 1)
                        }
                        val verifiedReceipt = lastTestReceipt != null && lastTestReceipt!!.channelTitle == settings.targetChannelTitle
                        OutlinedButton(
                            onClick = { viewModel.sendTestMessageToChannel() },
                            enabled = step3Done && !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.Thumb),
                            border = BorderStroke(
                                1.dp,
                                if (verifiedReceipt) c.statusSuccessBorder else c.borderHairline
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (verifiedReceipt) c.statusSuccessTint else c.bgSurface,
                                contentColor = if (verifiedReceipt) c.statusSuccess else c.textPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(
                                text = if (verifiedReceipt) "Test Sent ✓" else "Send Test",
                                style = ty.labelPill,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 3. Preferences Section
        item(key = "prefs_header") {
            Text("Preferences", style = ty.headingSection, color = c.textPrimary)
        }
        item(key = "prefs_group") {
            HairlineGroupSurface(cornerRadius = TeleSyncRadius.LG) {
                PreferenceToggleRow(
                    title = "Auto-sync on Trusted Wi-Fi",
                    subtitle = "Run automatically when joining ${settings.primarySsidLabel}",
                    checked = settings.autoSyncEnabled,
                    onCheckedChange = { viewModel.setAutoSyncEnabled(it) }
                )
                HairlineDivider(modifier = Modifier.padding(start = 14.dp))
                PreferenceToggleRow(
                    title = "Always Send as Uncompressed File",
                    subtitle = "On (Original): Full quality & EXIF metadata as files. Off (Smart): Inline previews (Telegram compresses photos).",
                    checked = settings.sendAsOriginalDocument,
                    onCheckedChange = { viewModel.setSendAsOriginalDocument(it) }
                )
                HairlineDivider(modifier = Modifier.padding(start = 14.dp))
                PreferenceToggleRow(
                    title = "Only Back Up New Files",
                    subtitle = "Skip media created before setup",
                    checked = settings.onlyBackupNewFiles,
                    onCheckedChange = { viewModel.setOnlyBackupNewFiles(it) }
                )
            }
        }

        // 4. Theme Appearance Switcher (Editorial Daylight / Obsidian OLED Dark)
        item(key = "appearance") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Appearance", style = ty.headingSection, color = c.textPrimary)
                val themeIdx = when (settings.themeMode) {
                    AppThemeMode.SYSTEM -> 0
                    AppThemeMode.LIGHT -> 1
                    AppThemeMode.DARK -> 2
                }
                SegmentedTabTrack(
                    options = listOf("System", "Daylight", "Obsidian Dark"),
                    selectedIndex = themeIdx,
                    onSelect = { idx ->
                        viewModel.setThemeMode(
                            when (idx) {
                                1 -> AppThemeMode.LIGHT
                                2 -> AppThemeMode.DARK
                                else -> AppThemeMode.SYSTEM
                            }
                        )
                    }
                )
            }
        }

        // 5. About, Privacy Policy & Unofficial Telegram Disclaimer (Play Store Required)
        item(key = "about_privacy") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("About & Privacy", style = ty.headingSection, color = c.textPrimary)
                HairlineGroupSurface(cornerRadius = TeleSyncRadius.LG) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showPrivacyPolicySheet = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("Privacy Policy & Data Safety", style = ty.titleRow, color = c.textPrimary)
                            Text("100% on-device · Zero third-party servers", style = ty.labelCaption, color = c.statusSuccess)
                        }
                        Text("Read", style = ty.bodyCompact, color = c.brandPrimary)
                    }
                    HairlineDivider(modifier = Modifier.padding(start = 14.dp))
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Tele Cloud v${com.telesync.wifi.BuildConfig.VERSION_NAME}",
                            style = ty.monoCompact,
                            color = c.textPrimary
                        )
                        Text(
                            text = "Unofficial Telegram-powered backup client using TDLib. Not affiliated with or endorsed by Telegram FZ-LLC.",
                            style = ty.labelCaption,
                            color = c.textTertiary
                        )
                    }
                }
            }
        }
    }

    // In-App Privacy Policy Sheet
    if (showPrivacyPolicySheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPrivacyPolicySheet = false },
            sheetState = sheetState,
            containerColor = c.bgSurface,
            shape = RoundedCornerShape(topStart = TeleSyncRadius.Sheet, topEnd = TeleSyncRadius.Sheet),
            dragHandle = { SheetDragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Privacy Policy", style = ty.headingScreen, color = c.textPrimary)
                Text(
                    text = "Tele Cloud is designed with strict local-first privacy. The app has no backend servers, no analytics SDKs, no advertising, and no third-party tracking.",
                    style = ty.bodyDefault,
                    color = c.textSecondary
                )
                HairlineGroupSurface(
                    cornerRadius = TeleSyncRadius.MD,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text("1. Your Files & Telegram Account", style = ty.titleRow, color = c.textPrimary)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "Files from folders you explicitly select are uploaded directly from your device to your own private Telegram channel using the official Telegram TDLib library. Your API keys, login session, and backup history stay strictly on your device.",
                        style = ty.bodyCompact,
                        color = c.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("2. Location Permission (Wi-Fi Name Only)", style = ty.titleRow, color = c.textPrimary)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "Android requires Location permission (including Background Location for automatic sync) solely so Tele Cloud can read the SSID name of your connected Wi-Fi network and prevent mobile data usage. Your GPS coordinates are never collected, stored, or transmitted.",
                        style = ty.bodyCompact,
                        color = c.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("3. Control & Deletion", style = ty.titleRow, color = c.textPrimary)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "You can revoke folder permissions, remove trusted Wi-Fi networks, sign out of Telegram, or uninstall Tele Cloud at any time to immediately erase all local app data.",
                        style = ty.bodyCompact,
                        color = c.textSecondary
                    )
                }
                Button(
                    onClick = { showPrivacyPolicySheet = false },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = RoundedCornerShape(TeleSyncRadius.MD),
                    colors = ButtonDefaults.buttonColors(containerColor = c.brandPrimary),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp)
                ) {
                    Text("Close", style = ty.titleRow, color = Color.White)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // Sheet 4 — Telegram Auth Modal Bottom Sheet
    if (showTelegramAuthSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var apiIdText by remember(settings.apiId) { mutableStateOf(if (settings.apiId > 0) settings.apiId.toString() else "") }
        var apiHashText by remember(settings.apiHash) { mutableStateOf(settings.apiHash) }
        var phoneText by remember { mutableStateOf("") }
        var codeText by remember { mutableStateOf("") }
        var passwordText by remember { mutableStateOf("") }

        ModalBottomSheet(
            onDismissRequest = { showTelegramAuthSheet = false },
            sheetState = sheetState,
            containerColor = c.bgSurface,
            shape = RoundedCornerShape(topStart = TeleSyncRadius.Sheet, topEnd = TeleSyncRadius.Sheet),
            dragHandle = { SheetDragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Connect Telegram", style = ty.headingScreen, color = c.textPrimary)
                    Text(
                        "Files upload directly via TDLib MTProto to your private channel.",
                        style = ty.bodyDefault,
                        color = c.textSecondary
                    )
                }

                // my.telegram.org helper pill
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bouncyClickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://my.telegram.org")))
                            }
                        },
                    shape = RoundedCornerShape(TeleSyncRadius.MD),
                    color = c.brandTint,
                    border = BorderStroke(1.dp, c.brandBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = c.brandPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Create api_id & api_hash at my.telegram.org",
                            style = ty.labelPill,
                            color = c.brandDeep
                        )
                    }
                }

                if (!authError.isNullOrBlank()) {
                    HairlineGroupSurface(
                        cornerRadius = TeleSyncRadius.MD,
                        backgroundColor = c.statusErrorTint,
                        borderColor = c.statusErrorBorder,
                        contentPadding = PaddingValues(10.dp)
                    ) {
                        Text(authError!!, style = ty.bodyCompact, color = c.statusError)
                    }
                }

                SheetLabeledField(
                    label = "Telegram API ID",
                    value = apiIdText,
                    onValueChange = { apiIdText = it.filter(Char::isDigit) },
                    placeholder = "e.g. 24891032",
                    keyboardType = KeyboardType.Number
                )
                SheetLabeledField(
                    label = "Telegram API Hash",
                    value = apiHashText,
                    onValueChange = { apiHashText = it },
                    placeholder = "32-character hex hash"
                )

                if (authState == TelegramAuthState.WaitPhoneNumber || authState == TelegramAuthState.Ready || settings.hasTelegramApiCredentials) {
                    SheetLabeledField(
                        label = "Phone number",
                        value = phoneText,
                        onValueChange = { phoneText = it },
                        placeholder = "+229 01 97 00 84 12",
                        keyboardType = KeyboardType.Phone
                    )
                }

                if (authState == TelegramAuthState.WaitCode) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Verification code (sent to Telegram app)", style = ty.labelCaption, color = c.textSecondary)
                        OtpFiveBoxInput(
                            code = codeText,
                            onCodeChange = { codeText = it.filter(Char::isDigit).take(6) }
                        )
                    }
                }

                if (authState is TelegramAuthState.WaitPassword) {
                    val hint = (authState as TelegramAuthState.WaitPassword).hint
                    SheetLabeledField(
                        label = if (hint.isNotBlank()) "2FA Cloud Password (hint: $hint)" else "2FA Cloud Password",
                        value = passwordText,
                        onValueChange = { passwordText = it },
                        placeholder = "Enter cloud password",
                        isPassword = true
                    )
                }

                // Dual Footer (Sign out + Verify & connect)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (step2Done || settings.hasTelegramApiCredentials) {
                        OutlinedButton(
                            onClick = {
                                viewModel.logoutTelegram()
                                showTelegramAuthSheet = false
                            },
                            modifier = Modifier
                                .weight(0.42f)
                                .height(46.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                            border = BorderStroke(1.dp, c.statusErrorBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.statusErrorTint,
                                contentColor = c.statusError
                            )
                        ) {
                            Text("Sign out", style = ty.titleRow)
                        }
                    }

                    val primaryActionLabel = when (authState) {
                        TelegramAuthState.WaitPhoneNumber -> "Send code"
                        TelegramAuthState.WaitCode -> "Verify code"
                        is TelegramAuthState.WaitPassword -> "Verify 2FA"
                        TelegramAuthState.Ready -> "Save keys"
                        else -> "Verify & connect"
                    }

                    Button(
                        onClick = {
                            when (authState) {
                                TelegramAuthState.WaitPhoneNumber -> {
                                    if (phoneText.isNotBlank()) viewModel.submitPhoneNumber(phoneText)
                                    else viewModel.saveApiCredentials(apiIdText, apiHashText)
                                }
                                TelegramAuthState.WaitCode -> viewModel.submitAuthCode(codeText)
                                is TelegramAuthState.WaitPassword -> viewModel.submitPassword(passwordText)
                                else -> viewModel.saveApiCredentials(apiIdText, apiHashText)
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(TeleSyncRadius.MD),
                        colors = ButtonDefaults.buttonColors(containerColor = c.brandPrimary),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(primaryActionLabel, style = ty.titleRow, color = Color.White)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // Sheet 2 — Channel Picker Modal Bottom Sheet
    if (showChannelPickerSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var channelSearch by remember { mutableStateOf("") }
        var listTab by remember { mutableIntStateOf(0) } // 0 = Main, 1 = Archived
        var showManualIdField by remember { mutableStateOf(false) }
        var manualIdText by remember { mutableStateOf("") }

        val mainChannels = remember(channels) { channels.filter { !it.isArchived } }
        val archivedChannels = remember(channels) { channels.filter { it.isArchived } }
        val visibleChannels = remember(listTab, mainChannels, archivedChannels, channelSearch) {
            val base = if (listTab == 0) mainChannels else archivedChannels
            val q = channelSearch.trim()
            if (q.isBlank()) base else base.filter {
                it.title.contains(q, ignoreCase = true) || it.chatId.toString().contains(q)
            }
        }

        ModalBottomSheet(
            onDismissRequest = { showChannelPickerSheet = false },
            sheetState = sheetState,
            containerColor = c.bgSurface,
            shape = RoundedCornerShape(topStart = TeleSyncRadius.Sheet, topEnd = TeleSyncRadius.Sheet),
            dragHandle = { SheetDragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Choose target channel", style = ty.headingScreen, color = c.textPrimary)
                    Text(
                        "Channels and supergroups where your account can post.",
                        style = ty.bodyDefault,
                        color = c.textSecondary
                    )
                }

                // Search Bar
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp),
                    shape = RoundedCornerShape(TeleSyncRadius.MD),
                    color = c.bgSubtle,
                    border = BorderStroke(1.dp, c.borderHairline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(16.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (channelSearch.isEmpty()) {
                                Text("Search channels or supergroups…", style = ty.bodyCompact, color = c.textTertiary)
                            }
                            BasicTextField(
                                value = channelSearch,
                                onValueChange = { channelSearch = it },
                                singleLine = true,
                                textStyle = ty.bodyCompact.copy(color = c.textPrimary),
                                cursorBrush = SolidColor(c.brandPrimary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (channelSearch.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = c.textTertiary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { channelSearch = "" }
                            )
                        }
                    }
                }

                // Main / Archived Switcher
                SegmentedTabTrack(
                    options = listOf("Main (${mainChannels.size})", "Archived (${archivedChannels.size})"),
                    selectedIndex = listTab,
                    onSelect = { listTab = it }
                )

                // Channel List
                HairlineGroupSurface(
                    cornerRadius = TeleSyncRadius.LG,
                    modifier = Modifier.height(260.dp)
                ) {
                    when {
                        isBusy && channels.isEmpty() -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = c.brandPrimary, strokeWidth = 2.5.dp)
                        }

                        visibleChannels.isEmpty() -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No channels found in this list. Send a quick message in your Telegram channel, then reload or enter its -100… ID below.",
                                style = ty.bodyDefault,
                                color = c.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }

                        else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(visibleChannels, key = { it.chatId }) { ch ->
                                ChannelPickerRow(
                                    channel = ch,
                                    isSelected = ch.chatId == settings.targetChannelId,
                                    onClick = {
                                        if (ch.canPost) {
                                            viewModel.selectChannel(ch)
                                            showChannelPickerSheet = false
                                        }
                                    }
                                )
                                HairlineDivider(modifier = Modifier.padding(start = 60.dp))
                            }
                        }
                    }
                }

                // Manual -100... Channel ID Fallback
                if (showManualIdField) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                            color = c.bgSubtle,
                            border = BorderStroke(1.dp, c.borderHairline)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (manualIdText.isEmpty()) {
                                    Text("-1001234567890", style = ty.monoCompact, color = c.textTertiary)
                                }
                                BasicTextField(
                                    value = manualIdText,
                                    onValueChange = { manualIdText = it },
                                    singleLine = true,
                                    textStyle = ty.monoCompact.copy(fontSize = 12.5.sp, color = c.textPrimary),
                                    cursorBrush = SolidColor(c.brandPrimary),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        Button(
                            onClick = {
                                viewModel.saveManualChannelId(manualIdText)
                                showChannelPickerSheet = false
                            },
                            modifier = Modifier.height(42.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.MD),
                            colors = ButtonDefaults.buttonColors(containerColor = c.brandPrimary),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp)
                        ) {
                            Text("Verify", style = ty.bodyCompact, color = Color.White)
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = { showManualIdField = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                        shape = RoundedCornerShape(TeleSyncRadius.MD),
                        border = BorderStroke(1.dp, c.borderHairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = c.bgSurface,
                            contentColor = c.brandPrimary
                        )
                    ) {
                        Text("Enter -100… channel ID manually", style = ty.bodyCompact)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun StepperSectionRow(
    stepNumber: Int,
    isComplete: Boolean,
    showRailBelow: Boolean,
    content: @Composable () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isComplete) c.statusSuccessTint else c.brandTint)
                    .border(
                        1.dp,
                        if (isComplete) c.statusSuccessBorder else c.brandBorder,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isComplete) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = c.statusSuccess,
                        modifier = Modifier.size(13.dp)
                    )
                } else {
                    Text(
                        text = "$stepNumber",
                        style = ty.monoCompact.copy(fontSize = 10.5.sp),
                        color = c.brandPrimary
                    )
                }
            }
            if (showRailBelow) {
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .width(1.5.dp)
                        .weight(1f)
                        .background(if (isComplete) c.statusSuccessBorder else c.borderHairline)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
private fun PreferenceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, style = ty.titleRow, color = c.textPrimary)
            Text(text = subtitle, style = ty.labelCaption, color = c.textSecondary)
        }
        VaultToggleSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SheetLabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, style = ty.labelCaption, color = c.textSecondary)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp),
            shape = RoundedCornerShape(TeleSyncRadius.Thumb),
            color = c.bgSubtle,
            border = BorderStroke(1.dp, c.borderHairline)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, style = ty.monoCompact, color = c.textTertiary)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = ty.monoCompact.copy(fontSize = 12.5.sp, color = c.textPrimary),
                    cursorBrush = SolidColor(c.brandPrimary),
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun OtpFiveBoxInput(
    code: String,
    onCodeChange: (String) -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Box(modifier = Modifier.fillMaxWidth()) {
        BasicTextField(
            value = code,
            onValueChange = onCodeChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            decorationBox = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    repeat(5) { idx ->
                        val ch = code.getOrNull(idx)?.toString().orEmpty()
                        val focused = idx == code.length.coerceAtMost(4)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(TeleSyncRadius.Thumb),
                            color = c.bgSubtle,
                            border = BorderStroke(
                                width = if (focused) 1.5.dp else 1.dp,
                                color = if (focused) c.brandPrimary else c.borderHairline
                            )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = ch,
                                    style = ty.monoMetric.copy(fontSize = 18.sp),
                                    color = c.textPrimary
                                )
                            }
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ChannelPickerRow(
    channel: TelegramChannel,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    val initials = remember(channel.title) {
        channel.title
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "CH" }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) c.brandTint.copy(alpha = 0.65f) else Color.Transparent)
            .clickable(enabled = channel.canPost, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(TeleSyncRadius.Thumb))
                .background(if (isSelected) c.brandPrimary else c.bgSubtle),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                style = ty.labelPill,
                color = if (isSelected) Color.White else c.textSecondary
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = channel.title,
                style = ty.titleRow,
                color = if (channel.canPost) c.textPrimary else c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val kind = if (channel.isChannel) "Channel" else "Group"
            val meta = if (channel.canPost) "$kind · ${channel.chatId}" else "$kind · Read only"
            Text(
                text = meta,
                style = ty.monoCompact.copy(fontSize = 10.5.sp),
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        when {
            isSelected -> Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Selected",
                tint = c.brandPrimary,
                modifier = Modifier.size(18.dp)
            )
            channel.canPost -> CompactBadge(
                label = "Can post",
                textColor = c.statusSuccess,
                backgroundColor = c.statusSuccessTint,
                borderColor = c.statusSuccessBorder
            )
            else -> CompactBadge(
                label = "No access",
                textColor = c.textTertiary,
                backgroundColor = c.bgSubtle
            )
        }
    }
}
