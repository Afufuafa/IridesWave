package com.irideswave.app.storage

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.irideswave.app.BuildConfig
import com.irideswave.engine.IridesAudioEngine
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent on-device Diagnostic & Crash Logger for IridesWave:
 *  - Installs a global Thread.UncaughtExceptionHandler with synchronous fsync() so fatal JVM
 *    crashes are flushed reliably before process termination.
 *  - Installs an async-signal-safe native POSIX signal handler (SIGSEGV/SIGABRT/SIGBUS/SIGFPE/SIGILL)
 *    and imports native crash markers on next launch.
 *  - On Android 11+ (API 30+), harvests ActivityManager.getHistoricalProcessExitReasons() on startup
 *    to capture native crashes, ANRs, and LMK/OOM kills that bypassed Java exception handlers.
 *  - Records Irides Assistant API errors, HTTP failures, and malformed LLM outputs.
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
            val nativeMarker = File(dir, "native_crash.log")

            // Import any native crash marker left by previous run before arming handler
            if (nativeMarker.isFile && nativeMarker.length() > 0L) {
                val content = runCatching { nativeMarker.readText(Charsets.UTF_8).trim() }.getOrDefault("")
                if (content.isNotEmpty()) {
                    appendEntryLocked(
                        level = "NATIVE_CRASH",
                        tag = "POSIXSignal",
                        body = buildString {
                            appendLine("App: IridesWave v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
                            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                            append(content)
                        },
                        forceSync = true
                    )
                }
                runCatching { nativeMarker.delete() }
            }

            // Harvest Android 11+ Historical Process Exit Reasons (native crash, ANR, LMK/OOM)
            harvestHistoricalExitReasonsLocked(appContext, dir)

            // Arm async-signal-safe native crash signal handler
            IridesAudioEngine.installNativeCrashHandler(nativeMarker.absolutePath)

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

    private fun harvestHistoricalExitReasonsLocked(appContext: Context, logDir: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val tsFile = File(logDir, "last_exit_ts.txt")
            val lastSeenTs = if (tsFile.isFile) {
                tsFile.readText(Charsets.UTF_8).trim().toLongOrNull() ?: 0L
            } else 0L
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            val reasons = am.getHistoricalProcessExitReasons(appContext.packageName, 0, 5)
            var maxTs = lastSeenTs
            for (info in reasons.sortedBy { it.timestamp }) {
                if (info.timestamp <= lastSeenTs) continue
                if (info.timestamp > maxTs) maxTs = info.timestamp
                val interesting = info.reason == ApplicationExitInfo.REASON_CRASH ||
                    info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
                    info.reason == ApplicationExitInfo.REASON_ANR ||
                    info.reason == ApplicationExitInfo.REASON_LOW_MEMORY ||
                    info.reason == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE
                if (!interesting) continue
                val reasonLabel = when (info.reason) {
                    ApplicationExitInfo.REASON_CRASH -> "CRASH"
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
                    ApplicationExitInfo.REASON_ANR -> "ANR"
                    ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
                    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE"
                    else -> "EXIT_${info.reason}"
                }
                val whenStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(info.timestamp))
                val traceSnippet = runCatching {
                    info.traceInputStream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                        reader.readText().take(2400)
                    }
                }.getOrNull()
                appendEntryLocked(
                    level = "EXIT_$reasonLabel",
                    tag = "ProcessExitInfo",
                    body = buildString {
                        appendLine("ExitTime: $whenStr | Status=${info.status} | Importance=${info.importance}")
                        appendLine("PSS=${info.pss / 1024}MB | RSS=${info.rss / 1024}MB")
                        if (!info.description.isNullOrBlank()) appendLine("Desc: ${info.description}")
                        if (!traceSnippet.isNullOrBlank()) append(traceSnippet.trim())
                    },
                    forceSync = false
                )
            }
            if (maxTs > lastSeenTs) {
                tsFile.writeText(maxTs.toString(), Charsets.UTF_8)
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
            },
            forceSync = true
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

    private fun appendEntry(level: String, tag: String, body: String, forceSync: Boolean = false) {
        synchronized(lock) {
            appendEntryLocked(level, tag, body, forceSync)
        }
    }

    private fun appendEntryLocked(level: String, tag: String, body: String, forceSync: Boolean) {
        val f = logFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            if (f.exists() && f.length() > MAX_LOG_BYTES) {
                val tail = f.readText(Charsets.UTF_8).takeLast((MAX_LOG_BYTES / 2).toInt())
                f.writeText(tail, Charsets.UTF_8)
            }
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            val entry = "[$ts] [$level] [$tag]\n${body.trim()}\n----------------------------------------\n"
            FileOutputStream(f, true).use { fos ->
                fos.write(entry.toByteArray(Charsets.UTF_8))
                fos.flush()
                if (forceSync) {
                    runCatching { fos.fd.sync() }
                }
            }
        }
    }
}
