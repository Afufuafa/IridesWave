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

data class PublicAudioReference(
    val projectFileName: String,
    val projectName: String,
    val clipCount: Int,
    val isCurrentOpenProject: Boolean = false
)

/**
 * Local & SAF-mirrored single-folder storage for IridesWave projects:
 *
 *   projects/<ProjectName>/
 *     ├── project.irides        (pure UTF-8 JSON; collected audio uses portable relative "samples/<file>")
 *     ├── project.irides.bak    (rotating recovery backup)
 *     ├── samples/              (project-local audio clips / Collect All destination)
 *     ├── snapshots/            (Git-style persistent history snapshots: index.json + snap_*.irides)
 *     └── preview.wav           (cached project preview audio)
 *
 * Also manages global public audio library (`audio/`), hierarchical project folders,
 * `.irsp` self-contained ZIP archives (with optional snapshot bundling), crash auto-recovery,
 * metadata index cache, and studio preferences.
 */
class ProjectStorage(context: Context) {

    private val appContext: Context = context.applicationContext
    private val projectsDir = File(context.filesDir, "projects").apply { mkdirs() }
    private val legacyProjectsMediaRoot = File(context.filesDir, "projects_media")
    private val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
    private val previewDir = File(context.filesDir, "previews").apply { mkdirs() }
    private val recoveryDir = File(context.filesDir, "recovery").apply { mkdirs() }
    private val legacySnapshotsRoot = File(appContext.filesDir, "project_snapshots")
    private val snapshotLock = Any()
    private val indexLock = Any()
    private val migrationLock = Any()
    @Volatile
    private var legacyMigrationDone = false

    private val settingsFile = File(context.filesDir, "settings.json")
    private val foldersFile = File(context.filesDir, "folders.json")
    private val aiSessionsFile = File(context.filesDir, "ai_sessions.json")
    private val projectIndexFile = File(context.filesDir, "projects_index.json")
    private val sessionLockFile = File(recoveryDir, "session_lock.json")
    private val recoveryPayloadFile = File(recoveryDir, "autosave_recovery.irides")

    init {
        migrateLegacyFlatProjectsIfNeeded()
    }

    // ================= SINGLE-FOLDER LAYOUT & LEGACY MIGRATION =================

    private fun projectNameFromKey(fileNameOrName: String): String =
        sanitizeFileName(fileNameOrName.removeSuffix(".irides"))

    fun projectDirForName(projectName: String): File =
        File(projectsDir, sanitizeFileName(projectName))

    fun projectDirForFileName(fileName: String): File =
        File(projectsDir, projectNameFromKey(fileName))

    fun projectJsonFileForFileName(fileName: String): File =
        File(projectDirForFileName(fileName), "project.irides")

    fun projectSamplesDirFor(projectName: String): File =
        File(projectDirForName(projectName), "samples").apply { mkdirs() }

    /** Backwards-compatible alias pointing at the project's `samples/` directory. */
    fun projectMediaDirFor(projectName: String): File = projectSamplesDirFor(projectName)

    fun previewFileFor(fileName: String): File {
        val dir = projectDirForFileName(fileName)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "preview.wav")
    }

    private fun migrateLegacyFlatProjectsIfNeeded() {
        if (legacyMigrationDone) return
        synchronized(migrationLock) {
            if (legacyMigrationDone) return
            runCatching {
                val flatFiles = projectsDir.listFiles { f -> f.isFile && f.name.endsWith(".irides") } ?: emptyArray()
                for (flat in flatFiles) {
                    val base = sanitizeFileName(flat.name.removeSuffix(".irides"))
                    val targetDir = File(projectsDir, base).apply { mkdirs() }
                    val targetJson = File(targetDir, "project.irides")
                    if (!targetJson.exists()) {
                        if (!flat.renameTo(targetJson)) {
                            flat.copyTo(targetJson, overwrite = true)
                            flat.delete()
                        }
                    } else {
                        flat.delete()
                    }
                    // Move rotating .bak if present
                    val flatBak = File(projectsDir, "${flat.name}.bak")
                    if (flatBak.isFile) {
                        val targetBak = File(targetDir, "project.irides.bak")
                        if (!targetBak.exists()) {
                            runCatching { if (!flatBak.renameTo(targetBak)) flatBak.copyTo(targetBak, overwrite = true) }
                        }
                        runCatching { flatBak.delete() }
                    }
                    // Move legacy preview WAV into project folder
                    val oldPreview = File(previewDir, "$base.preview.wav")
                    if (oldPreview.isFile) {
                        val newPreview = File(targetDir, "preview.wav")
                        if (!newPreview.exists()) {
                            runCatching { if (!oldPreview.renameTo(newPreview)) oldPreview.copyTo(newPreview, overwrite = true) }
                        }
                        runCatching { oldPreview.delete() }
                    }
                    // Move legacy projects_media/<name>/media/* into projects/<name>/samples/*
                    val oldMedia = File(File(legacyProjectsMediaRoot, base), "media")
                    if (oldMedia.isDirectory) {
                        val samplesDir = File(targetDir, "samples").apply { mkdirs() }
                        oldMedia.listFiles()?.filter { it.isFile }?.forEach { mf ->
                            val dest = File(samplesDir, mf.name)
                            if (!dest.exists()) {
                                runCatching { if (!mf.renameTo(dest)) mf.copyTo(dest, overwrite = true) }
                            }
                        }
                        runCatching { File(legacyProjectsMediaRoot, base).deleteRecursively() }
                    }
                }
            }
            legacyMigrationDone = true
        }
    }

    /**
     * Converts in-memory absolute clip paths inside `projects/<projectName>/samples/` into portable
     * relative `"samples/<filename>"` paths when persisting `project.irides`.
     */
    private fun relativizeProjectPathsForSave(project: DawProjectModel, projectName: String): DawProjectModel {
        val samplesDir = projectSamplesDirFor(projectName)
        val samplesPrefix = runCatching { samplesDir.canonicalPath }.getOrDefault(samplesDir.absolutePath)
            .replace('\\', '/').trimEnd('/') + "/"
        val updatedTracks = project.tracks.map { trk ->
            trk.copy(
                clips = trk.clips.map { clip ->
                    val raw = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return@map clip
                    if (raw.startsWith("samples/")) return@map clip
                    val norm = runCatching { File(raw).canonicalPath }.getOrDefault(raw).replace('\\', '/')
                    if (norm.startsWith(samplesPrefix, ignoreCase = false)) {
                        val rel = norm.removePrefix(samplesPrefix).trimStart('/')
                        if (rel.isNotEmpty()) clip.copy(audioFilePath = "samples/$rel") else clip
                    } else {
                        clip
                    }
                }
            )
        }
        return project.copy(tracks = updatedTracks)
    }

    /**
     * Resolves portable relative `"samples/<filename>"` paths (and heals moved media paths)
     * into readable absolute filesystem paths for C++ engine playback and UI waveform decoding.
     */
    private fun resolveProjectPathsOnLoad(project: DawProjectModel, projectName: String): DawProjectModel {
        val projectDir = projectDirForName(projectName)
        val samplesDir = File(projectDir, "samples")
        val updatedTracks = project.tracks.map { trk ->
            trk.copy(
                clips = trk.clips.map { clip ->
                    val raw = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return@map clip
                    val norm = raw.replace('\\', '/')
                    val resolved = when {
                        norm.startsWith("samples/") -> File(projectDir, norm)
                        norm.startsWith("media/") -> {
                            val leaf = norm.substringAfterLast('/')
                            File(samplesDir, leaf).takeIf { it.isFile } ?: File(projectDir, norm)
                        }
                        else -> {
                            val direct = File(raw)
                            if (direct.isFile) {
                                direct
                            } else {
                                val leaf = norm.substringAfterLast('/')
                                File(samplesDir, leaf).takeIf { it.isFile }
                                    ?: File(audioDir, leaf).takeIf { it.isFile }
                                    ?: direct
                            }
                        }
                    }
                    if (resolved.absolutePath != raw) clip.copy(audioFilePath = resolved.absolutePath) else clip
                }
            )
        }
        return project.copy(tracks = updatedTracks)
    }

    // ================= AI SESSIONS & SETTINGS =================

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
        migrateLegacyFlatProjectsIfNeeded()
        val existing = listProjectDirectories()
        if (existing.isEmpty()) {
            saveProject(DemoProjectFactory.createStarterSession(), "IridesWave Demo")
        }
    }

    // ================= T2: CRASH AUTO-RECOVERY =================

    fun markSessionActive(projectName: String) {
        runCatching {
            val obj = JSONObject().apply {
                put("projectName", projectName)
                put("openedAtMs", System.currentTimeMillis())
                put("pid", android.os.Process.myPid())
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
                put("pid", android.os.Process.myPid())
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
            val lockPid = obj.optInt("pid", -1)
            // If the lock belongs to the currently running OS process (e.g. Activity recreated on peripheral hot-plug),
            // this is NOT an abnormal crash from a dead process!
            if (lockPid > 0 && lockPid == android.os.Process.myPid()) {
                return@runCatching null
            }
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
            val decoded = ProjectSerializer.decodeProjectBundle(recoveryPayloadFile.readText(Charsets.UTF_8))
            decoded.copy(project = resolveProjectPathsOnLoad(decoded.project, decoded.project.name))
        }.getOrNull()
    }

    fun clearRecovery() {
        clearSessionLock()
    }

    // ================= HIERARCHICAL PROJECT FOLDERS (SYNCED HOME <-> LIBRARY) =================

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

    fun createFolder(name: String, colorHex: Long = 0xFF879ED1, parentId: String? = null): ProjectFolder {
        val (folders, assigns) = readFolderState()
        val validParent = parentId?.takeIf { pid -> folders.any { it.id == pid } }
        val folder = ProjectFolder(
            id = "fld_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}",
            name = name.trim().ifBlank { "Folder" },
            colorHex = colorHex,
            parentId = validParent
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

    fun updateFolderColor(folderId: String, colorHex: Long) {
        val (folders, assigns) = readFolderState()
        val updated = folders.map { if (it.id == folderId) it.copy(colorHex = colorHex) else it }
        writeFolderState(updated, assigns)
    }

    fun moveFolder(folderId: String, newParentId: String?) {
        val (folders, assigns) = readFolderState()
        if (folderId == newParentId) return
        // Prevent cycles: walk ancestors of newParentId
        if (newParentId != null) {
            val byId = folders.associateBy { it.id }
            var cur: String? = newParentId
            var guard = 0
            while (cur != null && guard++ < 64) {
                if (cur == folderId) return
                cur = byId[cur]?.parentId
            }
        }
        val updated = folders.map { if (it.id == folderId) it.copy(parentId = newParentId) else it }
        writeFolderState(updated, assigns)
    }

    fun deleteFolder(folderId: String) {
        val (folders, assigns) = readFolderState()
        val parentOfDeleted = folders.firstOrNull { it.id == folderId }?.parentId
        val nextFolders = folders
            .filterNot { it.id == folderId }
            .map { if (it.parentId == folderId) it.copy(parentId = parentOfDeleted) else it }
        assigns.entries.forEach { entry ->
            if (entry.value == folderId) {
                if (parentOfDeleted != null) entry.setValue(parentOfDeleted) else entry.setValue("")
            }
        }
        assigns.entries.removeAll { it.value.isEmpty() }
        writeFolderState(nextFolders, assigns)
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

    private fun listProjectDirectories(): List<Pair<File, File>> {
        val dirs = projectsDir.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val pf = File(dir, "project.irides")
            val bak = File(dir, "project.irides.bak")
            val active = when {
                pf.isFile -> pf
                bak.isFile -> bak
                else -> null
            }
            if (active != null) dir to active else null
        }
    }

    fun listProjects(): List<SavedProjectMeta> {
        migrateLegacyFlatProjectsIfNeeded()
        val entries = listProjectDirectories().sortedByDescending { it.second.lastModified() }
        val (_, assigns) = readFolderState()
        return synchronized(indexLock) {
            val cache = readIndexCacheLocked()
            var indexDirty = false
            val liveNames = entries.mapTo(HashSet()) { "${it.first.name}.irides" }
            if (cache.keys.retainAll(liveNames)) {
                indexDirty = true
            }
            val result = entries.map { (dir, f) ->
                val canonicalFileName = "${dir.name}.irides"
                val lm = f.lastModified()
                val sz = f.length()
                val previewFile = File(dir, "preview.wav")
                val cached = cache[canonicalFileName]
                val row = if (cached != null && cached.lastModifiedMs == lm && cached.sizeBytes == sz) {
                    cached
                } else {
                    val decoded = runCatching {
                        ProjectSerializer.decodeProject(f.readText(Charsets.UTF_8))
                    }.getOrNull()
                    val fresh = CachedIndexRow(
                        lastModifiedMs = lm,
                        sizeBytes = sz,
                        projectName = decoded?.name?.ifBlank { dir.name } ?: dir.name,
                        bpm = decoded?.bpm ?: 124.0,
                        trackCount = decoded?.tracks?.size ?: 0,
                        clipCount = decoded?.tracks?.sumOf { it.clips.size } ?: 0,
                        trackColors = decoded?.tracks?.map { it.colorHex } ?: emptyList(),
                        workTimeSeconds = decoded?.workTimeSeconds ?: 0L
                    )
                    cache[canonicalFileName] = fresh
                    indexDirty = true
                    fresh
                }
                SavedProjectMeta(
                    fileName = canonicalFileName,
                    projectName = row.projectName,
                    lastModifiedMs = row.lastModifiedMs,
                    sizeBytes = row.sizeBytes,
                    bpm = row.bpm,
                    trackCount = row.trackCount,
                    clipCount = row.clipCount,
                    trackColors = row.trackColors,
                    hasPreviewAudio = previewFile.exists() && previewFile.length() > 44L,
                    folderId = assigns[canonicalFileName],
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
        migrateLegacyFlatProjectsIfNeeded()
        val project = bundle.project
        val finalName = sanitizeFileName(customName?.takeIf { it.isNotBlank() } ?: project.name)
        val updatedProject = project.copy(
            name = finalName,
            createdAtMs = if (project.createdAtMs > 0L) project.createdAtMs else System.currentTimeMillis()
        )
        val projectDir = projectDirForName(finalName).apply { mkdirs() }
        File(projectDir, "samples").mkdirs()
        val file = File(projectDir, "project.irides")
        val bakFile = File(projectDir, "project.irides.bak")
        // T3: Rotate previous clean copy to .bak before overwriting
        if (file.isFile && file.length() > 16L) {
            runCatching { file.copyTo(bakFile, overwrite = true) }
        }
        val portableProject = relativizeProjectPathsForSave(updatedProject, finalName)
        val payload = ProjectSerializer.encodeProjectBundle(bundle.copy(project = portableProject))
        writeTextAtomically(file, payload)

        // T6: Mirror saved project to user-selected SAF external/SD tree if configured
        val safTree = customStorageTreeUri?.takeIf { it.isNotBlank() }
            ?: loadSettings().customStorageTreeUri.takeIf { it.isNotBlank() }
        val canonicalFileName = "$finalName.irides"
        if (safTree != null) {
            runCatching { mirrorProjectToSafTree(safTree, canonicalFileName, payload) }
        }

        val previewFile = File(projectDir, "preview.wav")
        val (_, assigns) = readFolderState()
        val meta = SavedProjectMeta(
            fileName = canonicalFileName,
            projectName = finalName,
            lastModifiedMs = file.lastModified(),
            sizeBytes = file.length(),
            bpm = updatedProject.bpm,
            trackCount = updatedProject.tracks.size,
            clipCount = updatedProject.tracks.sumOf { it.clips.size },
            trackColors = updatedProject.tracks.map { it.colorHex },
            hasPreviewAudio = previewFile.exists() && previewFile.length() > 44L,
            folderId = assigns[canonicalFileName],
            workTimeSeconds = updatedProject.workTimeSeconds
        )
        updateIndexRow(meta)
        return meta
    }

    fun loadProject(fileName: String): DawProjectModel? = loadProjectBundle(fileName)?.project

    fun loadProjectBundle(fileName: String): ProjectBundle? =
        loadProjectBundleWithReport(fileName)?.bundle

    fun loadProjectBundleWithReport(fileName: String): ProjectDecodeReport? {
        migrateLegacyFlatProjectsIfNeeded()
        val projName = projectNameFromKey(fileName)
        val dir = projectDirForName(projName)
        val primaryFile = File(dir, "project.irides")
        val legacyFlat = File(projectsDir, fileName)
        val candidate = when {
            primaryFile.isFile -> primaryFile
            legacyFlat.isFile -> legacyFlat
            else -> null
        }
        if (candidate != null) {
            val primary = runCatching {
                ProjectSerializer.decodeProjectBundleWithReport(candidate.readText(Charsets.UTF_8))
            }.getOrNull()
            if (primary != null) {
                val resolved = resolveProjectPathsOnLoad(primary.bundle.project, projName)
                return primary.copy(bundle = primary.bundle.copy(project = resolved))
            }
        }
        // T3: Automatic fallback to rotating .bak backup if primary file is missing or corrupted
        val bakFile = File(dir, "project.irides.bak")
        if (bakFile.isFile) {
            val fallback = runCatching {
                ProjectSerializer.decodeProjectBundleWithReport(bakFile.readText(Charsets.UTF_8))
            }.getOrNull()
            if (fallback != null) {
                val resolved = resolveProjectPathsOnLoad(fallback.bundle.project, projName)
                return fallback.copy(bundle = fallback.bundle.copy(project = resolved))
            }
        }
        return null
    }

    fun importProjectJson(jsonText: String): SavedProjectMeta? {
        val decoded = runCatching { ProjectSerializer.decodeProjectBundle(jsonText) }.getOrNull() ?: return null
        val candidate = allocateUniqueProjectName(decoded.project.name)
        return saveProjectBundle(decoded, candidate)
    }

    /**
     * Auto-detects whether `rawBytes` is a ZIP `.irsp` self-contained project package
     * (magic `PK\x03\x04`) or a plain UTF-8 `.irides` JSON file, and imports it cleanly!
     */
    fun importProjectBytesOrJson(rawBytes: ByteArray): SavedProjectMeta? {
        if (rawBytes.size >= 4 &&
            rawBytes[0] == 'P'.code.toByte() &&
            rawBytes[1] == 'K'.code.toByte() &&
            rawBytes[2] == 3.toByte() &&
            rawBytes[3] == 4.toByte()
        ) {
            return importProjectIrspZip(ByteArrayInputStream(rawBytes))
        }
        return importProjectJson(rawBytes.toString(Charsets.UTF_8))
    }

    private fun allocateUniqueProjectName(rawName: String): String {
        val base = sanitizeFileName(rawName)
        var candidate = base
        var suffix = 2
        while (projectDirForName(candidate).exists()) {
            candidate = "$base ($suffix)"
            suffix++
        }
        return candidate
    }

    // ================= PROJECT FILE STRUCTURE INSPECTOR, COLLECT ALL & .IRSP ZIP =================

    fun inspectProjectStructure(project: DawProjectModel, snapshotKey: String): ProjectStructureSnapshot {
        val safeName = sanitizeFileName(project.name)
        val projectDir = projectDirForName(safeName)
        val projectJson = File(projectDir, "project.irides")
        val samplesDir = File(projectDir, "samples")
        val previewFile = File(projectDir, "preview.wav")
        val snapDir = snapshotDirFor(snapshotKey, project.name)

        val samplesPrefix = runCatching { samplesDir.canonicalPath }.getOrDefault(samplesDir.absolutePath)
            .replace('\\', '/').trimEnd('/') + "/"

        val sampleFiles = if (samplesDir.isDirectory) {
            samplesDir.listFiles { f -> f.isFile }
                ?.sortedBy { it.name.lowercase() }
                ?.map { f ->
                    ProjectFolderEntry(
                        relativePath = "samples/${f.name}",
                        displayName = f.name,
                        isDirectory = false,
                        sizeBytes = f.length()
                    )
                } ?: emptyList()
        } else {
            emptyList()
        }

        val externalAudio = LinkedHashSet<String>()
        project.tracks.forEach { trk ->
            trk.clips.forEach { clip ->
                val raw = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return@forEach
                if (raw.startsWith("samples/")) return@forEach
                val f = resolveExistingAudioFile(raw, project.name)
                if (f != null && f.isFile) {
                    val norm = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath).replace('\\', '/')
                    if (!norm.startsWith(samplesPrefix)) {
                        externalAudio.add(f.absolutePath)
                    }
                }
            }
        }

        val snapshots = listSnapshots(snapshotKey, project.name)
        val snapshotBytes = if (snapDir.isDirectory) {
            snapDir.listFiles { f -> f.isFile }?.sumOf { it.length() } ?: 0L
        } else 0L

        val projectFileBytes = if (projectJson.isFile) projectJson.length() else 0L
        val previewBytes = if (previewFile.isFile) previewFile.length() else 0L
        val samplesBytes = sampleFiles.sumOf { it.sizeBytes }
        val totalBytes = projectFileBytes + samplesBytes + snapshotBytes + previewBytes

        return ProjectStructureSnapshot(
            projectDirName = safeName,
            totalSizeBytes = totalBytes,
            projectFileBytes = projectFileBytes,
            sampleFiles = sampleFiles,
            externalAudioPaths = externalAudio.toList(),
            snapshotCount = snapshots.size,
            snapshotTotalBytes = snapshotBytes,
            hasPreviewAudio = previewFile.isFile && previewBytes > 44L,
            previewBytes = previewBytes
        )
    }

    fun resolveProjectSampleFile(projectName: String, relativePath: String): File? {
        val clean = relativePath.replace('\\', '/').trimStart('/')
        if (!clean.startsWith("samples/") || clean.contains("..")) return null
        return File(projectDirForName(projectName), clean)
    }

    fun deleteProjectSample(projectName: String, relativePath: String): Boolean {
        val target = resolveProjectSampleFile(projectName, relativePath) ?: return false
        return target.isFile && target.delete()
    }

    private fun canonicalPathSafe(file: File): String =
        runCatching { file.canonicalPath }.getOrDefault(file.absolutePath).replace('\\', '/')

    private fun sha256OfFile(file: File): String? {
        if (!file.isFile) return null
        return runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { inp ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    private fun clipMatchesSample(clip: MidiClipModel, projectName: String, relativePath: String, targetCanon: String): Boolean {
        val raw = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return false
        val cleanRel = relativePath.replace('\\', '/').trimStart('/')
        if (raw.replace('\\', '/').trimStart('/') == cleanRel) return true
        val resolved = resolveExistingAudioFile(raw, projectName) ?: File(raw)
        return canonicalPathSafe(resolved) == targetCanon
    }

    fun countClipsUsingProjectSample(project: DawProjectModel, relativePath: String): Int {
        val targetFile = resolveProjectSampleFile(project.name, relativePath) ?: return 0
        val targetCanon = canonicalPathSafe(targetFile)
        var count = 0
        project.tracks.forEach { trk ->
            trk.clips.forEach { clip ->
                if (clipMatchesSample(clip, project.name, relativePath, targetCanon)) count++
            }
        }
        return count
    }

    /**
     * Searches the public audio library (`audio/`) for an identical sample matching `privateFile`
     * by exact byte size + SHA-256 digest. Prefers matching stem/filename when multiple identical copies exist.
     */
    fun findMatchingPublicAudio(privateFile: File): File? {
        if (!privateFile.isFile) return null
        val targetLen = privateFile.length()
        if (targetLen <= 0L) return null
        val candidates = listImportedAudioFiles().filter { it.isFile && it.length() == targetLen }
        if (candidates.isEmpty()) return null
        val targetHash = sha256OfFile(privateFile) ?: return null
        val matches = candidates.filter { cand -> sha256OfFile(cand) == targetHash }
        if (matches.isEmpty()) return null
        val targetNameLower = privateFile.name.lowercase()
        val targetStemLower = privateFile.nameWithoutExtension.lowercase()
        return matches.firstOrNull { it.name.lowercase() == targetNameLower }
            ?: matches.firstOrNull { it.nameWithoutExtension.lowercase().startsWith(targetStemLower) }
            ?: matches.first()
    }

    fun relinkProjectSampleToFile(project: DawProjectModel, relativePath: String, newTargetFile: File): DawProjectModel {
        val targetFile = resolveProjectSampleFile(project.name, relativePath) ?: return project
        val targetCanon = canonicalPathSafe(targetFile)
        val newAbs = newTargetFile.absolutePath
        return project.copy(
            tracks = project.tracks.map { trk ->
                trk.copy(
                    clips = trk.clips.map { clip ->
                        if (clipMatchesSample(clip, project.name, relativePath, targetCanon)) {
                            clip.copy(audioFilePath = newAbs)
                        } else clip
                    }
                )
            }
        )
    }

    fun removeClipsUsingProjectSample(project: DawProjectModel, relativePath: String): DawProjectModel {
        val targetFile = resolveProjectSampleFile(project.name, relativePath) ?: return project
        val targetCanon = canonicalPathSafe(targetFile)
        return project.copy(
            tracks = project.tracks.map { trk ->
                trk.copy(
                    clips = trk.clips.filterNot { clip ->
                        clipMatchesSample(clip, project.name, relativePath, targetCanon)
                    }
                )
            }
        )
    }

    /**
     * Audits all saved projects (plus the currently open in-memory project) to find every project
     * referencing any of `targetFiles` from the public audio library.
     */
    fun findProjectsUsingPublicAudio(
        targetFiles: List<File>,
        currentProject: DawProjectModel? = null
    ): List<PublicAudioReference> {
        if (targetFiles.isEmpty()) return emptyList()
        migrateLegacyFlatProjectsIfNeeded()
        val targetCanons = targetFiles.map { canonicalPathSafe(it) }.toSet()
        val targetAbsSet = targetFiles.map { it.absolutePath.replace('\\', '/') }.toSet()
        val refs = mutableListOf<PublicAudioReference>()
        val currentFileName = currentProject?.let { "${sanitizeFileName(it.name)}.irides" }

        fun countMatchesInProject(proj: DawProjectModel): Int {
            var cnt = 0
            proj.tracks.forEach { trk ->
                trk.clips.forEach { clip ->
                    val raw = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return@forEach
                    val rawNorm = raw.replace('\\', '/')
                    if (rawNorm in targetAbsSet) {
                        cnt++
                    } else {
                        val resolved = resolveExistingAudioFile(raw, proj.name) ?: File(raw)
                        if (canonicalPathSafe(resolved) in targetCanons) cnt++
                    }
                }
            }
            return cnt
        }

        if (currentProject != null) {
            val curCnt = countMatchesInProject(currentProject)
            if (curCnt > 0) {
                refs.add(
                    PublicAudioReference(
                        projectFileName = currentFileName ?: "${sanitizeFileName(currentProject.name)}.irides",
                        projectName = currentProject.name,
                        clipCount = curCnt,
                        isCurrentOpenProject = true
                    )
                )
            }
        }

        for ((dir, _) in listProjectDirectories()) {
            val fn = "${dir.name}.irides"
            if (currentFileName != null && fn.equals(currentFileName, ignoreCase = true)) continue
            val loaded = loadProject(fn) ?: continue
            val cnt = countMatchesInProject(loaded)
            if (cnt > 0) {
                refs.add(
                    PublicAudioReference(
                        projectFileName = fn,
                        projectName = loaded.name.ifBlank { dir.name },
                        clipCount = cnt,
                        isCurrentOpenProject = false
                    )
                )
            }
        }
        return refs
    }

    /**
     * Packs (copies) all targeted public audio files into each referencing project's private `samples/`
     * folder and updates clip paths before those public files are deleted.
     * Returns `(updatedCurrentProjectOrNull, packedProjectCount)`.
     */
    fun packPublicAudioIntoProjects(
        targetFiles: List<File>,
        currentProject: DawProjectModel? = null
    ): Pair<DawProjectModel?, Int> {
        if (targetFiles.isEmpty()) return null to 0
        migrateLegacyFlatProjectsIfNeeded()
        val targetCanons = targetFiles.map { canonicalPathSafe(it) }.toSet()
        val targetAbsSet = targetFiles.map { it.absolutePath.replace('\\', '/') }.toSet()
        var packedProjects = 0

        fun packForProject(proj: DawProjectModel): Pair<DawProjectModel, Boolean> {
            val samplesDir = projectSamplesDirFor(proj.name)
            val copiedMap = HashMap<String, String>()
            var changed = false
            val updatedTracks = proj.tracks.map { trk ->
                trk.copy(
                    clips = trk.clips.map { clip ->
                        val raw = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return@map clip
                        val rawNorm = raw.replace('\\', '/')
                        val resolved = resolveExistingAudioFile(raw, proj.name) ?: File(raw)
                        val canon = canonicalPathSafe(resolved)
                        if (rawNorm !in targetAbsSet && canon !in targetCanons) return@map clip
                        if (!resolved.isFile) return@map clip
                        val destAbs = copiedMap.getOrPut(canon) {
                            val dest = uniqueMediaDestination(samplesDir, resolved.name, resolved.length())
                            if (!dest.exists() || dest.length() != resolved.length()) {
                                runCatching { resolved.copyTo(dest, overwrite = true) }
                            }
                            dest.absolutePath
                        }
                        changed = true
                        clip.copy(audioFilePath = destAbs)
                    }
                )
            }
            return (if (changed) proj.copy(tracks = updatedTracks) else proj) to changed
        }

        val currentFileName = currentProject?.let { "${sanitizeFileName(it.name)}.irides" }
        var updatedCurrent: DawProjectModel? = null
        if (currentProject != null) {
            val (nextCur, changed) = packForProject(currentProject)
            if (changed) {
                updatedCurrent = nextCur
                packedProjects++
            }
        }

        for ((dir, _) in listProjectDirectories()) {
            val fn = "${dir.name}.irides"
            if (currentFileName != null && fn.equals(currentFileName, ignoreCase = true)) {
                // If current project also exists on disk and was packed, persist the disk copy too if unchanged?
                // Wait: if currentProject is open in Studio, caller commits updatedCurrent and saves if desired,
                // OR we also update disk project if saved so both disk & memory stay safe.
                continue
            }
            val bundle = loadProjectBundle(fn) ?: continue
            val (nextProj, changed) = packForProject(bundle.project)
            if (changed) {
                saveProjectBundle(bundle.copy(project = nextProj), nextProj.name)
                packedProjects++
            }
        }

        return updatedCurrent to packedProjects
    }

    /**
     * Copies every external / public-library audio clip referenced by `project` into
     * `projects/<projectName>/samples/` and rewrites each clip's `audioFilePath` to the
     * collected copy (which persists as portable relative `samples/<filename>` in `project.irides`).
     * Returns `(updatedProject, copiedCount)`.
     */
    fun collectProjectMedia(project: DawProjectModel): Pair<DawProjectModel, Int> {
        val samplesDir = projectSamplesDirFor(project.name)
        val samplesCanonical = runCatching { samplesDir.canonicalPath }.getOrDefault(samplesDir.absolutePath)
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
                val srcParent = runCatching { srcFile.parentFile?.canonicalPath }.getOrNull()
                val targetFile = if (srcParent == samplesCanonical) {
                    srcFile
                } else {
                    val dest = uniqueMediaDestination(samplesDir, srcFile.name, srcFile.length())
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
     * Exports a self-contained `.irsp` (IridesWave Studio Project) ZIP archive containing:
     *  - `project.irides` (pure UTF-8 JSON with portable relative `samples/<filename>` paths)
     *  - `samples/<filename>` for every referenced audio clip & project-local sample
     *  - `preview.wav` (if cached)
     *  - `snapshots/index.json` + snapshot `.irides` files (when `includeSnapshots == true`)
     * Returns the number of audio sample files packaged.
     */
    fun exportProjectIrspZip(
        bundle: ProjectBundle,
        outputStream: OutputStream,
        includeSnapshots: Boolean = true,
        snapshotKey: String? = null
    ): Int {
        val sampleFiles = LinkedHashMap<String, File>() // relPath -> source File
        val usedEntryNames = HashSet<String>()

        val portableTracks = bundle.project.tracks.map { track ->
            val portableClips = track.clips.map { clip ->
                val rawPath = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return@map clip
                val srcFile = resolveExistingAudioFile(rawPath, bundle.project.name) ?: return@map clip
                val existingRel = sampleFiles.entries.firstOrNull {
                    runCatching { it.value.canonicalPath == srcFile.canonicalPath }.getOrDefault(false)
                }?.key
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
                    val rp = "samples/$candidate"
                    sampleFiles[rp] = srcFile
                    rp
                }
                clip.copy(audioFilePath = relPath)
            }
            track.copy(clips = portableClips)
        }

        // Also include any extra project-local files inside projects/<name>/samples/
        val localSamplesDir = File(projectDirForName(bundle.project.name), "samples")
        if (localSamplesDir.isDirectory) {
            localSamplesDir.listFiles { f -> f.isFile }?.forEach { lf ->
                val alreadyAdded = sampleFiles.values.any {
                    runCatching { it.canonicalPath == lf.canonicalPath }.getOrDefault(false)
                }
                if (!alreadyAdded) {
                    val base = sanitizeFileName(lf.nameWithoutExtension).take(48)
                    val ext = lf.extension.ifBlank { "wav" }
                    var candidate = "$base.$ext"
                    var n = 2
                    while (!usedEntryNames.add(candidate.lowercase())) {
                        candidate = "${base}_$n.$ext"
                        n++
                    }
                    sampleFiles["samples/$candidate"] = lf
                }
            }
        }

        val portableBundle = bundle.copy(project = bundle.project.copy(tracks = portableTracks))
        val projectJsonBytes = ProjectSerializer.encodeProjectBundle(portableBundle).toByteArray(Charsets.UTF_8)
        val previewFile = File(projectDirForName(bundle.project.name), "preview.wav")

        ZipOutputStream(outputStream).use { zos ->
            zos.putNextEntry(ZipEntry("project.irides"))
            zos.write(projectJsonBytes)
            zos.closeEntry()

            sampleFiles.forEach { (relPath, srcFile) ->
                if (srcFile.isFile) {
                    zos.putNextEntry(ZipEntry(relPath))
                    srcFile.inputStream().use { inp -> inp.copyTo(zos, bufferSize = 65536) }
                    zos.closeEntry()
                }
            }

            if (previewFile.isFile && previewFile.length() > 44L) {
                zos.putNextEntry(ZipEntry("preview.wav"))
                previewFile.inputStream().use { inp -> inp.copyTo(zos, bufferSize = 65536) }
                zos.closeEntry()
            }

            if (includeSnapshots) {
                val key = snapshotKey ?: "${bundle.project.createdAtMs}_${bundle.project.name}"
                val snapDir = snapshotDirFor(key, bundle.project.name)
                if (snapDir.isDirectory) {
                    snapDir.listFiles { f -> f.isFile && (f.name == "index.json" || f.name.endsWith(".irides")) }
                        ?.forEach { sf ->
                            zos.putNextEntry(ZipEntry("snapshots/${sf.name}"))
                            sf.inputStream().use { inp -> inp.copyTo(zos, bufferSize = 65536) }
                            zos.closeEntry()
                        }
                }
            }
        }
        return sampleFiles.size
    }

    /** Backwards-compatible wrapper forwarding to `exportProjectIrspZip`. */
    fun exportProjectPackageZip(bundle: ProjectBundle, outputStream: OutputStream): Int =
        exportProjectIrspZip(bundle, outputStream, includeSnapshots = loadSettings().includeSnapshotsInIrsp)

    /**
     * Imports a `.irsp` ZIP package into a fresh single-folder `projects/<ProjectName>/`,
     * extracting `samples/`, `preview.wav`, and `snapshots/` cleanly.
     */
    fun importProjectIrspZip(inputStream: InputStream): SavedProjectMeta? {
        var projectJson: String? = null
        val extractedSampleFiles = LinkedHashMap<String, File>()
        val extractedSnapshotFiles = LinkedHashMap<String, File>()
        var extractedPreview: File? = null
        val stagingDir = File(appContext.cacheDir, "irsp_import_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (entry.isDirectory || name.contains("..")) {
                        zis.closeEntry()
                        continue
                    }
                    when {
                        name.equals("project.irides", ignoreCase = true) ||
                            (!name.contains('/') && name.endsWith(".irides", ignoreCase = true)) -> {
                            projectJson = zis.readBytes().toString(Charsets.UTF_8)
                        }
                        name.equals("preview.wav", ignoreCase = true) -> {
                            val tmpPrev = File(stagingDir, "preview.wav")
                            tmpPrev.outputStream().use { out -> zis.copyTo(out, bufferSize = 65536) }
                            extractedPreview = tmpPrev
                        }
                        name.startsWith("samples/", ignoreCase = true) ||
                            name.startsWith("media/", ignoreCase = true) -> {
                            val safeLeaf = sanitizeFileName(name.substringAfterLast('/'))
                            val tmpOut = File(File(stagingDir, "samples").apply { mkdirs() }, safeLeaf)
                            tmpOut.outputStream().use { out -> zis.copyTo(out, bufferSize = 65536) }
                            extractedSampleFiles[name] = tmpOut
                            extractedSampleFiles["samples/$safeLeaf"] = tmpOut
                            extractedSampleFiles["media/$safeLeaf"] = tmpOut
                        }
                        name.startsWith("snapshots/", ignoreCase = true) -> {
                            val safeLeaf = name.substringAfterLast('/')
                            if (safeLeaf == "index.json" || safeLeaf.endsWith(".irides")) {
                                val tmpSnap = File(File(stagingDir, "snapshots").apply { mkdirs() }, safeLeaf)
                                tmpSnap.outputStream().use { out -> zis.copyTo(out, bufferSize = 65536) }
                                extractedSnapshotFiles[safeLeaf] = tmpSnap
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }

            val json = projectJson ?: return null
            val decoded = runCatching { ProjectSerializer.decodeProjectBundle(json) }.getOrNull() ?: return null
            val finalName = allocateUniqueProjectName(decoded.project.name)
            val destProjectDir = projectDirForName(finalName).apply { mkdirs() }
            val destSamplesDir = File(destProjectDir, "samples").apply { mkdirs() }
            val movedMap = LinkedHashMap<String, String>()

            extractedSampleFiles.forEach { (relKey, tmpFile) ->
                if (tmpFile.exists()) {
                    val dest = uniqueMediaDestination(destSamplesDir, tmpFile.name, tmpFile.length())
                    if (!dest.exists()) {
                        tmpFile.copyTo(dest, overwrite = true)
                    }
                    movedMap[relKey] = dest.absolutePath
                }
            }

            extractedPreview?.takeIf { it.isFile && it.length() > 44L }?.let { prev ->
                runCatching { prev.copyTo(File(destProjectDir, "preview.wav"), overwrite = true) }
            }

            if (extractedSnapshotFiles.isNotEmpty()) {
                val destSnapDir = File(destProjectDir, "snapshots").apply { mkdirs() }
                extractedSnapshotFiles.forEach { (leaf, tmpSnap) ->
                    runCatching { tmpSnap.copyTo(File(destSnapDir, leaf), overwrite = true) }
                }
            }

            val relinkedTracks = decoded.project.tracks.map { trk ->
                trk.copy(
                    clips = trk.clips.map { clip ->
                        val p = clip.audioFilePath?.replace('\\', '/')
                        if (p.isNullOrBlank()) clip
                        else {
                            val leaf = p.substringAfterLast('/')
                            val resolved = movedMap[p] ?: movedMap["samples/$leaf"] ?: movedMap["media/$leaf"]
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
        val norm = rawPath.replace('\\', '/')
        if (norm.startsWith("samples/")) {
            val inFolder = File(projectDirForName(projectName), norm)
            if (inFolder.isFile) return inFolder
        }
        val direct = File(rawPath)
        if (direct.isFile) return direct
        val leaf = norm.substringAfterLast('/')
        val inProjectSamples = File(projectSamplesDirFor(projectName), leaf)
        if (inProjectSamples.isFile) return inProjectSamples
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

    fun migrateAllProjectsToSafTree(treeUriString: String): Int {
        if (treeUriString.isBlank()) return 0
        migrateLegacyFlatProjectsIfNeeded()
        val entries = listProjectDirectories()
        var count = 0
        for ((dir, file) in entries) {
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            if (mirrorProjectToSafTree(treeUriString, "${dir.name}.irides", text)) {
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

    // ================= PUBLIC AUDIO LIBRARY =================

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

    // ================= DUPLICATE / RENAME / DELETE (SINGLE-FOLDER ATOMIC) =================

    fun duplicateProject(fileName: String): SavedProjectMeta? {
        migrateLegacyFlatProjectsIfNeeded()
        val srcDir = projectDirForFileName(fileName)
        val loaded = loadProjectBundle(fileName) ?: return null
        val base = loaded.project.name
        var suffix = 2
        var candidate = "$base ($suffix)"
        while (projectDirForName(candidate).exists()) {
            suffix++
            candidate = "$base ($suffix)"
        }
        val destDir = projectDirForName(candidate).apply { mkdirs() }
        // Copy samples/, preview.wav, snapshots/ into the duplicated folder
        val srcSamples = File(srcDir, "samples")
        if (srcSamples.isDirectory) {
            runCatching { srcSamples.copyRecursively(File(destDir, "samples"), overwrite = true) }
        }
        val srcPreview = File(srcDir, "preview.wav")
        if (srcPreview.isFile) {
            runCatching { srcPreview.copyTo(File(destDir, "preview.wav"), overwrite = true) }
        }
        val srcSnaps = File(srcDir, "snapshots")
        if (srcSnaps.isDirectory) {
            runCatching { srcSnaps.copyRecursively(File(destDir, "snapshots"), overwrite = true) }
        }

        // Re-point any clips that were in srcDir/samples/ to destDir/samples/
        val srcSamplesCanon = runCatching { srcSamples.canonicalPath }.getOrDefault(srcSamples.absolutePath)
            .replace('\\', '/').trimEnd('/') + "/"
        val destSamplesDir = File(destDir, "samples")
        val updatedTracks = loaded.project.tracks.map { trk ->
            trk.copy(
                clips = trk.clips.map { clip ->
                    val raw = clip.audioFilePath ?: return@map clip
                    val norm = runCatching { File(raw).canonicalPath }.getOrDefault(raw).replace('\\', '/')
                    if (norm.startsWith(srcSamplesCanon)) {
                        val rel = norm.removePrefix(srcSamplesCanon)
                        clip.copy(audioFilePath = File(destSamplesDir, rel).absolutePath)
                    } else clip
                }
            )
        }
        val meta = saveProjectBundle(loaded.copy(project = loaded.project.copy(tracks = updatedTracks)), candidate)
        val (folders, assigns) = readFolderState()
        assigns[fileName]?.let { fid ->
            assigns[meta.fileName] = fid
            writeFolderState(folders, assigns)
        }
        return meta
    }

    fun renameProject(fileName: String, newName: String): SavedProjectMeta? {
        migrateLegacyFlatProjectsIfNeeded()
        val oldDir = projectDirForFileName(fileName)
        val clean = sanitizeFileName(newName)
        val newDir = projectDirForName(clean)
        val loaded = loadProjectBundle(fileName) ?: return null
        val (folders, assigns) = readFolderState()
        val oldFolderId = assigns.remove(fileName)

        if (oldDir.exists() && oldDir.absolutePath != newDir.absolutePath) {
            if (!oldDir.renameTo(newDir)) {
                runCatching {
                    oldDir.copyRecursively(newDir, overwrite = true)
                    oldDir.deleteRecursively()
                }
            }
        }
        // Relink clip paths from oldDir/samples -> newDir/samples before saving JSON
        val oldSamplesPrefix = oldDir.absolutePath.replace('\\', '/').trimEnd('/') + "/samples/"
        val newSamplesDir = File(newDir, "samples")
        val relinked = loaded.project.tracks.map { trk ->
            trk.copy(
                clips = trk.clips.map { clip ->
                    val raw = clip.audioFilePath ?: return@map clip
                    val norm = raw.replace('\\', '/')
                    if (norm.startsWith(oldSamplesPrefix)) {
                        clip.copy(audioFilePath = File(newSamplesDir, norm.removePrefix(oldSamplesPrefix)).absolutePath)
                    } else clip
                }
            )
        }
        val meta = saveProjectBundle(loaded.copy(project = loaded.project.copy(tracks = relinked)), clean)
        if (oldFolderId != null) {
            assigns[meta.fileName] = oldFolderId
            writeFolderState(folders, assigns)
        }
        if (fileName != meta.fileName) {
            removeIndexRow(fileName)
        }
        return meta
    }

    fun deleteProject(fileName: String): Boolean {
        migrateLegacyFlatProjectsIfNeeded()
        val (folders, assigns) = readFolderState()
        if (assigns.remove(fileName) != null) {
            writeFolderState(folders, assigns)
        }
        removeIndexRow(fileName)
        val dir = projectDirForFileName(fileName)
        val legacyFlat = File(projectsDir, fileName)
        if (legacyFlat.isFile) legacyFlat.delete()
        return dir.exists() && dir.deleteRecursively()
    }

    // ================= GIT-STYLE PROJECT SNAPSHOTS (STORED IN projects/<Name>/snapshots/) =================

    private fun extractProjectNameFromSessionKey(projectKey: String): String? {
        val trimmed = projectKey.trim()
        val idx = trimmed.indexOf('_')
        if (idx > 0 && idx < trimmed.length - 1) {
            val prefix = trimmed.substring(0, idx)
            if (prefix.all { it.isDigit() }) {
                return trimmed.substring(idx + 1).takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun legacySnapshotDirFor(projectKey: String): File {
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
        return File(legacySnapshotsRoot, folderName)
    }

    private fun snapshotDirFor(projectKey: String, projectName: String? = null): File {
        val resolvedName = projectName?.takeIf { it.isNotBlank() }
            ?: extractProjectNameFromSessionKey(projectKey)
        val targetDir = if (resolvedName != null) {
            File(projectDirForName(resolvedName), "snapshots").apply { mkdirs() }
        } else {
            legacySnapshotDirFor(projectKey).apply { mkdirs() }
        }
        // Transparently migrate legacy hashed snapshot folder if present
        if (resolvedName != null && !File(targetDir, "index.json").isFile) {
            val legacy = legacySnapshotDirFor(projectKey)
            if (legacy.isDirectory && File(legacy, "index.json").isFile) {
                runCatching {
                    legacy.copyRecursively(targetDir, overwrite = false)
                    legacy.deleteRecursively()
                }
            }
        }
        return targetDir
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

    fun listSnapshots(projectKey: String, projectName: String? = null): List<ProjectSnapshotMeta> = synchronized(snapshotLock) {
        val dir = snapshotDirFor(projectKey, projectName)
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
        val dir = snapshotDirFor(projectKey, bundle.project.name)
        val nowMs = System.currentTimeMillis()
        val hashSuffix = UUID.randomUUID().toString().replace("-", "").take(8)
        val id = "snap_${nowMs}_$hashSuffix"

        val snapshotFile = File(dir, "$id.irides")
        val portableProject = relativizeProjectPathsForSave(bundle.project, bundle.project.name)
        val payload = ProjectSerializer.encodeProjectBundle(bundle.copy(project = portableProject))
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

    fun loadSnapshot(projectKey: String, snapshotId: String, projectName: String? = null): ProjectBundle? = synchronized(snapshotLock) {
        val safeId = sanitizeSnapshotId(snapshotId) ?: return null
        val dir = snapshotDirFor(projectKey, projectName)
        val file = File(dir, "$safeId.irides")
        if (!file.isFile) return null
        runCatching {
            val decoded = ProjectSerializer.decodeProjectBundle(file.readText(Charsets.UTF_8))
            val resolvedName = projectName ?: decoded.project.name
            decoded.copy(project = resolveProjectPathsOnLoad(decoded.project, resolvedName))
        }.getOrNull()
    }

    fun deleteSnapshot(projectKey: String, snapshotId: String, projectName: String? = null): Boolean = synchronized(snapshotLock) {
        val safeId = sanitizeSnapshotId(snapshotId) ?: return false
        val dir = snapshotDirFor(projectKey, projectName)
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
