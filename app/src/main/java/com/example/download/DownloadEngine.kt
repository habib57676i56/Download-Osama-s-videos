package com.example.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.local.AppDatabase
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.MediaCategory
import com.example.data.local.SettingsRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.TimeUnit

data class EnqueueDownloadRequest(
    val url: String,
    val finalUrl: String = url,
    val fileName: String,
    val mimeType: String,
    val category: MediaCategory,
    val qualityLabel: String = "Original",
    val formatLabel: String = "FILE",
    val sourceName: String = "Direct Server",
    val totalBytes: Long = -1L,
    val supportsRange: Boolean = false,
    val thumbnailUrl: String? = null
)

class DownloadEngine(
    private val context: Context,
    private val database: AppDatabase,
    private val settingsRepository: SettingsRepository
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }
    private val dao = database.downloadDao()
    private val segDao = database.downloadSegmentDao()
    private val queueMutex = Mutex()

    suspend fun enqueueNewDownload(request: EnqueueDownloadRequest): Long {
        val settings = settingsRepository.current()
        val safeName = StorageManager.sanitizeFileName(request.fileName)
        val initialConnections = if (request.supportsRange && request.totalBytes >= 1_048_576L) {
            settings.connectionsPerDownload
        } else {
            1
        }
        val entity = DownloadEntity(
            url = request.url,
            finalUrl = request.finalUrl,
            fileName = safeName,
            mimeType = request.mimeType,
            category = request.category,
            qualityLabel = request.qualityLabel,
            formatLabel = request.formatLabel,
            sourceName = request.sourceName,
            totalBytes = request.totalBytes,
            downloadedBytes = 0L,
            status = DownloadStatus.QUEUED,
            supportsRange = request.supportsRange,
            connectionCount = initialConnections,
            thumbnailUrl = request.thumbnailUrl
        )
        val id = dao.insert(entity)
        scheduleNextQueued()
        return id
    }

    suspend fun pauseDownload(downloadId: Long) {
        val entity = dao.getById(downloadId) ?: return
        dao.updateStatus(downloadId, DownloadStatus.PAUSED, null)
        entity.workRequestId?.let { uuidStr ->
            runCatching { workManager.cancelWorkById(UUID.fromString(uuidStr)) }
        }
        workManager.cancelUniqueWork(uniqueName(downloadId))
        DownloadTelemetryBus.remove(downloadId)
        scheduleNextQueued()
    }

    suspend fun resumeDownload(downloadId: Long) {
        val entity = dao.getById(downloadId) ?: return
        if (entity.status == DownloadStatus.COMPLETED) return
        dao.updateStatus(downloadId, DownloadStatus.QUEUED, null)
        scheduleNextQueued()
    }

    suspend fun retryDownload(downloadId: Long) {
        val entity = dao.getById(downloadId) ?: return
        dao.update(
            entity.copy(
                status = DownloadStatus.QUEUED,
                retryCount = 0,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
        )
        scheduleNextQueued()
    }

    suspend fun cancelDownload(downloadId: Long) {
        val entity = dao.getById(downloadId)
        dao.updateStatus(downloadId, DownloadStatus.CANCELLED, null)
        entity?.workRequestId?.let { uuidStr ->
            runCatching { workManager.cancelWorkById(UUID.fromString(uuidStr)) }
        }
        workManager.cancelUniqueWork(uniqueName(downloadId))
        DownloadTelemetryBus.remove(downloadId)
        segDao.deleteSegmentsForDownload(downloadId)
        StorageManager.cleanupTempDir(context, downloadId)
        scheduleNextQueued()
    }

    suspend fun deleteDownload(downloadId: Long) {
        val entity = dao.getById(downloadId) ?: return
        entity.workRequestId?.let { uuidStr ->
            runCatching { workManager.cancelWorkById(UUID.fromString(uuidStr)) }
        }
        workManager.cancelUniqueWork(uniqueName(downloadId))
        DownloadTelemetryBus.remove(downloadId)
        StorageManager.deleteStoredFile(context, entity)
        dao.deleteById(downloadId)
        scheduleNextQueued()
    }

    suspend fun renameDownload(downloadId: Long, newName: String): Boolean {
        val entity = dao.getById(downloadId) ?: return false
        val renamed = StorageManager.renameFile(context, entity, newName) ?: return false
        dao.updateFileDetails(
            id = downloadId,
            newName = renamed.fileName,
            newPath = renamed.localFilePath,
            newUri = renamed.contentUri
        )
        return true
    }

    suspend fun clearCompletedAndFailed() {
        dao.deleteByStatuses(listOf(DownloadStatus.COMPLETED, DownloadStatus.FAILED, DownloadStatus.CANCELLED))
    }

    suspend fun scheduleNextQueued() = queueMutex.withLock {
        val settings = settingsRepository.current()
        val activeCount = dao.countByStatus(DownloadStatus.DOWNLOADING)
        val availableSlots = (settings.maxConcurrentDownloads - activeCount).coerceAtLeast(0)
        if (availableSlots <= 0) return@withLock

        val queued = dao.getByStatuses(listOf(DownloadStatus.QUEUED)).take(availableSlots)
        for (item in queued) {
            dispatchWorker(item.id, settings.wifiOnly)
        }
    }

    private suspend fun dispatchWorker(downloadId: Long, wifiOnly: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(DownloadWorker.KEY_DOWNLOAD_ID to downloadId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.SECONDS)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        dao.updateWorkRequestId(downloadId, request.id.toString())
        dao.updateStatus(downloadId, DownloadStatus.DOWNLOADING, null)
        workManager.enqueueUniqueWork(
            uniqueName(downloadId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun uniqueName(id: Long) = "osama_download_$id"
}
