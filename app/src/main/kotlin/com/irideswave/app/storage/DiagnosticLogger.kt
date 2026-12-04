package com.irideswave.app.storage

import android.content.Context
import android.os.Build
import com.irideswave.app.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent on-device Diagnostic & Crash Logger for IridesWave:
 *  - Installs a global Thread.UncaughtExceptionHandler so fatal crashes are recorded
 *    with full stack trace, app version, OS/device info, and heap telemetry before exit.
 *  - Records Irides Assistant API errors, HTTP failures, and malformed LLM outputs
 *    so bugs can be copied or shared as a .log file from Settings → About.
 */
object DiagnosticLogger {
    private const val MAX_LOG_BYTES = 262_144L // 256 KB rolling cap
    private val lock = Any()
    @Volatile
    private var logFile: File? = null
    @Volatile
    private var installed = false

    fun install(appContext: Context) {
        synchronized(lock) {
            val dir = File(appContext.filesDir, "logs").apply { mkdirs() }
            logFile = File(dir, "diagnostics.log")
            if (installed) return
            installed = true
            val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    logCrash(thread.name, throwable)
                } catch (_: Throwable) {
                    // Never mask original crash
                } finally {
                    prevHandler?.uncaughtException(thread, throwable)
                }
            }
        }
    }

    fun getLogFile(): File? = logFile

    fun logCrash(threadName: String, throwable: Throwable) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val maxMb = rt.maxMemory() / (1024 * 1024)
        appendEntry(
            level = "CRASH",
            tag = "Thread:$threadName",
            body = buildString {
                appendLine("App: IridesWave v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine("Heap: ${usedMb}MB / ${maxMb}MB")
                append(sw.toString().trim())
            }
        )
    }

    fun logAiError(
        providerName: String,
        modelId: String,
        protocol: String,
        errorMessage: String,
        rawSnippet: String? = null
    ) {
        appendEntry(
            level = "AI_ERR",
            tag = "$providerName/$modelId [$protocol]",
            body = buildString {
                appendLine("Error: $errorMessage")
                if (!rawSnippet.isNullOrBlank()) {
                    append("Raw: ").append(rawSnippet.take(900))
                }
            }
        )
    }

    fun logAiParseFallback(
        providerName: String,
        modelId: String,
        rawText: String
    ) {
        appendEntry(
            level = "AI_PARSE",
            tag = "$providerName/$modelId",
            body = "Non-JSON or unparsed response (len=${rawText.length}): ${rawText.take(900)}"
        )
    }

    fun logRuntimeError(tag: String, message: String, throwable: Throwable? = null) {
        val detail = if (throwable != null) {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            "$message\n${sw.toString().take(1200)}"
        } else {
            message
        }
        appendEntry(level = "ERROR", tag = tag, body = detail)
    }

    fun readRecentLogs(maxChars: Int = 24_000): String = synchronized(lock) {
        val f = logFile ?: return ""
        if (!f.exists()) return ""
        return runCatching {
            val text = f.readText(Charsets.UTF_8)
            if (text.length <= maxChars) text else "…(truncated)…\n" + text.takeLast(maxChars)
        }.getOrDefault("")
    }

    fun clearLogs(): Unit = synchronized(lock) {
        val f = logFile ?: return
        runCatching { f.writeText("", Charsets.UTF_8) }
    }

    private fun appendEntry(level: String, tag: String, body: String) {
        synchronized(lock) {
            val f = logFile ?: return
            runCatching {
                f.parentFile?.mkdirs()
                if (f.exists() && f.length() > MAX_LOG_BYTES) {
                    val tail = f.readText(Charsets.UTF_8).takeLast((MAX_LOG_BYTES / 2).toInt())
                    f.writeText(tail, Charsets.UTF_8)
                }
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                val entry = "[$ts] [$level] [$tag]\n${body.trim()}\n----------------------------------------\n"
                f.appendText(entry, Charsets.UTF_8)
            }
        }
    }
}
