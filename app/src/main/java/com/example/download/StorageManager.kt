package com.example.download

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.DownloadEntity
import com.example.data.local.MediaCategory
import com.example.data.local.UserSettings
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class SavedDestination(
    val fileName: String,
    val localFilePath: String?,
    val contentUri: String?
)

data class StorageOverview(
    val downloadedBytes: Long,
    val availableBytes: Long,
    val totalBytes: Long,
    val fileCount: Int
)

object StorageManager {

    fun tempDirForDownload(context: Context, downloadId: Long): File {
        val dir = File(context.filesDir, "dl_tmp/$downloadId")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun cleanupTempDir(context: Context, downloadId: Long) {
        val dir = File(context.filesDir, "dl_tmp/$downloadId")
        if (dir.exists()) dir.deleteRecursively()
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_")
        return if (cleaned.isBlank()) "download_${System.currentTimeMillis()}" else cleaned.take(180)
    }

    fun saveCompletedFile(
        context: Context,
        stagingFile: File,
        requestedFileName: String,
        mimeType: String,
        category: MediaCategory,
        settings: UserSettings
    ): SavedDestination {
        val safeName = sanitizeFileName(requestedFileName)

        // 1. Custom SAF folder if user selected one
        val treeUriStr = settings.customTreeUri
        if (!treeUriStr.isNullOrBlank()) {
            val treeUri = Uri.parse(treeUriStr)
            val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            if (rootDoc != null && rootDoc.canWrite()) {
                val targetFolder = if (settings.autoOrganizeByType) {
                    rootDoc.findFile(category.folderName)?.takeIf { it.isDirectory }
                        ?: rootDoc.createDirectory(category.folderName)
                        ?: rootDoc
                } else {
                    rootDoc
                }
                val finalName = uniqueDocName(targetFolder, safeName)
                val docFile = targetFolder.createFile(mimeType, finalName)
                if (docFile != null) {
                    context.contentResolver.openOutputStream(docFile.uri)?.use { out ->
                        FileInputStream(stagingFile).use { input ->
                            input.copyTo(out, 64 * 1024)
                        }
                    }
                    stagingFile.delete()
                    return SavedDestination(
                        fileName = docFile.name ?: finalName,
                        localFilePath = null,
                        contentUri = docFile.uri.toString()
                    )
                }
            }
        }

        // 2. Android 10+ MediaStore.Downloads (zero permissions required)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = buildString {
                append(Environment.DIRECTORY_DOWNLOADS)
                append("/OsamaDownloader")
                if (settings.autoOrganizeByType) {
                    append("/")
                    append(category.folderName)
                }
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(stagingFile).use { input ->
                            input.copyTo(out, 64 * 1024)
                        }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    stagingFile.delete()
                    return SavedDestination(
                        fileName = safeName,
                        localFilePath = null,
                        contentUri = uri.toString()
                    )
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                }
            }
        }

        // 3. API 24-28 public Downloads if granted, else app external downloads folder
        val hasLegacyWrite = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED

        val baseDir = if (hasLegacyWrite) {
            @Suppress("DEPRECATION")
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OsamaDownloader")
        } else {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "OsamaDownloader")
        }

        val targetDir = if (settings.autoOrganizeByType) File(baseDir, category.folderName) else baseDir
        if (!targetDir.exists()) targetDir.mkdirs()

        val destFile = uniqueFile(targetDir, safeName)
        FileInputStream(stagingFile).use { input ->
            FileOutputStream(destFile).use { out ->
                input.copyTo(out, 64 * 1024)
            }
        }
        stagingFile.delete()
        val providerUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            destFile
        )
        return SavedDestination(
            fileName = destFile.name,
            localFilePath = destFile.absolutePath,
            contentUri = providerUri.toString()
        )
    }

    private fun uniqueDocName(parent: DocumentFile, name: String): String {
        if (parent.findFile(name) == null) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (parent.findFile("${stem}_$index$ext") != null) {
            index++
        }
        return "${stem}_$index$ext"
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$index$ext")
            index++
        }
        return candidate
    }

    fun resolveSharableUri(context: Context, item: DownloadEntity): Uri? {
        item.localFilePath?.let { path ->
            val file = File(path)
            if (file.exists()) {
                return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        }
        return item.contentUri?.let { Uri.parse(it) }
    }

    fun openFile(context: Context, item: DownloadEntity): Boolean {
        val uri = resolveSharableUri(context, item) ?: return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, item.mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, item.fileName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    fun shareFile(context: Context, item: DownloadEntity): Boolean {
        val uri = resolveSharableUri(context, item) ?: return false
        return runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = item.mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, item.fileName).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun renameFile(context: Context, item: DownloadEntity, newRawName: String): SavedDestination? {
        val newName = sanitizeFileName(newRawName)
        item.localFilePath?.let { path ->
            val oldFile = File(path)
            if (oldFile.exists()) {
                val target = uniqueFile(oldFile.parentFile ?: context.filesDir, newName)
                if (oldFile.renameTo(target)) {
                    val newUri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        target
                    )
                    return SavedDestination(target.name, target.absolutePath, newUri.toString())
                }
            }
        }
        item.contentUri?.let { uriStr ->
            val uri = Uri.parse(uriStr)
            if (uriStr.contains("document")) {
                val doc = DocumentFile.fromSingleUri(context, uri)
                if (doc != null && doc.renameTo(newName)) {
                    return SavedDestination(newName, null, doc.uri.toString())
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, newName)
                }
                val rows = runCatching { context.contentResolver.update(uri, values, null, null) }.getOrDefault(0)
                if (rows > 0) {
                    return SavedDestination(newName, null, uri.toString())
                }
            }
        }
        return SavedDestination(newName, item.localFilePath, item.contentUri)
    }

    fun deleteStoredFile(context: Context, item: DownloadEntity) {
        cleanupTempDir(context, item.id)
        item.localFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        item.contentUri?.let { uriStr ->
            val uri = Uri.parse(uriStr)
            if (uri.scheme == "content" && !uriStr.contains("${context.packageName}.fileprovider")) {
                runCatching {
                    if (uriStr.contains("document")) {
                        DocumentFile.fromSingleUri(context, uri)?.delete()
                    } else {
                        context.contentResolver.delete(uri, null, null)
                    }
                }
            }
        }
    }

    fun getStorageOverview(context: Context, downloads: List<DownloadEntity>): StorageOverview {
        val completed = downloads.filter { it.status == com.example.data.local.DownloadStatus.COMPLETED }
        val totalDownloaded = completed.sumOf {
            if (it.totalBytes > 0) it.totalBytes else it.downloadedBytes.coerceAtLeast(0L)
        }
        return runCatching {
            val statPath = context.getExternalFilesDir(null)?.takeIf { it.exists() } ?: context.filesDir
            val statFs = StatFs(statPath.absolutePath)
            StorageOverview(
                downloadedBytes = totalDownloaded,
                availableBytes = statFs.availableBytes,
                totalBytes = statFs.totalBytes,
                fileCount = completed.size
            )
        }.getOrElse {
            StorageOverview(
                downloadedBytes = totalDownloaded,
                availableBytes = 0L,
                totalBytes = 1L,
                fileCount = completed.size
            )
        }
    }
}
