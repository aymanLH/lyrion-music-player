package com.dn0ne.player.app.data.download

import android.content.Context
import android.util.Log
import com.dn0ne.player.BuildConfig
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Owns the youtubedl-android native engine lifecycle.
 *
 * Initializes lazily on the first call to [awaitReady] (running on [Dispatchers.IO]) so
 * local-only app launches never pay the Python/FFmpeg unpacking cost.
 */
interface YtDlpEngine {
    val isReady: StateFlow<Boolean>

    suspend fun awaitReady()

    suspend fun execute(
        request: YoutubeDLRequest,
        processId: String? = null,
        onProgress: ((progress: Float, etaInSeconds: Long, line: String) -> Unit)? = null,
    ): YoutubeDLResponse

    /** Returns true when a process with [processId] was running and has been killed. */
    fun cancel(processId: String): Boolean

    suspend fun version(): String?

    suspend fun update(channel: YoutubeDL.UpdateChannel): YoutubeDL.UpdateStatus?
}

class YtDlpEngineImpl(
    context: Context,
) : YtDlpEngine {
    private val appContext = context.applicationContext
    private val initMutex = Mutex()

    private val _isReady = MutableStateFlow(false)
    override val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    override suspend fun awaitReady() {
        if (_isReady.value) return
        initMutex.withLock {
            if (_isReady.value) return
            withContext(Dispatchers.IO) {
                try {
                    YoutubeDL.init(appContext)
                    FFmpeg.init(appContext)
                    _isReady.value = true
                    if (BuildConfig.DEBUG) {
                        Log.i(TAG, "yt-dlp and ffmpeg initialized (version ${YoutubeDL.getInstance().version(appContext)})")
                    }
                } catch (throwable: Throwable) {
                    Log.e(TAG, "Failed to initialize yt-dlp/ffmpeg", throwable)
                    throw throwable
                }
            }
        }
    }

    override suspend fun execute(
        request: YoutubeDLRequest,
        processId: String?,
        onProgress: ((Float, Long, String) -> Unit)?,
    ): YoutubeDLResponse {
        awaitReady()
        return withContext(Dispatchers.IO) {
            YoutubeDL.getInstance().execute(request, processId, onProgress)
        }
    }

    override fun cancel(processId: String): Boolean =
        YoutubeDL.destroyProcessById(processId)

    override suspend fun version(): String? {
        awaitReady()
        return withContext(Dispatchers.IO) {
            YoutubeDL.getInstance().version(appContext)
        }
    }

    override suspend fun update(channel: YoutubeDL.UpdateChannel): YoutubeDL.UpdateStatus? {
        awaitReady()
        return withContext(Dispatchers.IO) {
            YoutubeDL.getInstance().updateYoutubeDL(appContext, channel)
        }
    }

    private companion object {
        const val TAG = "YT_DEBUG"
    }
}
