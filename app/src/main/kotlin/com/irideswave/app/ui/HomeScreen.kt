package com.irideswave.app.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import com.irideswave.app.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.components.IconToolButton
import com.irideswave.app.ui.components.StudioCheckBadge
import com.irideswave.app.ui.components.StudioDropdownMenu
import com.irideswave.app.ui.components.StudioHorizontalSlider
import com.irideswave.app.ui.components.StudioPillGroup
import com.irideswave.app.ui.components.glassBorder
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.i18n.formatWorkDuration
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.LiquidGlassBox
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.model.ConnectedMidiDevice
import com.irideswave.model.ProjectFolder
import com.irideswave.model.SavedProjectMeta
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private sealed class DesktopGridEntry(val key: String) {
    data class FolderEntry(val folder: ProjectFolder, val children: List<SavedProjectMeta>) : DesktopGridEntry("fld_${folder.id}")
    data class ProjectEntry(val meta: SavedProjectMeta) : DesktopGridEntry("prj_${meta.fileName}")
}

/**
 * ReveriePaint + Android-Launcher Desktop Gallery Hub:
 *  - Folders and root Projects live TOGETHER in the same grid (Android desktop folder UX!).
 *  - Long-press drag a Project (or multi-selected batch) directly ONTO a Folder card to move it in.
 *  - Tap a Folder card to open an animated floating Glass Folder Overlay; long-press drag any project
 *    OUTSIDE the folder card bounds to pull it right back out to the main desktop!
 *  - Seekable preview playback scrubber right on playing cards.
 *  - Top-right Select button -> multi-select batch move / delete.
 */
@Composable
fun HomeScreen(
    projects: List<SavedProjectMeta>,
    folders: List<ProjectFolder>,
    connectedMidiDevices: List<ConnectedMidiDevice>,
    previewPlayingFileName: String?,
    previewLoadingFileName: String?,
    previewProgress: Float,
    previewPositionMs: Int,
    previewDurationMs: Int,
    onTogglePreview: (SavedProjectMeta) -> Unit,
    onSeekPreview: (Float) -> Unit,
    onOpenProject: (SavedProjectMeta) -> Unit,
    onCreateBlankProject: () -> Unit,
    onCreateDemoProject: () -> Unit,
    onCreateAmbientProject: () -> Unit,
    onImportProjectFile: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameFolder: (String, String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onMoveProjectsToFolder: (Set<String>, String?) -> Unit,
    onRenameProject: (SavedProjectMeta, String) -> Unit,
    onDuplicateProject: (SavedProjectMeta) -> Unit,
    onExportProject: (SavedProjectMeta) -> Unit = {},
    onDeleteProjects: (Set<String>) -> Unit,
    onOpenSettings: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var searchQuery by remember { mutableStateOf("") }
    var searchFocused by remember { mutableStateOf(false) }
    var searchBoxBounds by remember { mutableStateOf<Rect?>(null) }

    BackHandler(enabled = searchFocused) {
        focusManager.clearFocus()
        keyboardController?.hide()
    }
    var openedFolderId by remember { mutableStateOf<String?>(null) }
    var rememberedOpenFolder by remember { mutableStateOf<ProjectFolder?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(projects) {
        val validNames = projects.map { it.fileName }.toSet()
        if (selectedFiles.any { it !in validNames }) {
            selectedFiles = selectedFiles.intersect(validNames)
        }
    }

    var renamingMeta by remember { mutableStateOf<SavedProjectMeta?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showCreateMoreMenu by remember { mutableStateOf(false) }
    var renamingFolder by remember { mutableStateOf<ProjectFolder?>(null) }
    var showMoveFolderPicker by remember { mutableStateOf(false) }

    // Unified Drag-In / Drag-Out state
    var draggingFileNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    var draggingFromOpenFolder by remember { mutableStateOf(false) }
    var draggingLabel by remember { mutableStateOf("") }
    var dragFingerRootPos by remember { mutableStateOf(Offset.Zero) }
    var dragTotalDist by remember { mutableFloatStateOf(0f) }

    val folderCardBounds = remember { mutableStateMapOf<String, Rect>() }
    var hoveredFolderId by remember { mutableStateOf<String?>(null) }
    var openFolderOverlayBounds by remember { mutableStateOf<Rect?>(null) }
    var isDraggingOutOfFolder by remember { mutableStateOf(false) }

    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    val validFolderIds = remember(folders) { folders.map { it.id }.toSet() }
    val activeOpenFolder = remember(folders, openedFolderId) {
        folders.firstOrNull { it.id == openedFolderId }
    }
    if (activeOpenFolder != null) rememberedOpenFolder = activeOpenFolder

    val openedSubFolders = remember(folders, openedFolderId) {
        if (openedFolderId == null) emptyList()
        else folders.filter { it.parentId == openedFolderId }
    }
    val openedFolderProjects = remember(projects, openedFolderId) {
        if (openedFolderId == null) emptyList()
        else projects.filter { it.folderId == openedFolderId }
    }

    // Helper: collect all descendant folder IDs (including self) for accurate folder card preview thumbnails
    fun collectSubtreeProjects(rootId: String): List<SavedProjectMeta> {
        val ids = HashSet<String>()
        val queue = ArrayDeque<String>()
        ids.add(rootId)
        queue.add(rootId)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            folders.forEach { f ->
                if (f.parentId == cur && ids.add(f.id)) queue.add(f.id)
            }
        }
        return projects.filter { it.folderId in ids }
    }

    // Main Desktop Grid entries:
    // - No search: Root folders first, followed by unfiled root projects (subfolders open inside parent folder!)
    // - Searching: Flat filtered projects matching query
    val desktopEntries = remember(projects, folders, validFolderIds, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isNotEmpty()) {
            projects.filter { it.projectName.lowercase().contains(q) }
                .map { DesktopGridEntry.ProjectEntry(it) }
        } else {
            val out = mutableListOf<DesktopGridEntry>()
            folders.filter { it.parentId == null || it.parentId !in validFolderIds }.forEach { fld ->
                out.add(DesktopGridEntry.FolderEntry(fld, collectSubtreeProjects(fld.id)))
            }
            projects.filter { it.folderId == null || it.folderId !in validFolderIds }
                .forEach { out.add(DesktopGridEntry.ProjectEntry(it)) }
            out
        }
    }

    fun updateDragHitTest(pos: Offset) {
        if (draggingFromOpenFolder) {
            hoveredFolderId = null
            val box = openFolderOverlayBounds
            isDraggingOutOfFolder = (box != null && !box.contains(pos) && dragTotalDist > 16f)
        } else {
            isDraggingOutOfFolder = false
            hoveredFolderId = folderCardBounds.entries.firstOrNull { (_, r) -> r.contains(pos) }?.key
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.type == PointerEventType.Press && searchFocused) {
                            val pt = ev.changes.firstOrNull()?.position
                            val box = searchBoxBounds
                            if (pt != null && (box == null || !box.contains(pt))) {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }
                        }
                    }
                }
            }
    ) {
        val isCompactPortrait = maxWidth < 640.dp
        val hPad = if (isCompactPortrait) 14.dp else 30.dp
        val vPad = if (isCompactPortrait) 14.dp else 20.dp
        val chromeAlpha = p.paneGlassOpacity.coerceIn(0.28f, 1.0f)
        val chromeBlurDp = p.paneGlassBlurDp.coerceIn(0f, 32f).dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = hPad, vertical = vPad),
            verticalArrangement = Arrangement.spacedBy(if (isCompactPortrait) 12.dp else 16.dp)
        ) {
            // ================= TOP HEADER BAR (ADAPTIVE FOR PHONE PORTRAIT & TABLET) =================
            if (isCompactPortrait) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_irides_logo),
                            contentDescription = s.appName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = s.appName,
                            color = p.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.3.sp
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Box {
                        val moreShape = StudioRoundedShape(StudioTokens.RadiusMd)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(moreShape)
                                .background(p.bgPanel.copy(alpha = chromeAlpha))
                                .border(StudioTokens.BorderHairline, p.borderHairline, moreShape)
                                .clickable { showCreateMoreMenu = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.MoreHoriz, contentDescription = null, tint = p.textPrimary, modifier = Modifier.size(17.dp))
                        }
                        StudioDropdownMenu(
                            expanded = showCreateMoreMenu,
                            onDismissRequest = { showCreateMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(s.fileImportProject, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.Default.FileUpload, null, tint = p.accentSecondary, modifier = Modifier.size(17.dp)) },
                                onClick = { showCreateMoreMenu = false; onImportProjectFile() }
                            )
                            DropdownMenuItem(
                                text = { Text(s.homeNewFolder, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.Default.CreateNewFolder, null, tint = p.accentPrimary, modifier = Modifier.size(17.dp)) },
                                onClick = { showCreateMoreMenu = false; showCreateFolderDialog = true }
                            )
                            HorizontalDivider(color = p.borderHairline, modifier = Modifier.padding(vertical = 2.dp))
                            DropdownMenuItem(
                                text = { Text(s.homeTemplateDemo, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.Default.AutoAwesome, null, tint = p.accentSecondary, modifier = Modifier.size(17.dp)) },
                                onClick = { showCreateMoreMenu = false; onCreateDemoProject() }
                            )
                            DropdownMenuItem(
                                text = { Text(s.homeTemplateAmbient, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.Default.Waves, null, tint = p.accentPlay, modifier = Modifier.size(17.dp)) },
                                onClick = { showCreateMoreMenu = false; onCreateAmbientProject() }
                            )
                        }
                    }
                    val settingsShape = StudioRoundedShape(StudioTokens.RadiusMd)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(settingsShape)
                            .background(p.bgPanel.copy(alpha = chromeAlpha))
                            .border(StudioTokens.BorderHairline, p.borderHairline, settingsShape)
                            .clickable { onOpenSettings() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = s.settings, tint = p.textPrimary, modifier = Modifier.size(16.dp))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val searchShape = StudioRoundedShape(StudioTokens.RadiusMd)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .onGloballyPositioned { searchBoxBounds = it.boundsInRoot() }
                            .clip(searchShape)
                            .background(p.bgPanel.copy(alpha = chromeAlpha))
                            .border(StudioTokens.BorderHairline, p.borderHairline, searchShape)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(15.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isEmpty()) {
                                Text(s.homeSearchHint, color = p.textMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                    }
                                ),
                                textStyle = TextStyle(color = p.textPrimary, fontSize = 11.5.sp),
                                cursorBrush = SolidColor(p.accentPrimary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { searchFocused = it.isFocused }
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = null,
                                tint = p.textMuted,
                                modifier = Modifier.size(14.dp).clickable {
                                    searchQuery = ""
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                }
                            )
                        }
                    }
                    val selShape = StudioRoundedShape(StudioTokens.RadiusMd)
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(selShape)
                            .background(if (selectionMode) p.accentPrimary.copy(alpha = 0.22f) else p.bgPanel.copy(alpha = chromeAlpha))
                            .border(StudioTokens.BorderHairline, if (selectionMode) p.accentPrimary.copy(alpha = 0.45f) else p.borderHairline, selShape)
                            .clickable {
                                selectionMode = !selectionMode
                                if (!selectionMode) selectedFiles = emptySet()
                            }
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            if (selectionMode) Icons.Default.Check else Icons.Default.Checklist,
                            contentDescription = null,
                            tint = if (selectionMode) p.accentPrimary else p.textPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (selectionMode) s.homeDone else s.homeSelect,
                            color = if (selectionMode) p.accentPrimary else p.textPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_irides_logo),
                        contentDescription = s.appName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = s.appName,
                        color = p.textPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.4.sp
                    )
                }

                Spacer(Modifier.weight(1f))

                if (connectedMidiDevices.isNotEmpty()) {
                    val midiShape = StudioRoundedShape(StudioTokens.RadiusMd)
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(midiShape)
                            .background(p.bgPanel.copy(alpha = chromeAlpha))
                            .border(StudioTokens.BorderHairline, p.borderHairline, midiShape)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(p.accentPlay))
                        Icon(Icons.Default.Usb, contentDescription = null, tint = p.textSecondary, modifier = Modifier.size(14.dp))
                        Text(s.midiInputReady(connectedMidiDevices.size), color = p.textSecondary, fontSize = 11.sp)
                    }
                }

                // Search Capsule
                val searchShape = StudioRoundedShape(StudioTokens.RadiusMd)
                Row(
                    modifier = Modifier
                        .width(210.dp)
                        .height(36.dp)
                        .onGloballyPositioned { searchBoxBounds = it.boundsInRoot() }
                        .clip(searchShape)
                        .background(p.bgPanel.copy(alpha = chromeAlpha))
                        .border(StudioTokens.BorderHairline, p.borderHairline, searchShape)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(16.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(s.homeSearchHint, color = p.textMuted, fontSize = 12.sp)
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                }
                            ),
                            textStyle = TextStyle(color = p.textPrimary, fontSize = 12.sp),
                            cursorBrush = SolidColor(p.accentPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { searchFocused = it.isFocused }
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = null,
                            tint = p.textMuted,
                            modifier = Modifier.size(15.dp).clickable {
                                searchQuery = ""
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }
                        )
                    }
                }

                // Top-Right "Select / Done" Multi-Select Toggle
                val selShape = StudioRoundedShape(StudioTokens.RadiusMd)
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(selShape)
                        .background(if (selectionMode) p.accentPrimary.copy(alpha = 0.22f) else p.bgPanel.copy(alpha = chromeAlpha))
                        .border(StudioTokens.BorderHairline, if (selectionMode) p.accentPrimary.copy(alpha = 0.45f) else p.borderHairline, selShape)
                        .clickable {
                            selectionMode = !selectionMode
                            if (!selectionMode) selectedFiles = emptySet()
                        }
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        if (selectionMode) Icons.Default.Check else Icons.Default.Checklist,
                        contentDescription = null,
                        tint = if (selectionMode) p.accentPrimary else p.textPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (selectionMode) s.homeDone else s.homeSelect,
                        color = if (selectionMode) p.accentPrimary else p.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                // "..." overflow menu (Import Project, New Folder, Templates) + Settings
                Box {
                    val moreShape = StudioRoundedShape(StudioTokens.RadiusMd)
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(moreShape)
                            .background(p.bgPanel.copy(alpha = chromeAlpha))
                            .border(StudioTokens.BorderHairline, p.borderHairline, moreShape)
                            .clickable { showCreateMoreMenu = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.MoreHoriz, contentDescription = null, tint = p.textPrimary, modifier = Modifier.size(18.dp))
                    }
                    StudioDropdownMenu(
                        expanded = showCreateMoreMenu,
                        onDismissRequest = { showCreateMoreMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(s.fileImportProject, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                            leadingIcon = { Icon(Icons.Default.FileUpload, null, tint = p.accentSecondary, modifier = Modifier.size(17.dp)) },
                            onClick = { showCreateMoreMenu = false; onImportProjectFile() }
                        )
                        DropdownMenuItem(
                            text = { Text(s.homeNewFolder, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                            leadingIcon = { Icon(Icons.Default.CreateNewFolder, null, tint = p.accentPrimary, modifier = Modifier.size(17.dp)) },
                            onClick = { showCreateMoreMenu = false; showCreateFolderDialog = true }
                        )
                        HorizontalDivider(color = p.borderHairline, modifier = Modifier.padding(vertical = 2.dp))
                        DropdownMenuItem(
                            text = { Text(s.homeTemplateDemo, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                            leadingIcon = { Icon(Icons.Default.AutoAwesome, null, tint = p.accentSecondary, modifier = Modifier.size(17.dp)) },
                            onClick = { showCreateMoreMenu = false; onCreateDemoProject() }
                        )
                        DropdownMenuItem(
                            text = { Text(s.homeTemplateAmbient, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                            leadingIcon = { Icon(Icons.Default.Waves, null, tint = p.accentPlay, modifier = Modifier.size(17.dp)) },
                            onClick = { showCreateMoreMenu = false; onCreateAmbientProject() }
                        )
                    }
                }
                val settingsShape = StudioRoundedShape(StudioTokens.RadiusMd)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(settingsShape)
                        .background(p.bgPanel.copy(alpha = chromeAlpha))
                        .border(StudioTokens.BorderHairline, p.borderHairline, settingsShape)
                        .clickable { onOpenSettings() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Tune, contentDescription = s.settings, tint = p.textPrimary, modifier = Modifier.size(16.dp))
                }
            }
            }

            // ================= UNIFIED DESKTOP GRID (FOLDERS + PROJECTS TOGETHER!) =================
            if (desktopEntries.isEmpty()) {
                val emptyShape = StudioRoundedShape(StudioTokens.RadiusMd)
                LiquidGlassBox(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    shape = emptyShape,
                    cornerRadiusDp = StudioTokens.RadiusMd,
                    tintColor = p.bgPanel.copy(alpha = (chromeAlpha * 0.85f).coerceIn(0.25f, 0.90f)),
                    blurRadiusDp = chromeBlurDp,
                    refractionDp = if (p.glassSheenStrength > 0.02f) 5.dp else 0.dp,
                    dispersionDp = if (p.glassSheenStrength > 0.02f) 0.7.dp else 0.dp,
                    strokeWidth = StudioTokens.BorderHairline,
                    borderColor = p.borderHairline
                ) {
                    Text(
                        text = if (searchQuery.isNotEmpty()) s.homeEmptySearch else s.fileNoSavedProjects,
                        color = p.textMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (isCompactPortrait) 158.dp else 248.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactPortrait) 12.dp else 18.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isCompactPortrait) 12.dp else 18.dp),
                    contentPadding = PaddingValues(bottom = if (selectionMode) 76.dp else 12.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    items(desktopEntries, key = { it.key }) { entry ->
                        when (entry) {
                            is DesktopGridEntry.FolderEntry -> {
                                FolderDesktopCard(
                                    folder = entry.folder,
                                    children = entry.children,
                                    isDropHover = hoveredFolderId == entry.folder.id,
                                    onBoundsInRoot = { rect -> folderCardBounds[entry.folder.id] = rect },
                                    onOpen = { openedFolderId = entry.folder.id },
                                    onRename = { renamingFolder = entry.folder },
                                    onDelete = {
                                        if (openedFolderId == entry.folder.id) openedFolderId = null
                                        folderCardBounds.remove(entry.folder.id)
                                        onDeleteFolder(entry.folder.id)
                                    }
                                )
                            }

                            is DesktopGridEntry.ProjectEntry -> {
                                val meta = entry.meta
                                val isPlaying = previewPlayingFileName == meta.fileName
                                val isLoading = previewLoadingFileName == meta.fileName
                                val isSelected = meta.fileName in selectedFiles
                                val isDraggingThis = meta.fileName in draggingFileNames && dragTotalDist > 18f

                                ProjectGalleryCard(
                                    meta = meta,
                                    formattedDate = dateFmt.format(Date(meta.lastModifiedMs)),
                                    selectionMode = selectionMode,
                                    isSelected = isSelected,
                                    isBeingDragged = isDraggingThis,
                                    isPlayingPreview = isPlaying,
                                    isLoadingPreview = isLoading,
                                    previewProgress = if (isPlaying) previewProgress else 0f,
                                    previewPositionMs = if (isPlaying) previewPositionMs else 0,
                                    previewDurationMs = if (isPlaying) previewDurationMs else 0,
                                    showRemoveFromFolderAction = meta.folderId != null,
                                    onTogglePreview = { onTogglePreview(meta) },
                                    onSeekPreview = onSeekPreview,
                                    onOpen = {
                                        if (selectionMode) {
                                            selectedFiles = if (isSelected) selectedFiles - meta.fileName else selectedFiles + meta.fileName
                                        } else {
                                            onOpenProject(meta)
                                        }
                                    },
                                    onToggleSelected = {
                                        selectedFiles = if (isSelected) selectedFiles - meta.fileName else selectedFiles + meta.fileName
                                    },
                                    onLongPressDragStart = { startRootPos ->
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        val batch = if (selectionMode && isSelected && selectedFiles.size > 1) selectedFiles else setOf(meta.fileName)
                                        draggingFileNames = batch
                                        draggingFromOpenFolder = false
                                        draggingLabel = if (batch.size > 1) s.menuSelectedCount(batch.size) else meta.projectName
                                        dragFingerRootPos = startRootPos
                                        dragTotalDist = 0f
                                        updateDragHitTest(startRootPos)
                                    },
                                    onLongPressDragDelta = { delta ->
                                        dragFingerRootPos += delta
                                        dragTotalDist += abs(delta.x) + abs(delta.y)
                                        updateDragHitTest(dragFingerRootPos)
                                    },
                                    onLongPressDragEnd = {
                                        val target = hoveredFolderId
                                        val moved = draggingFileNames
                                        draggingFileNames = emptySet()
                                        hoveredFolderId = null
                                        if (moved.isNotEmpty() && target != null && dragTotalDist > 18f) {
                                            onMoveProjectsToFolder(moved, target)
                                            if (selectionMode) selectedFiles = emptySet()
                                        }
                                    },
                                    onLongPressDragCancel = {
                                        draggingFileNames = emptySet()
                                        hoveredFolderId = null
                                    },
                                    onRename = { renamingMeta = meta },
                                    onDuplicate = { onDuplicateProject(meta) },
                                    onExport = { onExportProject(meta) },
                                    onMoveToFolder = {
                                        selectedFiles = setOf(meta.fileName)
                                        showMoveFolderPicker = true
                                    },
                                    onRemoveFromFolder = { onMoveProjectsToFolder(setOf(meta.fileName), null) },
                                    onDelete = { onDeleteProjects(setOf(meta.fileName)) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // ================= ANDROID-LAUNCHER FLOATING FOLDER OVERLAY (DRAG OUTSIDE TO PULL OUT!) =================
        AnimatedVisibility(
            visible = activeOpenFolder != null,
            enter = StudioMotion.scrimEnter(animSpeed),
            exit = StudioMotion.scrimExit(animSpeed)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (isDraggingOutOfFolder) 0.24f else 0.44f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { openedFolderId = null }
            ) {
                // Visual Drop-Out Hint Pill when dragging a project outside the folder window!
                if (isDraggingOutOfFolder) {
                    val hintShape = StudioRoundedShape(18.dp)
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 26.dp)
                            .shadow(16.dp, hintShape)
                            .clip(hintShape)
                            .background(p.accentPrimary)
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.DriveFolderUpload, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(18.dp))
                        Text(s.homeDragOutToRemove, color = p.onAccent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = activeOpenFolder != null,
            enter = StudioMotion.modalEnter(animSpeed),
            exit = StudioMotion.modalExit(animSpeed),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val fld = rememberedOpenFolder ?: return@AnimatedVisibility
            val fldColor = Color(fld.colorHex)
            val overlayShape = StudioRoundedShape(StudioTokens.RadiusLg)

            LiquidGlassBox(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .fillMaxHeight(0.76f)
                    .onGloballyPositioned { coords -> openFolderOverlayBounds = coords.boundsInRoot() }
                    .shadow(28.dp, overlayShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {},
                shape = overlayShape,
                cornerRadiusDp = StudioTokens.RadiusLg,
                tintColor = p.bgElevated.copy(alpha = chromeAlpha.coerceIn(0.72f, 0.96f)),
                blurRadiusDp = chromeBlurDp,
                refractionDp = if (p.glassSheenStrength > 0.02f) 6.dp else 0.dp,
                dispersionDp = if (p.glassSheenStrength > 0.02f) 0.9.dp else 0.dp,
                strokeWidth = if (isDraggingOutOfFolder) 2.dp else StudioTokens.BorderHairline,
                borderColor = if (isDraggingOutOfFolder) p.accentPrimary else p.borderHairline
            ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Folder Overlay Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (fld.parentId != null && fld.parentId in validFolderIds) {
                            IconToolButton(width = 30.dp, height = 30.dp, onClick = { openedFolderId = fld.parentId }) { fg ->
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(StudioRoundedShape(10.dp))
                                .background(fldColor.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Folder, contentDescription = null, tint = fldColor, modifier = Modifier.size(19.dp))
                        }
                        Column {
                            Text(
                                text = fld.name,
                                color = p.textPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = s.homeFolderCount(openedSubFolders.size + openedFolderProjects.size),
                                color = p.textMuted,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconToolButton(width = 30.dp, height = 30.dp, onClick = { renamingFolder = fld }) { fg ->
                            Icon(Icons.Default.DriveFileRenameOutline, contentDescription = s.menuRename, tint = fg, modifier = Modifier.size(16.dp))
                        }
                        IconToolButton(width = 30.dp, height = 30.dp, onClick = { openedFolderId = null }) { fg ->
                            Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(17.dp))
                        }
                    }
                }

                // Projects & Subfolders Grid inside Open Folder (long-press drag OUTSIDE overlay bounds pulls out to desktop!)
                if (openedSubFolders.isEmpty() && openedFolderProjects.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(18.dp))
                            .background(p.bgPanel.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(s.homeFolderEmpty, color = p.textMuted, fontSize = 13.sp)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 228.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        items(openedSubFolders, key = { "sub_${it.id}" }) { subFld ->
                            FolderDesktopCard(
                                folder = subFld,
                                children = collectSubtreeProjects(subFld.id),
                                isDropHover = hoveredFolderId == subFld.id,
                                onBoundsInRoot = { rect -> folderCardBounds[subFld.id] = rect },
                                onOpen = { openedFolderId = subFld.id },
                                onRename = { renamingFolder = subFld },
                                onDelete = {
                                    folderCardBounds.remove(subFld.id)
                                    onDeleteFolder(subFld.id)
                                }
                            )
                        }
                        items(openedFolderProjects, key = { it.fileName }) { meta ->
                            val isPlaying = previewPlayingFileName == meta.fileName
                            val isLoading = previewLoadingFileName == meta.fileName
                            val isSelected = meta.fileName in selectedFiles
                            val isDraggingThis = meta.fileName in draggingFileNames

                            ProjectGalleryCard(
                                meta = meta,
                                formattedDate = dateFmt.format(Date(meta.lastModifiedMs)),
                                selectionMode = selectionMode,
                                isSelected = isSelected,
                                isBeingDragged = isDraggingThis,
                                isPlayingPreview = isPlaying,
                                isLoadingPreview = isLoading,
                                previewProgress = if (isPlaying) previewProgress else 0f,
                                previewPositionMs = if (isPlaying) previewPositionMs else 0,
                                previewDurationMs = if (isPlaying) previewDurationMs else 0,
                                showRemoveFromFolderAction = true,
                                onTogglePreview = { onTogglePreview(meta) },
                                onSeekPreview = onSeekPreview,
                                onOpen = {
                                    if (selectionMode) {
                                        selectedFiles = if (isSelected) selectedFiles - meta.fileName else selectedFiles + meta.fileName
                                    } else {
                                        openedFolderId = null
                                        onOpenProject(meta)
                                    }
                                },
                                onToggleSelected = {
                                    selectedFiles = if (isSelected) selectedFiles - meta.fileName else selectedFiles + meta.fileName
                                },
                                onLongPressDragStart = { startRootPos ->
                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    val batch = if (selectionMode && isSelected && selectedFiles.size > 1) selectedFiles else setOf(meta.fileName)
                                    draggingFileNames = batch
                                    draggingFromOpenFolder = true
                                    draggingLabel = if (batch.size > 1) s.menuSelectedCount(batch.size) else meta.projectName
                                    dragFingerRootPos = startRootPos
                                    dragTotalDist = 0f
                                    updateDragHitTest(startRootPos)
                                },
                                onLongPressDragDelta = { delta ->
                                    dragFingerRootPos += delta
                                    dragTotalDist += abs(delta.x) + abs(delta.y)
                                    updateDragHitTest(dragFingerRootPos)
                                },
                                onLongPressDragEnd = {
                                    val pullOut = isDraggingOutOfFolder
                                    val moved = draggingFileNames
                                    draggingFileNames = emptySet()
                                    draggingFromOpenFolder = false
                                    isDraggingOutOfFolder = false
                                    if (moved.isNotEmpty() && pullOut) {
                                        onMoveProjectsToFolder(moved, null)
                                        if (selectionMode) selectedFiles = emptySet()
                                    }
                                },
                                onLongPressDragCancel = {
                                    draggingFileNames = emptySet()
                                    draggingFromOpenFolder = false
                                    isDraggingOutOfFolder = false
                                },
                                onRename = { renamingMeta = meta },
                                onDuplicate = { onDuplicateProject(meta) },
                                onExport = { onExportProject(meta) },
                                onMoveToFolder = {
                                    selectedFiles = setOf(meta.fileName)
                                    showMoveFolderPicker = true
                                },
                                onRemoveFromFolder = { onMoveProjectsToFolder(setOf(meta.fileName), null) },
                                onDelete = { onDeleteProjects(setOf(meta.fileName)) }
                            )
                        }
                    }
                }
            }
            }
        }

        // Bottom-Right Floating Circular "+" CTA for New Blank Project (hidden while multi-select bar is up)
        AnimatedVisibility(
            visible = !selectionMode && openedFolderId == null,
            enter = StudioMotion.bottomSheetEnter(animSpeed),
            exit = StudioMotion.bottomSheetExit(animSpeed),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = if (isCompactPortrait) 18.dp else 28.dp, bottom = if (isCompactPortrait) 22.dp else 26.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .shadow(16.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(CircleShape)
                    .background(p.accentPrimary)
                    .clickable { onCreateBlankProject() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = s.homeNewBlank,
                    tint = p.onAccent,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        // ================= REVERIEPAINT FLOATING BOTTOM MULTI-SELECT ACTION BAR =================
        AnimatedVisibility(
            visible = selectionMode,
            enter = StudioMotion.bottomSheetEnter(animSpeed),
            exit = StudioMotion.bottomSheetExit(animSpeed),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp)
        ) {
            val barShape = StudioRoundedShape(StudioTokens.RadiusLg)
            val currentScopeProjects = if (activeOpenFolder != null) openedFolderProjects else projects
            LiquidGlassBox(
                modifier = Modifier
                    .shadow(22.dp, barShape),
                shape = barShape,
                cornerRadiusDp = StudioTokens.RadiusLg,
                tintColor = p.bgElevated.copy(alpha = chromeAlpha.coerceIn(0.72f, 0.96f)),
                blurRadiusDp = chromeBlurDp,
                refractionDp = if (p.glassSheenStrength > 0.02f) 6.dp else 0.dp,
                dispersionDp = if (p.glassSheenStrength > 0.02f) 0.9.dp else 0.dp,
                strokeWidth = StudioTokens.BorderHairline,
                borderColor = p.borderHairline
            ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = s.menuSelectedCount(selectedFiles.size),
                    color = p.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Box(modifier = Modifier.width(1.dp).height(18.dp).background(p.borderHairline))

                // Select All / Clear
                Row(
                    modifier = Modifier
                        .clip(StudioRoundedShape(12.dp))
                        .background(p.bgSurface)
                        .clickable {
                            selectedFiles = if (selectedFiles.size == currentScopeProjects.size) emptySet()
                            else currentScopeProjects.map { it.fileName }.toSet()
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Default.SelectAll, null, tint = p.textPrimary, modifier = Modifier.size(15.dp))
                    Text(s.homeSelectAll, color = p.textPrimary, fontSize = 12.sp)
                }

                // Move to Folder (or Remove from Folder)
                Row(
                    modifier = Modifier
                        .clip(StudioRoundedShape(12.dp))
                        .background(if (selectedFiles.isNotEmpty()) p.accentPrimary.copy(alpha = 0.2f) else p.bgSurface.copy(alpha = 0.4f))
                        .clickable(enabled = selectedFiles.isNotEmpty()) { showMoveFolderPicker = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.DriveFileMove, null, tint = p.accentPrimary, modifier = Modifier.size(15.dp))
                    Text(s.homeMoveToFolder, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }

                // Batch Delete (opens confirmation dialog in parent)
                Row(
                    modifier = Modifier
                        .clip(StudioRoundedShape(12.dp))
                        .background(if (selectedFiles.isNotEmpty()) p.accentArm.copy(alpha = 0.18f) else p.bgSurface.copy(alpha = 0.4f))
                        .clickable(enabled = selectedFiles.isNotEmpty()) {
                            onDeleteProjects(selectedFiles)
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(15.dp))
                    Text(s.menuDelete, color = p.accentArm, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            }
        }

        // ================= FLOATING DRAG BADGE WHEN DRAGGING PROJECTS IN / OUT OF FOLDERS =================
        if (draggingFileNames.isNotEmpty() && dragTotalDist > 12f) {
            val badgeShape = StudioRoundedShape(16.dp)
            val badgeBg = if (isDraggingOutOfFolder || hoveredFolderId != null) p.accentPrimary else p.bgElevated
            val badgeFg = if (isDraggingOutOfFolder || hoveredFolderId != null) p.onAccent else p.textPrimary
            Row(
                modifier = Modifier
                    .offset { IntOffset((dragFingerRootPos.x - 60f).roundToInt(), (dragFingerRootPos.y - 36f).roundToInt()) }
                    .shadow(18.dp, badgeShape)
                    .clip(badgeShape)
                    .background(badgeBg)
                    .glassBorder(badgeShape)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    if (isDraggingOutOfFolder) Icons.Default.DriveFolderUpload else Icons.AutoMirrored.Filled.DriveFileMove,
                    contentDescription = null,
                    tint = badgeFg,
                    modifier = Modifier.size(16.dp)
                )
                Text(draggingLabel, color = badgeFg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    // Create Folder Dialog
    if (showCreateFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = { Text(s.homeNewFolder, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    placeholder = { Text(s.homeFolderNameHint, color = p.textMuted, fontSize = 12.sp) },
                    shape = StudioRoundedShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = p.textPrimary,
                        unfocusedTextColor = p.textPrimary,
                        focusedBorderColor = p.accentPrimary,
                        unfocusedBorderColor = p.borderSubtle,
                        focusedContainerColor = p.bgPanel,
                        unfocusedContainerColor = p.bgPanel
                    )
                )
            },
            dismissButton = { TextButton(onClick = { showCreateFolderDialog = false }) { Text(s.cancel, color = p.textSecondary) } },
            confirmButton = {
                TextButton(onClick = {
                    val clean = name.trim()
                    if (clean.isNotEmpty()) onCreateFolder(clean)
                    showCreateFolderDialog = false
                }) { Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
            }
        )
    }

    // Rename Folder Dialog
    renamingFolder?.let { fld ->
        var name by remember(fld) { mutableStateOf(fld.name) }
        AlertDialog(
            onDismissRequest = { renamingFolder = null },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = { Text(s.menuRename, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    shape = StudioRoundedShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = p.textPrimary,
                        unfocusedTextColor = p.textPrimary,
                        focusedBorderColor = p.accentPrimary,
                        unfocusedBorderColor = p.borderSubtle,
                        focusedContainerColor = p.bgPanel,
                        unfocusedContainerColor = p.bgPanel
                    )
                )
            },
            dismissButton = { TextButton(onClick = { renamingFolder = null }) { Text(s.cancel, color = p.textSecondary) } },
            confirmButton = {
                TextButton(onClick = {
                    val clean = name.trim()
                    if (clean.isNotEmpty()) onRenameFolder(fld.id, clean)
                    renamingFolder = null
                }) { Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
            }
        )
    }

    // Move Selected Projects to Folder Picker Dialog
    if (showMoveFolderPicker && selectedFiles.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showMoveFolderPicker = false },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = { Text(s.homeMoveToFolder, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(12.dp))
                            .background(p.bgPanel)
                            .clickable {
                                onMoveProjectsToFolder(selectedFiles, null)
                                showMoveFolderPicker = false
                                if (!selectionMode) selectedFiles = emptySet()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.DriveFolderUpload, null, tint = p.textSecondary, modifier = Modifier.size(16.dp))
                        Text(s.homeMoveOutFolder, color = p.textPrimary, fontSize = 12.5.sp)
                    }
                    folders.forEach { fld ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(StudioRoundedShape(12.dp))
                                .background(p.bgPanel)
                                .clickable {
                                    onMoveProjectsToFolder(selectedFiles, fld.id)
                                    showMoveFolderPicker = false
                                    if (!selectionMode) selectedFiles = emptySet()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Folder, null, tint = Color(fld.colorHex), modifier = Modifier.size(16.dp))
                            Text(fld.name, color = p.textPrimary, fontSize = 12.5.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMoveFolderPicker = false }) { Text(s.close, color = p.textSecondary) } }
        )
    }

    // Rename Project Dialog
    renamingMeta?.let { target ->
        var textVal by remember(target) { mutableStateOf(target.projectName) }
        AlertDialog(
            onDismissRequest = { renamingMeta = null },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = { Text(s.homeRenameProject, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = textVal,
                    onValueChange = { textVal = it },
                    singleLine = true,
                    shape = StudioRoundedShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = p.textPrimary,
                        unfocusedTextColor = p.textPrimary,
                        focusedBorderColor = p.accentPrimary,
                        unfocusedBorderColor = p.borderSubtle,
                        focusedContainerColor = p.bgPanel,
                        unfocusedContainerColor = p.bgPanel
                    )
                )
            },
            dismissButton = { TextButton(onClick = { renamingMeta = null }) { Text(s.cancel, color = p.textSecondary) } },
            confirmButton = {
                TextButton(onClick = {
                    val clean = textVal.trim()
                    if (clean.isNotEmpty()) onRenameProject(target, clean)
                    renamingMeta = null
                }) { Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
            }
        )
    }
}

/**
 * Android-Launcher Style Folder Card sitting directly in the main desktop grid alongside Projects!
 * Shows a 2x2 miniature grid of up to 4 contained projects, highlights & scales gently on drag hover.
 */
@Composable
private fun FolderDesktopCard(
    folder: ProjectFolder,
    children: List<SavedProjectMeta>,
    isDropHover: Boolean,
    onBoundsInRoot: (Rect) -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val fldColor = Color(folder.colorHex)
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)
    val cardAlpha = p.paneGlassOpacity.coerceIn(0.25f, 1.0f)
    val cardBlurDp = p.paneGlassBlurDp.coerceIn(0f, 32f).dp
    var menuExpanded by remember { mutableStateOf(false) }

    val view = LocalView.current
    val hoverScale by animateFloatAsState(
        targetValue = if (isDropHover) 1.045f else 1.0f,
        animationSpec = tween(StudioMotion.durationMs(140, animSpeed)),
        label = "folderDropScale"
    )

    Box(
        modifier = Modifier
            .scale(hoverScale)
            .onGloballyPositioned { coords -> onBoundsInRoot(coords.boundsInRoot()) }
            .pointerInput(folder.id) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Main)
                        if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                            ev.changes.forEach { it.consume() }
                            menuExpanded = true
                        }
                    }
                }
            }
            .pointerInput(folder.id) {
                detectTapGestures(
                    onTap = { onOpen() },
                    onLongPress = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        menuExpanded = true
                    }
                )
            }
    ) {
        LiquidGlassBox(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (isDropHover) 22.dp else 10.dp,
                    shape = cardShape,
                    ambientColor = Color.Black.copy(alpha = 0.22f)
                ),
            shape = cardShape,
            cornerRadiusDp = StudioTokens.RadiusMd,
            tintColor = if (isDropHover) fldColor.copy(alpha = 0.22f) else p.bgPanel.copy(alpha = cardAlpha),
            blurRadiusDp = cardBlurDp,
            refractionDp = if (p.glassSheenStrength > 0.02f) 5.dp else 0.dp,
            dispersionDp = if (p.glassSheenStrength > 0.02f) 0.7.dp else 0.dp,
            strokeWidth = if (isDropHover) 2.dp else StudioTokens.BorderHairline,
            borderColor = if (isDropHover) p.accentPrimary else p.borderHairline
        ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 2x2 Android-Launcher Miniature Preview Grid
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(114.dp)
                    .padding(10.dp)
                    .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                    .background(p.bgDeepest.copy(alpha = if (p.isLight) 0.34f else 0.42f))
                    .padding(8.dp)
            ) {
                if (children.isEmpty()) {
                    Icon(
                        Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = fldColor.copy(alpha = 0.45f),
                        modifier = Modifier.size(36.dp).align(Alignment.Center)
                    )
                } else {
                    val previewItems = children.take(4)
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (row in 0 until 2) {
                            Row(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                for (col in 0 until 2) {
                                    val idx = row * 2 + col
                                    val child = previewItems.getOrNull(idx)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(StudioRoundedShape(8.dp))
                                            .background(
                                                if (child != null) p.bgSurface.copy(alpha = 0.92f)
                                                else p.bgSurface.copy(alpha = 0.22f)
                                            )
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        if (child != null) {
                                            Column(
                                                modifier = Modifier.fillMaxSize(),
                                                verticalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                // Tiny track color strip
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    val cols = child.trackColors.ifEmpty { listOf(folder.colorHex) }.take(4)
                                                    cols.forEach { hex ->
                                                        Box(
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .height(4.dp)
                                                                .clip(CircleShape)
                                                                .background(Color(hex).copy(alpha = 0.85f))
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = child.projectName,
                                                    color = p.textPrimary,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Folder Card Footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 2.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = fldColor, modifier = Modifier.size(18.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = folder.name,
                            color = p.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = s.homeFolderCount(children.size),
                            color = p.textMuted,
                            fontSize = 10.sp
                        )
                    }
                }

                IconToolButton(width = 28.dp, height = 28.dp, onClick = { menuExpanded = true }) { fg ->
                    Icon(Icons.Default.MoreHoriz, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
                }
            }
        }
        }

        StudioDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                text = { Text(s.menuRename, color = p.textPrimary, fontSize = 12.5.sp) },
                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                onClick = { menuExpanded = false; onRename() }
            )
            HorizontalDivider(color = p.borderHairline)
            DropdownMenuItem(
                text = { Text(s.menuDelete, color = p.accentArm, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(16.dp)) },
                onClick = { menuExpanded = false; onDelete() }
            )
        }
    }
}

@Composable
private fun TemplatePill(
    label: String,
    accent: Color,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(StudioTokens.RadiusMd)
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(p.bgPanel.copy(alpha = p.paneGlassOpacity.coerceIn(0.28f, 1.0f)))
            .border(StudioTokens.BorderHairline, p.borderHairline, shape)
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
        Text(label, color = p.textSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ProjectGalleryCard(
    meta: SavedProjectMeta,
    formattedDate: String,
    selectionMode: Boolean,
    isSelected: Boolean,
    isBeingDragged: Boolean,
    isPlayingPreview: Boolean,
    isLoadingPreview: Boolean,
    previewProgress: Float,
    previewPositionMs: Int,
    previewDurationMs: Int,
    showRemoveFromFolderAction: Boolean,
    onTogglePreview: () -> Unit,
    onSeekPreview: (Float) -> Unit,
    onOpen: () -> Unit,
    onToggleSelected: () -> Unit,
    onLongPressDragStart: (Offset) -> Unit,
    onLongPressDragDelta: (Offset) -> Unit,
    onLongPressDragEnd: () -> Unit,
    onLongPressDragCancel: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit = {},
    onMoveToFolder: () -> Unit,
    onRemoveFromFolder: () -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    var menuExpanded by remember { mutableStateOf(false) }
    var cardRootOrigin by remember { mutableStateOf(Offset.Zero) }
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)
    val cardAlpha = p.paneGlassOpacity.coerceIn(0.25f, 1.0f)
    val cardBlurDp = p.paneGlassBlurDp.coerceIn(0f, 32f).dp

    val startCb by rememberUpdatedState(onLongPressDragStart)
    val deltaCb by rememberUpdatedState(onLongPressDragDelta)
    val endCb by rememberUpdatedState(onLongPressDragEnd)
    val cancelCb by rememberUpdatedState(onLongPressDragCancel)

    Box(
        modifier = Modifier
            .alpha(if (isBeingDragged) 0.35f else 1f)
            .onGloballyPositioned { coords -> cardRootOrigin = coords.positionInRoot() }
            .pointerInput(meta.fileName) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Main)
                        if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                            ev.changes.forEach { it.consume() }
                            menuExpanded = true
                        }
                    }
                }
            }
            .pointerInput(meta.fileName, selectionMode, isSelected) {
                var localDragDist = 0f
                detectDragGesturesAfterLongPress(
                    onDragStart = { localOffset ->
                        localDragDist = 0f
                        startCb(cardRootOrigin + localOffset)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        localDragDist += abs(dragAmount.x) + abs(dragAmount.y)
                        deltaCb(dragAmount)
                    },
                    onDragEnd = {
                        endCb()
                        if (localDragDist <= 22f) {
                            menuExpanded = true
                        }
                    },
                    onDragCancel = { cancelCb() }
                )
            }
    ) {
        LiquidGlassBox(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (isPlayingPreview || isSelected) 18.dp else 10.dp,
                    shape = cardShape,
                    ambientColor = Color.Black.copy(alpha = 0.22f)
                ),
            shape = cardShape,
            cornerRadiusDp = StudioTokens.RadiusMd,
            tintColor = p.bgPanel.copy(alpha = cardAlpha),
            blurRadiusDp = cardBlurDp,
            refractionDp = if (p.glassSheenStrength > 0.02f) 5.dp else 0.dp,
            dispersionDp = if (p.glassSheenStrength > 0.02f) 0.7.dp else 0.dp,
            strokeWidth = if (isSelected) 1.8.dp else StudioTokens.BorderHairline,
            borderColor = if (isSelected) p.accentPrimary else p.borderHairline
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpen() },
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Card Artwork: Stylized Arrangement Mini-Preview + Play/Stop Overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(114.dp)
                    .padding(10.dp)
                    .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                    .background(p.bgDeepest.copy(alpha = if (p.isLight) 0.34f else 0.42f))
            ) {
                val trackColors = meta.trackColors.ifEmpty {
                    listOf(0xFF879ED1, 0xFF88A89B, 0xFFC8929A, 0xFFCBB590)
                }.take(5)

                Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                    val lanes = trackColors.size.coerceAtLeast(1)
                    val laneH = size.height / lanes
                    val seed = meta.projectName.hashCode()
                    trackColors.forEachIndexed { idx, hex ->
                        val c = Color(hex)
                        val y = idx * laneH + laneH * 0.22f
                        val h = (laneH * 0.56f).coerceAtLeast(5.dp.toPx())
                        val segs = 2 + (abs(seed + idx * 31) % 3)
                        for (seg in 0 until segs) {
                            val fracStart = ((idx * 0.13f + seg * (0.85f / segs)) % 0.78f)
                            val fracW = (0.18f + (abs(seed + idx * 17 + seg * 7) % 16) / 100f)
                                .coerceAtMost(0.98f - fracStart)
                            drawRoundRect(
                                color = c.copy(alpha = 0.72f),
                                topLeft = Offset(size.width * fracStart, y),
                                size = Size(size.width * fracW, h),
                                cornerRadius = CornerRadius(4.dp.toPx())
                            )
                        }
                    }
                    if (isPlayingPreview && previewProgress > 0f) {
                        val px = (size.width * previewProgress.coerceIn(0f, 1f))
                        drawLine(
                            color = p.accentPrimary,
                            start = Offset(px, 0f),
                            end = Offset(px, size.height),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }

                // Multi-select circular badge (top-left)
                if (selectionMode) {
                    Box(modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                        StudioCheckBadge(
                            checked = isSelected,
                            size = 18.dp,
                            onToggle = onToggleSelected
                        )
                    }
                }

                // BPM & Work Time Capsule (top-right)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                        .background(p.bgPanel.copy(alpha = cardAlpha.coerceIn(0.72f, 0.96f)))
                        .border(StudioTokens.BorderHairline, p.borderHairline, StudioRoundedShape(StudioTokens.RadiusSm))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "%.0f BPM".format(meta.bpm),
                        color = p.textSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (meta.workTimeSeconds >= 60L) {
                        Text(
                            text = formatWorkDuration(meta.workTimeSeconds),
                            color = p.accentPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp
                        )
                    }
                }

                // Instant Preview Play/Stop Button (bottom-right)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(32.dp)
                        .shadow(8.dp, CircleShape)
                        .clip(CircleShape)
                        .background(if (isPlayingPreview) p.accentPrimary else p.bgElevated.copy(alpha = cardAlpha.coerceIn(0.84f, 0.96f)))
                        .glassBorder(CircleShape)
                        .clickable { onTogglePreview() },
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoadingPreview) {
                        CircularProgressIndicator(color = p.accentPrimary, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(
                            imageVector = if (isPlayingPreview) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = if (isPlayingPreview) p.onAccent else p.accentPrimary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            // INTERACTIVE SEEKABLE PREVIEW SCRUBBER when playing!
            if (isPlayingPreview) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = formatMs(previewPositionMs),
                        color = p.accentPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    StudioHorizontalSlider(
                        value = previewProgress,
                        valueRange = 0f..1f,
                        accentColor = p.accentPrimary,
                        onValueChange = onSeekPreview,
                        trackHeight = 4.dp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = formatMs(previewDurationMs),
                        color = p.textMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp
                    )
                }
            }

            // Card Footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 2.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = meta.projectName,
                        color = p.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${s.homeTracksClips(meta.trackCount, meta.clipCount)} · $formattedDate",
                        color = p.textMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconToolButton(width = 28.dp, height = 28.dp, onClick = onExport) { fg ->
                        Icon(Icons.Default.IosShare, contentDescription = s.homeExportProject, tint = fg, modifier = Modifier.size(15.dp))
                    }
                    IconToolButton(width = 28.dp, height = 28.dp, onClick = { menuExpanded = true }) { fg ->
                        Icon(Icons.Default.MoreHoriz, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
        }

        StudioDropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(s.homeOpen, color = p.accentPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(Icons.Default.PlayArrow, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                onClick = { menuExpanded = false; onOpen() }
            )
            DropdownMenuItem(
                text = { Text(s.homeExportProject, color = p.accentPlay, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(Icons.Default.IosShare, null, tint = p.accentPlay, modifier = Modifier.size(16.dp)) },
                onClick = { menuExpanded = false; onExport() }
            )
            DropdownMenuItem(
                text = { Text(s.menuRename, color = p.textPrimary, fontSize = 12.5.sp) },
                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                onClick = { menuExpanded = false; onRename() }
            )
            DropdownMenuItem(
                text = { Text(s.homeMoveToFolder, color = p.textPrimary, fontSize = 12.5.sp) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                onClick = { menuExpanded = false; onMoveToFolder() }
            )
            if (showRemoveFromFolderAction) {
                DropdownMenuItem(
                    text = { Text(s.homeMoveOutFolder, color = p.textPrimary, fontSize = 12.5.sp) },
                    leadingIcon = { Icon(Icons.Default.DriveFolderUpload, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = { menuExpanded = false; onRemoveFromFolder() }
                )
            }
            DropdownMenuItem(
                text = { Text(s.menuDuplicate, color = p.textPrimary, fontSize = 12.5.sp) },
                leadingIcon = { Icon(Icons.Default.ContentCopy, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                onClick = { menuExpanded = false; onDuplicate() }
            )
            HorizontalDivider(color = p.borderHairline)
            DropdownMenuItem(
                text = { Text(s.menuDelete, color = p.accentArm, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(16.dp)) },
                onClick = { menuExpanded = false; onDelete() }
            )
        }
    }
}

private fun formatMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val m = totalSec / 60
    val sec = totalSec % 60
    return "%d:%02d".format(m, sec)
}
