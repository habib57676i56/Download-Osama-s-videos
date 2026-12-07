package com.example

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.AppLanguage
import com.example.data.local.DownloadStatus
import com.example.data.local.ThemeMode
import com.example.ui.MainViewModel
import com.example.ui.browser.BrowserScreen
import com.example.ui.browser.BrowserSessionStore
import com.example.ui.components.LiquidGlassBackground
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.OsamaDownloaderTheme
import java.util.Locale

const val ROUTE_HOME = "home"
const val ROUTE_BROWSER = "browser"
const val ROUTE_DOWNLOADS = "downloads"
const val ROUTE_SETTINGS = "settings"

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val useDark = when (settings.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }

            val baseContext = LocalContext.current
            val systemLocale = Locale.getDefault()
            val effectiveLocale = when (settings.language) {
                AppLanguage.ARABIC -> Locale("ar")
                AppLanguage.ENGLISH -> Locale("en")
                AppLanguage.SYSTEM -> systemLocale
            }
            val isArabic = effectiveLocale.language == "ar"
            val layoutDir = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

            val localizedContext = remember(baseContext, effectiveLocale, settings.language) {
                if (settings.language == AppLanguage.SYSTEM) {
                    baseContext
                } else {
                    wrapContextWithLocale(baseContext, effectiveLocale)
                }
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalLayoutDirection provides layoutDir,
                LocalActivityResultRegistryOwner provides this@MainActivity
            ) {
                OsamaDownloaderTheme(darkTheme = useDark, isArabic = isArabic) {
                    OsamaDownloaderRoot(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!text.isNullOrBlank()) {
                    viewModel.handleIncomingSharedText(text)
                }
            }
            Intent.ACTION_VIEW -> {
                val uriStr = intent.dataString
                if (!uriStr.isNullOrBlank()) {
                    viewModel.handleIncomingSharedText(uriStr)
                }
            }
        }
    }
}

private fun wrapContextWithLocale(base: Context, locale: Locale): Context {
    val config = Configuration(base.resources.configuration)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    val localizedRes: Resources = base.createConfigurationContext(config).resources
    return object : ContextWrapper(base) {
        override fun getResources(): Resources = localizedRes
    }
}

@Composable
private fun OsamaDownloaderRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_HOME

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val allDownloads by viewModel.allDownloads.collectAsStateWithLifecycle()
    val filteredDownloads by viewModel.filteredDownloads.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val urlInput by viewModel.urlInput.collectAsStateWithLifecycle()
    val inspectionState by viewModel.inspectionState.collectAsStateWithLifecycle()
    val storageOverview by viewModel.storageOverview.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val history by viewModel.browserHistory.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val browserTargetUrl by viewModel.browserTargetUrl.collectAsStateWithLifecycle()

    val browserSessionStore = remember { BrowserSessionStore() }
    var isBrowserFullScreen by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            ) {
                legacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeStatusBanner()
        }
    }

    LaunchedEffect(browserTargetUrl) {
        if (!browserTargetUrl.isNullOrBlank()) {
            navController.navigate(ROUTE_BROWSER) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val activeDownloadCount = allDownloads.count {
        it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
    }

    val navItems = listOf(
        Triple(ROUTE_HOME, R.string.nav_home, Icons.Rounded.Link to Icons.Outlined.Link),
        Triple(ROUTE_BROWSER, R.string.nav_browser, Icons.Rounded.Public to Icons.Outlined.Public),
        Triple(ROUTE_DOWNLOADS, R.string.nav_downloads, Icons.Rounded.Download to Icons.Outlined.Download),
        Triple(ROUTE_SETTINGS, R.string.nav_settings, Icons.Rounded.Settings to Icons.Outlined.Settings)
    )

    fun navigateTop(route: String) {
        isBrowserFullScreen = false
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val glass = LocalGlassTokens.current

    LiquidGlassBackground {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useRail && !(currentRoute == ROUTE_BROWSER && isBrowserFullScreen)) {
                        NavigationBar(
                            containerColor = glass.navBarBackground,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            navItems.forEach { (route, labelRes, icons) ->
                                val selected = currentRoute == route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTop(route) },
                                    modifier = Modifier.testTag("nav_$route"),
                                    icon = {
                                        val iconVector = if (selected) icons.first else icons.second
                                        if (route == ROUTE_DOWNLOADS && activeDownloadCount > 0) {
                                            BadgedBox(badge = { Badge { Text("$activeDownloadCount") } }) {
                                                Icon(iconVector, contentDescription = stringResource(labelRes))
                                            }
                                        } else {
                                            Icon(iconVector, contentDescription = stringResource(labelRes))
                                        }
                                    },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail && !(currentRoute == ROUTE_BROWSER && isBrowserFullScreen)) {
                        NavigationRail(containerColor = glass.navBarBackground) {
                            navItems.forEach { (route, labelRes, icons) ->
                                val selected = currentRoute == route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTop(route) },
                                    modifier = Modifier.testTag("rail_$route"),
                                    icon = {
                                        val iconVector = if (selected) icons.first else icons.second
                                        if (route == ROUTE_DOWNLOADS && activeDownloadCount > 0) {
                                            BadgedBox(badge = { Badge { Text("$activeDownloadCount") } }) {
                                                Icon(iconVector, contentDescription = stringResource(labelRes))
                                            }
                                        } else {
                                            Icon(iconVector, contentDescription = stringResource(labelRes))
                                        }
                                    },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_HOME
                        ) {
                            composable(ROUTE_HOME) {
                                HomeScreen(
                                    urlInput = urlInput,
                                    inspectionState = inspectionState,
                                    downloads = allDownloads,
                                    storageOverview = storageOverview,
                                    onUrlChange = viewModel::onUrlInputChanged,
                                    onInspect = viewModel::inspectUrl,
                                    onClearInspection = viewModel::clearInspection,
                                    onStartDownload = { opt ->
                                        viewModel.startOptionDownload(opt)
                                    },
                                    onOpenBrowser = viewModel::requestOpenInBrowser,
                                    onGoToDownloads = { navigateTop(ROUTE_DOWNLOADS) }
                                )
                            }

                            composable(ROUTE_BROWSER) {
                                BrowserScreen(
                                    sessionStore = browserSessionStore,
                                    urlAnalyzer = viewModel.urlAnalyzer,
                                    bookmarks = bookmarks,
                                    history = history,
                                    pendingOpenUrl = browserTargetUrl,
                                    isFullScreen = isBrowserFullScreen,
                                    onFullScreenChange = { isBrowserFullScreen = it },
                                    onConsumePendingUrl = viewModel::consumeBrowserTargetUrl,
                                    onStartDownload = viewModel::startOptionDownload,
                                    onToggleBookmark = viewModel::toggleBookmark,
                                    onDeleteBookmark = viewModel::deleteBookmark,
                                    onRecordHistory = viewModel::recordHistory,
                                    onClearHistory = viewModel::clearBrowserHistory,
                                    onPostMessage = viewModel::postBanner
                                )
                            }

                            composable(ROUTE_DOWNLOADS) {
                                DownloadsScreen(
                                    downloads = filteredDownloads,
                                    telemetry = telemetry,
                                    selectedFilter = selectedFilter,
                                    searchQuery = searchQuery,
                                    onSelectFilter = viewModel::setFilter,
                                    onSearchChange = viewModel::setSearchQuery,
                                    onPause = viewModel::pauseDownload,
                                    onResume = viewModel::resumeDownload,
                                    onRetry = viewModel::retryDownload,
                                    onCancel = viewModel::cancelDownload,
                                    onDelete = viewModel::deleteDownload,
                                    onRename = viewModel::renameDownload,
                                    onOpen = viewModel::openFile,
                                    onShare = viewModel::shareFile,
                                    onClearFinished = viewModel::clearFinishedDownloads
                                )
                            }

                            composable(ROUTE_SETTINGS) {
                                SettingsScreen(
                                    settings = settings,
                                    storageOverview = storageOverview,
                                    onThemeChange = viewModel::setThemeMode,
                                    onLanguageChange = viewModel::setLanguage,
                                    onWifiOnlyChange = viewModel::setWifiOnly,
                                    onAutoOrganizeChange = viewModel::setAutoOrganize,
                                    onMaxConcurrentChange = viewModel::setMaxConcurrent,
                                    onConnectionsPerFileChange = viewModel::setConnectionsPerFile,
                                    onNotificationsChange = viewModel::setNotificationsEnabled,
                                    onPickDirectory = viewModel::setCustomDirectory
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
