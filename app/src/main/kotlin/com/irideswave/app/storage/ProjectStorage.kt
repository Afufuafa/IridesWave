package com.irideswave.app.storage

import android.content.Context
import com.irideswave.model.*
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Local file storage for IridesWave `.irides` projects, folders, imported audio assets,
 * cached `.preview.wav` audio previews, Git-style persistent project snapshots, and studio preferences.
 */
class ProjectStorage(context: Context) {

    private val appContext: Context = context.applicationContext
    private val projectsDir = File(context.filesDir, "projects").apply { mkdirs() }
    private val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
    private val previewDir = File(context.filesDir, "previews").apply { mkdirs() }
    private val snapshotsRoot: File by lazy {
        File(appContext.filesDir, "project_snapshots").apply { mkdirs() }
    }
    private val snapshotLock = Any()
    private val settingsFile = File(context.filesDir, "settings.json")
    private val foldersFile = File(context.filesDir, "folders.json")
    private val aiSessionsFile = File(context.filesDir, "ai_sessions.json")

    fun loadAiSessions(): Map<String, List<SavedAiChatMessage>> {
        if (!aiSessionsFile.exists()) return emptyMap()
        return runCatching {
            ProjectSerializer.decodeAiSessionsMap(aiSessionsFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyMap())
    }

    fun saveAiSessions(sessions: Map<String, List<SavedAiChatMessage>>) {
        runCatching {
            val tmp = File(aiSessionsFile.parentFile, "ai_sessions.json.tmp")
            tmp.writeText(ProjectSerializer.encodeAiSessionsMap(sessions), Charsets.UTF_8)
            if (!tmp.renameTo(aiSessionsFile)) {
                aiSessionsFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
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
            settingsFile.writeText(ProjectSerializer.encodeSettings(settings), Charsets.UTF_8)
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
            foldersFile.writeText(ProjectSerializer.encodeFolders(folders, assignments), Charsets.UTF_8)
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

    // ================= PROJECTS =================

    fun listProjects(): List<SavedProjectMeta> {
        val files = projectsDir.listFiles { f -> f.isFile && f.name.endsWith(".irides") } ?: return emptyList()
        val (_, assigns) = readFolderState()
        return files
            .sortedByDescending { it.lastModified() }
            .map { f ->
                val decoded = runCatching {
                    ProjectSerializer.decodeProject(f.readText(Charsets.UTF_8))
                }.getOrNull()
                val previewFile = previewFileFor(f.name)

                SavedProjectMeta(
                    fileName = f.name,
                    projectName = decoded?.name?.ifBlank { f.name.removeSuffix(".irides") }
                        ?: f.name.removeSuffix(".irides"),
                    lastModifiedMs = f.lastModified(),
                    sizeBytes = f.length(),
                    bpm = decoded?.bpm ?: 124.0,
                    trackCount = decoded?.tracks?.size ?: 0,
                    clipCount = decoded?.tracks?.sumOf { it.clips.size } ?: 0,
                    trackColors = decoded?.tracks?.map { it.colorHex } ?: emptyList(),
                    hasPreviewAudio = previewFile.exists() && previewFile.length() > 44L,
                    folderId = assigns[f.name],
                    workTimeSeconds = decoded?.workTimeSeconds ?: 0L
                )
            }
    }

    fun listImportedAudioFiles(): List<File> {
        return audioDir.listFiles { f -> f.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun saveProject(project: DawProjectModel, customName: String? = null): SavedProjectMeta =
        saveProjectBundle(ProjectBundle(project = project), customName)

    fun saveProjectBundle(bundle: ProjectBundle, customName: String? = null): SavedProjectMeta {
        val project = bundle.project
        val finalName = sanitizeFileName(customName?.takeIf { it.isNotBlank() } ?: project.name)
        val updatedProject = project.copy(
            name = finalName,
            createdAtMs = if (project.createdAtMs > 0L) project.createdAtMs else System.currentTimeMillis()
        )
        val file = File(projectsDir, "$finalName.irides")
        val tmp = File(projectsDir, "$finalName.irides.tmp")
        val payload = ProjectSerializer.encodeProjectBundle(bundle.copy(project = updatedProject))
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(payload, Charsets.UTF_8)
            tmp.delete()
        }
        val previewFile = previewFileFor(file.name)
        val (_, assigns) = readFolderState()
        return SavedProjectMeta(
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
    }

    fun loadProject(fileName: String): DawProjectModel? = loadProjectBundle(fileName)?.project

    fun loadProjectBundle(fileName: String): ProjectBundle? {
        val file = File(projectsDir, fileName)
        if (!file.exists()) return null
        return runCatching {
            ProjectSerializer.decodeProjectBundle(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun importProjectJson(jsonText: String): SavedProjectMeta? {
        val decoded = runCatching { ProjectSerializer.decodeProjectBundle(jsonText) }.getOrNull() ?: return null
        var candidate = sanitizeFileName(decoded.project.name)
        var suffix = 2
        while (File(projectsDir, "$candidate.irides").exists()) {
            candidate = "${sanitizeFileName(decoded.project.name)} ($suffix)"
            suffix++
        }
        return saveProjectBundle(decoded, candidate)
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
        val preview = previewFileFor(fileName)
        if (preview.exists()) preview.delete()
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
