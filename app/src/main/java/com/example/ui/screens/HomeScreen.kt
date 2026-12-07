package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadStatus
import com.example.download.FormatUtils
import com.example.download.StorageOverview
import com.example.network.DetectedMediaOption
import com.example.network.UrlAnalyzer
import com.example.network.UrlInspectionResult
import com.example.ui.InspectionUiState
import com.example.ui.components.CategoryIconBadge
import com.example.ui.components.GlassChip
import com.example.ui.components.GradientActionButton
import com.example.ui.components.LiquidGlassCard
import com.example.ui.theme.LocalGlassTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    urlInput: String,
    inspectionState: InspectionUiState,
    downloads: List<DownloadEntity>,
    storageOverview: StorageOverview,
    onUrlChange: (String) -> Unit,
    onInspect: (String) -> Unit,
    onClearInspection: () -> Unit,
    onStartDownload: (DetectedMediaOption) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onGoToDownloads: () -> Unit
) {
    val context = LocalContext.current
    val glass = LocalGlassTokens.current
    var clipboardUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = cm?.primaryClip
            val text = if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0)?.text?.toString()
            } else {
                null
            }
            if (!text.isNullOrBlank()) {
                val extracted = UrlAnalyzer.extractFirstUrl(text)
                if (extracted != null && extracted != urlInput) {
                    clipboardUrl = extracted
                }
            }
        }
    }

    val activeCount = downloads.count { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
    val completedCount = downloads.count { it.status == DownloadStatus.COMPLETED }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                // Brand Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.brand_header),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.brand_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    GlassChip(
                        label = "$activeCount Active",
                        tint = if (activeCount > 0) glass.success else MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Clipboard quick pill if link detected
            item {
                AnimatedVisibility(
                    visible = clipboardUrl != null && clipboardUrl != urlInput,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    val found = clipboardUrl.orEmpty()
                    LiquidGlassCard(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        accentGlow = MaterialTheme.colorScheme.primary
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.clipboard_detected),
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = found,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = {
                                    onUrlChange(found)
                                    onInspect(found)
                                    clipboardUrl = null
                                },
                                modifier = Modifier.testTag("use_clipboard_button")
                            ) {
                                Text(stringResource(R.string.use_clipboard))
                            }
                        }
                    }
                }
            }

            // Smart URL Input Glass Card
            item {
                LiquidGlassCard(accentGlow = MaterialTheme.colorScheme.primary) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Smart URL Analyzer",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = onUrlChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("url_input_field"),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.url_input_hint),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(onSearch = { onInspect(urlInput) }),
                        trailingIcon = {
                            if (urlInput.isNotEmpty()) {
                                IconButton(onClick = {
                                    onUrlChange("")
                                    onClearInspection()
                                }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear URL")
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        runCatching {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            val clip = cm?.primaryClip
                                            val pasted = if (clip != null && clip.itemCount > 0) {
                                                clip.getItemAt(0)?.text?.toString().orEmpty()
                                            } else {
                                                ""
                                            }
                                            val extracted = UrlAnalyzer.extractFirstUrl(pasted) ?: pasted.trim()
                                            if (extracted.isNotBlank()) {
                                                onUrlChange(extracted)
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("paste_url_button")
                                ) {
                                    Icon(Icons.Rounded.ContentPaste, contentDescription = stringResource(R.string.paste_btn))
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        )
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GradientActionButton(
                            text = stringResource(R.string.analyze_btn),
                            icon = Icons.Rounded.Bolt,
                            onClick = { onInspect(urlInput) },
                            enabled = urlInput.isNotBlank() && inspectionState !is InspectionUiState.Loading,
                            testTag = "analyze_url_button",
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                val target = UrlAnalyzer.normalizeUrl(urlInput) ?: "https://commons.wikimedia.org"
                                onOpenBrowser(target)
                            },
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("open_smart_browser_button")
                        ) {
                            Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.nav_browser))
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("MP4", "WEBM", "MP3", "M4A", "PDF", "ZIP", "JPG", "PNG").forEach { fmt ->
                            GlassChip(label = fmt, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Inspection Result Panel
            item {
                AnimatedVisibility(
                    visible = inspectionState !is InspectionUiState.Idle,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    when (inspectionState) {
                        is InspectionUiState.Loading -> {
                            LiquidGlassCard {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(26.dp),
                                        strokeWidth = 2.5.dp
                                    )
                                    Column {
                                        Text(
                                            text = stringResource(R.string.analyzing_url),
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = inspectionState.url,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        is InspectionUiState.Completed -> {
                            InspectionResultCard(
                                result = inspectionState.result,
                                onStartDownload = onStartDownload,
                                onOpenBrowser = onOpenBrowser
                            )
                        }

                        InspectionUiState.Idle -> {}
                    }
                }
            }

            // Quick Stats & Storage Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LiquidGlassCard(
                        modifier = Modifier.weight(1f),
                        onClick = onGoToDownloads
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "$completedCount Files",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "${FormatUtils.formatBytes(storageOverview.downloadedBytes)} saved",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LiquidGlassCard(
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenBrowser("https://archive.org/details/movies") }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Smart Browser",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Auto-detect HTML5 media",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Compliance & Security Banner
            item {
                LiquidGlassCard(
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = glass.success,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Supports direct media links, embedded HTML5 players, and publicly accessible files across websites and social platforms with automatic browser fallback.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun InspectionResultCard(
    result: UrlInspectionResult,
    onStartDownload: (DetectedMediaOption) -> Unit,
    onOpenBrowser: (String) -> Unit
) {
    val glass = LocalGlassTokens.current

    when (result) {
        is UrlInspectionResult.Ready -> {
            var selectedIndex by remember(result) { mutableStateOf(0) }
            val chosen = result.options.getOrElse(selectedIndex) { result.options.first() }

            LiquidGlassCard(accentGlow = glass.success) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (chosen.thumbnailUrl != null) {
                        AsyncImage(
                            model = chosen.thumbnailUrl,
                            contentDescription = chosen.fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    } else {
                        CategoryIconBadge(category = chosen.category, size = 50.dp)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = glass.success,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = result.sourceName,
                                style = MaterialTheme.typography.labelLarge,
                                color = glass.success
                            )
                        }
                        Text(
                            text = chosen.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // If multiple detected options/qualities exist from the page, let user pick honestly
                if (result.options.size > 1) {
                    Text(
                        text = "Detected Sources & Qualities (${result.options.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        result.options.forEachIndexed { idx, opt ->
                            val isSelected = idx == selectedIndex
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedIndex = idx }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${opt.qualityLabel} • ${opt.formatLabel}",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            text = opt.fileName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = FormatUtils.formatBytes(opt.totalBytes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassChip(label = chosen.formatLabel, tint = MaterialTheme.colorScheme.primary)
                    GlassChip(label = chosen.qualityLabel, tint = MaterialTheme.colorScheme.secondary)
                    GlassChip(
                        label = FormatUtils.formatBytes(chosen.totalBytes),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (chosen.supportsRange) {
                        GlassChip(label = "Multi-Thread", tint = glass.success)
                    }
                }

                Spacer(Modifier.height(14.dp))

                GradientActionButton(
                    text = stringResource(R.string.start_download_btn),
                    icon = Icons.Rounded.Download,
                    onClick = { onStartDownload(chosen) },
                    testTag = "confirm_start_download_button",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        is UrlInspectionResult.WebPageOnly -> {
            LiquidGlassCard(accentGlow = MaterialTheme.colorScheme.secondary) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = "${result.sourceName} Webpage",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = result.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                GradientActionButton(
                    text = stringResource(R.string.open_browser_btn),
                    icon = Icons.Rounded.Public,
                    onClick = { onOpenBrowser(result.url) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        is UrlInspectionResult.Restricted -> {
            LiquidGlassCard(accentGlow = glass.warning) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = glass.warning
                    )
                    Text(
                        text = "Download Not Permitted (${result.sourceName})",
                        style = MaterialTheme.typography.titleMedium,
                        color = glass.warning
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = result.reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { onOpenBrowser(result.url) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.open_browser_btn))
                }
            }
        }

        is UrlInspectionResult.Error -> {
            LiquidGlassCard(accentGlow = MaterialTheme.colorScheme.error) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "Inspection Failed",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = result.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (result.url.startsWith("http://", true) || result.url.startsWith("https://", true)) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { onOpenBrowser(result.url) },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.open_browser_btn))
                    }
                }
            }
        }
    }
}
