package com.dn0ne.player

import android.app.Application
import android.util.Log
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import com.dn0ne.player.app.data.download.YtDlpUpdateResult
import com.dn0ne.player.app.data.download.YtDlpUpdater
import com.dn0ne.player.app.data.repository.DownloadRepository
import com.dn0ne.player.app.di.playerModule
import com.dn0ne.player.core.di.appModule
import com.dn0ne.player.setup.di.setupModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin

class PlayerApp : Application(), SingletonImageLoader.Factory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun newImageLoader(context: android.content.Context): ImageLoader =
        ImageLoader.Builder(context.applicationContext)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context.applicationContext, 0.25)
                    .build()
            }
            .build()

    override fun onCreate() {
        super.onCreate()

        startKoin {
            androidContext(this@PlayerApp)
            modules(appModule, setupModule, playerModule)
        }

        // YtDlpEngine is a createdAtStart singleton, so YoutubeDL/FFmpeg initialization
        // is already running on Dispatchers.IO by the time this job is scheduled.
        appScope.launch {
            runCatching {
                val koin = GlobalContext.get()
                val downloadRepository = koin.get<DownloadRepository>()
                // Wait for the persisted queue to finish restoring; otherwise the idle
                // check below always sees "recovery pending" and skips the update.
                downloadRepository.awaitRecovery()
                val updateResult = koin.get<YtDlpUpdater>().autoUpdateIfNeeded {
                    // Do not update the engine while pending work is waiting for UI resume.
                    !downloadRepository.hasUnfinishedTasks()
                }
                if (updateResult is YtDlpUpdateResult.Failed) {
                    Log.w(TAG, "Automatic yt-dlp update failed: ${updateResult.message}")
                }
            }
        }
    }

    private companion object {
        const val TAG = "PlayerApp"
    }
}
