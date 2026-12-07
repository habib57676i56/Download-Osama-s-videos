package com.example.download

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.OsamaDownloaderApp
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadSegmentEntity
import com.example.data.local.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val downloadId = inputData.getLong(KEY_DOWNLOAD_ID, -1L)
        if (downloadId <= 0L) return Result.failure()

        val app = applicationContext as OsamaDownloaderApp
        val db = app.database
        val dao = db.downloadDao()
        val segDao = db.downloadSegmentDao()
        val settings = app.settingsRepository.current()
        val client = app.httpClient

        val initialEntity = dao.getById(downloadId) ?: return Result.failure()
        if (initialEntity.status == DownloadStatus.PAUSED || initialEntity.status == DownloadStatus.CANCELLED) {
            return Result.success()
        }

        dao.updateStatus(downloadId, DownloadStatus.DOWNLOADING, null)

        try {
            setForeground(
                DownloadNotificationHelper.createProgressForegroundInfo(
                    context = applicationContext,
                    downloadId = downloadId,
                    fileName = initialEntity.fileName,
                    downloadedBytes = initialEntity.downloadedBytes,
                    totalBytes = initialEntity.totalBytes,
                    speedBytesPerSec = 0L,
                    etaSeconds = null
                )
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to enter foreground early: ${e.message}")
        }

        return try {
            val resolvedEntity = probeIfNeeded(client, initialEntity)
            dao.update(resolvedEntity.copy(status = DownloadStatus.DOWNLOADING, errorMessage = null))

            val tempDir = StorageManager.tempDirForDownload(applicationContext, downloadId)
            val useMultiSegment = resolvedEntity.supportsRange &&
                resolvedEntity.totalBytes >= MIN_MULTI_SEGMENT_BYTES &&
                settings.connectionsPerDownload > 1

            val targetConnections = if (useMultiSegment) settings.connectionsPerDownload else 1
            if (resolvedEntity.connectionCount != targetConnections) {
                dao.update(resolvedEntity.copy(connectionCount = targetConnections, status = DownloadStatus.DOWNLOADING))
            }

            val totalDownloadedAtomic = AtomicLong(0L)
            val stagingFile = File(tempDir, "merged_output.tmp")

            if (useMultiSegment) {
                val segments = prepareSegments(segDao, resolvedEntity, tempDir, targetConnections)
                val initialSum = segments.sumOf { seg ->
                    val f = File(seg.tempFilePath)
                    if (f.exists()) minOf(seg.downloadedBytes, f.length()) else 0L
                }
                totalDownloadedAtomic.set(initialSum)

                executeSegmentedDownload(
                    client = client,
                    entity = resolvedEntity,
                    segments = segments,
                    totalDownloadedAtomic = totalDownloadedAtomic,
                    showNotifications = settings.notificationsEnabled
                )

                mergeSegments(segments, stagingFile)
            } else {
                val singleFile = File(tempDir, "single_part.tmp")
                val existing = if (resolvedEntity.supportsRange && singleFile.exists()) singleFile.length() else 0L
                if (!resolvedEntity.supportsRange && singleFile.exists()) {
                    singleFile.delete()
                }
                totalDownloadedAtomic.set(existing)

                executeSingleDownload(
                    client = client,
                    entity = resolvedEntity,
                    outFile = singleFile,
                    resumeOffset = existing,
                    totalDownloadedAtomic = totalDownloadedAtomic,
                    showNotifications = settings.notificationsEnabled
                )

                if (stagingFile.exists()) stagingFile.delete()
                if (!singleFile.renameTo(stagingFile)) {
                    FileInputStream(singleFile).use { input ->
                        FileOutputStream(stagingFile).use { output ->
                            input.copyTo(output, 64 * 1024)
                        }
                    }
                    singleFile.delete()
                }
            }

            val finalBytes = stagingFile.length()
            val saved = StorageManager.saveCompletedFile(
                context = applicationContext,
                stagingFile = stagingFile,
                requestedFileName = resolvedEntity.fileName,
                mimeType = resolvedEntity.mimeType,
                category = resolvedEntity.category,
                settings = settings
            )

            StorageManager.cleanupTempDir(applicationContext, downloadId)
            segDao.deleteSegmentsForDownload(downloadId)
            DownloadTelemetryBus.remove(downloadId)

            val latest = dao.getById(downloadId) ?: resolvedEntity
            dao.update(
                latest.copy(
                    fileName = saved.fileName,
                    localFilePath = saved.localFilePath,
                    contentUri = saved.contentUri,
                    totalBytes = if (latest.totalBytes > 0L) latest.totalBytes else finalBytes,
                    downloadedBytes = finalBytes,
                    status = DownloadStatus.COMPLETED,
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis()
                )
            )

            if (settings.notificationsEnabled) {
                DownloadNotificationHelper.showCompletionNotification(
                    context = applicationContext,
                    downloadId = downloadId,
                    fileName = saved.fileName,
                    success = true
                )
            }

            app.downloadEngine.scheduleNextQueued()
            Result.success()
        } catch (ce: CancellationException) {
            DownloadTelemetryBus.remove(downloadId)
            val latest = dao.getById(downloadId)
            if (latest != null && latest.status == DownloadStatus.DOWNLOADING) {
                dao.updateStatus(downloadId, DownloadStatus.PAUSED, null)
            }
            app.downloadEngine.scheduleNextQueued()
            throw ce
        } catch (e: HttpBlockedException) {
            DownloadTelemetryBus.remove(downloadId)
            dao.updateStatus(downloadId, DownloadStatus.FAILED, e.message ?: "Source blocked download")
            if (settings.notificationsEnabled) {
                DownloadNotificationHelper.showCompletionNotification(
                    context = applicationContext,
                    downloadId = downloadId,
                    fileName = initialEntity.fileName,
                    success = false,
                    errorText = e.message
                )
            }
            app.downloadEngine.scheduleNextQueued()
            Result.failure()
        } catch (e: Exception) {
            DownloadTelemetryBus.remove(downloadId)
            val latest = dao.getById(downloadId)
            val retries = (latest?.retryCount ?: 0) + 1
            if (retries <= MAX_AUTO_RETRIES && isTransient(e)) {
                if (latest != null) {
                    dao.update(
                        latest.copy(
                            retryCount = retries,
                            errorMessage = "Retrying ($retries/$MAX_AUTO_RETRIES): ${e.message ?: "Network interrupted"}",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
                Result.retry()
            } else {
                dao.updateStatus(
                    downloadId,
                    DownloadStatus.FAILED,
                    e.message ?: "Download failed due to network error"
                )
                if (settings.notificationsEnabled) {
                    DownloadNotificationHelper.showCompletionNotification(
                        context = applicationContext,
                        downloadId = downloadId,
                        fileName = initialEntity.fileName,
                        success = false,
                        errorText = e.message
                    )
                }
                app.downloadEngine.scheduleNextQueued()
                Result.failure()
            }
        }
    }

    private suspend fun probeIfNeeded(client: OkHttpClient, entity: DownloadEntity): DownloadEntity =
        withContext(Dispatchers.IO) {
            if (entity.totalBytes > 0L) return@withContext entity
            val request = Request.Builder()
                .url(entity.finalUrl)
                .head()
                .header("User-Agent", BROWSER_USER_AGENT)
                .build()
            runCatching {
                client.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        val acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                        entity.copy(
                            finalUrl = resp.request.url.toString(),
                            totalBytes = if (len > 0) len else entity.totalBytes,
                            supportsRange = acceptRanges || entity.supportsRange
                        )
                    } else {
                        entity
                    }
                }
            }.getOrDefault(entity)
        }

    private suspend fun prepareSegments(
        segDao: com.example.data.local.DownloadSegmentDao,
        entity: DownloadEntity,
        tempDir: File,
        connections: Int
    ): List<DownloadSegmentEntity> {
        val existing = segDao.getSegmentsForDownload(entity.id)
        if (existing.isNotEmpty()) {
            return existing
        }
        val total = entity.totalBytes
        val chunkSize = total / connections
        val created = (0 until connections).map { index ->
            val start = index * chunkSize
            val end = if (index == connections - 1) total - 1 else ((index + 1) * chunkSize) - 1
            DownloadSegmentEntity(
                downloadId = entity.id,
                segmentIndex = index,
                startByte = start,
                endByte = end,
                downloadedBytes = 0L,
                tempFilePath = File(tempDir, "seg_$index.part").absolutePath,
                isCompleted = false
            )
        }
        segDao.insertAll(created)
        return segDao.getSegmentsForDownload(entity.id)
    }

    private suspend fun executeSegmentedDownload(
        client: OkHttpClient,
        entity: DownloadEntity,
        segments: List<DownloadSegmentEntity>,
        totalDownloadedAtomic: AtomicLong,
        showNotifications: Boolean
    ) = coroutineScope {
        val app = applicationContext as OsamaDownloaderApp
        val dao = app.database.downloadDao()
        val segDao = app.database.downloadSegmentDao()

        val telemetryJob = launch(Dispatchers.Default) {
            var lastBytes = totalDownloadedAtomic.get()
            var lastTime = System.currentTimeMillis()
            var smoothedSpeed = 0L
            var dbTick = 0

            while (isActive) {
                delay(500L)
                val now = System.currentTimeMillis()
                val currentBytes = totalDownloadedAtomic.get()
                val dt = (now - lastTime).coerceAtLeast(1L)
                val instantSpeed = ((currentBytes - lastBytes).coerceAtLeast(0L) * 1000L) / dt
                smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else ((smoothedSpeed * 6 + instantSpeed * 4) / 10)
                lastBytes = currentBytes
                lastTime = now

                val remaining = (entity.totalBytes - currentBytes).coerceAtLeast(0L)
                val eta = if (smoothedSpeed > 0L && entity.totalBytes > 0L) remaining / smoothedSpeed else null

                DownloadTelemetryBus.update(
                    DownloadTelemetry(
                        downloadId = entity.id,
                        downloadedBytes = currentBytes,
                        totalBytes = entity.totalBytes,
                        speedBytesPerSec = smoothedSpeed,
                        etaSeconds = eta,
                        activeConnections = segments.count { !it.isCompleted }
                    )
                )

                dbTick++
                if (dbTick % 3 == 0) {
                    dao.updateProgress(entity.id, currentBytes, entity.totalBytes)
                    if (showNotifications) {
                        runCatching {
                            setForeground(
                                DownloadNotificationHelper.createProgressForegroundInfo(
                                    context = applicationContext,
                                    downloadId = entity.id,
                                    fileName = entity.fileName,
                                    downloadedBytes = currentBytes,
                                    totalBytes = entity.totalBytes,
                                    speedBytesPerSec = smoothedSpeed,
                                    etaSeconds = eta
                                )
                            )
                        }
                    }
                }
            }
        }

        try {
            val jobs = segments.filter { !it.isCompleted }.map { segment ->
                async(Dispatchers.IO) {
                    downloadSegment(client, entity.finalUrl, segment, segDao, totalDownloadedAtomic)
                }
            }
            jobs.awaitAll()
        } finally {
            telemetryJob.cancel()
        }
    }

    private suspend fun downloadSegment(
        client: OkHttpClient,
        url: String,
        segment: DownloadSegmentEntity,
        segDao: com.example.data.local.DownloadSegmentDao,
        totalDownloadedAtomic: AtomicLong
    ) = withContext(Dispatchers.IO) {
        val partFile = File(segment.tempFilePath)
        val validExisting = if (partFile.exists()) minOf(segment.downloadedBytes, partFile.length()) else 0L
        val expectedLength = (segment.endByte - segment.startByte) + 1L
        if (validExisting >= expectedLength) {
            segDao.updateSegmentProgress(segment.id, expectedLength, true)
            return@withContext
        }

        if (partFile.exists() && partFile.length() > validExisting) {
            // Truncate any unpersisted tail
            FileOutputStream(partFile, true).channel.use { it.truncate(validExisting) }
        }

        val rangeStart = segment.startByte + validExisting
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Range", "bytes=$rangeStart-${segment.endByte}")
            .build()

        client.newCall(request).execute().use { response ->
            when (response.code) {
                401, 403, 451 -> throw HttpBlockedException("Source denied access (HTTP ${response.code}). Login or authorization may be required.")
                404 -> throw HttpBlockedException("File not found on server (HTTP 404).")
            }
            if (!response.isSuccessful && response.code != 206) {
                throw IOException("HTTP ${response.code} while downloading segment ${segment.segmentIndex}")
            }
            val body = response.body ?: throw IOException("Empty response body")
            val appendMode = response.code == 206 && validExisting > 0L
            var segBytes = if (appendMode) validExisting else 0L
            if (!appendMode && validExisting > 0L) {
                totalDownloadedAtomic.addAndGet(-validExisting)
            }

            FileOutputStream(partFile, appendMode).use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(32 * 1024)
                    var lastSaved = segBytes
                    while (true) {
                        if (!isActive) throw CancellationException("Worker paused or cancelled")
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        segBytes += read
                        totalDownloadedAtomic.addAndGet(read.toLong())
                        if (segBytes - lastSaved >= 256 * 1024) {
                            segDao.updateSegmentProgress(segment.id, segBytes, false)
                            lastSaved = segBytes
                        }
                    }
                    out.flush()
                }
            }
            segDao.updateSegmentProgress(segment.id, segBytes, true)
        }
    }

    private suspend fun executeSingleDownload(
        client: OkHttpClient,
        entity: DownloadEntity,
        outFile: File,
        resumeOffset: Long,
        totalDownloadedAtomic: AtomicLong,
        showNotifications: Boolean
    ) = coroutineScope {
        val app = applicationContext as OsamaDownloaderApp
        val dao = app.database.downloadDao()
        val resolvedTotal = AtomicLong(entity.totalBytes)

        val telemetryJob = launch(Dispatchers.Default) {
            var lastBytes = totalDownloadedAtomic.get()
            var lastTime = System.currentTimeMillis()
            var smoothedSpeed = 0L
            var dbTick = 0

            while (isActive) {
                delay(500L)
                val now = System.currentTimeMillis()
                val currentBytes = totalDownloadedAtomic.get()
                val total = resolvedTotal.get()
                val dt = (now - lastTime).coerceAtLeast(1L)
                val instantSpeed = ((currentBytes - lastBytes).coerceAtLeast(0L) * 1000L) / dt
                smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else ((smoothedSpeed * 6 + instantSpeed * 4) / 10)
                lastBytes = currentBytes
                lastTime = now

                val eta = if (smoothedSpeed > 0L && total > 0L) {
                    (total - currentBytes).coerceAtLeast(0L) / smoothedSpeed
                } else null

                DownloadTelemetryBus.update(
                    DownloadTelemetry(
                        downloadId = entity.id,
                        downloadedBytes = currentBytes,
                        totalBytes = total,
                        speedBytesPerSec = smoothedSpeed,
                        etaSeconds = eta,
                        activeConnections = 1
                    )
                )

                dbTick++
                if (dbTick % 3 == 0) {
                    dao.updateProgress(entity.id, currentBytes, total)
                    if (showNotifications) {
                        runCatching {
                            setForeground(
                                DownloadNotificationHelper.createProgressForegroundInfo(
                                    context = applicationContext,
                                    downloadId = entity.id,
                                    fileName = entity.fileName,
                                    downloadedBytes = currentBytes,
                                    totalBytes = total,
                                    speedBytesPerSec = smoothedSpeed,
                                    etaSeconds = eta
                                )
                            )
                        }
                    }
                }
            }
        }

        try {
            withContext(Dispatchers.IO) {
                val builder = Request.Builder()
                    .url(entity.finalUrl)
                    .header("User-Agent", BROWSER_USER_AGENT)
                if (entity.supportsRange && resumeOffset > 0L) {
                    builder.header("Range", "bytes=$resumeOffset-")
                }

                client.newCall(builder.build()).execute().use { response ->
                    when (response.code) {
                        401, 403, 451 -> throw HttpBlockedException("Source denied access (HTTP ${response.code}).")
                        404 -> throw HttpBlockedException("Resource not found (HTTP 404).")
                    }
                    if (!response.isSuccessful && response.code != 206) {
                        throw IOException("Server returned HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Empty response body")
                    val isResumed = response.code == 206 && resumeOffset > 0L
                    if (!isResumed && resumeOffset > 0L) {
                        totalDownloadedAtomic.set(0L)
                    }

                    val contentLength = body.contentLength()
                    if (resolvedTotal.get() <= 0L && contentLength > 0L) {
                        val total = if (isResumed) resumeOffset + contentLength else contentLength
                        resolvedTotal.set(total)
                        dao.updateProgress(entity.id, totalDownloadedAtomic.get(), total)
                    }

                    FileOutputStream(outFile, isResumed).use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                if (!isActive) throw CancellationException("Worker paused or cancelled")
                                val read = input.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                totalDownloadedAtomic.addAndGet(read.toLong())
                            }
                            out.flush()
                        }
                    }
                }
            }
        } finally {
            telemetryJob.cancel()
        }
    }

    private suspend fun mergeSegments(segments: List<DownloadSegmentEntity>, outputFile: File) =
        withContext(Dispatchers.IO) {
            if (outputFile.exists()) outputFile.delete()
            FileOutputStream(outputFile).use { out ->
                val buffer = ByteArray(64 * 1024)
                for (segment in segments.sortedBy { it.segmentIndex }) {
                    val part = File(segment.tempFilePath)
                    if (!part.exists()) {
                        throw IOException("Missing segment ${segment.segmentIndex} on disk")
                    }
                    FileInputStream(part).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                        }
                    }
                    part.delete()
                }
                out.flush()
            }
        }

    private fun isTransient(t: Throwable): Boolean =
        t is IOException && t !is HttpBlockedException

    class HttpBlockedException(message: String) : IOException(message)

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
        private const val TAG = "DownloadWorker"
        private const val MIN_MULTI_SEGMENT_BYTES = 1_048_576L // 1 MB
        private const val MAX_AUTO_RETRIES = 3
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
