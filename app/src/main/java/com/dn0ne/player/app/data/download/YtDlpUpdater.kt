package com.dn0ne.player.app.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.dn0ne.player.app.domain.download.YtDlpUpdateChannel
import com.dn0ne.player.core.data.Settings
import com.yausername.youtubedl_android.YoutubeDL
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Port of Seal's `UpdateUtil.updateYtDlp`.
 *
 * Routine checks run at app start and before queued work, use the configured interval,
 * and avoid metered networks. An installed version older than yt-dlp's 90-day warning
 * threshold is refreshed before work starts even on a metered network.
 *
 * The updater is shared by app startup, queue scheduling, and the manual settings action.
 */
class YtDlpUpdater(
    context: Context,
    private val engine: YtDlpEngine,
    private val settings: Settings,
) {
    private val appContext = context.applicationContext
    private val updateMutex = Mutex()

    suspend fun autoUpdateIfNeeded(
        isDownloaderIdle: () -> Boolean = { true },
    ): YtDlpUpdateResult = withContext(Dispatchers.IO) {
        updateMutex.withLock {
            val now = System.currentTimeMillis()
            val installedVersion = try {
                engine.version().orEmpty()
            } catch (throwable: Throwable) {
                return@withLock YtDlpUpdateResult.Failed(
                    throwable.message ?: throwable::class.java.simpleName
                )
            }
            if (installedVersion.isNotBlank() && settings.ytDlpVersion != installedVersion) {
                settings.ytDlpVersion = installedVersion
            }

            val versionIsStale = installedVersion.isOlderThanWarningThreshold(now)
            val intervalMs = settings.ytDlpUpdateIntervalDays.value
                .coerceAtLeast(1)
                .toLong() * DAY_MILLIS
            val regularUpdateDue = settings.ytDlpLastUpdate <= 0L ||
                    now - settings.ytDlpLastUpdate >= intervalMs
            val staleVersionRetryDue = versionIsStale &&
                    (settings.ytDlpLastUpdate <= 0L ||
                            now - settings.ytDlpLastUpdate >= STALE_VERSION_RETRY_INTERVAL_MILLIS)
            val isEnabled = settings.ytDlpAutoUpdate.value || installedVersion.isBlank()

            if (!isEnabled) return@withLock YtDlpUpdateResult.Skipped
            if (!regularUpdateDue && !staleVersionRetryDue) {
                return@withLock YtDlpUpdateResult.Skipped
            }
            if (!isDownloaderIdle()) return@withLock YtDlpUpdateResult.Skipped
            // A stale extractor can break downloads even on mobile data, so refresh it
            // before a queued task starts. Routine checks remain Wi-Fi only.
            if (!versionIsStale && isActiveNetworkMetered()) {
                return@withLock YtDlpUpdateResult.Skipped
            }

            performUpdateLocked()
        }
    }

    /** Manual "Update yt-dlp" action; ignores the interval/network gates. */
    suspend fun updateNow(): YtDlpUpdateResult = withContext(Dispatchers.IO) {
        updateMutex.withLock { performUpdateLocked() }
    }

    private suspend fun performUpdateLocked(): YtDlpUpdateResult {
        return try {
            val status = engine.update(settings.ytDlpUpdateChannel.value.toYoutubeDlChannel())
                ?: return YtDlpUpdateResult.Failed("yt-dlp updater returned no result")
            engine.version()?.takeIf { it.isNotBlank() }?.let { settings.ytDlpVersion = it }
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> {
                    settings.ytDlpLastUpdate = System.currentTimeMillis()
                    YtDlpUpdateResult.Updated(settings.ytDlpVersion)
                }

                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> {
                    settings.ytDlpLastUpdate = System.currentTimeMillis()
                    YtDlpUpdateResult.AlreadyUpToDate(settings.ytDlpVersion)
                }

                else -> YtDlpUpdateResult.Failed("yt-dlp updater returned status $status")
            }
        } catch (throwable: Throwable) {
            YtDlpUpdateResult.Failed(throwable.message ?: throwable::class.java.simpleName)
        }
    }

    private fun isActiveNetworkMetered(): Boolean {
        return try {
            val manager = appContext.getSystemService(ConnectivityManager::class.java)
                ?: return false
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } catch (throwable: Throwable) {
            false
        }
    }

    private fun String.isOlderThanWarningThreshold(now: Long): Boolean {
        val dateText = VERSION_DATE_PREFIX.find(this)?.groupValues?.getOrNull(1)
            ?: return false
        val versionDate = runCatching {
            SimpleDateFormat("yyyy.MM.dd", Locale.US).apply {
                isLenient = false
            }.parse(dateText)?.time
        }.getOrNull() ?: return false
        return now - versionDate >= STALE_VERSION_AGE_MILLIS
    }

    private fun YtDlpUpdateChannel.toYoutubeDlChannel(): YoutubeDL.UpdateChannel =
        when (this) {
            YtDlpUpdateChannel.STABLE -> YoutubeDL.UpdateChannel.STABLE
            YtDlpUpdateChannel.NIGHTLY -> YoutubeDL.UpdateChannel.NIGHTLY
        }

    private companion object {
        const val DAY_MILLIS = 24L * 60L * 60L * 1000L
        const val STALE_VERSION_AGE_MILLIS = 90L * DAY_MILLIS
        const val STALE_VERSION_RETRY_INTERVAL_MILLIS = DAY_MILLIS
        val VERSION_DATE_PREFIX = Regex("^(\\d{4}\\.\\d{2}\\.\\d{2})")
    }
}

sealed interface YtDlpUpdateResult {
    data class Updated(val version: String) : YtDlpUpdateResult
    data class AlreadyUpToDate(val version: String) : YtDlpUpdateResult
    data class Failed(val message: String) : YtDlpUpdateResult
    data object Skipped : YtDlpUpdateResult
}
