package com.dn0ne.player

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.transitionFactory
import coil3.transition.CrossfadeTransition
import com.dn0ne.player.app.data.MetadataWriter
import com.dn0ne.player.app.data.TempAudioCache
import com.dn0ne.player.app.data.repository.DownloadRepository
import com.dn0ne.player.app.domain.metadata.Metadata
import com.dn0ne.player.app.domain.result.DataError
import com.dn0ne.player.app.domain.result.Result
import com.dn0ne.player.app.domain.track.Track
import com.dn0ne.player.app.presentation.PlayerScreen
import com.dn0ne.player.app.presentation.PlayerViewModel
import com.dn0ne.player.app.presentation.components.settings.Theme
import com.dn0ne.player.app.presentation.components.snackbar.ObserveAsEvents
import com.dn0ne.player.app.presentation.components.snackbar.ScaffoldWithSnackbarEvents
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarController
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarEvent
import com.dn0ne.player.core.data.MusicScanner
import com.dn0ne.player.core.presentation.Routes
import com.dn0ne.player.setup.data.SetupState
import com.dn0ne.player.setup.presentation.SetupScreen
import com.dn0ne.player.setup.presentation.SetupViewModel
import com.dn0ne.player.ui.theme.MusicPlayerTheme
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.androidx.viewmodel.ext.android.getViewModel

class MainActivity : ComponentActivity() {

    // Invoked after a metadata write completes (also after the one-time
    // MediaStore write permission is granted) so a playing track can resume.
    private var resumeAfterMetadataWrite: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installSplashScreen()
        enableEdgeToEdge()

        SingletonImageLoader.setSafe {
            ImageLoader.Builder(applicationContext)
                .transitionFactory(CrossfadeTransition.Factory())
                .memoryCache {
                    MemoryCache.Builder()
                        .maxSizePercent(applicationContext, 0.25)
                        .build()
                }
                .build()
        }

        val setupViewModel = getViewModel<SetupViewModel>()
        setupViewModel.onAudioPermissionRequest(checkAudioPermission())

        val setupState = get<SetupState>()
        val settingsToast = Toast.makeText(
            this,
            resources.getString(R.string.grant_permission_in_settings),
            Toast.LENGTH_SHORT
        )

        val requestAudioPermissionLauncher =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
                if (isGranted) {
                    setupViewModel.onAudioPermissionRequest(true)
                } else {
                    settingsToast.show()
                    goToAppSettings()
                }
            }

        val requestNotificationPermissionLauncher =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

        val downloadRepository = get<DownloadRepository>()
        lifecycleScope.launch {
            downloadRepository.resumeInterruptedTasks {
                DownloadService.start(this@MainActivity)
            }
        }
        var notificationPermissionRequested = false

        var isWritePermissionGranted = checkWritePermission()
        var trackToMetadataPair: Pair<Track, Metadata>? = null

        // Writes the metadata of the track that was waiting for write access
        // and resumes playback if it was the current track.
        fun writePendingMetadata(track: Track, metadata: Metadata) {
            val metadataWriter: MetadataWriter = get()

            val result = metadataWriter.writeMetadata(
                track = track,
                metadata = metadata,
                onSecurityError = {}
            )

            if (result is Result.Success) {
                resumeAfterMetadataWrite?.invoke()
            }
            resumeAfterMetadataWrite = null

            checkMetadataWriteResult(result)
        }

        fun cancelPendingMetadataWrite() {
            trackToMetadataPair = null
            resumeAfterMetadataWrite = null
            lifecycleScope.launch {
                SnackbarController.sendEvent(
                    SnackbarEvent(
                        message = R.string.write_permission_denied
                    )
                )
            }
        }

        val requestWritePermissionLauncher =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
                isWritePermissionGranted = isGranted

                val pending = trackToMetadataPair
                trackToMetadataPair = null

                if (pending == null) return@registerForActivityResult

                if (!isGranted) {
                    cancelPendingMetadataWrite()
                    return@registerForActivityResult
                }

                writePendingMetadata(pending.first, pending.second)
            }

        val requestOneTimeWritePermissionLauncher =
            registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { activityResult ->
                val pending = trackToMetadataPair
                trackToMetadataPair = null

                if (pending == null) return@registerForActivityResult

                if (activityResult.resultCode != Activity.RESULT_OK) {
                    cancelPendingMetadataWrite()
                    return@registerForActivityResult
                }

                writePendingMetadata(pending.first, pending.second)
            }

        val pickedCoverArtChannel = Channel<ByteArray>()
        val pickCoverArt =
            registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                uri?.let {
                    lifecycleScope.launch {
                        contentResolver.openInputStream(it)?.use { input ->
                            pickedCoverArtChannel.send(input.readBytes())
                        }
                    }
                }
            }

        var shouldScanPickedFolder = false
        val pickedFolderChannel = Channel<String>()
        val pickFolder =
            registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                uri?.let {
                    lifecycleScope.launch {
                        pickedFolderChannel.send(
                            getPathFromFolderUri(it)
                        )
                    }
                }
            }

        val pickedLyricsFileContentChannel = Channel<String>()
        val pickLyricsFile =
            registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                uri?.let {
                    var lyrics: String? = null
                    contentResolver.openInputStream(it)?.use { input ->
                        lyrics = input.readBytes().toString(Charsets.UTF_8)
                    }

                    lyrics?.let {
                        lifecycleScope.launch {
                            pickedLyricsFileContentChannel.send(
                                it
                            )
                        }
                    }
                }
            }

        val pickedPlaylistChannel = Channel<Pair<String, String>>()
        val playlistPicker =
            registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                uri?.let {
                    val name = Uri.decode(it.toString()).substringAfterLast('/').substringBeforeLast('.')
                    var content: String? = null
                    contentResolver.openInputStream(it)?.use { input ->
                        content = input.readBytes().toString(Charsets.UTF_8)
                    }

                    content?.let {
                        lifecycleScope.launch {
                            pickedPlaylistChannel.send(name to content)
                        }
                    }
                }
            }

        val startDestination = if (checkAudioPermission() && setupState.isComplete) {
            Routes.Player
        } else Routes.Setup

        setContent {
            MusicPlayerTheme {
                // Ask for notification permission the first time something is queued.
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        checkNotificationPermission()
                    ) {
                        return@LaunchedEffect
                    }

                    downloadRepository.tasks
                        .map { it.isNotEmpty() }
                        .distinctUntilChanged()
                        .collect { hasTasks ->
                            if (hasTasks && !notificationPermissionRequested) {
                                notificationPermissionRequested = true
                                requestNotificationPermissionLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            }
                        }
                }

                ScaffoldWithSnackbarEvents(modifier = Modifier.fillMaxSize()) {

                    val navController = rememberNavController()
                    NavHost(
                        navController = navController,
                        startDestination = startDestination
                    ) {
                        composable<Routes.Setup> {
                            SetupScreen(
                                viewModel = setupViewModel,
                                requestAudioPermission = {
                                    when {
                                        checkAudioPermission() -> {
                                            setupViewModel.onAudioPermissionRequest(true)
                                        }

                                        else -> {
                                            requestAudioPermissionLauncher.launch(
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                    Manifest.permission.READ_MEDIA_AUDIO
                                                } else Manifest.permission.READ_EXTERNAL_STORAGE,
                                            )
                                        }
                                    }
                                },
                                onFolderPick = { shouldScan ->
                                    shouldScanPickedFolder = shouldScan
                                    pickFolder.launch(null)
                                },
                                onFinishSetupClick = {
                                    navController.navigate(Routes.Player) {
                                        popUpTo(Routes.Setup) {
                                            inclusive = true
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                            )

                            ObserveAsEvents(pickedFolderChannel.receiveAsFlow()) { path ->
                                if (shouldScanPickedFolder) {
                                    lifecycleScope.launch {
                                        get<MusicScanner>().scanFolder(path)
                                        shouldScanPickedFolder = false
                                    }
                                    return@ObserveAsEvents
                                }
                                setupViewModel.onFolderPicked(path)
                            }
                        }

                        composable<Routes.Player> {
                            val viewModel = getViewModel<PlayerViewModel>()
                            val mediaSessionToken = remember {
                                SessionToken(
                                    application,
                                    ComponentName(application, PlaybackService::class.java)
                                )
                            }

                            // Build the controller once per composition instead of on every
                            // recomposition, which used to leak one connection per redraw.
                            val controllerFuture = remember {
                                MediaController.Builder(application, mediaSessionToken).buildAsync()
                            }
                            DisposableEffect(controllerFuture) {
                                controllerFuture.addListener(
                                    {
                                        viewModel.player = controllerFuture.get()
                                    },
                                    MoreExecutors.directExecutor()
                                )

                                onDispose {
                                    // The ViewModel survives a configuration change and keeps
                                    // using this controller, so releasing it would leave the
                                    // position loop talking to a released instance.
                                    if (!this@MainActivity.isChangingConfigurations) {
                                        MediaController.releaseFuture(controllerFuture)
                                    }
                                }
                            }

                            val appearance by viewModel.settings.appearance.collectAsState()
                            val isDarkTheme = when (appearance) {
                                Theme.Appearance.System -> isSystemInDarkTheme()
                                Theme.Appearance.Light -> false
                                Theme.Appearance.Dark -> true
                            }
                            LaunchedEffect(appearance) {
                                WindowCompat.getInsetsController(window, window.decorView)
                                    .apply {
                                        isAppearanceLightStatusBars = !isDarkTheme
                                        isAppearanceLightNavigationBars = !isDarkTheme
                                    }

                            }

                            val useDynamicColor by viewModel.settings.useDynamicColor.collectAsState()
                            MusicPlayerTheme(
                                dynamicColor = useDynamicColor
                            ) {
                                PlayerScreen(
                                    viewModel = viewModel,
                                    onCoverArtPick = {
                                        pickCoverArt.launch(
                                            PickVisualMediaRequest(
                                                ActivityResultContracts.PickVisualMedia.ImageOnly
                                            )
                                        )
                                    },
                                    onFolderPick = { shouldScan ->
                                        shouldScanPickedFolder = shouldScan
                                        pickFolder.launch(null)
                                    },
                                    onLyricsPick = {
                                        pickLyricsFile.launch(arrayOf("text/plain", "application/lrc"))
                                    },
                                    onPlaylistPick = {
                                        playlistPicker.launch(arrayOf("audio/x-mpegurl"))
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            ObserveAsEvents(flow = viewModel.pendingMetadata) { (track, metadata) ->
                                trackToMetadataPair = track to metadata

                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    var permissionRequested = false

                                    val result = writeMetadataAndResume(
                                        viewModel = viewModel,
                                        track = track,
                                        metadata = metadata,
                                        onSecurityError = { intentSender ->
                                            permissionRequested = true
                                            requestOneTimeWritePermissionLauncher.launch(
                                                IntentSenderRequest.Builder(intentSender).build()
                                            )
                                        }
                                    )

                                    // The write failed because MediaStore needs the
                                    // user's consent; the retry happens in the
                                    // activity result callback instead of showing
                                    // a "no write permission" error right away.
                                    if (!permissionRequested) {
                                        trackToMetadataPair = null
                                        checkMetadataWriteResult(result)
                                    }
                                } else if (!isWritePermissionGranted) {
                                    requestWritePermissionLauncher.launch(
                                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                                    )
                                } else {
                                    val result = writeMetadataAndResume(
                                        viewModel = viewModel,
                                        track = track,
                                        metadata = metadata,
                                        onSecurityError = {}
                                    )

                                    trackToMetadataPair = null
                                    checkMetadataWriteResult(result)
                                }
                            }

                            ObserveAsEvents(pickedCoverArtChannel.receiveAsFlow()) { bytes ->
                                viewModel.setPickedCoverArtBytes(bytes)
                            }

                            ObserveAsEvents(pickedFolderChannel.receiveAsFlow()) { path ->
                                if (shouldScanPickedFolder) {
                                    lifecycleScope.launch {
                                        get<MusicScanner>().scanFolder(path)
                                        shouldScanPickedFolder = false
                                    }
                                    return@ObserveAsEvents
                                }
                                viewModel.onFolderPicked(path)
                            }

                            ObserveAsEvents(pickedLyricsFileContentChannel.receiveAsFlow()) { lyrics ->
                                viewModel.onLyricsPicked(lyrics)
                            }

                            ObserveAsEvents(pickedPlaylistChannel.receiveAsFlow()) { (name, content) ->
                                viewModel.parseM3U(name, content)
                            }

                            LaunchedEffect(Unit) {
                                if (viewModel.settings.scanOnAppLaunch.value) {
                                    get<MusicScanner>().refreshMedia(showMessages = false)
                                }
                            }

                            if (intent.action == Intent.ACTION_VIEW) {
                                val trackUri = intent.data
                                trackUri?.let { uri ->
                                    MediaScannerConnection.scanFile(
                                        this@MainActivity,
                                        arrayOf(uri.path),
                                        null,
                                        object : MediaScannerConnection.OnScanCompletedListener {
                                            override fun onScanCompleted(
                                                p0: String?,
                                                p1: Uri?
                                            ) {
                                                viewModel.playTrackFromUri(uri)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        if (intent.action == Intent.ACTION_VIEW) {
            val trackUri = intent.data
            trackUri?.let { uri ->
                MediaScannerConnection.scanFile(
                    this@MainActivity,
                    arrayOf(uri.path),
                    arrayOf("audio/*"),
                    object : MediaScannerConnection.OnScanCompletedListener {
                        override fun onScanCompleted(
                            p0: String?,
                            p1: Uri?
                        ) {
                            getViewModel<PlayerViewModel>().playTrackFromUri(uri)
                        }
                    }
                )
            }
        }
    }

    override fun onStop() {
        // Only the temp audio files created by the tag editor / lyrics reader may be removed.
        // Wiping the whole cache directory also destroys Coil's disk cache.
        TempAudioCache.deleteAll(this)
        super.onStop()
    }

    private fun checkAudioPermission(): Boolean =
        checkSelfPermission(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED

    private fun checkWritePermission(): Boolean =
        checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun checkNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

    private fun goToAppSettings() {
        val intent = Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        )

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    /**
     * Writes metadata and, when the edited track is the one currently playing,
     * restarts it at the same position after the file has been rewritten.
     * Writing replaces the file contents, which makes ExoPlayer stop or error.
     */
    private fun writeMetadataAndResume(
        viewModel: PlayerViewModel,
        track: Track,
        metadata: Metadata,
        onSecurityError: (IntentSender) -> Unit
    ): Result<Unit, DataError.Local> {
        val player = viewModel.player
        val playbackState = viewModel.playbackState.value
        val liveTrackUri = player?.currentMediaItem?.localConfiguration?.uri
        val isPlayingTrack = liveTrackUri == track.uri ||
                (liveTrackUri == null && playbackState.currentTrack?.uri == track.uri)
        val wasPlaying = player?.isPlaying == true || player?.playWhenReady == true ||
                playbackState.isPlaying || playbackState.playWhenReady
        val position = player?.currentPosition?.takeIf { it > 0L } ?: playbackState.position
        resumeAfterMetadataWrite = if (isPlayingTrack && wasPlaying) {
            { viewModel.resumeAfterMetadataChange(track, position) }
        } else null

        val metadataWriter: MetadataWriter = get()
        val result = metadataWriter.writeMetadata(
            track = track,
            metadata = metadata,
            onSecurityError = onSecurityError
        )

        if (result is Result.Success) {
            resumeAfterMetadataWrite?.invoke()
            resumeAfterMetadataWrite = null
        }

        return result
    }

    private fun checkMetadataWriteResult(result: Result<Unit, DataError.Local>) {
        lifecycleScope.launch {
            when (result) {
                is Result.Error -> {
                    when (result.error) {
                        DataError.Local.NoReadPermission -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.no_read_permission
                                )
                            )
                        }

                        DataError.Local.NoWritePermission -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.no_write_permission
                                )
                            )
                        }

                        DataError.Local.FailedToRead -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.failed_to_read
                                )
                            )
                        }

                        DataError.Local.FailedToWrite -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.failed_to_write
                                )
                            )
                        }

                        DataError.Local.Unknown -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.unknown_error_occurred
                                )
                            )
                        }
                    }
                }

                is Result.Success -> {
                    SnackbarController.sendEvent(
                        SnackbarEvent(
                            message = R.string.metadata_change_succeed
                        )
                    )
                }
            }
        }
    }

    private fun getPathFromFolderUri(uri: Uri): String {
        val decoded = Uri.decode(uri.toString())
        val sd = decoded.substringAfter("tree/").substringBefore(':').takeIf { it != "primary" }
            ?: "emulated/0"
        val path = decoded.substringAfterLast(':')
        return "/storage/$sd/$path"
    }
}
