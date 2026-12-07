package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.OsamaDownloaderApp
import com.example.data.local.AppLanguage
import com.example.data.local.BookmarkEntity
import com.example.data.local.BrowserHistoryEntity
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.ThemeMode
import com.example.data.local.UserSettings
import com.example.download.DownloadTelemetry
import com.example.download.DownloadTelemetryBus
import com.example.download.EnqueueDownloadRequest
import com.example.download.StorageManager
import com.example.download.StorageOverview
import com.example.network.DetectedMediaOption
import com.example.network.UrlAnalyzer
import com.example.network.UrlInspectionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DownloadFilter {
    ALL,
    ACTIVE,
    PAUSED,
    COMPLETED,
    FAILED
}

sealed interface InspectionUiState {
    data object Idle : InspectionUiState
    data class Loading(val url: String) : InspectionUiState
    data class Completed(val result: UrlInspectionResult) : InspectionUiState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OsamaDownloaderApp
    private val db = app.database
    private val downloadDao = db.downloadDao()
    private val bookmarkDao = db.bookmarkDao()
    private val historyDao = db.browserHistoryDao()
    private val settingsRepo = app.settingsRepository
    private val engine = app.downloadEngine
    val urlAnalyzer: UrlAnalyzer = app.urlAnalyzer

    val settings: StateFlow<UserSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    val allDownloads: StateFlow<List<DownloadEntity>> = downloadDao.observeAllDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val telemetry: StateFlow<Map<Long, DownloadTelemetry>> = DownloadTelemetryBus.telemetry

    val bookmarks: StateFlow<List<BookmarkEntity>> = bookmarkDao.observeBookmarks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val browserHistory: StateFlow<List<BrowserHistoryEntity>> = historyDao.observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _inspectionState = MutableStateFlow<InspectionUiState>(InspectionUiState.Idle)
    val inspectionState: StateFlow<InspectionUiState> = _inspectionState.asStateFlow()

    private val _selectedFilter = MutableStateFlow(DownloadFilter.ALL)
    val selectedFilter: StateFlow<DownloadFilter> = _selectedFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _browserTargetUrl = MutableStateFlow<String?>(null)
    val browserTargetUrl: StateFlow<String?> = _browserTargetUrl.asStateFlow()

    val filteredDownloads: StateFlow<List<DownloadEntity>> =
        combine(allDownloads, _selectedFilter, _searchQuery) { list, filter, query ->
            val byFilter = when (filter) {
                DownloadFilter.ALL -> list
                DownloadFilter.ACTIVE -> list.filter {
                    it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
                }
                DownloadFilter.PAUSED -> list.filter { it.status == DownloadStatus.PAUSED }
                DownloadFilter.COMPLETED -> list.filter { it.status == DownloadStatus.COMPLETED }
                DownloadFilter.FAILED -> list.filter {
                    it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
                }
            }
            val q = query.trim()
            if (q.isBlank()) {
                byFilter
            } else {
                byFilter.filter {
                    it.fileName.contains(q, ignoreCase = true) ||
                        it.sourceName.contains(q, ignoreCase = true) ||
                        it.formatLabel.contains(q, ignoreCase = true)
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val storageOverview: StateFlow<StorageOverview> =
        allDownloads.combine(settings) { list, _ ->
            StorageManager.getStorageOverview(app, list)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            StorageOverview(0L, 0L, 1L, 0)
        )

    fun onUrlInputChanged(value: String) {
        _urlInput.value = value
    }

    fun clearInspection() {
        _inspectionState.value = InspectionUiState.Idle
    }

    fun consumeStatusBanner() {
        _statusBanner.value = null
    }

    fun postBanner(message: String) {
        _statusBanner.value = message
    }

    fun inspectUrl(rawUrl: String = _urlInput.value) {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return
        _urlInput.value = trimmed
        _inspectionState.value = InspectionUiState.Loading(trimmed)
        viewModelScope.launch {
            val result = urlAnalyzer.inspect(trimmed)
            _inspectionState.value = InspectionUiState.Completed(result)
        }
    }

    fun handleIncomingSharedText(sharedText: String) {
        val extracted = UrlAnalyzer.extractFirstUrl(sharedText) ?: sharedText.trim()
        if (extracted.isNotBlank()) {
            _urlInput.value = extracted
            inspectUrl(extracted)
        }
    }

    fun startOptionDownload(option: DetectedMediaOption) {
        if (!option.isDownloadable) {
            _statusBanner.value = option.restrictionReason ?: "This media cannot be downloaded."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            engine.enqueueNewDownload(
                EnqueueDownloadRequest(
                    url = option.url,
                    finalUrl = option.finalUrl,
                    fileName = option.fileName,
                    mimeType = option.mimeType,
                    category = option.category,
                    qualityLabel = option.qualityLabel,
                    formatLabel = option.formatLabel,
                    sourceName = option.sourceName,
                    totalBytes = option.totalBytes,
                    supportsRange = option.supportsRange,
                    thumbnailUrl = option.thumbnailUrl
                )
            )
            _statusBanner.value = "Queued: ${option.fileName}"
        }
    }

    fun requestOpenInBrowser(url: String) {
        _browserTargetUrl.value = url
    }

    fun consumeBrowserTargetUrl() {
        _browserTargetUrl.value = null
    }

    fun setFilter(filter: DownloadFilter) {
        _selectedFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun pauseDownload(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { engine.pauseDownload(id) }
    }

    fun resumeDownload(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { engine.resumeDownload(id) }
    }

    fun retryDownload(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { engine.retryDownload(id) }
    }

    fun cancelDownload(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { engine.cancelDownload(id) }
    }

    fun deleteDownload(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { engine.deleteDownload(id) }
    }

    fun renameDownload(id: Long, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val ok = engine.renameDownload(id, newName)
            if (!ok) {
                _statusBanner.value = "Could not rename file on storage."
            }
        }
    }

    fun openFile(item: DownloadEntity) {
        if (!StorageManager.openFile(app, item)) {
            _statusBanner.value = "No installed app can open ${item.formatLabel} files."
        }
    }

    fun shareFile(item: DownloadEntity) {
        if (!StorageManager.shareFile(app, item)) {
            _statusBanner.value = "Unable to share file."
        }
    }

    fun clearFinishedDownloads() {
        viewModelScope.launch(Dispatchers.IO) { engine.clearCompletedAndFailed() }
    }

    // Bookmarks & History
    fun toggleBookmark(title: String, url: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val exists = bookmarks.value.any { it.url == url }
            if (exists) {
                bookmarkDao.deleteByUrl(url)
                _statusBanner.value = "Removed from bookmarks"
            } else {
                bookmarkDao.insert(BookmarkEntity(title = title.ifBlank { url }, url = url))
                _statusBanner.value = "Saved to bookmarks"
            }
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { bookmarkDao.deleteById(id) }
    }

    fun recordHistory(title: String, url: String) {
        if (url.isBlank() || url == "about:blank") return
        viewModelScope.launch(Dispatchers.IO) {
            historyDao.insert(BrowserHistoryEntity(title = title.ifBlank { url }, url = url))
        }
    }

    fun clearBrowserHistory() {
        viewModelScope.launch(Dispatchers.IO) { historyDao.clearAll() }
    }

    // Settings
    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsRepo.setLanguage(language) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setWifiOnly(enabled) }
    }

    fun setAutoOrganize(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoOrganize(enabled) }
    }

    fun setMaxConcurrent(count: Int) {
        viewModelScope.launch { settingsRepo.setMaxConcurrentDownloads(count) }
    }

    fun setConnectionsPerFile(count: Int) {
        viewModelScope.launch { settingsRepo.setConnectionsPerDownload(count) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setNotificationsEnabled(enabled) }
    }

    fun setCustomDirectory(uri: Uri?, displayLabel: String?) {
        viewModelScope.launch {
            settingsRepo.setCustomLocation(uri?.toString(), displayLabel)
        }
    }
}
