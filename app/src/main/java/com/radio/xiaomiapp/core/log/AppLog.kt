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
 * 版本：0.1.0
 */
object AppLog {

    private const val MAX_MEMORY_LINES = 2000
    private const val MAX_FILE_BYTES = 1024 * 1024L
    private const val FILE_NAME = "xiaomiradio.log"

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
                for (i in 1..3) File(logFile?.parentFile, "xiaomiradio.$i.log").delete()
            }
        }
    }

    /** 导出日志文件，返回可分享的文件 */
    fun export(context: Context): File {
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        val out = File(dir, "xiaomiradio-log-${System.currentTimeMillis()}.txt")
        synchronized(lock) {
            val text = buildString {
                appendLine("XiaomiRadio 日志导出")
                appendLine("时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
                appendLine("版本：${appVersion(context)}")
                appendLine("设备：${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} / Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
                appendLine("----------------------------------------")
                buffer.forEach { appendLine(it) }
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
                // 滚动保留 4 个文件，总上限约 5MB
                File(file.parentFile, "xiaomiradio.3.log").delete()
                for (i in 2 downTo 1) {
                    val src = File(file.parentFile, if (i == 1) FILE_NAME else "xiaomiradio.$i.log")
                    val dst = File(file.parentFile, "xiaomiradio.${i + 1}.log")
                    if (src.exists()) src.renameTo(dst)
                }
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
