package com.example.ui.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.BookmarkEntity
import com.example.data.local.BrowserHistoryEntity
import com.example.download.DownloadWorker
import com.example.download.FormatUtils
import com.example.network.DetectedMediaOption
import com.example.network.UrlAnalyzer
import com.example.ui.components.CategoryIconBadge
import com.example.ui.components.GlassChip
import com.example.ui.components.GradientActionButton
import com.example.ui.components.LiquidGlassCard
import com.example.ui.theme.LocalGlassTokens
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val url: String = "https://commons.wikimedia.org/wiki/Main_Page",
    val title: String = "New Tab",
    val isDesktopMode: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val detectedMedia: List<DetectedMediaOption> = emptyList(),
    val hasProtectedStream: Boolean = false
)

class BrowserSessionStore {
    val tabs = mutableStateListOf(BrowserTab())
    var activeTabId by mutableStateOf(tabs.first().id)
    val webViews = mutableStateMapOf<String, WebView>()
    val probedUrlsPerTab = mutableMapOf<String, MutableSet<String>>()

    fun activeTab(): BrowserTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            tabs[idx] = transform(tabs[idx])
        }
    }

    fun addTab(initialUrl: String = "https://archive.org/details/movies"): BrowserTab {
        val tab = BrowserTab(url = initialUrl, title = initialUrl)
        tabs.add(tab)
        activeTabId = tab.id
        return tab
    }

    fun closeTab(tabId: String) {
        if (tabs.size <= 1) {
            val fresh = BrowserTab()
            webViews.remove(tabId)?.destroy()
            probedUrlsPerTab.remove(tabId)
            tabs[0] = fresh
            activeTabId = fresh.id
            return
        }
        val idx = tabs.indexOfFirst { it.id == tabId }
        webViews.remove(tabId)?.destroy()
        probedUrlsPerTab.remove(tabId)
        tabs.removeAll { it.id == tabId }
        if (activeTabId == tabId) {
            val fallback = tabs.getOrElse((idx - 1).coerceAtLeast(0)) { tabs.first() }
            activeTabId = fallback.id
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    sessionStore: BrowserSessionStore,
    urlAnalyzer: UrlAnalyzer,
    bookmarks: List<BookmarkEntity>,
    history: List<BrowserHistoryEntity>,
    pendingOpenUrl: String?,
    isFullScreen: Boolean,
    onFullScreenChange: (Boolean) -> Unit,
    onConsumePendingUrl: () -> Unit,
    onStartDownload: (DetectedMediaOption) -> Unit,
    onToggleBookmark: (String, String) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onRecordHistory: (String, String) -> Unit,
    onClearHistory: () -> Unit,
    onPostMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val glass = LocalGlassTokens.current

    val activeTab = sessionStore.activeTab()
    var addressText by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var showMenu by remember { mutableStateOf(false) }
    var showMediaSheet by remember { mutableStateOf(false) }
    var showTabsSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }

    val isBookmarked = bookmarks.any { it.url == activeTab.url }

    fun navigateInTab(tabId: String, rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return
        val resolved = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else if (trimmed.contains('.') && !trimmed.contains(' ')) {
            "https://$trimmed"
        } else {
            "https://duckduckgo.com/?q=${Uri.encode(trimmed)}"
        }
        sessionStore.probedUrlsPerTab[tabId]?.clear()
        sessionStore.updateTab(tabId) {
            it.copy(url = resolved, detectedMedia = emptyList(), hasProtectedStream = false)
        }
        sessionStore.webViews[tabId]?.loadUrl(resolved)
    }

    LaunchedEffect(pendingOpenUrl) {
        if (!pendingOpenUrl.isNullOrBlank()) {
            val target = UrlAnalyzer.normalizeUrl(pendingOpenUrl) ?: pendingOpenUrl
            navigateInTab(activeTab.id, target)
            onConsumePendingUrl()
        }
    }

    val activeWebView = sessionStore.webViews[activeTab.id]

    BackHandler(enabled = isFullScreen || activeTab.canGoBack) {
        if (isFullScreen) {
            onFullScreenChange(false)
        } else if (activeWebView?.canGoBack() == true) {
            activeWebView.goBack()
        }
    }

    fun probeCandidateForTab(
        tabId: String,
        candidateUrl: String,
        hintTitle: String?,
        hintQuality: String?,
        thumbnailUrl: String?
    ) {
        if (candidateUrl.isBlank() || candidateUrl.startsWith("blob:") || candidateUrl.startsWith("data:")) {
            if (candidateUrl.startsWith("blob:")) {
                sessionStore.updateTab(tabId) { it.copy(hasProtectedStream = true) }
            }
            return
        }
        val seen = sessionStore.probedUrlsPerTab.getOrPut(tabId) { mutableSetOf() }
        synchronized(seen) {
            if (!seen.add(candidateUrl)) return
        }
        scope.launch {
            val currentTabUrl = sessionStore.tabs.firstOrNull { it.id == tabId }?.url
            val option = urlAnalyzer.probeMediaOption(
                candidateUrl = candidateUrl,
                hintTitle = hintTitle,
                hintQuality = hintQuality,
                thumbnailUrl = thumbnailUrl,
                refererUrl = currentTabUrl
            )
            if (option != null) {
                sessionStore.updateTab(tabId) { tab ->
                    val merged = (tab.detectedMedia + option).distinctBy { it.finalUrl }
                    tab.copy(detectedMedia = merged)
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (!isFullScreen) {
            // Glassmorphic Browser Toolbar
            Surface(
                color = glass.navBarBackground,
                tonalElevation = 2.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { activeWebView?.goBack() },
                            enabled = activeTab.canGoBack,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                        IconButton(
                            onClick = { activeWebView?.goForward() },
                            enabled = activeTab.canGoForward,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Forward")
                        }

                        OutlinedTextField(
                            value = addressText,
                            onValueChange = { addressText = it },
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                                .testTag("browser_address_bar"),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            placeholder = { Text("Search or enter URL…") },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = {
                                    focusManager.clearFocus()
                                    navigateInTab(activeTab.id, addressText)
                                }
                            ),
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        if (activeTab.isLoading) activeWebView?.stopLoading()
                                        else activeWebView?.reload()
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (activeTab.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                        contentDescription = "Refresh"
                                    )
                                }
                            }
                        )

                        IconButton(
                            onClick = { showTabsSheet = true },
                            modifier = Modifier.testTag("browser_tabs_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    Badge { Text("${sessionStore.tabs.size}") }
                                }
                            ) {
                                Icon(Icons.Rounded.Tab, contentDescription = "Tabs")
                            }
                        }

                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier.testTag("browser_menu_button")
                            ) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Browser menu")
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (isBookmarked) "Remove Bookmark" else "Add Bookmark") },
                                    leadingIcon = {
                                        Icon(
                                            if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        onToggleBookmark(activeTab.title, activeTab.url)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Bookmarks") },
                                    leadingIcon = { Icon(Icons.Rounded.Bookmarks, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        showBookmarksSheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("History") },
                                    leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        showHistorySheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(if (activeTab.isDesktopMode) "Mobile Site Mode" else "Desktop Site Mode")
                                    },
                                    leadingIcon = {
                                        Icon(
                                            if (activeTab.isDesktopMode) Icons.Rounded.PhoneAndroid else Icons.Rounded.DesktopWindows,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        val nextDesktop = !activeTab.isDesktopMode
                                        sessionStore.updateTab(activeTab.id) { it.copy(isDesktopMode = nextDesktop) }
                                        activeWebView?.apply {
                                            settings.userAgentString = if (nextDesktop) DESKTOP_UA else DownloadWorker.BROWSER_USER_AGENT
                                            settings.useWideViewPort = nextDesktop
                                            settings.loadWithOverviewMode = nextDesktop
                                            reload()
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Full-Screen Mode") },
                                    leadingIcon = { Icon(Icons.Rounded.Fullscreen, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        onFullScreenChange(true)
                                    }
                                )
                            }
                        }
                    }

                    if (activeTab.isLoading) {
                        LinearProgressIndicator(
                            progress = { (activeTab.progress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                        )
                    }
                }
            }
        }

        // WebView Viewport + Floating Animated Media Button
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    createConfiguredWebView(
                        context = ctx,
                        tab = activeTab,
                        sessionStore = sessionStore,
                        onMediaCandidate = { tabId, url, title, quality, thumb ->
                            probeCandidateForTab(tabId, url, title, quality, thumb)
                        },
                        onProtectedDetected = { tabId ->
                            sessionStore.updateTab(tabId) { it.copy(hasProtectedStream = true) }
                        },
                        onDirectDownloadRequested = { url, userAgent, contentDisposition, mimeType ->
                            scope.launch {
                                val opt = urlAnalyzer.probeMediaOption(
                                    candidateUrl = url,
                                    hintTitle = activeTab.title
                                )
                                if (opt != null) {
                                    sessionStore.updateTab(activeTab.id) { tab ->
                                        tab.copy(detectedMedia = (tab.detectedMedia + opt).distinctBy { it.finalUrl })
                                    }
                                    showMediaSheet = true
                                } else {
                                    onPostMessage("Blocked or unsupported download link ($mimeType).")
                                }
                            }
                        },
                        onPageRecorded = onRecordHistory
                    )
                },
                update = { container ->
                    // Ensure active tab's WebView is attached cleanly
                    val desired = sessionStore.webViews.getOrPut(activeTab.id) {
                        buildWebViewInstance(
                            context = container.context,
                            tab = activeTab,
                            sessionStore = sessionStore,
                            onMediaCandidate = { tabId, url, title, quality, thumb ->
                                probeCandidateForTab(tabId, url, title, quality, thumb)
                            },
                            onProtectedDetected = { tabId ->
                                sessionStore.updateTab(tabId) { it.copy(hasProtectedStream = true) }
                            },
                            onDirectDownloadRequested = { url, _, _, mimeType ->
                                scope.launch {
                                    val opt = urlAnalyzer.probeMediaOption(
                                        candidateUrl = url,
                                        hintTitle = activeTab.title
                                    )
                                    if (opt != null) {
                                        sessionStore.updateTab(activeTab.id) { tab ->
                                            tab.copy(detectedMedia = (tab.detectedMedia + opt).distinctBy { it.finalUrl })
                                        }
                                        showMediaSheet = true
                                    } else {
                                        onPostMessage("Blocked or unsupported download link ($mimeType).")
                                    }
                                }
                            },
                            onPageRecorded = onRecordHistory
                        ).also { wv -> wv.loadUrl(activeTab.url) }
                    }
                    if (container.childCount != 1 || container.getChildAt(0) !== desired) {
                        container.removeAllViews()
                        (desired.parent as? ViewGroup)?.removeView(desired)
                        container.addView(
                            desired,
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        )
                    }
                }
            )

            // Full-screen Exit Pill
            if (isFullScreen) {
                Surface(
                    shape = CircleShape,
                    color = glass.navBarBackground,
                    border = BorderStroke(1.dp, glass.glassBorderStart),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .clickable { onFullScreenChange(false) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.FullscreenExit, contentDescription = "Exit Full Screen", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Exit Full Screen", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Animated Floating Media Download Button
            val detectedCount = activeTab.detectedMedia.size
            androidx.compose.animation.AnimatedVisibility(
                visible = detectedCount > 0 || activeTab.hasProtectedStream,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.dp)
            ) {
                val infiniteTransition = rememberInfiniteTransition(label = "fab_pulse")
                val pulseScale by infiniteTransition.animateFloat(
                    initialValue = 1f,
                    targetValue = if (detectedCount > 0) 1.08f else 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(900, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "pulse"
                )

                FloatingActionButton(
                    onClick = { showMediaSheet = true },
                    shape = CircleShape,
                    containerColor = if (detectedCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (detectedCount > 0) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .scale(pulseScale)
                        .testTag("browser_floating_download_button")
                ) {
                    BadgedBox(
                        badge = {
                            if (detectedCount > 0) {
                                Badge(containerColor = MaterialTheme.colorScheme.secondary) {
                                    Text("$detectedCount")
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (detectedCount > 0) Icons.Rounded.Download else Icons.Rounded.Security,
                            contentDescription = "Detected Media"
                        )
                    }
                }
            }
        }
    }

    // Detected Media Selection Panel
    if (showMediaSheet) {
        ModalBottomSheet(onDismissRequest = { showMediaSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Detected Downloadable Media (${activeTab.detectedMedia.size})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                if (activeTab.hasProtectedStream) {
                    LiquidGlassCard(contentPadding = PaddingValues(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Security, contentDescription = null, tint = glass.warning)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Protected/DRM or blob-encrypted streams detected on this page cannot be downloaded.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (activeTab.detectedMedia.isEmpty()) {
                    Text(
                        text = "No direct downloadable video, audio, or document files were found on this page.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 24.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.height(340.dp)
                    ) {
                        items(activeTab.detectedMedia, key = { it.finalUrl }) { option ->
                            LiquidGlassCard(contentPadding = PaddingValues(14.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    if (option.thumbnailUrl != null) {
                                        AsyncImage(
                                            model = option.thumbnailUrl,
                                            contentDescription = option.fileName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                        )
                                    } else {
                                        CategoryIconBadge(category = option.category, size = 48.dp)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = option.fileName,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            GlassChip(label = option.formatLabel, tint = MaterialTheme.colorScheme.primary)
                                            GlassChip(label = option.qualityLabel, tint = MaterialTheme.colorScheme.secondary)
                                            GlassChip(
                                                label = FormatUtils.formatBytes(option.totalBytes),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                GradientActionButton(
                                    text = stringResource(R.string.download_now_btn),
                                    icon = Icons.Rounded.Download,
                                    onClick = {
                                        onStartDownload(option)
                                        showMediaSheet = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Tabs Switcher Sheet
    if (showTabsSheet) {
        ModalBottomSheet(onDismissRequest = { showTabsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Open Tabs (${sessionStore.tabs.size})", style = MaterialTheme.typography.titleLarge)
                    TextButton(
                        onClick = {
                            sessionStore.addTab()
                            showTabsSheet = false
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("New Tab")
                    }
                }
                sessionStore.tabs.forEach { tab ->
                    val selected = tab.id == sessionStore.activeTabId
                    LiquidGlassCard(
                        accentGlow = if (selected) MaterialTheme.colorScheme.primary else null,
                        contentPadding = PaddingValues(12.dp),
                        onClick = {
                            sessionStore.activeTabId = tab.id
                            showTabsSheet = false
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tab.title.ifBlank { tab.url },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = tab.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { sessionStore.closeTab(tab.id) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close tab")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Bookmarks Sheet
    if (showBookmarksSheet) {
        ModalBottomSheet(onDismissRequest = { showBookmarksSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Bookmarks", style = MaterialTheme.typography.titleLarge)
                if (bookmarks.isEmpty()) {
                    Text(
                        text = "No bookmarks yet. Tap the menu in the browser to bookmark any site.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(320.dp)
                    ) {
                        items(bookmarks, key = { it.id }) { bm ->
                            LiquidGlassCard(
                                contentPadding = PaddingValues(12.dp),
                                onClick = {
                                    navigateInTab(activeTab.id, bm.url)
                                    showBookmarksSheet = false
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(bm.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Delete bookmark")
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // History Sheet
    if (showHistorySheet) {
        ModalBottomSheet(onDismissRequest = { showHistorySheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Browser History", style = MaterialTheme.typography.titleLarge)
                    if (history.isNotEmpty()) {
                        TextButton(onClick = onClearHistory) { Text("Clear") }
                    }
                }
                if (history.isEmpty()) {
                    Text(
                        text = "Your browsing history will appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(320.dp)
                    ) {
                        items(history, key = { it.id }) { item ->
                            LiquidGlassCard(
                                contentPadding = PaddingValues(12.dp),
                                onClick = {
                                    navigateInTab(activeTab.id, item.url)
                                    showHistorySheet = false
                                }
                            ) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun createConfiguredWebView(
    context: Context,
    tab: BrowserTab,
    sessionStore: BrowserSessionStore,
    onMediaCandidate: (String, String, String?, String?, String?) -> Unit,
    onProtectedDetected: (String) -> Unit,
    onDirectDownloadRequested: (String, String, String, String) -> Unit,
    onPageRecorded: (String, String) -> Unit
): android.widget.FrameLayout {
    val container = android.widget.FrameLayout(context)
    val webView = sessionStore.webViews.getOrPut(tab.id) {
        buildWebViewInstance(
            context = context,
            tab = tab,
            sessionStore = sessionStore,
            onMediaCandidate = onMediaCandidate,
            onProtectedDetected = onProtectedDetected,
            onDirectDownloadRequested = onDirectDownloadRequested,
            onPageRecorded = onPageRecorded
        ).also { it.loadUrl(tab.url) }
    }
    (webView.parent as? ViewGroup)?.removeView(webView)
    container.addView(
        webView,
        ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    )
    return container
}

@SuppressLint("SetJavaScriptEnabled")
private fun buildWebViewInstance(
    context: Context,
    tab: BrowserTab,
    sessionStore: BrowserSessionStore,
    onMediaCandidate: (String, String, String?, String?, String?) -> Unit,
    onProtectedDetected: (String) -> Unit,
    onDirectDownloadRequested: (String, String, String, String) -> Unit,
    onPageRecorded: (String, String) -> Unit
): WebView {
    val tabId = tab.id
    return WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = if (tab.isDesktopMode) DESKTOP_UA else DownloadWorker.BROWSER_USER_AGENT
        }
        CookieManager.getInstance().setAcceptCookie(true)

        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun onMediaDetected(jsonPayload: String) {
                    runCatching {
                        val obj = JSONObject(jsonPayload)
                        val isProtected = obj.optBoolean("protected", false)
                        if (isProtected) {
                            onProtectedDetected(tabId)
                            return
                        }
                        val src = obj.optString("src")
                        val title = obj.optString("title").takeIf { it.isNotBlank() }
                        val quality = obj.optString("quality").takeIf { it.isNotBlank() }
                        val poster = obj.optString("poster").takeIf { it.isNotBlank() }
                        if (src.isNotBlank()) {
                            onMediaCandidate(tabId, src, title, quality, poster)
                        }
                    }
                }
            },
            "OsamaMediaBridge"
        )

        setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (!url.isNullOrBlank()) {
                onDirectDownloadRequested(
                    url,
                    userAgent.orEmpty(),
                    contentDisposition.orEmpty(),
                    mimeType.orEmpty()
                )
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                sessionStore.updateTab(tabId) {
                    it.copy(progress = newProgress, isLoading = newProgress in 1..99)
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    sessionStore.updateTab(tabId) { it.copy(title = title) }
                }
            }
        }

        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                sessionStore.probedUrlsPerTab[tabId]?.clear()
                sessionStore.updateTab(tabId) {
                    it.copy(
                        url = url ?: it.url,
                        isLoading = true,
                        detectedMedia = emptyList(),
                        hasProtectedStream = false,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false
                    )
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val finalUrl = url ?: return
                val pageTitle = view?.title.orEmpty()
                sessionStore.updateTab(tabId) {
                    it.copy(
                        url = finalUrl,
                        title = pageTitle.ifBlank { finalUrl },
                        isLoading = false,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false
                    )
                }
                onPageRecorded(pageTitle, finalUrl)
                view?.evaluateJavascript(MEDIA_INSPECTION_JS, null)
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString().orEmpty()
                val lower = reqUrl.lowercase()
                if (lower.startsWith("http") &&
                    (lower.contains(".mp4") ||
                        lower.contains(".m4v") ||
                        lower.contains(".webm") ||
                        lower.contains(".mp3") ||
                        lower.contains(".m4a") ||
                        lower.contains(".aac") ||
                        lower.contains(".ogg") ||
                        lower.contains(".wav"))
                ) {
                    onMediaCandidate(tabId, reqUrl, null, null, null)
                }
                return super.shouldInterceptRequest(view, request)
            }
        }
    }
}

private const val DESKTOP_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private const val MEDIA_INSPECTION_JS = """
(function() {
  if (window.__osamaObserverInstalled) {
    if (window.__osamaScanMedia) window.__osamaScanMedia();
    return;
  }
  window.__osamaObserverInstalled = true;

  var mediaExtRegex = /\.(mp4|m4v|webm|mov|mp3|m4a|aac|ogg|wav|pdf|zip)(\?.*)?$/i;

  function reportCandidate(src, title, quality, poster) {
    if (!src) return;
    if (src.startsWith('blob:') || src.startsWith('mediasource:')) {
      OsamaMediaBridge.onMediaDetected(JSON.stringify({protected: true}));
      return;
    }
    if (src.startsWith('http://') || src.startsWith('https://')) {
      OsamaMediaBridge.onMediaDetected(JSON.stringify({
        src: src,
        title: title || document.title || '',
        quality: quality || '',
        poster: poster || ''
      }));
    }
  }

  function scanDocument(doc) {
    if (!doc) return;
    var title = doc.title || document.title || '';

    var ogMeta = doc.querySelector('meta[property="og:image"], meta[name="twitter:image"]');
    var defaultPoster = ogMeta ? (ogMeta.getAttribute('content') || '') : '';

    doc.querySelectorAll('meta[property^="og:video"], meta[property^="og:audio"], meta[name="twitter:player:stream"]').forEach(function(m) {
      var content = m.getAttribute('content') || '';
      if (content) reportCandidate(content, title, '', defaultPoster);
    });

    doc.querySelectorAll('video').forEach(function(v) {
      if (v.mediaKeys) {
        OsamaMediaBridge.onMediaDetected(JSON.stringify({protected: true}));
        return;
      }
      var poster = v.poster || defaultPoster;
      var q = '';
      if (v.videoHeight >= 2160) q = '2160p';
      else if (v.videoHeight >= 1080) q = '1080p';
      else if (v.videoHeight >= 720) q = '720p';
      else if (v.videoHeight >= 480) q = '480p';
      else if (v.videoHeight >= 360) q = '360p';

      var src = v.currentSrc || v.src || '';
      if (src) reportCandidate(src, title, q, poster);

      v.querySelectorAll('source').forEach(function(s) {
        var sSrc = s.src || s.getAttribute('src') || '';
        var sQ = s.getAttribute('label') || s.getAttribute('size') || s.getAttribute('res') || q;
        if (sSrc) reportCandidate(sSrc, title, sQ, poster);
      });
    });

    doc.querySelectorAll('audio').forEach(function(a) {
      var aSrc = a.currentSrc || a.src || '';
      if (aSrc) reportCandidate(aSrc, title, 'Audio', defaultPoster);
      a.querySelectorAll('source').forEach(function(s) {
        var sSrc = s.src || s.getAttribute('src') || '';
        if (sSrc) reportCandidate(sSrc, title, 'Audio', defaultPoster);
      });
    });

    doc.querySelectorAll('a[href]').forEach(function(a) {
      var href = a.href || '';
      if (mediaExtRegex.test(href)) {
        reportCandidate(href, (a.innerText || title).trim(), '', defaultPoster);
      }
    });
  }

  window.__osamaScanMedia = function() {
    scanDocument(document);
    document.querySelectorAll('iframe').forEach(function(frame) {
      try {
        if (frame.contentDocument) scanDocument(frame.contentDocument);
      } catch (e) {}
    });
  };

  // Passive fetch & XHR hook to detect dynamically loaded media URLs
  if (window.fetch) {
    var origFetch = window.fetch;
    window.fetch = function(input) {
      try {
        var url = typeof input === 'string' ? input : (input && input.url ? input.url : '');
        if (mediaExtRegex.test(url)) reportCandidate(url, document.title, '', '');
      } catch (e) {}
      return origFetch.apply(this, arguments);
    };
  }
  if (window.XMLHttpRequest) {
    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(method, url) {
      try {
        if (typeof url === 'string' && mediaExtRegex.test(url)) {
          reportCandidate(url, document.title, '', '');
        }
      } catch (e) {}
      return origOpen.apply(this, arguments);
    };
  }

  window.__osamaScanMedia();
  var observer = new MutationObserver(function() {
    window.__osamaScanMedia();
  });
  observer.observe(document.documentElement || document.body, { childList: true, subtree: true, attributes: true });
})();
"""
