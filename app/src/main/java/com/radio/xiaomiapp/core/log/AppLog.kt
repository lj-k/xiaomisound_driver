package com.radio.xiaomiapp.core.log

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 统一日志组件：内存环形缓冲 + 文件滚动留存 + 导出
 * 版本：0.3.3
 */
object AppLog {

    private const val MAX_MEMORY_LINES = 2000
    /** 单文件上限 5MB，保留主文件 + 1 个滚动文件，总量约 10MB */
    private const val MAX_FILE_BYTES = 5 * 1024 * 1024L
    private const val FILE_NAME = "xiaomiradio.log"
    private const val ROLL_FILE_NAME = "xiaomiradio.1.log"

    private val buffer = ArrayDeque<String>(MAX_MEMORY_LINES)
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault())
    private val lock = Any()

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val dir = File(context.filesDir, "logs").apply { mkdirs() }
            logFile = File(dir, FILE_NAME)
            // 重启后恢复历史日志到内存缓冲，避免日志页“看起来是空的”
            runCatching {
                logFile?.takeIf { it.exists() }?.readLines()?.takeLast(500)?.forEach { buffer.addLast(it) }
            }
            initialized = true
            installCrashHandler(context)
            i("AppLog", "日志系统初始化完成，目录=${dir.absolutePath}")
        }
    }

    fun d(tag: String, message: String) = write("D", tag, message, null)

    fun i(tag: String, message: String) = write("I", tag, message, null)

    fun w(tag: String, message: String, tr: Throwable? = null) = write("W", tag, message, tr)

    fun e(tag: String, message: String, tr: Throwable? = null) = write("E", tag, message, tr)

    /** 读取最近的日志行（供日志页面展示） */
    fun recent(): List<String> = synchronized(lock) { buffer.toList() }

    /** 清空内存与文件日志 */
    fun clear() {
        synchronized(lock) {
            buffer.clear()
            runCatching {
                logFile?.delete()
                File(logFile?.parentFile, ROLL_FILE_NAME).delete()
                // 兼容旧版本的 1..3 滚动文件命名
                for (i in 1..3) File(logFile?.parentFile, "xiaomiradio.$i.log").delete()
                logFile?.parentFile?.listFiles()
                    ?.filter { it.name.startsWith("crash-") }
                    ?.forEach { it.delete() }
            }
        }
    }

    /** 导出日志文件，返回可分享的文件 */
    fun export(context: Context): File {
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        val out = File(dir, "xiaomiradio-log-${System.currentTimeMillis()}.txt")
        synchronized(lock) {
            val logDir = logFile?.parentFile
            // 优先导出磁盘日志（滚动文件在前，主文件在后），文件缺失时回退内存缓冲
            val fileLines = runCatching {
                val rolled = File(logDir, ROLL_FILE_NAME).takeIf { it.exists() }?.readLines().orEmpty()
                val main = logFile?.takeIf { it.exists() }?.readLines().orEmpty()
                rolled + main
            }.getOrDefault(emptyList())
            val text = buildString {
                appendLine("XiaomiRadio 日志导出")
                appendLine("时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
                appendLine("版本：${appVersion(context)}")
                appendLine("设备：${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} / Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
                appendLine("----------------------------------------")
                if (fileLines.isNotEmpty()) {
                    fileLines.forEach { appendLine(it) }
                } else {
                    buffer.forEach { appendLine(it) }
                }
                // 附带崩溃文件，便于离线定位闪退
                val crashes = logDir?.listFiles()
                    ?.filter { it.name.startsWith("crash-") }
                    ?.sortedByDescending { it.name }
                    ?.take(5)
                    .orEmpty()
                if (crashes.isNotEmpty()) {
                    appendLine()
                    appendLine("==== 崩溃记录 ====")
                    crashes.forEach { crash ->
                        appendLine("--- ${crash.name} ---")
                        runCatching { appendLine(crash.readText()) }
                    }
                }
            }
            out.writeText(text)
        }
        return out
    }

    private fun appVersion(context: Context): String = runCatching {
        val pm = context.packageManager
        val info = pm.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${info.longVersionCode})"
    }.getOrDefault("unknown")

    private val sensitivePattern = Regex(
        "(?i)(key|token|sign|password|authorization|cookie)=([^&\\s,;]+)"
    )

    private fun redact(text: String): String =
        text.replace(sensitivePattern, "${'$'}1=***")

    private fun write(level: String, tag: String, message: String, tr: Throwable?) {
        val safeMessage = redact(message)
        val line = buildString {
            append(timeFormat.format(Date()))
            append(' ')
            append(level)
            append('/')
            append(tag)
            append(": ")
            append(safeMessage)
            if (tr != null) {
                append('\n')
                append(redact(tr.stackTraceToString()))
            }
        }

        when (level) {
            "E" -> Log.e(tag, safeMessage, tr)
            "W" -> Log.w(tag, safeMessage, tr)
            "D" -> Log.d(tag, safeMessage)
            else -> Log.i(tag, safeMessage)
        }

        synchronized(lock) {
            if (buffer.size >= MAX_MEMORY_LINES) buffer.removeFirst()
            buffer.addLast(line)
            appendToFile(line)
        }
    }

    private fun appendToFile(line: String) {
        val file = logFile ?: return
        runCatching {
            if (file.length() > MAX_FILE_BYTES) {
                // 只保留主文件 + 1 个滚动文件（约 10MB 上限）：丢弃最旧滚动文件，主文件滚为 1
                val rolled = File(file.parentFile, ROLL_FILE_NAME)
                rolled.delete()
                file.renameTo(rolled)
                file.createNewFile()
            }
            file.appendText(line + "\n")
        }
    }

    private fun installCrashHandler(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                e("Crash", "线程 ${thread.name} 崩溃：${throwable.message}", throwable)
                val dir = File(context.filesDir, "logs").apply { mkdirs() }
                File(dir, "crash-${System.currentTimeMillis()}.txt").writeText(sw.toString())
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
