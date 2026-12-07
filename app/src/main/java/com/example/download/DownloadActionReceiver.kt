package com.example.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.OsamaDownloaderApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val downloadId = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
        if (downloadId <= 0L) return
        val app = context.applicationContext as? OsamaDownloaderApp ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_PAUSE -> app.downloadEngine.pauseDownload(downloadId)
                    ACTION_CANCEL -> app.downloadEngine.cancelDownload(downloadId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.example.download.ACTION_PAUSE"
        const val ACTION_CANCEL = "com.example.download.ACTION_CANCEL"
        const val EXTRA_DOWNLOAD_ID = "download_id"
    }
}
