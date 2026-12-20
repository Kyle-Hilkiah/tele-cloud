package com.telesync.wifi

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.telesync.wifi.data.prefs.AppThemeMode
import com.telesync.wifi.ui.MainViewModel
import com.telesync.wifi.ui.components.HairlineDivider
import com.telesync.wifi.ui.screens.DashboardScreen
import com.telesync.wifi.ui.screens.FoldersScreen
import com.telesync.wifi.ui.screens.QueueScreen
import com.telesync.wifi.ui.screens.SettingsScreen
import com.telesync.wifi.ui.theme.TeleSyncRadius
import com.telesync.wifi.ui.theme.TeleSyncTheme
import com.telesync.wifi.ui.theme.TeleSyncThemeTokens
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private val viewModel: MainViewModel by viewModels()
    private var pendingTabFromIntent by mutableIntStateOf(-1)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (settings.themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            // Keep status bar & 3-button nav bar icon contrast crisp on Android 14 / Infinix XOS 14
            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (useDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (useDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.parseColor("#121821"))
                    } else {
                        SystemBarStyle.light(
                            AndroidColor.parseColor("#FFFFFF"),
                            AndroidColor.parseColor("#121821")
                        )
                    }
                )
            }

            TeleSyncTheme(darkTheme = useDarkTheme) {
                TeleSyncRootApp(
                    viewModel = viewModel,
                    externalTabRequest = pendingTabFromIntent,
                    onConsumeExternalTab = { pendingTabFromIntent = -1 }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val tab = intent.getIntExtra(EXTRA_INITIAL_TAB, -1)
        if (tab in 0..3) {
            pendingTabFromIntent = tab
        }
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) {
                    viewModel.reviewFiles(listOf(uri))
                    pendingTabFromIntent = 1
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (!uris.isNullOrEmpty()) {
                    viewModel.reviewFiles(uris)
                    pendingTabFromIntent = 1
                }
            }
        }
    }
}

private data class NavTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val NAV_TABS = listOf(
    NavTab("Home", Icons.Rounded.Home, Icons.Outlined.Home),
    NavTab("Queue", Icons.Rounded.ViewAgenda, Icons.Outlined.ViewAgenda),
    NavTab("Folders", Icons.Rounded.Folder, Icons.Outlined.Folder),
    NavTab("Setup", Icons.Rounded.Settings, Icons.Outlined.Settings)
)

@Composable
private fun TeleSyncRootApp(
    viewModel: MainViewModel,
    externalTabRequest: Int,
    onConsumeExternalTab: () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val banner by viewModel.statusBanner.collectAsState()
    val counts by viewModel.counts.collectAsState()
    val syncState by viewModel.syncState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { NAV_TABS.size })
    var queueInitialFilter by remember { mutableIntStateOf(0) }
    var openChannelPickerInSetup by remember { mutableStateOf(false) }
    var isQueueMultiSelect by remember { mutableStateOf(false) }

    val tabAnimSpec = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        )
    }

    fun navigateToTab(index: Int) {
        coroutineScope.launch {
            val current = pagerState.currentPage
            val diff = index - current
            if (kotlin.math.abs(diff) > 1) {
                // Keep non-adjacent jumps crisp (1-page slide instead of blurry multi-screen sweep)
                pagerState.scrollToPage(if (diff > 0) index - 1 else index + 1)
            }
            pagerState.animateScrollToPage(page = index, animationSpec = tabAnimSpec)
        }
    }

    LaunchedEffect(externalTabRequest) {
        if (externalTabRequest in 0..3) {
            pagerState.animateScrollToPage(page = externalTabRequest, animationSpec = tabAnimSpec)
            onConsumeExternalTab()
        }
    }

    // Refresh Wi-Fi & permission states whenever returning from system Settings / portal
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshWifi()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(banner) {
        val msg = banner ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(
            message = msg,
            duration = SnackbarDuration.Short,
            withDismissAction = true
        )
        viewModel.clearBanner()
    }

    com.telesync.wifi.ui.screens.FileReview(viewModel) {
        queueInitialFilter = 0
        navigateToTab(1)
    }
    Scaffold(
        containerColor = c.bgCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = c.bulkBarBg,
                    contentColor = c.bulkBarText,
                    actionColor = c.brandPrimary,
                    dismissActionContentColor = c.textTertiary,
                    shape = RoundedCornerShape(TeleSyncRadius.CTA)
                )
            }
        },
        bottomBar = {
            TeleSyncBottomBar(
                selectedIndex = pagerState.targetPage,
                hasFailedBadge = counts.failed > 0,
                isSyncing = syncState.isActive,
                onSelect = { index ->
                    if (pagerState.currentPage != index) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        navigateToTab(index)
                    }
                }
            )
        }
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pagerState,
                snapPositionalThreshold = 0.25f,
                snapAnimationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
            userScrollEnabled = !isQueueMultiSelect,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(innerPadding)
        ) { page ->
            when (page) {
                0 -> DashboardScreen(
                    viewModel = viewModel,
                    onOpenQueue = { filterTab ->
                        queueInitialFilter = filterTab
                        navigateToTab(1)
                    },
                    onOpenFolders = {
                        navigateToTab(2)
                    },
                    onOpenSetup = { openChannelSheet ->
                        openChannelPickerInSetup = openChannelSheet
                        navigateToTab(3)
                    }
                )

                1 -> QueueScreen(
                    viewModel = viewModel,
                    requestedFilterTab = queueInitialFilter,
                    onFilterConsumed = { queueInitialFilter = -1 },
                    onMultiSelectChanged = { isQueueMultiSelect = it }
                )

                2 -> FoldersScreen(viewModel = viewModel)

                3 -> SettingsScreen(
                    viewModel = viewModel,
                    onFolders = { navigateToTab(2) },
                    openChannelPickerImmediately = openChannelPickerInSetup,
                    onConsumeChannelPickerRequest = { openChannelPickerInSetup = false }
                )
            }
        }
    }
}

@Composable
private fun TeleSyncBottomBar(
    selectedIndex: Int,
    hasFailedBadge: Boolean,
    isSyncing: Boolean,
    onSelect: (Int) -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = c.bgSurface,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HairlineDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(66.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NAV_TABS.forEachIndexed { index, tab ->
                    val selected = index == selectedIndex
                    val iconTint = if (selected) c.navActiveIcon else c.navInactiveIcon
                    val labelTint = if (selected) c.brandPrimary else c.textTertiary

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelect(index) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                            .size(width = 56.dp, height = 30.dp)
                                .clip(RoundedCornerShape(TeleSyncRadius.Pill))
                                .background(if (selected) c.brandTint else androidx.compose.ui.graphics.Color.Transparent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label,
                                tint = iconTint,
                                modifier = Modifier.size(21.dp)
                            )
                            if (index == 1 && (hasFailedBadge || isSyncing)) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 4.dp, end = 10.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (hasFailedBadge) c.statusError else c.brandPrimary)
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            style = TeleSyncThemeTokens.typography.labelCaption,
                            color = labelTint,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}
