package tv.bbll.revive.util

import android.os.Process
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * In-process ring-buffer logger + crash recorder + own-PID logcat reader exposed over the LAN
 * HTTP debug server (`http://<TV_IP>:38589/debug`, `/logs.txt`, `/logs.json`, `/logs/logcat`,
 * `/logs/crash`). Works even on TV ROMs (like XGIMI Android 8.0) that block `adb logcat`.
 */
object AppLog {
    private const val DEFAULT_MAX_ENTRIES = 500
    private const val CRASH_FILE_NAME = "last_crash.log"

    enum class Level(val code: Char, val priority: Int) {
        D('D', 1),
        I('I', 2),
        W('W', 3),
        E('E', 4);

        companion object {
            fun fromString(raw: String?): Level? = when (raw?.trim()?.uppercase(Locale.US)) {
                "D", "DEBUG" -> D
                "I", "INFO" -> I
                "W", "WARN", "WARNING" -> W
                "E", "ERR", "ERROR" -> E
                else -> null
            }
        }
    }

    data class Entry(
        val seq: Long,
        val timeMs: Long,
        val level: Level,
        val tag: String,
        val message: String
    ) {
        fun formatted(): String {
            val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(timeMs))
            return "$ts ${level.code}/$tag: $message"
        }
    }

    private val seqGen = AtomicLong(0L)
    private val entries = ArrayDeque<Entry>(DEFAULT_MAX_ENTRIES)
    @Volatile
    private var maxEntriesLimit: Int = DEFAULT_MAX_ENTRIES
    @Volatile
    private var minRecordLevel: Level = Level.E
    @Volatile
    private var recordHttpEnabled: Boolean = false
    @Volatile
    private var crashFile: File? = null
    @Volatile
    private var crashHandlerInstalled = false

    private val sensitiveParamRegex = Regex(
        """(?i)([?&](?:csrf|bili_jct|sessdata|access_key|access_token|ticket|cookie|qrcode_key|oauthKey|refresh_token)=)[^&]*"""
    )

    fun applyConfig(minLevelCode: String, maxEntries: Int, recordHttp: Boolean) {
        minRecordLevel = Level.fromString(minLevelCode) ?: Level.D
        maxEntriesLimit = maxEntries.coerceIn(200, 10_000)
        recordHttpEnabled = recordHttp
        synchronized(entries) {
            while (entries.size > maxEntriesLimit) {
                entries.removeFirst()
            }
        }
    }

    fun count(): Int = synchronized(entries) { entries.size }

    fun isEnabled(level: Level): Boolean = level.priority >= minRecordLevel.priority

    fun init(cacheDir: File?, versionLabel: String = "") {
        if (cacheDir != null) {
            crashFile = File(cacheDir, CRASH_FILE_NAME)
        }
        installCrashHandler()
        i("App", "bTV started${if (versionLabel.isNotEmpty()) " ($versionLabel)" else ""}")
    }

    private fun installCrashHandler() {
        if (crashHandlerInstalled) return
        synchronized(this) {
            if (crashHandlerInstalled) return
            crashHandlerInstalled = true
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val sw = StringWriter()
                    throwable.printStackTrace(PrintWriter(sw))
                    val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                    val report = "[$ts] Uncaught exception on thread '${thread.name}':\n$sw"
                    e("CRASH", report)
                    crashFile?.let { file ->
                        file.parentFile?.mkdirs()
                        file.writeText(report, Charsets.UTF_8)
                    }
                }
                prev?.uncaughtException(thread, throwable)
            }
        }
    }

    @JvmStatic
    fun d(tag: String, message: String) = append(Level.D, tag, message)

    @JvmStatic
    fun i(tag: String, message: String) = append(Level.I, tag, message)

    @JvmStatic
    fun w(tag: String, message: String) = append(Level.W, tag, message)

    @JvmStatic
    fun e(tag: String, message: String, tr: Throwable? = null) {
        val full = if (tr != null) {
            val sw = StringWriter()
            tr.printStackTrace(PrintWriter(sw))
            "$message\n$sw"
        } else {
            message
        }
        append(Level.E, tag, full)
    }

    @JvmStatic
    fun logHttp(
        method: String,
        rawUrl: String,
        httpCode: Int,
        durationMs: Long,
        errorMsg: String?
    ) {
        if (!recordHttpEnabled) return
        val lower = rawUrl.lowercase(Locale.US)
        val isMediaAsset = lower.contains("hdslb.com/") ||
            lower.contains("bilivideo.com/") ||
            lower.contains("bilivideo.cn/")
        // Skip noisy successful image/video segment fetches; always log API calls and any errors.
        if (isMediaAsset && errorMsg == null && httpCode in 200..399) return

        val safeUrl = sanitizeUrl(rawUrl)
        if (errorMsg != null) {
            w("HTTP", "$method $safeUrl -> ERR (${durationMs}ms): $errorMsg")
        } else if (httpCode >= 400) {
            w("HTTP", "$method $safeUrl -> $httpCode (${durationMs}ms)")
        } else {
            d("HTTP", "$method $safeUrl -> $httpCode (${durationMs}ms)")
        }
    }

    fun sanitizeUrl(rawUrl: String): String =
        sensitiveParamRegex.replace(rawUrl, "$1***")

    private fun append(level: Level, tag: String, message: String) {
        if (level.priority < minRecordLevel.priority) return
        runCatching {
            when (level) {
                Level.D -> Log.d(tag, message)
                Level.I -> Log.i(tag, message)
                Level.W -> Log.w(tag, message)
                Level.E -> Log.e(tag, message)
            }
        }
        val entry = Entry(
            seq = seqGen.incrementAndGet(),
            timeMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message
        )
        synchronized(entries) {
            while (entries.size >= maxEntriesLimit) {
                entries.removeFirst()
            }
            entries.addLast(entry)
        }
    }

    fun snapshot(
        sinceSeq: Long = 0L,
        minLevel: Level? = null,
        query: String = ""
    ): List<Entry> {
        val q = query.trim().lowercase(Locale.US)
        return synchronized(entries) {
            entries.filter { e ->
                e.seq > sinceSeq &&
                    (minLevel == null || e.level.priority >= minLevel.priority) &&
                    (q.isEmpty() ||
                        e.tag.lowercase(Locale.US).contains(q) ||
                        e.message.lowercase(Locale.US).contains(q))
            }
        }
    }

    fun lastSeq(): Long = seqGen.get()

    fun clear() {
        synchronized(entries) {
            entries.clear()
        }
    }

    fun hasLastCrash(): Boolean = crashFile?.exists() == true && (crashFile?.length() ?: 0L) > 0L

    fun readLastCrash(): String {
        val f = crashFile ?: return ""
        if (!f.exists()) return ""
        return runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
    }

    fun clearLastCrash() {
        runCatching { crashFile?.delete() }
    }

    fun captureProcessLogcat(maxLines: Int = 800): String {
        val safeLines = maxLines.coerceIn(50, 2000)
        return runCatching {
            val pid = Process.myPid()
            val proc = ProcessBuilder(
                "logcat", "-d", "-v", "threadtime", "-t", safeLines.toString(), "--pid=$pid"
            ).redirectErrorStream(true).start()
            val sb = StringBuilder()
            val readerThread = Thread {
                runCatching {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).use { br ->
                        sb.append(br.readText())
                    }
                }
            }
            readerThread.start()
            readerThread.join(2500L)
            if (readerThread.isAlive) {
                proc.destroy()
            }
            val out = sb.toString().trim()
            when {
                out.isEmpty() || out.matches(Regex("""^uid=\d+$""")) ->
                    "(当前设备系统 ROM 限制读取 logcat，请直接查看「应用日志」与「崩溃日志」)"
                else -> out
            }
        }.getOrElse { e ->
            "(读取进程 logcat 失败: ${e.javaClass.simpleName}: ${e.message})"
        }
    }
}
