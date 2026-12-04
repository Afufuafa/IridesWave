package com.irideswave.engine

import android.content.Context
import com.irideswave.model.DiscoveredClapPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/**
 * Manages Native Android ARM64 / x86_64 CLAP v1.2 Plugins:
 *  - Auto-discovers the bundled native CLAP plugin pack (`libirides_clap_pack.so`) shipped inside nativeLibraryDir.
 *  - Scans user-imported `.clap` / `.so` files stored in `filesDir/clap_plugins`.
 *  - Also scans any third-party native `.clap` libraries packaged as `libclap_*.so` in nativeLibraryDir.
 *
 * Implements discovery over the open CLAP v1.2 C ABI specification (free-audio/clap, MIT License).
 */
class ClapHostManager(
    private val context: Context,
    private val scanFileNative: (String) -> Array<String>
) {
    private val userClapDir: File by lazy {
        File(context.applicationContext.filesDir, "clap_plugins").apply { mkdirs() }
    }

    suspend fun scanInstalledClapPlugins(): List<DiscoveredClapPlugin> = withContext(Dispatchers.IO) {
        val result = mutableListOf<DiscoveredClapPlugin>()
        val seenIds = mutableSetOf<String>()

        fun scanCandidate(file: File, isBundled: Boolean) {
            if (!file.exists() || !file.isFile) return
            val rows = runCatching { scanFileNative(file.absolutePath) }.getOrNull() ?: return
            for (row in rows) {
                val cols = row.split('\t')
                if (cols.size < 5) continue
                val id = cols[0].trim()
                if (id.isEmpty() || id in seenIds) continue
                seenIds.add(id)
                result.add(
                    DiscoveredClapPlugin(
                        pluginId = id,
                        filePath = file.absolutePath,
                        displayName = cols[1].trim().ifEmpty { id },
                        vendor = cols[2].trim().ifEmpty { "CLAP" },
                        version = cols[3].trim().ifEmpty { "1.0" },
                        isInstrument = cols[4].trim() == "1",
                        isBundled = isBundled
                    )
                )
            }
        }

        // 1. Bundled native ARM64/x86_64 CLAP plugins in APK nativeLibraryDir
        val nativeDir = context.applicationInfo?.nativeLibraryDir?.let { File(it) }
        if (nativeDir != null && nativeDir.exists()) {
            val bundledPack = File(nativeDir, "libirides_clap_pack.so")
            if (bundledPack.exists()) {
                scanCandidate(bundledPack, isBundled = true)
            }
            nativeDir.listFiles()?.forEach { f ->
                val lower = f.name.lowercase()
                if (f.name != "libirides_clap_pack.so" &&
                    (lower.endsWith(".clap") || (lower.startsWith("libclap_") && lower.endsWith(".so")))
                ) {
                    scanCandidate(f, isBundled = true)
                }
            }
        }

        // 2. User-imported external ARM64 CLAP plugins in filesDir/clap_plugins
        userClapDir.listFiles()?.sortedBy { it.name.lowercase() }?.forEach { f ->
            val lower = f.name.lowercase()
            if (lower.endsWith(".clap") || lower.endsWith(".so")) {
                scanCandidate(f, isBundled = false)
            }
        }

        result.sortedWith(compareByDescending<DiscoveredClapPlugin> { it.isInstrument }.thenBy { it.displayName.lowercase() })
    }

    suspend fun importClapFile(inputStream: InputStream, originalFileName: String): Pair<File, List<DiscoveredClapPlugin>>? =
        withContext(Dispatchers.IO) {
            val cleanBase = originalFileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "plugin.clap" }
            val finalName = if (cleanBase.endsWith(".clap", ignoreCase = true) || cleanBase.endsWith(".so", ignoreCase = true)) {
                cleanBase
            } else {
                "$cleanBase.clap"
            }
            val dst = File(userClapDir, finalName)
            dst.outputStream().use { out -> inputStream.copyTo(out, bufferSize = 32768) }
            dst.setReadable(true, false)
            dst.setExecutable(true, false)

            val scanned = runCatching { scanFileNative(dst.absolutePath) }.getOrNull().orEmpty().mapNotNull { row ->
                val cols = row.split('\t')
                if (cols.size < 5) null else DiscoveredClapPlugin(
                    pluginId = cols[0].trim(),
                    filePath = dst.absolutePath,
                    displayName = cols[1].trim().ifEmpty { cols[0].trim() },
                    vendor = cols[2].trim().ifEmpty { "CLAP" },
                    version = cols[3].trim().ifEmpty { "1.0" },
                    isInstrument = cols[4].trim() == "1",
                    isBundled = false
                )
            }
            if (scanned.isEmpty()) {
                runCatching { dst.delete() }
                null
            } else {
                dst to scanned
            }
        }

    fun deleteUserClapPlugin(filePath: String): Boolean {
        val f = File(filePath)
        return f.parentFile?.absolutePath == userClapDir.absolutePath && f.delete()
    }
}
