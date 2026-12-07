package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.local.SettingsRepository
import com.example.download.DownloadEngine
import com.example.download.DownloadNotificationHelper
import com.example.network.UrlAnalyzer
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class OsamaDownloaderApp : Application() {

    lateinit var database: AppDatabase
        private set

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var httpClient: OkHttpClient
        private set

    lateinit var downloadEngine: DownloadEngine
        private set

    lateinit var urlAnalyzer: UrlAnalyzer
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.build(this)
        settingsRepository = SettingsRepository(this)
        httpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
        downloadEngine = DownloadEngine(this, database, settingsRepository)
        urlAnalyzer = UrlAnalyzer(httpClient)
        DownloadNotificationHelper.ensureChannels(this)
    }
}
