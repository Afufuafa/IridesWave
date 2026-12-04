package com.irideswave.app.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.irideswave.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class RecoverySessionInfo(
    val projectName: String,
    val savedAtMs: Long,
    val sizeBytes: Long
)

/**
 * Local & SAF-mirrored storage for IridesWave `.irides` projects, folders, imported audio assets,
 * cached `.preview.wav` audio previews, Git-style persistent project snapshots, crash recovery
 * snapshots, `.iridespkg` Collect-All ZIP packages, metadata index cache, and studio preferences.
 */
class ProjectStorage(context: Context) {

    private val appContext: Context = context.applicationContext
    private val projectsDir = File(context.filesDir, "projects").apply { mkdirs() }
    private val projectsMediaRoot = File(context.filesDir, "projects_media").apply { mkdirs() }
    private val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
    private val previewDir = File(context.filesDir, "previews").apply { mkdirs() }
    private val recoveryDir = File(context.filesDir, "recovery").apply { mkdirs() }
    private val snapshotsRoot: File by lazy {
        File(appContext.filesDir, "project_snapshots").apply { mkdirs() }
    }
    private val snapshotLock = Any()
    private val indexLock = Any()
    private val settingsFile = File(context.filesDir, "settings.json")
    private val foldersFile = File(context.filesDir, "folders.json")
    private val aiSessionsFile = File(context.filesDir, "ai_sessions.json")
    private val projectIndexFile = File(context.filesDir, "projects_index.json")
    private val sessionLockFile = File(recoveryDir, "session_lock.json")
    private val recoveryPayloadFile = File(recoveryDir, "autosave_recovery.irides")

    fun loadAiSessions(): Map<String, List<SavedAiChatMessage>> {
        if (!aiSessionsFile.exists()) return emptyMap()
        return runCatching {
            ProjectSerializer.decodeAiSessionsMap(aiSessionsFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyMap())
    }

    fun saveAiSessions(sessions: Map<String, List<SavedAiChatMessage>>) {
        runCatching {
            writeTextAtomically(aiSessionsFile, ProjectSerializer.encodeAiSessionsMap(sessions))
        }
    }

    fun instrumentPreviewFileFor(itemId: String): File {
        return File(previewDir, "inst_${sanitizeFileName(itemId)}.wav")
    }

    fun loadSettings(): DawSettingsModel {
        if (!settingsFile.exists()) return DawSettingsModel()
        return runCatching {
            ProjectSerializer.decodeSettings(settingsFile.readText(Charsets.UTF_8))
        }.getOrDefault(DawSettingsModel())
    }

    fun saveSettings(settings: DawSettingsModel) {
        runCatching {
            writeTextAtomically(settingsFile, ProjectSerializer.encodeSettings(settings))
        }
    }

    fun ensureDemoProjectSeeded() {
        val existing = projectsDir.listFiles { f -> f.isFile && f.name.endsWith(".irides") }
        if (existing == null || existing.isEmpty()) {
            saveProject(DemoProjectFactory.createStarterSession(), "IridesWave Demo")
        }
    }

    fun previewFileFor(fileName: String): File {
        val base = fileName.removeSuffix(".irides")
        return File(previewDir, "$base.preview.wav")
    }

    // ================= T2: CRASH AUTO-RECOVERY =================

    fun markSessionActive(projectName: String) {
        runCatching {
            val obj = JSONObject().apply {
                put("projectName", projectName)
                put("openedAtMs", System.currentTimeMillis())
            }
            writeTextAtomically(sessionLockFile, obj.toString())
        }
    }

    fun clearSessionLock() {
        runCatching {
            if (sessionLockFile.exists()) sessionLockFile.delete()
            if (recoveryPayloadFile.exists()) recoveryPayloadFile.delete()
        }
    }

    fun saveRecoverySnapshot(bundle: ProjectBundle) {
        runCatching {
            val payload = ProjectSerializer.encodeProjectBundle(bundle)
            writeTextAtomically(recoveryPayloadFile, payload)
            val obj = JSONObject().apply {
                put("projectName", bundle.project.name)
                put("savedAtMs", System.currentTimeMillis())
            }
            writeTextAtomically(sessionLockFile, obj.toString())
        }
    }

    fun checkPendingRecovery(): RecoverySessionInfo? {
        if (!sessionLockFile.isFile || !recoveryPayloadFile.isFile || recoveryPayloadFile.length() < 32L) {
            return null
        }
        return runCatching {
            val obj = JSONObject(sessionLockFile.readText(Charsets.UTF_8))
            val name = obj.optString("projectName", "Untitled").ifBlank { "Untitled" }
            val ts = obj.optLong("savedAtMs", recoveryPayloadFile.lastModified())
            RecoverySessionInfo(
                projectName = name,
                savedAtMs = ts,
                sizeBytes = recoveryPayloadFile.length()
            )
        }.getOrNull()
    }

    fun loadRecoveryBundle(): ProjectBundle? {
        if (!recoveryPayloadFile.isFile) return null
        return runCatching {
            ProjectSerializer.decodeProjectBundle(recoveryPayloadFile.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun clearRecovery() {
        clearSessionLock()
    }

    // ================= FOLDERS =================

    private fun readFolderState(): Pair<MutableList<ProjectFolder>, MutableMap<String, String>> {
        if (!foldersFile.exists()) return mutableListOf<ProjectFolder>() to mutableMapOf()
        return runCatching {
            val (f, a) = ProjectSerializer.decodeFolders(foldersFile.readText(Charsets.UTF_8))
            f.toMutableList() to a.toMutableMap()
        }.getOrDefault(mutableListOf<ProjectFolder>() to mutableMapOf())
    }

    private fun writeFolderState(folders: List<ProjectFolder>, assignments: Map<String, String>) {
        runCatching {
            writeTextAtomically(foldersFile, ProjectSerializer.encodeFolders(folders, assignments))
        }
    }

    fun listFolders(): List<ProjectFolder> = readFolderState().first

    fun createFolder(name: String, colorHex: Long = 0xFF879ED1): ProjectFolder {
        val (folders, assigns) = readFolderState()
        val folder = ProjectFolder(
            id = "fld_${System.currentTimeMillis()}",
            name = name.trim().ifBlank { "Folder" },
            colorHex = colorHex
        )
        folders.add(folder)
        writeFolderState(folders, assigns)
        return folder
    }

    fun renameFolder(folderId: String, newName: String) {
        val (folders, assigns) = readFolderState()
        val clean = newName.trim().ifBlank { return }
        val updated = folders.map { if (it.id == folderId) it.copy(name = clean) else it }
        writeFolderState(updated, assigns)
    }

    fun deleteFolder(folderId: String) {
        val (folders, assigns) = readFolderState()
        folders.removeAll { it.id == folderId }
        assigns.entries.removeAll { it.value == folderId }
        writeFolderState(folders, assigns)
    }

    fun moveProjectsToFolder(fileNames: Collection<String>, folderId: String?) {
        val (folders, assigns) = readFolderState()
        for (fn in fileNames) {
            if (folderId == null) assigns.remove(fn) else assigns[fn] = folderId
        }
        writeFolderState(folders, assigns)
    }

    // ================= T10: PROJECT METADATA INDEX CACHE =================

    private data class CachedIndexRow(
        val lastModifiedMs: Long,
        val sizeBytes: Long,
        val projectName: String,
        val bpm: Double,
        val trackCount: Int,
        val clipCount: Int,
        val trackColors: List<Long>,
        val workTimeSeconds: Long
    )

    private fun readIndexCacheLocked(): MutableMap<String, CachedIndexRow> {
        val map = LinkedHashMap<String, CachedIndexRow>()
        if (!projectIndexFile.isFile) return map
        runCatching {
            val root = JSONObject(projectIndexFile.readText(Charsets.UTF_8))
            val keys = root.keys()
            while (keys.hasNext()) {
                val fn = keys.next()
                val item = root.optJSONObject(fn) ?: continue
                val colorsArr = item.optJSONArray("trackColors")
                val colors = ArrayList<Long>()
                if (colorsArr != null) {
                    for (i in 0 until colorsArr.length()) {
                        colors.add(colorsArr.optLong(i, 0xFF879ED1L))
                    }
                }
                map[fn] = CachedIndexRow(
                    lastModifiedMs = item.optLong("lastModifiedMs", 0L),
                    sizeBytes = item.optLong("sizeBytes", 0L),
                    projectName = item.optString("projectName", fn.removeSuffix(".irides")),
                    bpm = item.optDouble("bpm", 124.0),
                    trackCount = item.optInt("trackCount", 0),
                    clipCount = item.optInt("clipCount", 0),
                    trackColors = colors,
                    workTimeSeconds = item.optLong("workTimeSeconds", 0L)
                )
            }
        }
        return map
    }

    private fun writeIndexCacheLocked(map: Map<String, CachedIndexRow>) {
        runCatching {
            val root = JSONObject()
            map.forEach { (fn, row) ->
                val obj = JSONObject().apply {
                    put("lastModifiedMs", row.lastModifiedMs)
                    put("sizeBytes", row.sizeBytes)
                    put("projectName", row.projectName)
                    put("bpm", row.bpm)
                    put("trackCount", row.trackCount)
                    put("clipCount", row.clipCount)
                    put("workTimeSeconds", row.workTimeSeconds)
                    val arr = JSONArray()
                    row.trackColors.forEach { arr.put(it) }
                    put("trackColors", arr)
                }
                root.put(fn, obj)
            }
            writeTextAtomically(projectIndexFile, root.toString())
        }
    }

    private fun updateIndexRow(meta: SavedProjectMeta) {
        synchronized(indexLock) {
            val cache = readIndexCacheLocked()
            cache[meta.fileName] = CachedIndexRow(
                lastModifiedMs = meta.lastModifiedMs,
                sizeBytes = meta.sizeBytes,
                projectName = meta.projectName,
                bpm = meta.bpm,
                trackCount = meta.trackCount,
                clipCount = meta.clipCount,
                trackColors = meta.trackColors,
                workTimeSeconds = meta.workTimeSeconds
            )
            writeIndexCacheLocked(cache)
        }
    }

    private fun removeIndexRow(fileName: String) {
        synchronized(indexLock) {
            val cache = readIndexCacheLocked()
            if (cache.remove(fileName) != null) {
                writeIndexCacheLocked(cache)
            }
        }
    }

    // ================= PROJECTS =================

    fun listProjects(): List<SavedProjectMeta> {
        val files = projectsDir.listFiles { f -> f.isFile && f.name.endsWith(".irides") } ?: return emptyList()
        val (_, assigns) = readFolderState()
        val sortedFiles = files.sortedByDescending { it.lastModified() }
        return synchronized(indexLock) {
            val cache = readIndexCacheLocked()
            var indexDirty = false
            val liveNames = sortedFiles.mapTo(HashSet()) { it.name }
            if (cache.keys.retainAll(liveNames)) {
                indexDirty = true
            }
            val result = sortedFiles.map { f ->
                val lm = f.lastModified()
                val sz = f.length()
                val previewFile = previewFileFor(f.name)
                val cached = cache[f.name]
                val row = if (cached != null && cached.lastModifiedMs == lm && cached.sizeBytes == sz) {
                    cached
                } else {
                    val decoded = runCatching {
                        ProjectSerializer.decodeProject(f.readText(Charsets.UTF_8))
                    }.getOrNull()
                    val fresh = CachedIndexRow(
                        lastModifiedMs = lm,
                        sizeBytes = sz,
                        projectName = decoded?.name?.ifBlank { f.name.removeSuffix(".irides") }
                            ?: f.name.removeSuffix(".irides"),
                        bpm = decoded?.bpm ?: 124.0,
                        trackCount = decoded?.tracks?.size ?: 0,
                        clipCount = decoded?.tracks?.sumOf { it.clips.size } ?: 0,
                        trackColors = decoded?.tracks?.map { it.colorHex } ?: emptyList(),
                        workTimeSeconds = decoded?.workTimeSeconds ?: 0L
                    )
                    cache[f.name] = fresh
                    indexDirty = true
                    fresh
                }
                SavedProjectMeta(
                    fileName = f.name,
                    projectName = row.projectName,
                    lastModifiedMs = row.lastModifiedMs,
                    sizeBytes = row.sizeBytes,
                    bpm = row.bpm,
                    trackCount = row.trackCount,
                    clipCount = row.clipCount,
                    trackColors = row.trackColors,
                    hasPreviewAudio = previewFile.exists() && previewFile.length() > 44L,
                    folderId = assigns[f.name],
                    workTimeSeconds = row.workTimeSeconds
                )
            }
            if (indexDirty) {
                writeIndexCacheLocked(cache)
            }
            result
        }
    }

    fun listImportedAudioFiles(): List<File> {
        return audioDir.listFiles { f -> f.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun saveProject(project: DawProjectModel, customName: String? = null): SavedProjectMeta =
        saveProjectBundle(ProjectBundle(project = project), customName)

    fun saveProjectBundle(
        bundle: ProjectBundle,
        customName: String? = null,
        customStorageTreeUri: String? = null
    ): SavedProjectMeta {
        val project = bundle.project
        val finalName = sanitizeFileName(customName?.takeIf { it.isNotBlank() } ?: project.name)
        val updatedProject = project.copy(
            name = finalName,
            createdAtMs = if (project.createdAtMs > 0L) project.createdAtMs else System.currentTimeMillis()
        )
        val file = File(projectsDir, "$finalName.irides")
        val bakFile = File(projectsDir, "$finalName.irides.bak")
        // T3: Rotate previous clean copy to .bak before overwriting
        if (file.isFile && file.length() > 16L) {
            runCatching { file.copyTo(bakFile, overwrite = true) }
        }
        val payload = ProjectSerializer.encodeProjectBundle(bundle.copy(project = updatedProject))
        writeTextAtomically(file, payload)

        // T6: Mirror saved project to user-selected SAF external/SD tree if configured
        val safTree = customStorageTreeUri?.takeIf { it.isNotBlank() }
            ?: loadSettings().customStorageTreeUri.takeIf { it.isNotBlank() }
        if (safTree != null) {
            runCatching { mirrorProjectToSafTree(safTree, file.name, payload) }
        }

        val previewFile = previewFileFor(file.name)
        val (_, assigns) = readFolderState()
        val meta = SavedProjectMeta(
            fileName = file.name,
            projectName = finalName,
            lastModifiedMs = file.lastModified(),
            sizeBytes = file.length(),
            bpm = updatedProject.bpm,
            trackCount = updatedProject.tracks.size,
            clipCount = updatedProject.tracks.sumOf { it.clips.size },
            trackColors = updatedProject.tracks.map { it.colorHex },
            hasPreviewAudio = previewFile.exists() && previewFile.length() > 44L,
            folderId = assigns[file.name],
            workTimeSeconds = updatedProject.workTimeSeconds
        )
        updateIndexRow(meta)
        return meta
    }

    fun loadProject(fileName: String): DawProjectModel? = loadProjectBundle(fileName)?.project

    fun loadProjectBundle(fileName: String): ProjectBundle? =
        loadProjectBundleWithReport(fileName)?.bundle

    fun loadProjectBundleWithReport(fileName: String): ProjectDecodeReport? {
        val file = File(projectsDir, fileName)
        if (file.isFile) {
            val primary = runCatching {
                ProjectSerializer.decodeProjectBundleWithReport(file.readText(Charsets.UTF_8))
            }.getOrNull()
            if (primary != null) return primary
        }
        // T3: Automatic fallback to rotating .bak backup if primary file is missing or corrupted
        val bakFile = File(projectsDir, "$fileName.bak")
        if (bakFile.isFile) {
            return runCatching {
                ProjectSerializer.decodeProjectBundleWithReport(bakFile.readText(Charsets.UTF_8))
            }.getOrNull()
        }
        return null
    }

    fun importProjectJson(jsonText: String): SavedProjectMeta? {
        val decoded = runCatching { ProjectSerializer.decodeProjectBundle(jsonText) }.getOrNull() ?: return null
        val candidate = allocateUniqueProjectName(decoded.project.name)
        return saveProjectBundle(decoded, candidate)
    }

    /**
     * Auto-detects whether `rawBytes` is a ZIP `.iridespkg` self-contained project package
     * (magic `PK\x03\x04`) or a plain UTF-8 `.irides` JSON file, and imports it cleanly!
     */
    fun importProjectBytesOrJson(rawBytes: ByteArray): SavedProjectMeta? {
        if (rawBytes.size >= 4 &&
            rawBytes[0] == 'P'.code.toByte() &&
            rawBytes[1] == 'K'.code.toByte() &&
            rawBytes[2] == 3.toByte() &&
            rawBytes[3] == 4.toByte()
        ) {
            return importProjectPackageZip(ByteArrayInputStream(rawBytes))
        }
        return importProjectJson(rawBytes.toString(Charsets.UTF_8))
    }

    private fun allocateUniqueProjectName(rawName: String): String {
        val base = sanitizeFileName(rawName)
        var candidate = base
        var suffix = 2
        while (File(projectsDir, "$candidate.irides").exists()) {
            candidate = "$base ($suffix)"
            suffix++
        }
        return candidate
    }

    // ================= T5: COLLECT ALL & .IRIDESPKG ZIP PACKAGING =================

    fun projectMediaDirFor(projectName: String): File {
        val safe = sanitizeFileName(projectName)
        return File(File(projectsMediaRoot, safe), "media").apply { mkdirs() }
    }

    /**
     * Copies every audio clip referenced by `project` into `projects_media/<projectName>/media/`
     * and rewrites each clip's `audioFilePath` to the collected local copy.
     * Returns `(updatedProject, collectedCount)`.
     */
    fun collectProjectMedia(project: DawProjectModel): Pair<DawProjectModel, Int> {
        val mediaDir = projectMediaDirFor(project.name)
        val pathMap = LinkedHashMap<String, String>()
        var copiedCount = 0

        val updatedTracks = project.tracks.map { track ->
            val updatedClips = track.clips.map { clip ->
                val rawPath = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return@map clip
                val mapped = pathMap[rawPath]
                if (mapped != null) {
                    return@map clip.copy(audioFilePath = mapped)
                }
                val srcFile = resolveExistingAudioFile(rawPath, project.name)
                if (srcFile == null || !srcFile.isFile) {
                    return@map clip
                }
                val targetFile = if (srcFile.parentFile?.canonicalPath == mediaDir.canonicalPath) {
                    srcFile
                } else {
                    val dest = uniqueMediaDestination(mediaDir, srcFile.name, srcFile.length())
                    if (!dest.exists() || dest.length() != srcFile.length()) {
                        runCatching { srcFile.copyTo(dest, overwrite = true) }
                    }
                    copiedCount++
                    dest
                }
                pathMap[rawPath] = targetFile.absolutePath
                clip.copy(audioFilePath = targetFile.absolutePath)
            }
            track.copy(clips = updatedClips)
        }

        return project.copy(tracks = updatedTracks) to copiedCount
    }

    /**
     * Exports a self-contained `.iridespkg` ZIP archive containing:
     *  - `project.irides` (with portable relative `media/<filename>` paths)
     *  - `media/<filename>` for every referenced audio clip
     * Returns the number of audio files packaged.
     */
    fun exportProjectPackageZip(bundle: ProjectBundle, outputStream: OutputStream): Int {
        val mediaFiles = LinkedHashMap<String, File>() // relPath -> source File
        val usedEntryNames = HashSet<String>()

        val portableTracks = bundle.project.tracks.map { track ->
            val portableClips = track.clips.map { clip ->
                val rawPath = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return@map clip
                val srcFile = resolveExistingAudioFile(rawPath, bundle.project.name) ?: return@map clip
                val existingRel = mediaFiles.entries.firstOrNull { it.value.canonicalPath == srcFile.canonicalPath }?.key
                val relPath = if (existingRel != null) {
                    existingRel
                } else {
                    val base = sanitizeFileName(srcFile.nameWithoutExtension).take(48)
                    val ext = srcFile.extension.ifBlank { "wav" }
                    var candidate = "$base.$ext"
                    var n = 2
                    while (!usedEntryNames.add(candidate.lowercase())) {
                        candidate = "${base}_$n.$ext"
                        n++
                    }
                    val rp = "media/$candidate"
                    mediaFiles[rp] = srcFile
                    rp
                }
                clip.copy(audioFilePath = relPath)
            }
            track.copy(clips = portableClips)
        }

        val portableBundle = bundle.copy(project = bundle.project.copy(tracks = portableTracks))
        val projectJsonBytes = ProjectSerializer.encodeProjectBundle(portableBundle).toByteArray(Charsets.UTF_8)

        ZipOutputStream(outputStream).use { zos ->
            zos.putNextEntry(ZipEntry("project.irides"))
            zos.write(projectJsonBytes)
            zos.closeEntry()

            mediaFiles.forEach { (relPath, srcFile) ->
                if (srcFile.isFile) {
                    zos.putNextEntry(ZipEntry(relPath))
                    srcFile.inputStream().use { inp -> inp.copyTo(zos, bufferSize = 65536) }
                    zos.closeEntry()
                }
            }
        }
        return mediaFiles.size
    }

    /**
     * Imports a `.iridespkg` ZIP package, extracting all media files under `media/` into the
     * project's local media folder and rewriting relative `media/...` clip paths to valid local file paths.
     */
    fun importProjectPackageZip(inputStream: InputStream): SavedProjectMeta? {
        var projectJson: String? = null
        val extractedTempFiles = LinkedHashMap<String, File>()
        val stagingDir = File(appContext.cacheDir, "pkg_import_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (entry.isDirectory || name.contains("..")) {
                        zis.closeEntry()
                        continue
                    }
                    if (name.equals("project.irides", ignoreCase = true) ||
                        (!name.contains('/') && name.endsWith(".irides", ignoreCase = true))
                    ) {
                        projectJson = zis.readBytes().toString(Charsets.UTF_8)
                    } else if (name.startsWith("media/", ignoreCase = true)) {
                        val safeLeaf = sanitizeFileName(name.substringAfterLast('/'))
                        val tmpOut = File(stagingDir, safeLeaf)
                        tmpOut.outputStream().use { out -> zis.copyTo(out, bufferSize = 65536) }
                        extractedTempFiles[name] = tmpOut
                        extractedTempFiles["media/$safeLeaf"] = tmpOut
                    }
                    zis.closeEntry()
                }
            }

            val json = projectJson ?: return null
            val decoded = runCatching { ProjectSerializer.decodeProjectBundle(json) }.getOrNull() ?: return null
            val finalName = allocateUniqueProjectName(decoded.project.name)
            val destMediaDir = projectMediaDirFor(finalName)
            val movedMap = LinkedHashMap<String, String>()

            extractedTempFiles.forEach { (relKey, tmpFile) ->
                if (tmpFile.exists()) {
                    val dest = uniqueMediaDestination(destMediaDir, tmpFile.name, tmpFile.length())
                    if (!dest.exists()) {
                        tmpFile.copyTo(dest, overwrite = true)
                    }
                    movedMap[relKey] = dest.absolutePath
                }
            }

            val relinkedTracks = decoded.project.tracks.map { trk ->
                trk.copy(
                    clips = trk.clips.map { clip ->
                        val p = clip.audioFilePath?.replace('\\', '/')
                        if (p.isNullOrBlank()) clip
                        else {
                            val resolved = movedMap[p] ?: movedMap["media/${p.substringAfterLast('/')}"]
                            if (resolved != null) clip.copy(audioFilePath = resolved) else clip
                        }
                    }
                )
            }
            val finalBundle = decoded.copy(project = decoded.project.copy(tracks = relinkedTracks))
            return saveProjectBundle(finalBundle, finalName)
        } finally {
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    private fun resolveExistingAudioFile(rawPath: String, projectName: String): File? {
        val direct = File(rawPath)
        if (direct.isFile) return direct
        val leaf = rawPath.replace('\\', '/').substringAfterLast('/')
        val inProjectMedia = File(projectMediaDirFor(projectName), leaf)
        if (inProjectMedia.isFile) return inProjectMedia
        val inGlobalAudio = File(audioDir, leaf)
        if (inGlobalAudio.isFile) return inGlobalAudio
        return null
    }

    private fun uniqueMediaDestination(dir: File, fileName: String, expectedSize: Long): File {
        val base = sanitizeFileName(fileName.substringBeforeLast('.', fileName)).take(48)
        val ext = fileName.substringAfterLast('.', "wav").ifBlank { "wav" }
        var candidate = File(dir, "$base.$ext")
        var idx = 2
        while (candidate.exists() && candidate.length() != expectedSize) {
            candidate = File(dir, "${base}_$idx.$ext")
            idx++
        }
        return candidate
    }

    // ================= T6: CONFIGURABLE SAF EXTERNAL / SD CARD STORAGE =================

    fun resolveSafTreeDisplayLabel(treeUriString: String): String {
        if (treeUriString.isBlank()) return ""
        return runCatching {
            val uri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val decoded = Uri.decode(docId)
            when {
                decoded.startsWith("primary:", ignoreCase = true) ->
                    "Internal/${decoded.substringAfter(':')}"
                decoded.contains(':') -> {
                    val vol = decoded.substringBefore(':')
                    val rel = decoded.substringAfter(':')
                    if (rel.isBlank()) "SD ($vol)" else "SD ($vol)/$rel"
                }
                else -> decoded
            }
        }.getOrDefault(treeUriString.takeLast(36))
    }

    /**
     * Mirrors a `.irides` project file into the user-selected SAF tree (`Documents/IridesWave` or SD card)
     * using platform `DocumentsContract` APIs without adding external libraries.
     */
    fun mirrorProjectToSafTree(treeUriString: String, fileName: String, content: String): Boolean {
        if (treeUriString.isBlank()) return false
        return runCatching {
            val treeUri = Uri.parse(treeUriString)
            val resolver = appContext.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val existingUri = findChildDocumentUri(treeUri, rootDocId, fileName)
            val targetUri = existingUri ?: DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                "application/octet-stream",
                fileName
            ) ?: return false
            resolver.openOutputStream(targetUri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return false
            true
        }.getOrDefault(false)
    }

    /**
     * Migrates/mirrors all local `.irides` projects into the newly chosen SAF directory.
     * Returns count of projects synced.
     */
    fun migrateAllProjectsToSafTree(treeUriString: String): Int {
        if (treeUriString.isBlank()) return 0
        val files = projectsDir.listFiles { f -> f.isFile && f.name.endsWith(".irides") } ?: return 0
        var count = 0
        for (f in files) {
            val text = runCatching { f.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            if (mirrorProjectToSafTree(treeUriString, f.name, text)) {
                count++
            }
        }
        return count
    }

    private fun findChildDocumentUri(treeUri: Uri, parentDocId: String, displayName: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        return runCatching {
            appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    if (name == displayName && idIdx >= 0) {
                        val docId = cursor.getString(idIdx)
                        return@use DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    }
                }
                null
            }
        }.getOrNull()
    }

    fun copyImportedAudio(inputStream: InputStream, originalName: String): File {
        val ext = originalName.substringAfterLast('.', "wav")
            .replace(Regex("[^a-zA-Z0-9]"), "")
            .ifBlank { "wav" }
        val base = sanitizeFileName(originalName.substringBeforeLast('.', originalName)).take(32)
        val target = File(audioDir, "${base}_${System.currentTimeMillis()}.$ext")
        target.outputStream().use { out -> inputStream.copyTo(out) }
        return target
    }

    fun renameImportedAudio(file: File, newBaseName: String): File? {
        if (!file.exists() || !file.isFile) return null
        val ext = file.extension.ifBlank { "wav" }
        val cleanBase = sanitizeFileName(newBaseName).take(40)
        var target = File(file.parentFile ?: audioDir, "$cleanBase.$ext")
        if (target.absolutePath == file.absolutePath) return file
        var suffix = 2
        while (target.exists()) {
            target = File(file.parentFile ?: audioDir, "$cleanBase ($suffix).$ext")
            suffix++
        }
        return if (file.renameTo(target)) target else null
    }

    fun deleteImportedAudio(file: File): Boolean {
        return file.exists() && file.isFile && file.delete()
    }

    fun duplicateProject(fileName: String): SavedProjectMeta? {
        val loaded = loadProjectBundle(fileName) ?: return null
        val base = loaded.project.name
        var suffix = 2
        var candidate = "$base ($suffix)"
        while (File(projectsDir, "${sanitizeFileName(candidate)}.irides").exists()) {
            suffix++
            candidate = "$base ($suffix)"
        }
        val meta = saveProjectBundle(loaded, candidate)
        val (folders, assigns) = readFolderState()
        assigns[fileName]?.let { fid ->
            assigns[meta.fileName] = fid
            writeFolderState(folders, assigns)
        }
        val srcPreview = previewFileFor(fileName)
        if (srcPreview.exists()) {
            runCatching { srcPreview.copyTo(previewFileFor(meta.fileName), overwrite = true) }
        }
        return meta
    }

    fun renameProject(fileName: String, newName: String): SavedProjectMeta? {
        val loaded = loadProjectBundle(fileName) ?: return null
        val clean = sanitizeFileName(newName)
        val oldPreview = previewFileFor(fileName)
        val (folders, assigns) = readFolderState()
        val oldFolderId = assigns.remove(fileName)
        val meta = saveProjectBundle(loaded, clean)
        if (oldFolderId != null) {
            assigns[meta.fileName] = oldFolderId
            writeFolderState(folders, assigns)
        }
        val oldFile = File(projectsDir, fileName)
        val newFile = File(projectsDir, "$clean.irides")
        if (oldFile.exists() && oldFile.absolutePath != newFile.absolutePath) {
            oldFile.delete()
            removeIndexRow(fileName)
            File(projectsDir, "$fileName.bak").takeIf { it.exists() }?.delete()
        }
        val newPreview = previewFileFor(meta.fileName)
        if (oldPreview.exists() && oldPreview.absolutePath != newPreview.absolutePath) {
            runCatching { oldPreview.renameTo(newPreview) }
        }
        return meta
    }

    fun deleteProject(fileName: String): Boolean {
        val (folders, assigns) = readFolderState()
        if (assigns.remove(fileName) != null) {
            writeFolderState(folders, assigns)
        }
        val file = File(projectsDir, fileName)
        val bakFile = File(projectsDir, "$fileName.bak")
        val preview = previewFileFor(fileName)
        if (preview.exists()) preview.delete()
        if (bakFile.exists()) bakFile.delete()
        removeIndexRow(fileName)
        return file.exists() && file.delete()
    }

    // ================= GIT-STYLE PROJECT SNAPSHOTS =================

    private fun snapshotDirFor(projectKey: String): File {
        val normalized = projectKey.trim().ifBlank { "default" }
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        val hashHex = buildString(24) {
            for (i in 0 until 12) {
                val b = digest[i].toInt() and 0xFF
                append(((b ushr 4) and 0xF).toString(16))
                append((b and 0xF).toString(16))
            }
        }
        val asciiSlug = normalized.replace(Regex("[^a-zA-Z0-9_-]"), "").take(16)
        val folderName = if (asciiSlug.isNotEmpty()) "${asciiSlug}_$hashHex" else "proj_$hashHex"
        return File(snapshotsRoot, folderName).apply { mkdirs() }
    }

    private fun sanitizeSnapshotId(snapshotId: String): String? {
        val trimmed = snapshotId.trim()
        if (trimmed.isEmpty() || trimmed.contains("..") || trimmed.contains('/') || trimmed.contains('\\')) {
            return null
        }
        if (!trimmed.all { it.isLetterOrDigit() || it == '_' || it == '-' }) {
            return null
        }
        return trimmed
    }

    private fun writeTextAtomically(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        try {
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        } finally {
            if (tmp.exists()) {
                runCatching { tmp.delete() }
            }
        }
    }

    private fun readSnapshotIndexLocked(dir: File): List<ProjectSnapshotMeta> {
        val indexFile = File(dir, "index.json")
        if (!indexFile.isFile) return emptyList()
        return runCatching {
            ProjectSerializer.decodeSnapshotMetas(indexFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    fun listSnapshots(projectKey: String): List<ProjectSnapshotMeta> = synchronized(snapshotLock) {
        val dir = snapshotDirFor(projectKey)
        readSnapshotIndexLocked(dir)
            .filter { meta ->
                val safeId = sanitizeSnapshotId(meta.id)
                safeId != null && File(dir, "$safeId.irides").isFile
            }
            .sortedByDescending { it.timestampMs }
    }

    fun createSnapshot(
        projectKey: String,
        bundle: ProjectBundle,
        label: String,
        maxSnapshots: Int = 20,
        isAuto: Boolean = false
    ): ProjectSnapshotMeta = synchronized(snapshotLock) {
        val dir = snapshotDirFor(projectKey)
        val nowMs = System.currentTimeMillis()
        val hashSuffix = UUID.randomUUID().toString().replace("-", "").take(8)
        val id = "snap_${nowMs}_$hashSuffix"

        val snapshotFile = File(dir, "$id.irides")
        val payload = ProjectSerializer.encodeProjectBundle(bundle)
        writeTextAtomically(snapshotFile, payload)

        val trackCount = bundle.project.tracks.size
        val clipCount = bundle.project.tracks.sumOf { it.clips.size }
        val noteCount = bundle.project.tracks.sumOf { t -> t.clips.sumOf { it.notes.size } }
        val cleanLabel = label.trim().ifBlank { if (isAuto) "Auto Backup" else "Snapshot" }

        val meta = ProjectSnapshotMeta(
            id = id,
            label = cleanLabel,
            timestampMs = nowMs,
            bpm = bundle.project.bpm,
            trackCount = trackCount,
            clipCount = clipCount,
            noteCount = noteCount,
            isAuto = isAuto
        )

        val existing = readSnapshotIndexLocked(dir)
            .filter { old ->
                val safeId = sanitizeSnapshotId(old.id)
                safeId != null && old.id != id && File(dir, "$safeId.irides").isFile
            }
            .sortedByDescending { it.timestampMs }

        val cap = maxSnapshots.coerceIn(5, 100)
        val combined = buildList(existing.size + 1) {
            add(meta)
            addAll(existing)
        }
        val kept = combined.take(cap)
        val pruned = combined.drop(cap)

        for (old in pruned) {
            val safeId = sanitizeSnapshotId(old.id) ?: continue
            val oldFile = File(dir, "$safeId.irides")
            if (oldFile.exists()) {
                runCatching { oldFile.delete() }
            }
        }

        val indexFile = File(dir, "index.json")
        writeTextAtomically(indexFile, ProjectSerializer.encodeSnapshotMetas(kept))
        meta
    }

    fun loadSnapshot(projectKey: String, snapshotId: String): ProjectBundle? = synchronized(snapshotLock) {
        val safeId = sanitizeSnapshotId(snapshotId) ?: return null
        val file = File(snapshotDirFor(projectKey), "$safeId.irides")
        if (!file.isFile) return null
        runCatching {
            ProjectSerializer.decodeProjectBundle(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun deleteSnapshot(projectKey: String, snapshotId: String): Boolean = synchronized(snapshotLock) {
        val safeId = sanitizeSnapshotId(snapshotId) ?: return false
        val dir = snapshotDirFor(projectKey)
        val file = File(dir, "$safeId.irides")
        val fileDeleted = if (file.exists()) file.delete() else false

        val indexFile = File(dir, "index.json")
        val existing = readSnapshotIndexLocked(dir)
        val remaining = existing.filterNot { it.id == safeId }
        val indexChanged = remaining.size != existing.size
        if (indexChanged) {
            writeTextAtomically(indexFile, ProjectSerializer.encodeSnapshotMetas(remaining))
        }
        fileDeleted || indexChanged
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return cleaned.ifBlank { "Untitled" }
    }
}
