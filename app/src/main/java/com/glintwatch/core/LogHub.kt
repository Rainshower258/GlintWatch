package com.glintwatch.core

import android.content.Context
import android.util.Log
import com.glintwatch.R
import com.glintwatch.i18n.msg
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class LogLevel(val tag: String) {
    INFO("I"),
    WARN("W"),
    ERROR("E"),
}

data class LogEntry(
    val ts: Long,
    val time: String,
    val level: LogLevel,
    val module: String,
    val message: String,
) {
    fun formatLine(): String = "[$time] [${level.tag}] [$module] $message"
}

data class LogSessionInfo(
    val fileName: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val active: Boolean,
)

/** 每个会话写入私有日志目录，按文件大小滚动，按修改时间淘汰。 */
class LogHub(
    private val dir: File,
    private val maxFileBytes: Long = MAX_FILE_BYTES,
    private val maxTotalBytes: Long = MAX_TOTAL_BYTES,
    private val mirrorToLogcat: Boolean = true,
) {
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "gw-log-io").apply { isDaemon = true }
    }
    private val memLock = Any()
    private val recent = ArrayDeque<LogEntry>(MEMORY_LIMIT + 16)

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val _sessions = MutableStateFlow<List<LogSessionInfo>>(emptyList())
    val sessions: StateFlow<List<LogSessionInfo>> = _sessions.asStateFlow()

    private var partIndex = 0
    @Volatile
    private var activeFile: File = createSessionFile(0)

    init {
        io.execute {
            runCatching {
                dir.mkdirs()
                if (!activeFile.exists()) activeFile.createNewFile()
                enforceQuotaLocked()
                refreshSessionsLocked()
            }
        }
    }

    fun i(module: String, message: String) = append(LogLevel.INFO, module, message)
    fun w(module: String, message: String) = append(LogLevel.WARN, module, message)
    fun e(module: String, message: String, t: Throwable? = null) {
        val full = if (t == null) message else "$message | ${t.javaClass.simpleName}: ${t.message ?: ""}"
        append(LogLevel.ERROR, module, full)
    }

    /** 崩溃钩子专用：有限等待 flush 落盘，防止进程退出前丢最后一条崩溃日志 */
    fun flushCrash(threadName: String, t: Throwable) {
        val stack = t.stackTraceToString().lines().take(12).joinToString(" <- ") { it.trim() }
        append(LogLevel.ERROR, "crash", msg(R.string.log_uncaught_exception_on_thread, threadName, stack))
        runCatching {
            io.submit { }.get(400, TimeUnit.MILLISECONDS)
        }
    }

    fun recentFor(module: String, limit: Int = 60): List<String> = synchronized(memLock) {
        recent.asSequence()
            .filter { it.module == module }
            .take(limit)
            .map { "[${it.time}] ${it.message}" }
            .toList()
    }

    fun readSession(fileName: String, sanitize: Boolean = true): String {
        val safe = File(dir, File(fileName).name)
        if (!safe.exists() || !safe.isFile) return ""
        return if (sanitize) redactedLog(safe) else safe.readText(Charsets.UTF_8)
    }

    fun exportAllText(sanitize: Boolean = true): String {
        flushSync()
        val files = dir.listFiles { file -> file.isFile && file.extension == "log" }.orEmpty()
            .sortedBy { it.lastModified() }
        return buildString {
            files.forEachIndexed { index, file ->
                val title = if (sanitize) msg(R.string.log_session, index + 1) else file.name
                appendLine("=== $title ===")
                if (sanitize) {
                    append(redactedLog(file))
                } else {
                    append(file.readText(Charsets.UTF_8))
                    if (last() != '\n') appendLine()
                }
            }
        }
    }

    // 旧日志只有预格式化的文本。仅保留已知结构，设备名、响应和异常正文可能包含任意标识。
    private fun redactedLog(file: File): String = buildString {
        // 历史版本只用 LF 分隔记录，正文可能保留 CR；按 LF 切分避免把正文误作下一条日志。
        file.readText(Charsets.UTF_8).splitToSequence('\n').forEach { line ->
            val match = LOG_HEADER.find(line)
            if (match != null) {
                val module = match.groupValues[3].takeIf { it in LOG_MODULES } ?: "other"
                appendLine(msg(R.string.log_redacted, match.groupValues[1], match.groupValues[2], module))
            }
        }
    }

    fun writeExportFile(fileName: String, sanitize: Boolean = true): File {
        require(fileName == File(fileName).name && fileName.endsWith(".txt"))
        val outDir = File(dir, "exports").apply { mkdirs() }
        val content = exportAllText(sanitize)
        val out = File.createTempFile(fileName.removeSuffix(".txt").padEnd(3, '-') + "-", ".txt", outDir)
        try {
            out.writeText(content.ifBlank { msg(R.string.log_no_log_entries_n) }, Charsets.UTF_8)
        } catch (error: java.io.IOException) {
            out.delete()
            throw error
        }
        outDir.listFiles()?.filter { it != out }?.sortedByDescending { it.lastModified() }
            ?.drop(4)?.forEach { it.delete() }
        return out
    }

    fun deleteSession(fileName: String) {
        val cleanName = File(fileName).name
        io.execute {
            runCatching {
                val target = File(dir, cleanName)
                if (target.absolutePath == activeFile.absolutePath) {
                    target.writeText("", Charsets.UTF_8)
                    synchronized(memLock) {
                        recent.clear()
                        _entries.value = emptyList()
                    }
                } else {
                    target.delete()
                }
                refreshSessionsLocked()
            }
        }
    }

    fun clearAll() {
        synchronized(memLock) {
            recent.clear()
            _entries.value = emptyList()
        }
        io.execute {
            runCatching {
                dir.listFiles { f -> f.isFile && f.name.endsWith(".log") }?.forEach {
                    if (it.absolutePath == activeFile.absolutePath) {
                        it.writeText("", Charsets.UTF_8)
                    } else {
                        it.delete()
                    }
                }
                File(dir, "exports").listFiles()?.forEach { it.delete() }
                refreshSessionsLocked()
            }
        }
    }

    fun flushSync(timeoutMs: Long = 1000) {
        runCatching { io.submit { }.get(timeoutMs, TimeUnit.MILLISECONDS) }
    }

    fun totalBytes(): Long = _sessions.value.sumOf { it.sizeBytes }

    private fun append(level: LogLevel, module: String, message: String) {
        val now = System.currentTimeMillis()
        val entry = LogEntry(
            ts = now,
            time = formatTime(now),
            level = level,
            module = module,
            message = message.replace('\r', ' ').replace('\n', ' ').trim(),
        )
        if (mirrorToLogcat) {
            runCatching {
                val line = "[$module] ${entry.message}"
                when (level) {
                    LogLevel.INFO -> Log.i(Crash.TAG, line)
                    LogLevel.WARN -> Log.w(Crash.TAG, line)
                    LogLevel.ERROR -> Log.e(Crash.TAG, line)
                }
            }
        }
        synchronized(memLock) {
            recent.addFirst(entry)
            while (recent.size > MEMORY_LIMIT) recent.removeLast()
            _entries.value = recent.toList()
        }
        val line = entry.formatLine() + "\n"
        io.execute {
            runCatching {
                dir.mkdirs()
                if (activeFile.exists() && activeFile.length() + line.toByteArray().size > maxFileBytes) {
                    partIndex++
                    activeFile = createSessionFile(partIndex)
                }
                activeFile.appendText(line, Charsets.UTF_8)
                enforceQuotaLocked()
                refreshSessionsLocked()
            }
        }
    }

    private fun createSessionFile(part: Int): File {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val suffix = if (part == 0) "" else "-p$part"
        return File(dir, "session-$stamp$suffix.log")
    }

    private fun enforceQuotaLocked() {
        val files = (dir.listFiles { f -> f.isFile && f.name.endsWith(".log") } ?: return)
            .sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        if (total <= maxTotalBytes) return
        for (f in files) {
            if (total <= maxTotalBytes) break
            if (f.absolutePath == activeFile.absolutePath) continue
            val sz = f.length()
            if (f.delete()) total -= sz
        }
    }

    private fun refreshSessionsLocked() {
        val list = (dir.listFiles { f -> f.isFile && f.name.endsWith(".log") } ?: emptyArray())
            .sortedByDescending { it.lastModified() }
            .map {
                LogSessionInfo(
                    fileName = it.name,
                    sizeBytes = it.length(),
                    modifiedAt = it.lastModified(),
                    active = it.absolutePath == activeFile.absolutePath,
                )
            }
        _sessions.value = list
    }

    private fun formatTime(ts: Long): String =
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(ts))

    companion object {
        const val MEMORY_LIMIT = 500
        const val MAX_FILE_BYTES = 2L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 20L * 1024 * 1024

        private val LOG_HEADER = Regex("""^\[([0-9]{2}:[0-9]{2}:[0-9]{2}\.[0-9]{3})\] \[([IWE])\] \[([a-z]+)\] """)
        private val LOG_MODULES = Modules.ORDER.toSet() + setOf("sweep", "app", "crash", "rules", "net", "report")

    }
}

/** 全局便捷访问点：在 GlintWatchApp.onCreate 初始化，JVM 单测未初始化时安全降级 */
object AppLog {
    @Volatile
    var hub: LogHub? = null
        private set

    fun init(ctx: Context, mirrorToLogcat: Boolean = false): LogHub {
        hub?.let { return it }
        return synchronized(this) {
            hub ?: LogHub(
                dir = File(ctx.applicationContext.filesDir, "logs"),
                mirrorToLogcat = mirrorToLogcat,
            ).also { hub = it }
        }
    }

    fun i(module: String, msg: String) {
        hub?.i(module, msg)
    }

    fun w(module: String, msg: String) {
        hub?.w(module, msg)
    }

    fun e(module: String, msg: String, t: Throwable? = null) {
        hub?.e(module, msg, t)
    }
}
