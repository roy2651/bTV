package tv.bbll.revive.cast

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.util.LanNetworkUtils
import java.lang.ref.WeakReference
import java.util.UUID

class CastManager(
    private val context: Context,
    private val appPrefs: AppPreferences
) {

    companion object {
        const val PREF_CAST_ENABLED = AppPreferences.KEY_CAST_ENABLED
        const val PREF_CAST_NAME = AppPreferences.KEY_CAST_NAME
        const val PREF_CAST_UUID = AppPreferences.KEY_CAST_UUID
        private const val DEFAULT_PORT = 38589
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var bridgeRef: WeakReference<CastPlayerBridge>? = null

    private val commandDispatcher = CastCommandDispatcher(
        bridgeProvider = { bridgeRef?.get() },
        dispatchOnMain = { block -> mainHandler.post(block) },
        getVolumePercent = ::getSystemVolumePercent,
        setVolumePercent = ::setSystemVolumePercent
    )

    private val debugConsoleHtml: String by lazy {
        runCatching {
            context.resources.openRawResource(R.raw.debug_console).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("<html><body>bTV Debug</body></html>")
    }

    private var tcpServer: CastTcpServer? = null
    private var ssdpServer: SsdpServer? = null

    @Volatile
    private var running: Boolean = false

    @Volatile
    private var currentIp: String = ""

    fun attachBridge(bridge: CastPlayerBridge) {
        bridgeRef = WeakReference(bridge)
    }

    fun detachBridge(bridge: CastPlayerBridge) {
        if (bridgeRef?.get() === bridge) {
            bridgeRef = null
        }
    }

    fun isEnabled(): Boolean = appPrefs.castEnabled

    fun setEnabled(enabled: Boolean) {
        appPrefs.castEnabled = enabled
        if (enabled) start() else stop()
    }

    fun getDeviceName(): String {
        val saved = appPrefs.castDeviceName.trim()
        return saved.ifEmpty { "bTV" }
    }

    fun setDeviceName(name: String) {
        appPrefs.castDeviceName = name.trim()
        CastDebugLog.deviceName = getDeviceName()
        if (running) {
            restart()
        }
    }

    fun getDeviceUuid(): String {
        var uuid = appPrefs.castDeviceUuid.trim()
        if (uuid.isEmpty()) {
            uuid = UUID.randomUUID().toString()
            appPrefs.castDeviceUuid = uuid
        }
        return uuid
    }

    @Synchronized
    fun startIfEnabled() {
        if (isEnabled()) {
            start()
        }
    }

    @Synchronized
    fun start() {
        if (running) return
        val ip = resolveLanIpv4()
        currentIp = ip
        val uuid = getDeviceUuid()
        val name = getDeviceName()

        CastDebugLog.deviceName = name
        CastDebugLog.deviceUuid = uuid
        CastDebugLog.listenIp = ip

        if (ip.isEmpty()) {
            running = false
            CastDebugLog.isRunning = false
            CastDebugLog.log("ERR", "未检测到局域网 IPv4 地址，投屏服务未启动")
            return
        }

        val tcp = CastTcpServer(
            scope = scope,
            preferredPort = DEFAULT_PORT,
            hostIpProvider = { currentIp.ifEmpty { resolveLanIpv4().also { currentIp = it } } },
            friendlyNameProvider = { getDeviceName() },
            uuidProvider = { getDeviceUuid() },
            debugHtmlProvider = { debugConsoleHtml },
            onNvaCommand = commandDispatcher::handleNvaCommand,
            onSoapAction = commandDispatcher::handleSoapAction
        )
        val port = try {
            tcp.start()
        } catch (e: Exception) {
            running = false
            CastDebugLog.isRunning = false
            CastDebugLog.log("ERR", "TCP 服务启动失败: ${e.message}")
            return
        }
        tcpServer = tcp

        val ssdp = SsdpServer(
            context = context,
            scope = scope,
            hostIpProvider = { currentIp.ifEmpty { resolveLanIpv4().also { currentIp = it } } },
            portProvider = { tcp.boundPort },
            uuidProvider = { getDeviceUuid() }
        )
        ssdp.start()
        ssdpServer = ssdp

        running = true
        CastDebugLog.isRunning = true
        CastDebugLog.log("CAST", "哔哩必连已启动: \"$name\" @ http://$ip:$port (调试页: http://$ip:$port/debug)")
    }

    @Synchronized
    fun stop() {
        ssdpServer?.stop()
        ssdpServer = null
        tcpServer?.stop()
        tcpServer = null
        if (running) {
            running = false
            CastDebugLog.isRunning = false
            CastDebugLog.log("CAST", "哔哩必连服务已停止")
        }
    }

    @Synchronized
    fun restart() {
        stop()
        start()
    }

    private fun getSystemVolumePercent(): Int {
        return runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            ((cur * 100f) / max).toInt().coerceIn(0, 100)
        }.getOrDefault(50)
    }

    private fun setSystemVolumePercent(percent: Int) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val target = ((percent.coerceIn(0, 100) / 100f) * max).toInt().coerceIn(0, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }

    fun resolveLanIpv4(): String = LanNetworkUtils.resolveLanIpv4()
}
