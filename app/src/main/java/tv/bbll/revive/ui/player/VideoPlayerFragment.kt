package tv.bbll.revive.ui.player

import tv.bbll.revive.ui.fragment.actions
import tv.bbll.revive.ui.fragment.notice
import tv.bbll.revive.ui.fragment.roomOptions
import tv.bbll.revive.ui.fragment.pickRooms
import tv.bbll.revive.ui.fragment.reminders
import tv.bbll.revive.ui.fragment.accountAction
import tv.bbll.revive.ui.fragment.videoActions
import tv.bbll.revive.data.entry
import tv.bbll.revive.ui.fragment.chooseFolders
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import tv.bbll.revive.network.LiveSource
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.cast.CastPlaybackState
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.player.PlayInfoModel
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.dialog.UserProfileDialog
import tv.bbll.revive.ui.dialog.VideoActionDialog
import tv.bbll.revive.ui.view.exoplayer.MyPlayerView
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.FormatUtils
import tv.bbll.revive.util.VideoStaffHelper

@OptIn(UnstableApi::class)
class VideoPlayerFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val extApi: BiliExtApi by inject()
    private val appState: AppState by inject()
    private val appPrefs: AppPreferences by inject()

    private lateinit var playerView: MyPlayerView
    private lateinit var debugContainer: View
    private lateinit var debugText: TextView
    private lateinit var bottomProgressBar: ProgressBar
    private lateinit var streamLoader: PlayerStreamLoader
    private lateinit var heartbeatReporter: PlayerHeartbeatReporter
    private val castStateController = PlayerCastStateController()

    private var exoPlayer: ExoPlayer? = null
    private var danmakuController: PlayerDanmakuController? = null
    private var settingsMenuController: PlayerSettingsMenuController? = null
    private var highEnergyBarController: HighEnergyBarController? = null
    private var prompts: PlaybackPromptController? = null
    private var boosting = false
    private val windowFocusListener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (!focused) suspendShortcuts()
    }
    private var subtitleController: SubtitleController? = null
    private var commentsController: PlayerCommentsController? = null
    private var relatedController: PlayerRelatedController? = null
    private var keyDispatcher: PlayerKeyDispatcher? = null
    private var seekHudOverlay: SeekHudOverlay? = null
    private var metadataController: PlayerMetadataController? = null
    private val library: tv.bbll.revive.data.WatchLibrary by inject()
    private var playbackOwner = 0L
    private val playback = PlaybackSession()
    private var initialMedia = PlaybackMedia()
    private val currentMedia get() = playback.displayed?.media ?: initialMedia
    private val currentPgcDetail get() = playback.displayed?.pgcDetail
    private val currentVideoDetail get() = playback.displayed?.videoDetail
    private val currentBvid get() = currentMedia.bvid
    private val currentAid get() = currentMedia.aid
    private val currentCid get() = currentMedia.cid
    private val currentEpId get() = currentMedia.epId
    private val currentSeasonId get() = currentMedia.seasonId
    private val currentTitle get() = currentMedia.title
    private var currentUpName: String = ""
    private var currentUpMid: String = ""
    private var currentUpFace: String = ""
    private var currentStaff: List<VideoStaffHelper.StaffEntry> = emptyList()
    private var currentViewCount: Long = 0L
    private var currentPubDate: Long = 0L
    private var currentWatchingTotal: String = ""
    private var isLive: Boolean = false
    private var liveRoomId: Long = 0L
    private var liveQuality: Int = 10000
    private var availableLiveQualities: Set<Int> = emptySet()
    private var explicitLiveQuality = false
    private var liveRequest: Job? = null
    private var liveSources: List<LiveSource> = emptyList()
    private var liveIndex = 0
    internal var channels = emptyList<tv.bbll.revive.ui.adapter.MediaCardItem>()
    private var liveReconnect: Job? = null
    private var retries = 0
    private var stableSince = 0L
    private var liveFailed = false
    private var recoveringLiveWindow = false
    @Volatile private var preferSoftwareVideo = false
    private var backgrounded = false
    private var resumeOnStart = false

    private var currentPlayInfo: PlayInfoModel? = null
    private var currentStreams: VodStreams? = null
    private var health = PlaybackHealth()
    private lateinit var output: DisplayOutput
    private val order = LineOrder()
    private val adaptive = AdaptiveQuality()
    private var ladder: List<VodStreams> = emptyList()
    private var compatibility = emptyList<VodStreams>()
    private var routes = emptyList<Route>()
    private var routeIndex = 0
    private var lastHealth = 0L
    private var selectedSpeed: Float = 1.0f
    private var selectedScreenRatio: String = "自适应"
    private var continuationType = AppPreferences.CONTINUATION_NONE

    private val handler = Handler(Looper.getMainLooper())
    private var pendingSeekTargetMs: Long = -1L
    private var pendingSeekDeltaSec: Int = 0
    private val heartbeatTicker = object : Runnable {
        override fun run() {
            val p = exoPlayer
            if (!isLive && p != null && p.isPlaying) {
                savePosition()
                heartbeatReporter.reportProgress(p.currentPosition / 1000L, force = false)
            }
            handler.postDelayed(this, 15_000L)
        }
    }
    private val hideSeekHudRunnable = Runnable {
        seekHudOverlay?.hideAnimated()
    }
    private val commitSeekRunnable = Runnable {
        val target = pendingSeekTargetMs
        pendingSeekTargetMs = -1L
        pendingSeekDeltaSec = 0
        if (target >= 0L) {
            exoPlayer?.seekTo(target)
            danmakuController?.seekTo(target)
            if (!isLive) {
                heartbeatReporter.reportProgress(target / 1000L, force = false)
            }
        }
        handler.removeCallbacks(hideSeekHudRunnable)
        handler.postDelayed(hideSeekHudRunnable, 350L)
    }
    private val bottomBarTicker = object : Runnable {
        override fun run() {
            val p = exoPlayer
            if (p != null && p.duration > 0 && pendingSeekTargetMs < 0L) {
                if (bottomProgressBar.visibility == View.VISIBLE) {
                    val pct = ((p.currentPosition * 10000L) / p.duration).toInt().coerceIn(0, 10000)
                    if (pct != bottomProgressBar.progress) {
                        bottomProgressBar.progress = pct
                    }
                }
                if (!isLive) {
                    danmakuController?.onPositionTick(p.currentPosition, p.duration)
                }
            }
            val now = android.os.SystemClock.elapsedRealtime()
            if (p != null && !isLive) {
                subtitleController?.onPositionTick(p.currentPosition)
                prompts?.tick(p, now, unobstructed() && pendingSeekTargetMs < 0L && !boosting &&
                    currentPlayInfo?.isPreview == false, appPrefs.skipIntroOutro)
            }
            if (p != null && now - lastHealth >= 1000) {
                lastHealth = now
                monitorPlayer(p, now)
            }
            refreshCastStateSnapshot()
            handler.postDelayed(this, 250L)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_video_player, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        playbackOwner = library.owner
        playerView = view.findViewById(R.id.playerView)
        view.viewTreeObserver.addOnWindowFocusChangeListener(windowFocusListener)
        debugContainer = view.findViewById(R.id.view_debug)
        debugText = view.findViewById(R.id.text_debug)
        bottomProgressBar = view.findViewById(R.id.bottom_progress_bar)

        streamLoader = PlayerStreamLoader(
            networkManager = networkManager,
            isHostAlive = { this.view === view && library.owner == playbackOwner }
        )
        heartbeatReporter = PlayerHeartbeatReporter(
            networkManager = networkManager,
            appState = appState,
            isLiveProvider = { isLive },
            mediaProvider = { playback.active?.media?.takeIf { library.owner == playbackOwner } }
        )

        debugContainer.visibility = if (appPrefs.showDebug) View.VISIBLE else View.GONE
        bottomProgressBar.max = 10000
        bottomProgressBar.visibility = if (appPrefs.showBottomProgressBar) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.text_clock)?.visibility =
            if (appPrefs.showClockInPlayer) View.VISIBLE else View.GONE
        applyScreenRatio(selectedScreenRatio)
        selectedSpeed = appPrefs.defaultPlaySpeed
        continuationType = appPrefs.continuationPlayType

        val args = arguments
        initialMedia = PlaybackMedia(
            bvid = args?.getString(ARG_BVID).orEmpty(),
            aid = args?.getLong(ARG_AID) ?: 0L,
            cid = args?.getLong(ARG_CID) ?: 0L,
            epId = args?.getLong(ARG_EP_ID) ?: 0L,
            seasonId = args?.getLong(ARG_SEASON_ID) ?: 0L,
            title = args?.getString(ARG_TITLE).orEmpty()
        )
        currentUpName = args?.getString(ARG_UP_NAME).orEmpty()
        currentUpMid = args?.getString(ARG_UP_MID).orEmpty()
        isLive = args?.getBoolean(ARG_IS_LIVE, false) ?: false
        liveRoomId = args?.getLong(ARG_LIVE_ROOM_ID, 0L) ?: 0L

        playerView.controller.textTitle.text = currentTitle
        updatePlayerSubtitle()
        if (isLive) {
            if (android.os.Build.VERSION.SDK_INT <= 22) liveQuality = 150
            bottomProgressBar.visibility = View.GONE
            playerView.controller.configureForLive(true)
        }

        initPlayer()
        initDanmaku()
        initSettingsMenu()
        initControls()
        initSubControllers(view)
        startInitialPlayback()
    }

    private fun initSubControllers(view: View) {
        highEnergyBarController = HighEnergyBarController(
            curveView = playerView.controller.highEnergyProgress,
            scope = viewLifecycleOwner.lifecycleScope,
            httpClient = networkManager.httpClient
        )
        (view as? ViewGroup)?.let { root ->
            prompts = PlaybackPromptController(root, seek = { targetMs ->
                exoPlayer?.seekTo(targetMs)
                danmakuController?.seekTo(targetMs)
            }, resolveNext = ::planContinuation)
            seekHudOverlay = SeekHudOverlay(root, viewLifecycleOwner.lifecycleScope, extApi)
        }
        commentsController = PlayerCommentsController(
            rootView = view,
            context = requireContext(),
            scope = viewLifecycleOwner.lifecycleScope,
            extApi = extApi,
            userAgentProvider = { networkManager.currentUA },
            aidProvider = { currentAid },
            isHostAlive = { isAdded },
            onPanelClosed = { playerView.controller.show() }
        )
        relatedController = PlayerRelatedController(
            rootView = view,
            context = requireContext(),
            networkManager = networkManager,
            isLiveProvider = { isLive },
            aidProvider = { currentAid },
            bvidProvider = { currentBvid },
            isHostAlive = { this.view === view && playbackOwner == library.owner },
            onLongClick = { videoActions(it, inPlayer = true) },
            onSelectVideo = { item ->
                (activity as? MainActivity)?.let { act ->
                    parentFragmentManager.popBackStack()
                    act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName, bypassDetail = true, preferLatestPart = true)
                }
            },
            onDismissToControls = { playerView.controller.show() }
        )
        keyDispatcher = PlayerKeyDispatcher(
            playerViewProvider = { playerView },
            appPrefs = appPrefs,
            isLiveProvider = { isLive },
            currentFocusProvider = { activity?.currentFocus },
            relatedControllerProvider = { relatedController },
            commentsControllerProvider = { commentsController },
            onCancelPrompt = { prompts?.cancel() == true },
            onConfirmSkip = { exoPlayer?.let { prompts?.confirmSkip(it) } == true },
            canBoost = { unobstructed() && exoPlayer?.isPlaying == true },
            onBoost = ::setBoost,
            onRetryFailedPlayback = ::retryFailedPlayback,
            onTogglePlayPause = playerView.controller::togglePlayPause,
            onOpenSettingsMenu = {
                if (isLive) settingsMenuController?.openLiveQualityMenu() else settingsMenuController?.openMainMenu()
            },
            onToggleRelated = { relatedController?.toggle() },
            onChannel = ::switchChannel,
            onSmoothSeek = { delta -> triggerSmoothSeek(delta) }
        )
        view.findViewById<TextView>(R.id.text_subtitle)?.let { subTv ->
            subtitleController = SubtitleController(subTv, viewLifecycleOwner.lifecycleScope, extApi).apply {
                configure(appPrefs.defaultSubtitle, appPrefs.subtitleFontSize, appPrefs.subtitleColor, appPrefs.subtitlePosition)
            }
        }
    }

    private fun startInitialPlayback() {
        if (isLive) {
            loadLiveStream(liveRoomId)
            notice("上下换台 · 确定显示播放栏")
        } else {
            val resumeMs = (arguments?.getLong(ARG_RESUME_SEC) ?: 0L).coerceAtLeast(0L) * 1000L
            requestPlayback(initialMedia, resumeMs)
            if (currentEpId == 0L) relatedController?.preload()
        }
    }

    private fun initPlayer() {
        val deviceName = listOf(android.os.Build.MANUFACTURER, android.os.Build.BRAND,
            android.os.Build.MODEL).joinToString(" ")
        val profile = DecoderProfile.resolve(appPrefs.decoderProfile, deviceName)
        output = DisplayOutput(requireActivity().window, playerView.surfaceView, viewLifecycleOwner.lifecycleScope,
            OutputState().also { it.delayMs = appPrefs.audioDelayMs }).also { it.profile = profile }
        val renderers = TvRenderersFactory(requireContext(), output.state)
            .apply {
                // Conservative queueing path for projector firmware with unreliable async codec callbacks.
                if (profile == DecoderProfile.PROJECTOR) forceDisableMediaCodecAsynchronousQueueing()
            }
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mime, secure, tunneling ->
                val available = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                if (preferSoftwareVideo && mime.startsWith("video/")) {
                    available.sortedByDescending { it.softwareOnly }
                } else if (profile != DecoderProfile.STANDARD && mime.startsWith("video/")) {
                    available.sortedByDescending { it.hardwareAccelerated }
                } else available
            }
        val legacyCodec = android.os.Build.VERSION.SDK_INT <= 22
        val trackSelector = DefaultTrackSelector(requireContext())
        if (legacyCodec) {
            // Android 5.x may crash in native MediaCodec before Java can report an error.
            trackSelector.setParameters(trackSelector.buildUponParameters()
                .setExceedRendererCapabilitiesIfNecessary(false))
        }
        val memory = requireContext().getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val buffer = BufferPlan.forDevice(isLive, memory.isLowRamDevice || memory.memoryClass <= 128)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(buffer.minMs, buffer.maxMs, buffer.startMs, buffer.resumeMs)
            .setTargetBufferBytes(buffer.targetMiB * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        val player = ExoPlayer.Builder(requireContext(), renderers)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .build()
        exoPlayer = player
        playerView.player = player
        output.configure(player, if (isLive) OutputPolicy.OFF else appPrefs.refreshMode)
        health = PlaybackHealth()
        player.addAnalyticsListener(health)
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (legacyCodec && tracks.containsType(C.TRACK_TYPE_VIDEO) &&
                    !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO) &&
                    !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO)) {
                    player.pause()
                    playerView.showError("设备不支持当前视频编码或画质，请在播放栏切换画质或返回")
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                suspendShortcuts()
                val decodeError = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
                if (isLive && !recoveringLiveWindow && error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    recoveringLiveWindow = true
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                val audioFailure = error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ||
                    (decodeError && (error as? androidx.media3.exoplayer.ExoPlaybackException)
                        ?.rendererFormat?.sampleMimeType?.startsWith("audio/") == true)
                if (!isLive && audioFailure && recoverAudio()) return
                if (decodeError && !isLive && profile != DecoderProfile.STANDARD &&
                    recoverVod(decode = true)) return
                if (decodeError && !preferSoftwareVideo) {
                    // Retry only once. Media3 retains the position and rebuilds the codec on prepare.
                    preferSoftwareVideo = true
                    AppLog.w("Playback", "Retrying with system software decoder preference")
                    handler.post {
                        if (exoPlayer === player && player.playerError === error) {
                            if (isLive) player.seekToDefaultPosition()
                            player.prepare()
                        }
                    }
                    return
                }
                if (isLive) {
                    if (liveIndex + 1 < liveSources.size) {
                        liveIndex++
                        playLiveLine()
                    } else {
                        reconnect("直播线路不可用")
                    }
                    return
                }
                if (recoverVod(decodeError)) return
                playerView.showError(if (decodeError) "设备解码失败，请切换编码或降低画质"
                    else "播放失败：${error.errorCodeName}")
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) suspendShortcuts()
                playerView.controller.updatePlayPauseButton()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playerView.keepScreenOn = isPlaying
                if (isPlaying) {
                    danmakuController?.syncPlaybackState(seekToPlayer = true)
                    heartbeatReporter.reportInitialIfNeeded(currentCid, player.currentPosition / 1000L)
                } else {
                    danmakuController?.pause()
                    if (!isLive && player.currentPosition > 0L) {
                        heartbeatReporter.reportProgress(player.currentPosition / 1000L, force = false)
                    }
                }
                refreshCastStateSnapshot()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                refreshCastStateSnapshot()
                if (playbackState == Player.STATE_READY) {
                    recoveringLiveWindow = false
                    if (isLive && !liveFailed && liveSources.isNotEmpty()) {
                        stableSince = android.os.SystemClock.elapsedRealtime()
                        if (library.owner == playbackOwner) library.remember("recent", currentRoom().entry())
                    }
                }
                if (playbackState == Player.STATE_ENDED && isLive) {
                    reconnect("直播已结束")
                }
                if (playbackState == Player.STATE_ENDED && !isLive) {
                    keyDispatcher?.cancelRight()
                    heartbeatReporter.reportProgress(player.duration / 1000L, force = true)
                    savePosition(ended = true)
                    playback.onPlaybackEnded()
                    if (playback.pending != null || prompts?.onEnded() == true) {
                        return
                    }
                    if (appPrefs.exitPlayerAfterPlay && isResumed && !parentFragmentManager.isStateSaved) {
                        parentFragmentManager.popBackStack()
                    }
                }
            }
        })
    }

    private fun initDanmaku() {
        danmakuController = PlayerDanmakuController(
            danmakuView = playerView.danmakuView,
            scope = viewLifecycleOwner.lifecycleScope,
            appPrefs = appPrefs,
            appState = appState,
            networkManager = networkManager,
            extApi = extApi,
            isLive = isLive,
            isHostAlive = { isAdded },
            isPlayerPlaying = { exoPlayer?.isPlaying == true },
            currentPositionMs = { exoPlayer?.currentPosition ?: 0L },
            onSwitchUiChanged = { enabled ->
                playerView.controller.updateDanmakuButton(enabled)
            }
        ).also {
            it.init()
            it.setPlaybackSpeed(selectedSpeed)
        }
    }

    private fun initSettingsMenu() {
        settingsMenuController = PlayerSettingsMenuController(
            settingView = playerView.settingView,
            appPrefs = appPrefs,
            callbacks = object : PlayerSettingsMenuController.Callbacks {
                override fun onSourceSelected(choice: SourceChoice) {
                    if (playback.pending != null) {
                        Toast.makeText(requireContext(), "正在切换片源，请稍后再试", Toast.LENGTH_SHORT).show()
                        return
                    }
                    reloadCurrentStreamPreservingPosition(choice)
                }
                override fun getLiveQuality(): Int = liveQuality
                override fun getAvailableLiveQualities() = availableLiveQualities
                override fun onLiveQualitySelected(qn: Int) = selectLiveQuality(qn)
                override fun onSyncChanged(delayMs: Int) { output.state.delayMs = delayMs }
                override fun onRefreshChanged(mode: Int) {
                    exoPlayer?.let { output.configure(it, mode) }
                }
                override fun getSelectedSpeed(): Float = selectedSpeed
                override fun onSpeedSelected(speed: Float) {
                    applyPlaybackSpeed(speed, refreshDanmakuConfig = false)
                }
                override fun getSelectedScreenRatio(): String = selectedScreenRatio
                override fun onScreenRatioSelected(ratio: String) {
                    selectedScreenRatio = ratio
                    applyScreenRatio(ratio)
                }
                override fun subtitles() = subtitleController
                override fun onSubtitleToggled(enabled: Boolean) {
                    subtitleController?.configure(enabled, appPrefs.subtitleFontSize, appPrefs.subtitleColor, appPrefs.subtitlePosition)
                    if (enabled) {
                        subtitleController?.load(
                            currentAid.takeIf { it > 0L },
                            currentBvid.takeIf { it.isNotEmpty() },
                            currentCid
                        )
                    }
                }
                override fun onSubtitleStyleChanged() {
                    subtitleController?.configure(appPrefs.defaultSubtitle, appPrefs.subtitleFontSize,
                        appPrefs.subtitleColor, appPrefs.subtitlePosition, preview = true)
                }
                override fun onCodecChanged() {
                    reloadCurrentStreamPreservingPosition()
                }
                override fun onContinuationSelected(type: Int) {
                    applyContinuationMode(type)
                }
                override fun onPlaySettingsChanged() {
                    debugContainer.visibility = if (appPrefs.showDebug) View.VISIBLE else View.GONE
                    view?.findViewById<View>(R.id.text_clock)?.visibility =
                        if (appPrefs.showClockInPlayer) View.VISIBLE else View.GONE
                    bottomProgressBar.visibility =
                        if (!isLive && appPrefs.showBottomProgressBar && !playerView.controller.isControllerVisible()) {
                            View.VISIBLE
                        } else {
                            View.GONE
                        }
                    playerView.controller.refreshOptionalButtons(appPrefs)
                    if (!isLive && currentCid > 0L) {
                        highEnergyBarController?.load(
                            cid = currentCid,
                            aid = currentAid.takeIf { it > 0L },
                            bvid = currentBvid.takeIf { it.isNotEmpty() },
                            isEnabled = appPrefs.showHighEnergyProgress
                        )
                    }
                }
                override fun isDanmakuEnabled(): Boolean = danmakuController?.isEnabled ?: appPrefs.dmSwitch
                override fun onDanmakuToggled(enabled: Boolean) {
                    danmakuController?.setEnabled(enabled, persist = true)
                }
                override fun onDanmakuConfigChanged(speedChanged: Boolean) {
                    danmakuController?.refreshConfig(speedChanged = speedChanged)
                }
                override fun onDanmakuFilterChanged() {
                    danmakuController?.applyFilters()
                }
            }
        )
    }

    private fun unobstructed(): Boolean = isResumed && !backgrounded && view?.hasWindowFocus() == true &&
        !parentFragmentManager.isStateSaved && playbackOwner == library.owner &&
        playback.pending == null && playback.active != null && exoPlayer?.playerError == null &&
        !playerView.controller.isControllerVisible() && playerView.settingView.visibility != View.VISIBLE &&
        commentsController?.isVisible() != true && relatedController?.isVisible() != true

    private fun suspendShortcuts() {
        keyDispatcher?.cancelRight()
        prompts?.suspendPrompts()
    }

    private fun setBoost(active: Boolean) {
        boosting = active
        val speed = if (active) 2f else selectedSpeed
        exoPlayer?.setPlaybackParameters(PlaybackParameters(speed))
        danmakuController?.setPlaybackSpeed(speed)
        view?.findViewById<View>(R.id.hold_speed)?.visibility = if (active) View.VISIBLE else View.GONE
        if (active) prompts?.suspendPrompts()
    }

    private fun applyPlaybackSpeed(speed: Float, refreshDanmakuConfig: Boolean) {
        keyDispatcher?.cancelRight()
        selectedSpeed = speed
        exoPlayer?.setPlaybackParameters(PlaybackParameters(selectedSpeed))
        danmakuController?.setPlaybackSpeed(selectedSpeed)
        if (refreshDanmakuConfig) {
            danmakuController?.refreshConfig(speedChanged = true)
        }
        if (::playerView.isInitialized) {
            playerView.controller.updateSpeedButton(selectedSpeed)
        }
    }

    private fun applyScreenRatio(ratio: String) {
        when (ratio) {
            "自适应" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                playerView.setForcedAspectRatio(null)
            }
            "填充" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                playerView.setForcedAspectRatio(null)
            }
            "拉伸" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                playerView.setForcedAspectRatio(null)
            }
            "16:9" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                playerView.setForcedAspectRatio(16f / 9f)
            }
            "4:3" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                playerView.setForcedAspectRatio(4f / 3f)
            }
        }
    }

    private fun initControls() {
        val ctrl = playerView.controller
        if (isLive) ctrl.onRetryLive = ::retryFailedPlayback
        ctrl.onVisibilityChange = { visible ->
            if (visible) suspendShortcuts()
            subtitleController?.onControlsChanged(visible)
            highEnergyBarController?.setControllerVisible(visible && !isLive)
            if (!isLive && appPrefs.showBottomProgressBar) {
                bottomProgressBar.visibility = if (visible) View.GONE else View.VISIBLE
            }
        }
        ctrl.onSeekRequested = { targetMs ->
            exoPlayer?.seekTo(targetMs)
            danmakuController?.seekTo(targetMs)
            if (!isLive) {
                heartbeatReporter.reportProgress(targetMs / 1000L, force = false)
            }
            refreshCastStateSnapshot()
        }
        ctrl.buttonPrevious.setOnClickListener {
            playAdjacentEpisode(-1, silentIfNone = false)
            ctrl.resetAutoHide()
        }
        ctrl.buttonNext.setOnClickListener {
            playAdjacentEpisode(+1, silentIfNone = false)
            ctrl.resetAutoHide()
        }
        val initialDm = danmakuController?.isEnabled ?: appPrefs.dmSwitch
        ctrl.updateDanmakuButton(initialDm)
        ctrl.buttonDmSwitch.setOnClickListener {
            val next = !(danmakuController?.isEnabled ?: appPrefs.dmSwitch)
            danmakuController?.setEnabled(next, persist = true)
            ctrl.resetAutoHide()
        }
        ctrl.buttonQuality.setOnClickListener {
            if (isLive) settingsMenuController?.openLiveQualityMenu()
            else openVodSourceMenu()
            val drawer = playerView.settingView
            if (drawer.visibility == View.VISIBLE) {
                ctrl.hide()
                drawer.onDismiss = {
                    drawer.onDismiss = null
                    ctrl.show()
                    ctrl.buttonQuality.requestFocus()
                }
            }
        }
        ctrl.buttonLiveEdge.setOnClickListener {
            ctrl.hide()
            val player = exoPlayer ?: return@setOnClickListener
            if (!liveFailed && player.playbackState == Player.STATE_READY &&
                player.isCurrentMediaItemLive && player.isCurrentMediaItemSeekable &&
                player.isCommandAvailable(Player.COMMAND_SEEK_TO_DEFAULT_POSITION)
            ) {
                ctrl.onLiveEdgeRequested()
                player.seekToDefaultPosition()
                player.play()
            } else {
                // FLV and expired live windows cannot seek to a manifest's live edge.
                loadLiveStream(liveRoomId)
            }
        }
        ctrl.buttonLiveReload.setOnClickListener {
            ctrl.hide()
            loadLiveStream(liveRoomId)
        }
        ctrl.buttonChooseEpisode.setOnClickListener {
            ctrl.hide()
            openEpisodePicker()
        }
        ctrl.buttonComment.setOnClickListener {
            ctrl.hide()
            commentsController?.open()
        }
        ctrl.buttonMore.setOnClickListener {
            ctrl.hide()
            settingsMenuController?.openMoreMenu(
                live = isLive,
                series = currentEpId > 0L,
                continuation = { continuationType },
                onProfile = ::openUpInfoOrStaffPicker,
                onRooms = ::roomMenu,
                onLines = ::lineMenu,
                onReport = {
                    debugContainer.visibility = if (debugContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    exoPlayer?.let(::updateReport)
                },
                onLater = {
                    val aid = currentAid
                    if (aid > 0) accountAction("已加入稍后观看", { addLater(aid) })
                },
                onInteraction = {
                    val aid = currentAid
                    VideoActionDialog(requireContext(), networkManager, appState, aid, currentBvid, appPrefs) {
                        if (isResumed && playbackOwner == library.owner) chooseFolders(aid)
                    }.show()
                },
                onRelated = { relatedController?.toggle() },
                onExit = { parentFragmentManager.popBackStack() }
            )
        }
        val quickSpeeds = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)
        ctrl.updateSpeedButton(selectedSpeed)
        ctrl.buttonSpeed.setOnClickListener {
            val curIdx = quickSpeeds.indexOfFirst { kotlin.math.abs(it - selectedSpeed) < 0.01f }
            val nextSpeed = quickSpeeds[(curIdx + 1) % quickSpeeds.size]
            applyPlaybackSpeed(nextSpeed, refreshDanmakuConfig = true)
            Toast.makeText(requireContext(), "倍速: ${ctrl.textSpeedBadge.text}", Toast.LENGTH_SHORT).show()
            ctrl.resetAutoHide()
        }
        ctrl.buttonSpeed.setOnLongClickListener {
            applyPlaybackSpeed(1.0f, refreshDanmakuConfig = true)
            Toast.makeText(requireContext(), "已恢复原速 (1.0x)", Toast.LENGTH_SHORT).show()
            ctrl.resetAutoHide()
            true
        }
        playerView.setOnClickListener {
            if (ctrl.isControllerVisible()) ctrl.hide() else ctrl.show()
        }
    }

    private fun applyContinuationMode(type: Int) {
        prompts?.resetNext()
        laterQueue = null
        continuationType = type
        val loop = type == ContinuationPlanner.REPEAT_ONE
        exoPlayer?.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    private fun updateEpisodeButton() {
        val hasChoices = if (currentEpId > 0L) {
            currentPgcDetail?.let {
                ContinuationPlanner.pgcEpisodes(it, currentSeasonId, includePvSections = true).size > 1
            } == true
        } else {
            val video = currentVideoDetail?.view
            video?.pages.orEmpty().filterNotNull().size > 1 || video.collectionEpisodes().isNotEmpty()
        }
        playerView.controller.showEpisodeButton(hasChoices)
    }

    private fun openEpisodePicker() {
        if (currentEpId > 0L || currentPgcDetail != null) {
            val episodes = currentPgcDetail?.let {
                ContinuationPlanner.pgcEpisodes(it, currentSeasonId, includePvSections = true)
            }.orEmpty()
            if (episodes.isEmpty()) {
                Toast.makeText(requireContext(), "暂无可选剧集，请稍后重试", Toast.LENGTH_SHORT).show()
                return
            }
            val selected = episodes.indexOfFirst {
                (currentEpId > 0L && it.epId == currentEpId) || (currentCid > 0L && it.cid == currentCid)
            }
            TvDialogs.showOptionList(requireContext(), "选集", episodes.map { it.title }, selected) { index ->
                if (isAdded && view != null) executeContinuationAction(episodes[index])
            }
            return
        }

        EpisodeTreeBuilder.showPickerDialog(
            context = requireContext(),
            detail = currentVideoDetail?.view,
            currentAid = currentAid,
            currentBvid = currentBvid,
            currentCid = currentCid,
            currentTitle = currentTitle,
            networkManager = networkManager,
            isHostAlive = { isAdded }
        ) { ep ->
            requestPlayback(PlaybackMedia(ep.aid, ep.bvid, ep.cid, title = ep.label),
                (library.find(ep.aid, ep.bvid, cid = ep.cid)?.resume ?: 0L) * 1000L)
        }
    }

    private fun openUserProfileDialog(
        targetMid: String = currentUpMid,
        targetName: String = currentUpName,
        targetFace: String = currentUpFace
    ) {
        val midLong = targetMid.toLongOrNull() ?: return
        val wasPlaying = exoPlayer?.isPlaying == true
        if (wasPlaying) {
            exoPlayer?.pause()
        }
        var switchedVideo = false
        val isSameVideoOwner = targetMid == currentUpMid || currentStaff.any { it.mid == targetMid }
        val dialog = UserProfileDialog(
            context = requireContext(),
            networkManager = networkManager,
            biliExtApi = extApi,
            appState = appState,
            targetMid = midLong,
            initialName = targetName,
            initialFace = targetFace,
            isSelf = false,
            currentBvid = if (isSameVideoOwner) currentBvid else "",
            currentAid = if (isSameVideoOwner) currentAid else 0L,
            currentPubDateSec = if (isSameVideoOwner) currentPubDate else 0L,
            onSelectVideo = { item ->
                switchedVideo = true
                (activity as? MainActivity)?.let { act ->
                    parentFragmentManager.popBackStack()
                    act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName, bypassDetail = true, preferLatestPart = true)
                }
            }
        )
        dialog.setOnDismissListener {
            if (!switchedVideo && wasPlaying && isAdded) {
                exoPlayer?.play()
            }
        }
        dialog.show()
    }

    private fun openVodSourceMenu() {
        val info = currentPlayInfo
        val streams = currentStreams
        val active = playback.active
        if (info == null || streams == null || active == null || playback.pending != null) {
            Toast.makeText(requireContext(), "片源尚未就绪，请稍后再试", Toast.LENGTH_SHORT).show()
            return
        }
        settingsMenuController?.openVodSourceMenu(VodQualityMenu.Menu(
            active.choice,
            VodQualityMenu.shortLabel(info, streams.quality),
            VodQualityMenu.rows(info, streams.quality, appState.isLogin, appState.isVip, streams.unsupportedQualities),
            streams.audio,
            streams.audioTracks
        ))
    }

    private fun requestPlayback(media: PlaybackMedia, resumeMs: Long = 0L, choice: SourceChoice = SourceChoice()) {
        suspendShortcuts()
        val previous = playback.displayed
        val request = playback.begin(media, resumeMs, choice)
        playerView.hideError()
        if (media.epId > 0L) {
            request.pgcDetail = previous?.pgcDetail
            loadPlayUrl(request)
            return
        }
        if (media.aid <= 0L && media.bvid.isEmpty()) {
            failPlayback(request, "没有可用的视频标识")
            return
        }
        if (media.cid > 0L) loadPlayUrl(request)
        if (media.aid > 0L && previous?.media?.aid == media.aid && media.cid > 0L && previous.videoDetail != null) {
            request.videoDetail = previous.videoDetail
            return
        }
        streamLoader.loadVideoDetail(
            aid = media.aid.takeIf { it > 0L },
            bvid = media.bvid.takeIf { it.isNotEmpty() },
            onDetail = { detail ->
                if (!playback.accepts(request)) return@loadVideoDetail
                val viewInfo = detail.view
                val resolution = VideoCidResolver.resolve(media.cid, viewInfo)
                val resolved = media.copy(
                    aid = media.aid.takeIf { it > 0L } ?: viewInfo.aid,
                    bvid = media.bvid.ifEmpty { viewInfo.bvid.orEmpty() },
                    cid = resolution.cid,
                    title = media.title.ifEmpty { viewInfo.title.orEmpty() }
                )
                if (resolved.cid <= 0L) {
                    failPlayback(request, "无法获取视频 CID")
                    return@loadVideoDetail
                }
                if (resolution.wasStale) {
                    Toast.makeText(requireContext(), VideoCidResolver.STALE_CID_TOAST, Toast.LENGTH_LONG).show()
                    // A new request invalidates a still-running playurl for the stale CID.
                    val corrected = playback.begin(resolved, 0L, request.choice)
                    corrected.videoDetail = detail
                    loadPlayUrl(corrected)
                    return@loadVideoDetail
                }
                request.media = resolved
                request.videoDetail = detail
                // If the stream arrives later it will bind this metadata on activation.
                if (playback.active === request) bindMediaDetails(request)
                if (media.cid <= 0L) loadPlayUrl(request)
            },
            onError = { msg ->
                // A usable CID can play independently of optional video metadata.
                if (media.cid <= 0L) failPlayback(request, msg)
            }
        )
    }

    private fun updateMediaTitle(request: PlaybackSession.Request) {
        val preview = playback.active === request && currentPlayInfo?.isPreview == true
        playerView.controller.textTitle.text = if (preview) "${request.media.title} · 试看" else request.media.title
    }

    private fun bindMediaDetails(request: PlaybackSession.Request) {
        updateMediaTitle(request)
        updateEpisodeButton()
        val viewInfo = request.videoDetail?.view
        if (viewInfo != null) {
            viewInfo.owner?.let { owner ->
                if (currentUpName.isEmpty()) currentUpName = owner.name.orEmpty()
                currentUpMid = owner.mid.orEmpty()
                currentUpFace = owner.face.orEmpty()
            }
            currentStaff = VideoStaffHelper.resolveStaff(viewInfo)
            currentViewCount = viewInfo.stat?.view ?: 0L
            currentPubDate = viewInfo.pubdate
            streamLoader.fetchWatchingNumber(
                aid = currentAid.takeIf { it > 0L },
                bvid = currentBvid.takeIf { it.isNotEmpty() },
                cid = currentCid
            ) { total ->
                if (playback.displayed === request) {
                    currentWatchingTotal = total
                    updatePlayerSubtitle()
                }
            }
        }
        updatePlayerSubtitle()
        updatePlayerMetadata()
    }

    private fun failPlayback(request: PlaybackSession.Request, message: String) {
        if (!playback.fail(request)) return
        if (playback.active != null && exoPlayer?.playbackState != Player.STATE_ENDED) {
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
        } else {
            playerView.showError("$message，按确认键重试或返回")
        }
    }

    private fun openUpInfoOrStaffPicker() {
        val ctx = context ?: return
        val ctrl = playerView.controller
        if (!isLive && currentStaff.size > 1) {
            ctrl.hide()
            val labels = currentStaff.map { it.pickerLabel() }
            TvDialogs.showOptionList(ctx, "选择合作 UP 主", labels, 0) { idx ->
                val member = currentStaff.getOrNull(idx) ?: return@showOptionList
                openUserProfileDialog(
                    targetMid = member.mid,
                    targetName = member.name,
                    targetFace = member.face
                )
            }
        } else if (currentUpMid.isNotEmpty()) {
            ctrl.hide()
            openUserProfileDialog()
        } else {
            Toast.makeText(ctx, "正在获取 UP 主信息，请稍后再试", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updatePlayerSubtitle() {
        PlayerSubtitleBinder.bind(
            ctrl = playerView.controller,
            ctx = context,
            isLive = isLive,
            upName = currentUpName,
            upMid = currentUpMid,
            staff = currentStaff,
            viewCount = currentViewCount,
            pubDateSec = currentPubDate,
            watchingTotal = currentWatchingTotal
        ) { mid, name, face ->
            openUserProfileDialog(targetMid = mid, targetName = name, targetFace = face.ifEmpty { currentUpFace })
        }
    }

    private fun updatePlayerMetadata() {
        val controller = metadataController ?: PlayerMetadataController(
            contextProvider = { context },
            controllerProvider = { playerView.controller },
            networkManager = networkManager,
            appState = appState,
            appPrefs = appPrefs,
            isHostAlive = { isAdded },
            onSearchTag = { tagName -> (activity as? MainActivity)?.openSearch(tagName) },
            onOpenMentionProfile = { mid, name ->
                openUserProfileDialog(targetMid = mid, targetName = name, targetFace = "")
            }
        ).also { metadataController = it }
        controller.bind(
            isLive = isLive,
            detail = currentVideoDetail,
            aid = currentAid,
            bvid = currentBvid,
            cid = currentCid,
            currentTitle = currentTitle
        )
    }

    private fun loadPlayUrl(request: PlaybackSession.Request) {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val device = withContext(Dispatchers.Default) { VodDeviceDetector.detect(context) }
                .copy(profile = output.profile)
            if (playback.pending !== request) return@launch
            if (request.media.epId > 0L) loadPgcPlayUrl(request, device)
            else loadVideoPlayUrl(request, device)
        }
    }

    private fun loadVideoPlayUrl(request: PlaybackSession.Request, device: VodDevice) {
        val media = request.media
        streamLoader.loadVodPlayInfo(
            aid = media.aid.takeIf { it > 0L },
            bvid = media.bvid.takeIf { it.isNotEmpty() },
            cid = media.cid,
            selectedQuality = request.choice.quality ?: device.requestQuality,
            onSuccess = { info -> playDashOrDurl(request, info, device) },
            onError = { msg -> failPlayback(request, msg) }
        )
    }

    private fun loadPgcPlayUrl(request: PlaybackSession.Request, device: VodDevice) {
        val media = request.media
        streamLoader.loadPgcPlayInfo(
            epId = media.epId,
            seasonId = media.seasonId.takeIf { it > 0L },
            cid = media.cid.takeIf { it > 0L },
            aid = media.aid.takeIf { it > 0L },
            bvid = media.bvid.takeIf { it.isNotEmpty() },
            selectedQuality = request.choice.quality ?: device.requestQuality,
            fetchEpisodes = !request.isReload,
            onPlayInfo = { info -> playDashOrDurl(request, info, device) },
            onEpisodesDetail = { detail ->
                if (!playback.accepts(request)) return@loadPgcPlayInfo
                if (media.seasonId > 0L && detail.season_id > 0L && detail.season_id != media.seasonId) {
                    return@loadPgcPlayInfo
                }
                val seasonId = media.seasonId.takeIf { it > 0L } ?: detail.season_id
                val episode = ContinuationPlanner.pgcEpisodes(detail, seasonId, includePvSections = true)
                    .firstOrNull { it.epId == media.epId } ?: return@loadPgcPlayInfo
                request.pgcDetail = detail
                request.media = media.copy(
                    aid = media.aid.takeIf { it > 0L } ?: episode.aid,
                    bvid = media.bvid.ifEmpty { episode.bvid },
                    cid = media.cid.takeIf { it > 0L } ?: episode.cid,
                    seasonId = seasonId,
                    title = media.title.ifEmpty { episode.title }
                )
                if (playback.displayed === request) {
                    updateMediaTitle(request)
                    updateEpisodeButton()
                }
                if (playback.active === request) {
                    currentPlayInfo?.let {
                        if (media.cid == 0L || media.aid == 0L) bindStreamExtras(it) else bindMarkers(it)
                    }
                }
            },
            onError = { msg -> failPlayback(request, msg) }
        )
    }

    private fun bindStreamExtras(info: PlayInfoModel) {
        val aid = currentAid.takeIf { it > 0L }
        val bvid = currentBvid.takeIf { it.isNotEmpty() }
        seekHudOverlay?.bind(currentAid, currentCid)
        loadDanmaku(currentCid)
        if (currentCid > 0L) subtitleController?.load(aid, bvid, currentCid) else subtitleController?.release()
        highEnergyBarController?.load(currentCid, aid, bvid, appPrefs.showHighEnergyProgress)
        bindMarkers(info)
    }

    private fun bindMarkers(info: PlayInfoModel) {
        val episode = currentPgcDetail?.episodes.orEmpty().firstOrNull { it?.id == currentEpId &&
            (currentCid <= 0 || it.cid <= 0 || it.cid == currentCid) }
        prompts?.bind(info.getClip_info_list(), episode?.skip)
    }

    fun castPause() {
        exoPlayer?.pause()
        refreshCastStateSnapshot()
    }

    fun castResume() {
        exoPlayer?.play()
        refreshCastStateSnapshot()
    }

    fun castSeekTo(positionMs: Long) {
        val player = exoPlayer ?: return
        val clamped = if (player.duration > 0L) positionMs.coerceIn(0L, player.duration) else positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        danmakuController?.seekTo(clamped)
        refreshCastStateSnapshot()
    }

    fun castSetSpeed(speed: Float) {
        applyPlaybackSpeed(speed, refreshDanmakuConfig = true)
        refreshCastStateSnapshot()
    }

    fun castSetDanmaku(enabled: Boolean) {
        danmakuController?.setEnabled(enabled, persist = false)
        refreshCastStateSnapshot()
    }

    fun castSetQuality(qn: Int) {
        if (qn <= 0) return
        if (isLive) {
            if (qn != liveQuality || liveFailed) selectLiveQuality(qn)
        } else if (qn != playback.currentChoice.quality) {
            reloadCurrentStreamPreservingPosition(playback.currentChoice.copy(quality = qn))
        }
    }

    private fun refreshCastStateSnapshot() {
        castStateController.refresh(
            player = exoPlayer,
            speed = if (boosting) 2f else selectedSpeed,
            danmakuEnabled = danmakuController?.isEnabled ?: appPrefs.dmSwitch,
            aid = currentAid,
            bvid = currentBvid,
            cid = currentCid,
            epId = currentEpId,
            title = currentTitle
        )
    }

    fun getCastPlaybackState(): CastPlaybackState = castStateController.getState()

    private fun playDashOrDurl(request: PlaybackSession.Request, info: PlayInfoModel, device: VodDevice) {
        if (playback.pending !== request) return
        val codec = appPrefs.videoCodec
        viewLifecycleOwner.lifecycleScope.launch {
            val selection = withContext(Dispatchers.Default) {
                val selected =
                StreamSelector.select(info, request.choice, codec, device)
                    // A cast command can name an unavailable tier before the first frame.
                    // Once playing, a failed change must leave the existing source alone.
                    ?: if (!request.isReload && request.choice.quality != null) {
                        StreamSelector.select(info, SourceChoice(), codec, device)
                    } else null
                val levels = if (selected?.video != null && request.choice.quality == null) {
                    info.playableVideos().map { it.id }.distinct().filter { it < selected.quality }
                        .mapNotNull { q -> StreamSelector.select(info, request.choice.copy(quality = q), codec, device) }
                        .filter { it.video != null && it.video.bandwidth in 1 until selected.video.bandwidth }
                        .sortedBy { it.video?.bandwidth } + selected
                } else emptyList()
                val compatible = StreamSelector.compatibilityOptions(info, selected, device)
                Triple(selected, levels, compatible)
            }
            if (playback.pending !== request) return@launch
            val (streams, levels, compatible) = selection
            if (streams == null) {
                failPlayback(request, if (request.isReload) "所选画质或音轨不可用，保留原片源" else "未找到兼容的片源")
                return@launch
            }
            if (request.choice.quality != null && request.choice.quality != streams.quality) {
                request.choice = SourceChoice()
            }
            ladder = levels
            compatibility = compatible
            preferSoftwareVideo = false
            applyVodSource(request, info, streams)
        }
    }

    private fun updateReport(p: ExoPlayer) {
        debugText.text = health.report(p, isLive, currentStreams, if (isLive) liveIndex else routeIndex,
            if (isLive) liveSources.size else routes.size) + "\n" + output.report()
    }

    private fun monitorPlayer(p: ExoPlayer, now: Long) {
        output.match(p, currentStreams?.video?.frame_rate, isLive)
        if (debugContainer.visibility == View.VISIBLE) updateReport(p)
        if (isLive || backgrounded || boosting || playback.pending != null || p.playerError != null || !p.playWhenReady ||
            pendingSeekTargetMs >= 0 || p.playbackState == Player.STATE_ENDED ||
            p.duration > 0 && p.duration - p.currentPosition < 12_000) return
        val active = playback.active ?: return
        val info = currentPlayInfo ?: return
        val streams = currentStreams ?: return
        val index = ladder.indexOf(streams)
        if (index < 0 || ladder.size < 2) return
        fun cost(s: VodStreams): Long = (((s.video?.bandwidth ?: 0).toLong() +
            (s.audio?.media?.bandwidth ?: 0)) * selectedSpeed).toLong()
        val change = adaptive.step(now, p.totalBufferedDuration, health.bandwidth, cost(streams),
            ladder.getOrNull(index + 1)?.let(::cost), p.playbackState == Player.STATE_BUFFERING, active.choice.quality == null)
        if (change == 0) return
        val target = ladder.getOrNull(index + change) ?: return
        val reload = playback.reload() ?: return
        applyVodSource(reload, info, target)
    }

    private fun recoverAudio(): Boolean {
        if (playback.pending != null) return false
        val info = currentPlayInfo ?: return false
        val fallback = StreamSelector.aacFallback(currentStreams ?: return false) ?: return false
        val request = playback.reload(playback.currentChoice.copy(audioId = fallback.audio?.id)) ?: return false
        // Do not let an adaptive video change bring back the failed sound track.
        ladder = ladder.map { it.copy(audio = fallback.audio) }
        Toast.makeText(requireContext(), "当前音轨输出失败，已切换到 AAC", Toast.LENGTH_SHORT).show()
        applyVodSource(request, info, fallback)
        return true
    }

    private fun recoverVod(decode: Boolean): Boolean {
        if (playback.pending != null) return false
        val info = currentPlayInfo ?: return false
        val streams = currentStreams ?: return false
        if (decode) {
            val fallback = StreamSelector.fallback(streams, compatibility) ?: return false
            compatibility = emptyList()
            val reload = playback.reload(SourceChoice(fallback.quality, fallback.audio?.id)) ?: return false
            preferSoftwareVideo = false
            ladder = emptyList()
            Toast.makeText(requireContext(), "解码失败，尝试兼容编码与音轨", Toast.LENGTH_SHORT).show()
            applyVodSource(reload, info, fallback)
            return true
        }
        if (routeIndex >= routes.lastIndex) return false
        val reload = playback.reload() ?: return false
        val failed = routes[routeIndex++]
        val next = routes[routeIndex]
        if (failed.video != next.video) order.failed(failed.video)
        if (failed.audio != next.audio) order.failed(failed.audio)
        applyVodSource(reload, info, streams, true)
        return true
    }

    private fun applyVodSource(request: PlaybackSession.Request, info: PlayInfoModel, streams: VodStreams, retry: Boolean = false) {
        val player = exoPlayer ?: return
        if (!retry) {
            routes = order.routes(info, streams)
            routeIndex = 0
        }
        adaptive.reset(android.os.SystemClock.elapsedRealtime())
        val built = routes.getOrNull(routeIndex)?.let {
            PlayerMediaSourceBuilder.buildVodSource(info, networkManager.currentUA, streams, it, health)
        }
        if (built == null) {
            failPlayback(request, "未找到可用的视频流")
            return
        }
        val switching = request.isReload && request.choice != playback.active?.choice
        // The old source can keep playing or be paused while the new URL is loading.
        val resumeMs = if (request.isReload) {
            pendingSeekTargetMs.takeIf { it >= 0L } ?: player.currentPosition
        } else request.resumeMs
        val shouldPlay = !request.isReload || (if (backgrounded) resumeOnStart else player.playWhenReady)
        val previous = playback.active?.media
        val differentVideo = !request.isReload && previous != null &&
            (previous.aid != request.media.aid || previous.bvid != request.media.bvid || previous.epId != request.media.epId)
        suspendShortcuts()
        if (!request.isReload) {
            if (previous != null && previous.cid != request.media.cid) output.restore()
            prompts?.reset()
            savePosition()
        }
        playback.activate(request) {
            if (!request.isReload && previous != null && previous.cid != request.media.cid &&
                player.playbackState != Player.STATE_ENDED && player.currentPosition >= 1000L
            ) {
                heartbeatReporter.reportProgress(player.currentPosition / 1000L, force = true)
            }
            // Any deferred remote seek belongs to the source that is being replaced.
            handler.removeCallbacks(commitSeekRunnable)
            pendingSeekTargetMs = -1L
            pendingSeekDeltaSec = 0
            seekHudOverlay?.hideAnimated()
            player.setMediaSource(built.mediaSource)
        }
        currentPlayInfo = info
        currentStreams = streams
        if (!request.isReload && currentEpId == 0L && playbackOwner == library.owner) {
            val tags = info.specs()
            if (tags.isNotEmpty()) library.remember("specs", tv.bbll.revive.model.WatchEntry(
                currentAid, currentBvid, currentCid, title = currentTitle,
                cover = currentVideoDetail?.view?.pic.orEmpty(), owner = currentVideoDetail?.view?.owner?.name.orEmpty(),
                specs = tags
            ), 120)
        }
        val quality = VodQualityMenu.shortLabel(info, streams.quality)
        val summary = listOfNotNull(quality, streams.audio?.label).joinToString(" · ")
        val title = VodQualityMenu.title(streams.audio)
        playerView.controller.updateQuality(quality, "$title · $summary")
        playerView.settingView.dismissPage("画质", VodQualityMenu.TITLE, VodQualityMenu.AUDIO_TITLE)
        if (!request.isReload && previous != null) {
            val queued = laterQueue?.firstOrNull()
            if (queued != null && currentAid == queued.aid && currentEpId == 0L) {
                laterQueue = laterQueue?.drop(1)
            }
        }
        if (differentVideo) {
            relatedController?.reset()
            if (currentEpId == 0L) relatedController?.preload()
            currentUpName = ""
            currentUpMid = ""
            currentUpFace = ""
            currentStaff = emptyList()
            currentViewCount = 0L
            currentPubDate = 0L
            currentWatchingTotal = ""
        }
        if (request.isReload) playback.active?.let(::updateMediaTitle) else bindMediaDetails(request)
        debugText.text = built.debugSummary

        playerView.hideError()
        player.setPlaybackParameters(PlaybackParameters(selectedSpeed))
        danmakuController?.setPlaybackSpeed(selectedSpeed)
        if (resumeMs > 0L) {
            player.seekTo(resumeMs)
            danmakuController?.seekTo(resumeMs)
            if (!request.isReload) Toast.makeText(
                requireContext(),
                "已从上次观看位置 ${FormatUtils.formatDuration(resumeMs / 1000L)} 继续播放",
                Toast.LENGTH_SHORT
            ).show()
        }
        player.prepare()
        if (backgrounded) resumeOnStart = shouldPlay
        player.playWhenReady = !backgrounded && shouldPlay
        if (switching) {
            Toast.makeText(requireContext(), "已切换至 $summary", Toast.LENGTH_SHORT).show()
        }
        if (!request.isReload) bindStreamExtras(info)
    }

    private fun reloadCurrentStreamPreservingPosition(choice: SourceChoice = playback.currentChoice) {
        if (isLive) return
        val reload = playback.reload(choice)
        if (reload != null) {
            loadPlayUrl(reload)
        } else {
            val selection = playback.pending ?: playback.failed ?: return
            requestPlayback(selection.media, selection.resumeMs, choice)
        }
    }

    private fun currentContinuationContext(): ContinuationPlanner.CurrentContext {
        // Repeated presses of Next should advance the selection while the old source is still playing.
        val selection = playback.pending?.media ?: currentMedia
        return ContinuationPlanner.CurrentContext(
            isLive = isLive,
            aid = selection.aid,
            bvid = selection.bvid,
            cid = selection.cid,
            epId = selection.epId,
            seasonId = selection.seasonId,
            pgcDetail = currentPgcDetail,
            videoDetail = currentVideoDetail,
            relatedCards = relatedController?.cards.orEmpty()
        )
    }

    internal var laterQueue: List<tv.bbll.revive.ui.adapter.MediaCardItem>? = null

    private fun planContinuation(): NextUp.Plan? {
        if (library.owner != playbackOwner || currentPlayInfo?.isPreview != false) return null
        laterQueue?.let { queue ->
            val next = queue.firstOrNull() ?: return null
            return NextUp.Plan("稍后观看 · ${next.title}") {
                val mark = library.find(next.aid, next.bvid)
                requestPlayback(PlaybackMedia(next.aid, next.bvid, mark?.cid ?: next.cid, title = next.title),
                    (mark?.resume ?: next.resumeSec).coerceAtLeast(0) * 1000)
            }
        }
        val action = ContinuationPlanner.resolveOnEnded(continuationType, currentContinuationContext())
            ?: return null
        val label = when (action) {
            is ContinuationPlanner.NextAction.OpenRecommended -> "接下来 · ${action.title}"
            is ContinuationPlanner.NextAction.PlayPgcEpisode -> "下一集 · ${action.title}"
            is ContinuationPlanner.NextAction.PlayVideoPage -> "下一集 · ${action.title}"
        }
        return NextUp.Plan(label) { executeContinuationAction(action) }
    }

    private fun playAdjacentEpisode(
        delta: Int,
        silentIfNone: Boolean,
        includePvSections: Boolean = (continuationType == AppPreferences.CONTINUATION_EPISODE_AND_PV)
    ): Boolean {
        val action = ContinuationPlanner.resolveAdjacent(currentContinuationContext(), delta, includePvSections)
        if (action != null) {
            return executeContinuationAction(action)
        }
        if (!silentIfNone) {
            Toast.makeText(requireContext(), if (delta > 0) "已是最后一集" else "已是第一集", Toast.LENGTH_SHORT).show()
        }
        return false
    }

    private fun executeContinuationAction(action: ContinuationPlanner.NextAction): Boolean = when (action) {
        is ContinuationPlanner.NextAction.OpenRecommended -> {
            val act = activity as? MainActivity ?: return false
            Toast.makeText(requireContext(), "即将播放推荐: ${action.title}", Toast.LENGTH_SHORT).show()
            parentFragmentManager.popBackStack()
            act.openVideoPlayer(
                bvid = action.bvid,
                aid = action.aid,
                cid = action.cid,
                title = action.title,
                upName = action.upName,
                bypassDetail = true,
                preferLatestPart = true
            )
            true
        }
        is ContinuationPlanner.NextAction.PlayPgcEpisode -> {
            requestPlayback(
                PlaybackMedia(action.aid, action.bvid, action.cid, action.epId, action.seasonId, action.title),
                (library.find(action.aid, action.bvid, action.epId)?.resume ?: 0L) * 1000L
            )
            true
        }
        is ContinuationPlanner.NextAction.PlayVideoPage -> {
            requestPlayback(PlaybackMedia(action.aid, action.bvid, action.cid, title = action.title),
                (library.find(action.aid, action.bvid, cid = action.cid)?.resume ?: 0L) * 1000L)
            true
        }
    }

    private fun loadDanmaku(cid: Long) {
        val detailMs = (currentVideoDetail?.view?.duration ?: 0L) * 1000L
        val dashMs = (currentPlayInfo?.dash?.duration ?: 0L) * 1000L
        val playerMs = (exoPlayer?.duration ?: 0L).coerceAtLeast(0L)
        val initialDurationMs = maxOf(detailMs, dashMs, playerMs)
        danmakuController?.loadVodDanmaku(cid, currentAid, initialDurationMs)
    }

    private fun selectLiveQuality(qn: Int) {
        explicitLiveQuality = true
        liveQuality = qn
        if (liveRoomId > 0L) loadLiveStream(liveRoomId)
    }

    private fun currentRoom() = channels.find { it.roomId == liveRoomId }
        ?: tv.bbll.revive.ui.adapter.MediaCardItem(currentTitle, "", currentUpName, upMid = currentUpMid,
            kind = tv.bbll.revive.ui.adapter.MediaKind.LIVE, roomId = liveRoomId)

    private fun changeRoom(room: tv.bbll.revive.ui.adapter.MediaCardItem) {
        if (room.roomId <= 0 || view == null) return
        liveRoomId = room.roomId
        initialMedia = PlaybackMedia(title = room.title)
        currentUpName = room.upName
        currentUpMid = room.upMid
        currentUpFace = ""
        availableLiveQualities = emptySet()
        explicitLiveQuality = false
        preferSoftwareVideo = false
        liveQuality = if (android.os.Build.VERSION.SDK_INT <= 22) 150 else 10000
        playerView.controller.textTitle.text = room.title
        playerView.controller.updateQuality("连接中")
        updatePlayerSubtitle()
        updatePlayerMetadata()
        notice(listOf(room.upName, room.title).filter { it.isNotBlank() }.joinToString(" · "))
        loadLiveStream(room.roomId)
    }

    private fun switchChannel(direction: Int) {
        if (channels.size < 2) return roomMenu()
        val index = channels.indexOfFirst { it.roomId == liveRoomId }
        val next = if (index < 0) 0 else (index + direction + channels.size) % channels.size
        changeRoom(channels[next])
    }

    private fun roomMenu() {
        fun choose(key: String) = pickRooms(key) { rooms, room -> channels = rooms; changeRoom(room) }
        actions("直播选台", listOf(
            "正在直播的关注" to { choose("following") },
            "常看置顶" to { choose("pinned") },
            "最近直播" to { choose("recent") },
            "管理当前直播间" to { roomOptions(currentRoom()) },
            "开播提醒" to { reminders() }
        ))
    }

    private fun lineMenu() {
        val lines = liveSources
        if (lines.isEmpty()) return notice("暂无线路")
        val labels = lines.mapIndexed { i, line ->
            "线路 ${i+1}    ${if (line.hls) "HLS" else "FLV"}    ${LiveQualityMenu.label(line.quality)}"
        }
        tv.bbll.revive.ui.dialog.TvDialogs.showOptionList(requireContext(), "直播线路", labels, liveIndex) { i ->
            if (lines !== liveSources || view == null) return@showOptionList
            liveReconnect?.cancel()
            retries = 0
            liveFailed = false
            liveIndex = i
            exoPlayer?.playWhenReady = !backgrounded
            playLiveLine()
            if (!backgrounded) danmakuController?.connectLiveDanmaku(liveRoomId)
        }
    }

    private fun reconnect(message: String) {
        if (liveReconnect?.isActive == true) return
        if (stableSince > 0 && android.os.SystemClock.elapsedRealtime() - stableSince > 60_000) retries = 0
        stableSince = 0
        if (retries >= 3 || backgrounded) return showLiveFailure(message)
        val room = liveRoomId
        val delayMs = 1500L shl retries++
        playerView.showError("正在重新连接直播…  $retries/3")
        liveReconnect = viewLifecycleOwner.lifecycleScope.launch {
            kotlinx.coroutines.delay(delayMs)
            liveReconnect = null
            if (room == liveRoomId && !backgrounded) loadLiveStream(room, automatic = true)
        }
    }

    private fun loadLiveStream(roomId: Long, automatic: Boolean = false) {
        if (!automatic) {
            liveReconnect?.cancel()
            retries = 0
        }
        stableSince = 0
        val shouldPlay = !automatic || exoPlayer?.playWhenReady == true
        playerView.controller.onLiveEdgeRequested()
        liveRequest?.cancel()
        danmakuController?.disconnectLiveDanmaku()
        liveFailed = false
        liveSources = emptyList()
        liveIndex = 0
        // A manual refresh starts playback. A subsequent pause while resolving the URL,
        // or during an automatic CDN switch, must survive the next setMediaSource().
        exoPlayer?.stop()
        if (backgrounded) resumeOnStart = shouldPlay
        exoPlayer?.playWhenReady = shouldPlay && !backgrounded
        playerView.hideError()
        liveRequest = viewLifecycleOwner.lifecycleScope.launch {
            val playback = extApi.resolveLive(roomId, liveQuality, explicitLiveQuality)
            if (playback.sources.isEmpty()) {
                if (playback.retryable) reconnect(playback.message) else showLiveFailure(playback.message)
                return@launch
            }
            if (playback.roomId != roomId) {
                channels = channels.map { if (it.roomId == roomId) it.copy(roomId = playback.roomId) else it }
                    .distinctBy { it.roomId }
            }
            liveRoomId = playback.roomId
            availableLiveQualities = playback.availableQualities
            liveSources = playback.sources
            playLiveLine()
            if (!backgrounded && !liveFailed) danmakuController?.connectLiveDanmaku(liveRoomId)
        }
    }

    private fun playLiveLine() {
        val line = liveSources.getOrNull(liveIndex) ?: return
        val player = exoPlayer ?: return
        recoveringLiveWindow = false
        if (line.quality > 0 && line.quality != liveQuality) {
            liveQuality = line.quality
            if (explicitLiveQuality) {
                Toast.makeText(requireContext(), "所选画质暂不可用，已切换到${LiveQualityMenu.label(liveQuality)}", Toast.LENGTH_SHORT).show()
            }
        }
        playerView.hideError()
        playerView.controller.updateQuality(LiveQualityMenu.label(liveQuality))
        playerView.settingView.dismissPage("画质")
        player.setMediaSource(PlayerMediaSourceBuilder.buildLiveSource(line, networkManager.currentUA, liveRoomId, health))
        player.prepare()
    }

    private fun showLiveFailure(message: String) {
        liveFailed = true
        resumeOnStart = false
        exoPlayer?.pause()
        danmakuController?.disconnectLiveDanmaku()
        playerView.showError("$message，按确认键重试或返回选台")
    }

    fun handleKeyEvent(event: KeyEvent): Boolean = keyDispatcher?.dispatch(event) == true

    private fun retryFailedPlayback(): Boolean {
        if (isLive && liveFailed) {
            loadLiveStream(liveRoomId)
            return true
        }
        if (!isLive && exoPlayer?.playerError != null && playback.active != null && playback.pending == null) {
            reloadCurrentStreamPreservingPosition()
            return true
        }
        val failed = playback.failed ?: return false
        if (playback.active != null && exoPlayer?.playbackState != Player.STATE_ENDED) return false
        requestPlayback(failed.media, failed.resumeMs, failed.choice)
        return true
    }

    private fun triggerSmoothSeek(deltaSec: Int) {
        val player = exoPlayer ?: return
        val dur = player.duration.coerceAtLeast(0L)
        if (dur <= 0L) return
        val base = if (pendingSeekTargetMs >= 0L) pendingSeekTargetMs else player.currentPosition
        val target = (base + deltaSec * 1000L).coerceIn(0L, dur)
        pendingSeekTargetMs = target
        pendingSeekDeltaSec += deltaSec

        val pct = ((target * 10000L) / dur).toInt().coerceIn(0, 10000)
        bottomProgressBar.progress = pct
        seekHudOverlay?.show(deltaSec > 0, pendingSeekDeltaSec, target, dur)

        handler.removeCallbacks(hideSeekHudRunnable)
        handler.removeCallbacks(commitSeekRunnable)
        handler.postDelayed(commitSeekRunnable, 420L)
    }

    private fun savePosition(ended: Boolean = false) {
        val player = exoPlayer ?: return
        val active = playback.active ?: return
        if (isLive || playbackOwner != library.owner || currentPlayInfo?.isPreview == true) return
        val media = active.media
        val done = ended || player.playbackState == Player.STATE_ENDED
        if (!done && (player.currentPosition < 1000L || player.duration <= 0L)) return
        val video = active.videoDetail?.view
        library.record(tv.bbll.revive.model.WatchEntry(
            media.aid, media.bvid, media.cid, media.epId, media.seasonId,
            media.title.ifBlank { video?.title.orEmpty() },
            active.pgcDetail?.cover ?: video?.pic.orEmpty(), currentUpName,
            if (done) -1 else player.currentPosition / 1000, player.duration.coerceAtLeast(0) / 1000,
            System.currentTimeMillis() / 1000, mid = currentUpMid
        ))
    }

    override fun onPause() {
        suspendShortcuts()
        super.onPause()
    }

    override fun onStop() {
        output.restore()
        handler.removeCallbacks(bottomBarTicker)
        handler.removeCallbacks(heartbeatTicker)
        handler.removeCallbacks(commitSeekRunnable)
        if (pendingSeekTargetMs >= 0) commitSeekRunnable.run()
        seekHudOverlay?.discardPreview()
        savePosition()
        backgrounded = true
        resumeOnStart = exoPlayer?.playWhenReady == true
        if (liveReconnect?.isActive == true) {
            liveReconnect?.cancel()
            liveFailed = true
            if (!resumeOnStart) showLiveFailure("直播连接已中断")
        }
        if (isLive) danmakuController?.disconnectLiveDanmaku()
        exoPlayer?.pause()
        super.onStop()
    }

    override fun onStart() {
        super.onStart()
        backgrounded = false
        handler.post(bottomBarTicker)
        if (!isLive) handler.postDelayed(heartbeatTicker, 15_000L)
        if (resumeOnStart) {
            resumeOnStart = false
            if (isLive) loadLiveStream(liveRoomId) else exoPlayer?.play()
        } else if (isLive && liveSources.isNotEmpty() && !liveFailed) {
            danmakuController?.connectLiveDanmaku(liveRoomId)
        }
    }

    override fun onDestroyView() {
        savePosition()
        suspendShortcuts()
        view?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnWindowFocusChangeListener(windowFocusListener)
        output.restore()
        playerView.player = null
        super.onDestroyView()
        liveRequest?.cancel()
        liveRequest = null
        liveSources = emptyList()
        castStateController.markStopped()
        handler.removeCallbacksAndMessages(null)
        exoPlayer?.let {
            if (!isLive && it.currentPosition >= 1000L) {
                heartbeatReporter.reportProgress(it.currentPosition / 1000L, force = true)
            }
            it.release()
        }
        playback.clear()
        currentPlayInfo = null
        currentStreams = null
        ladder = emptyList()
        routes = emptyList()
        compatibility = emptyList()
        exoPlayer = null
        resumeOnStart = false
        danmakuController?.release()
        danmakuController = null
        settingsMenuController = null
        highEnergyBarController?.release()
        highEnergyBarController = null
        prompts = null
        subtitleController?.release()
        subtitleController = null
        commentsController?.release()
        commentsController = null
        relatedController = null
        keyDispatcher = null
        seekHudOverlay?.release()
        seekHudOverlay = null
        metadataController = null
    }

    companion object {
        private const val ARG_BVID = "bvid"
        private const val ARG_AID = "aid"
        private const val ARG_CID = "cid"
        private const val ARG_EP_ID = "ep_id"
        private const val ARG_SEASON_ID = "season_id"
        private const val ARG_TITLE = "title"
        private const val ARG_UP_NAME = "up_name"
        private const val ARG_UP_MID = "up_mid"
        private const val ARG_RESUME_SEC = "resume_sec"
        private const val ARG_IS_LIVE = "is_live"
        private const val ARG_LIVE_ROOM_ID = "live_room_id"

        fun forVideo(video: VideoModel): VideoPlayerFragment = VideoPlayerFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_BVID, video.bvid)
                putLong(ARG_AID, video.aid)
                putLong(ARG_CID, video.cid)
                putString(ARG_TITLE, video.title)
                putString(ARG_UP_NAME, video.owner?.name.orEmpty())
            }
        }

        fun forVideo(
            bvid: String,
            aid: Long = 0L,
            cid: Long = 0L,
            title: String = "",
            upName: String = "",
            resumeSec: Long = 0L
        ): VideoPlayerFragment =
            VideoPlayerFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_BVID, bvid)
                    putLong(ARG_AID, aid)
                    putLong(ARG_CID, cid)
                    putString(ARG_TITLE, title)
                    putString(ARG_UP_NAME, upName)
                    putLong(ARG_RESUME_SEC, resumeSec)
                }
            }

        fun forPgc(
            epId: Long,
            seasonId: Long = 0L,
            cid: Long = 0L,
            aid: Long = 0L,
            title: String = "",
            resumeSec: Long = 0L
        ): VideoPlayerFragment = VideoPlayerFragment().apply {
            arguments = Bundle().apply {
                putLong(ARG_EP_ID, epId)
                putLong(ARG_SEASON_ID, seasonId)
                putLong(ARG_CID, cid)
                putLong(ARG_AID, aid)
                putString(ARG_TITLE, title)
                putLong(ARG_RESUME_SEC, resumeSec)
            }
        }

        fun forLive(roomId: Long, title: String, upName: String = "", upMid: String = ""): VideoPlayerFragment = VideoPlayerFragment().apply {
            arguments = Bundle().apply {
                putBoolean(ARG_IS_LIVE, true)
                putLong(ARG_LIVE_ROOM_ID, roomId)
                putString(ARG_TITLE, title)
                putString(ARG_UP_NAME, upName)
                putString(ARG_UP_MID, upMid)
            }
        }
    }
}
