package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.model.AppLanguage
import com.irideswave.model.HistoryEntry
import com.irideswave.model.ProjectSnapshotMeta
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Top-Left Floating History Timeline Popover anchored directly beneath the History button.
 * Provides two Morandi segmented tabs:
 *  - Tab 0 (Undo): In-session undo/redo jump timeline.
 *  - Tab 1 (Snapshots): Git-style persistent project snapshots with commit notes, diff deltas,
 *    one-tap checkout (restore), and deletion.
 */
@Composable
fun HistoryPopover(
    visible: Boolean,
    entries: List<HistoryEntry>,
    currentIndex: Int,
    maxSteps: Int,
    onJumpToIndex: (Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDismiss: () -> Unit,
    language: AppLanguage = AppLanguage.ZH_CN,
    snapshots: List<ProjectSnapshotMeta> = emptyList(),
    maxSnapshots: Int = 20,
    currentTrackCount: Int = 0,
    currentClipCount: Int = 0,
    currentNoteCount: Int = 0,
    onCreateSnapshot: (label: String) -> Unit = {},
    onRestoreSnapshot: (snapshotId: String) -> Unit = {},
    onDeleteSnapshot: (snapshotId: String) -> Unit = {}
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val isZh = language == AppLanguage.ZH_CN
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val snapTimeFmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
    val cardShape = StudioRoundedShape(20.dp)

    var selectedTab by remember { mutableIntStateOf(0) }
    var snapshotNote by remember { mutableStateOf("") }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availH = maxHeight
        val compactHeight = availH < 360.dp

        AnimatedVisibility(
            visible = visible,
            enter = StudioMotion.scrimEnter(animSpeed),
            exit = StudioMotion.scrimExit(animSpeed)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { onDismiss() }
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = StudioMotion.modalEnter(animSpeed),
            exit = StudioMotion.modalExit(animSpeed),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 56.dp, start = 14.dp, bottom = 18.dp)
        ) {
            Column(
                modifier = Modifier
                    .width(340.dp)
                    .heightIn(max = (availH - 76.dp).coerceIn(140.dp, 472.dp))
                    .shadow(24.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(cardShape)
                    .background(p.bgElevated.copy(alpha = 0.97f))
                    .glassBorder(cardShape)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
                    .padding(14.dp)
                    .then(if (compactHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            tint = p.accentPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = s.historyTitle,
                            color = p.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (selectedTab == 0) {
                                "${currentIndex}/${(entries.size - 1).coerceAtLeast(0)} (≤$maxSteps)"
                            } else {
                                "${snapshots.size}/$maxSnapshots"
                            },
                            color = p.textMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                    IconToolButton(width = 24.dp, height = 24.dp, onClick = onDismiss) { fg ->
                        Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(14.dp))
                    }
                }

                // Morandi Segmented Tab Switch: Undo vs Git-style Snapshots
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(12.dp))
                        .background(p.bgDeepest.copy(alpha = 0.72f))
                        .border(0.75.dp, p.borderHairline, StudioRoundedShape(12.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HistorySegmentedTab(
                        label = if (isZh) "撤销记录" else "Undo",
                        selected = selectedTab == 0,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 0 }
                    )
                    HistorySegmentedTab(
                        label = if (isZh) {
                            "历史快照 (${snapshots.size}/$maxSnapshots)"
                        } else {
                            "Snapshots (${snapshots.size}/$maxSnapshots)"
                        },
                        selected = selectedTab == 1,
                        modifier = Modifier.weight(1.2f),
                        onClick = { selectedTab = 1 }
                    )
                }

                if (selectedTab == 0) {
                    // Quick Undo / Redo Row
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val canUndo = currentIndex > 0
                        val canRedo = currentIndex < entries.lastIndex
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(StudioRoundedShape(10.dp))
                                .background(if (canUndo) p.bgSurface else p.bgSurface.copy(alpha = 0.4f))
                                .clickable(enabled = canUndo) { onUndo() }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Undo,
                                null,
                                tint = if (canUndo) p.accentPrimary else p.textMuted,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(s.undo, color = if (canUndo) p.textPrimary else p.textMuted, fontSize = 11.sp)
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(StudioRoundedShape(10.dp))
                                .background(if (canRedo) p.bgSurface else p.bgSurface.copy(alpha = 0.4f))
                                .clickable(enabled = canRedo) { onRedo() }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Redo,
                                null,
                                tint = if (canRedo) p.accentSecondary else p.textMuted,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(s.redo, color = if (canRedo) p.textPrimary else p.textMuted, fontSize = 11.sp)
                        }
                    }

                    // Chronological History List (newest at top for instant reach!)
                    val reversedPairs = remember(entries) { entries.mapIndexed { idx, e -> idx to e }.reversed() }
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = if (compactHeight) {
                            Modifier.heightIn(min = 120.dp, max = 200.dp)
                        } else {
                            Modifier.weight(1f, fill = false)
                        }
                    ) {
                        itemsIndexed(reversedPairs, key = { _, pair -> pair.second.id }) { _, (origIdx, entry) ->
                            val isCurrent = origIdx == currentIndex
                            val isFuture = origIdx > currentIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(StudioRoundedShape(10.dp))
                                    .background(
                                        when {
                                            isCurrent -> p.accentPrimary.copy(alpha = 0.22f)
                                            isFuture -> p.bgPanel.copy(alpha = 0.45f)
                                            else -> p.bgPanel
                                        }
                                    )
                                    .clickable { onJumpToIndex(origIdx) }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isCurrent -> p.accentPrimary
                                                isFuture -> p.textMuted.copy(alpha = 0.35f)
                                                else -> p.accentSecondary.copy(alpha = 0.75f)
                                            }
                                        )
                                )
                                Text(
                                    text = "#$origIdx",
                                    color = p.textMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.5.sp,
                                    modifier = Modifier.width(24.dp)
                                )
                                Text(
                                    text = entry.label,
                                    color = when {
                                        isCurrent -> p.accentPrimary
                                        isFuture -> p.textMuted
                                        else -> p.textPrimary
                                    },
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = timeFmt.format(Date(entry.timestampMs)),
                                    color = p.textMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp
                                )
                            }
                        }
                    }
                } else {
                    // Tab 2: Git-style Persistent Project Snapshots
                    val submitCommit = {
                        onCreateSnapshot(snapshotNote.trim())
                        snapshotNote = ""
                    }

                    // Compact Commit Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(StudioRoundedShape(10.dp))
                                .background(p.bgDeepest.copy(alpha = 0.72f))
                                .border(0.75.dp, p.borderSubtle, StudioRoundedShape(10.dp))
                                .padding(horizontal = 9.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            BasicTextField(
                                value = snapshotNote,
                                onValueChange = { if (it.length <= 64) snapshotNote = it },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submitCommit() }),
                                textStyle = TextStyle(
                                    color = p.textPrimary,
                                    fontSize = 11.sp
                                ),
                                cursorBrush = SolidColor(p.accentPrimary),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { innerTextField ->
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        if (snapshotNote.isEmpty()) {
                                            Text(
                                                text = if (isZh) "快照备注（可选，如：副歌定稿）" else "Snapshot note (optional)",
                                                color = p.textMuted,
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        innerTextField()
                                    }
                                }
                            )
                        }

                        Row(
                            modifier = Modifier
                                .height(32.dp)
                                .clip(StudioRoundedShape(10.dp))
                                .background(p.accentPrimary)
                                .clickable { submitCommit() }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.BookmarkAdd,
                                contentDescription = null,
                                tint = p.onAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isZh) "创建快照" else "Commit",
                                color = p.onAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }

                    // Git-style Persistent Snapshot Timeline
                    if (snapshots.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(StudioRoundedShape(12.dp))
                                .background(p.bgPanel.copy(alpha = 0.7f))
                                .padding(horizontal = 14.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.BookmarkAdd,
                                contentDescription = null,
                                tint = p.textMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (isZh) "尚无持久化快照" else "No project snapshots yet",
                                color = p.textSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (isZh) "点击上方「创建快照」保存编曲版本里程碑" else "Tap Commit above to save a restorable milestone",
                                color = p.textMuted,
                                fontSize = 10.sp
                            )
                        }
                    } else {
                        val branchColor = p.borderActive.copy(alpha = 0.65f)
                        LazyColumn(
                            modifier = if (compactHeight) {
                                Modifier.heightIn(min = 120.dp, max = 200.dp)
                            } else {
                                Modifier.weight(1f, fill = false)
                            },
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            itemsIndexed(snapshots, key = { _, snap -> snap.id }) { idx, snap ->
                                val isFirst = idx == 0
                                val isLast = idx == snapshots.lastIndex
                                val nodeColor = if (snap.isAuto) p.accentPlay else p.accentPrimary
                                val shortHash = snap.id.takeLast(6)
                                val deltaText = remember(
                                    snap.trackCount,
                                    snap.clipCount,
                                    snap.noteCount,
                                    currentTrackCount,
                                    currentClipCount,
                                    currentNoteCount,
                                    isZh
                                ) {
                                    formatSnapshotDiffDelta(
                                        snap = snap,
                                        currentTrackCount = currentTrackCount,
                                        currentClipCount = currentClipCount,
                                        currentNoteCount = currentNoteCount,
                                        isZh = isZh
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .drawBehind {
                                            val cx = 9.dp.toPx()
                                            val cy = 18.dp.toPx()
                                            val dotR = 4.dp.toPx()
                                            val haloR = 6.8.dp.toPx()
                                            val gap = 2.dp.toPx()
                                            val strokePx = 1.5.dp.toPx()

                                            if (!isFirst) {
                                                drawLine(
                                                    color = branchColor,
                                                    start = Offset(cx, 0f),
                                                    end = Offset(cx, (cy - dotR - gap).coerceAtLeast(0f)),
                                                    strokeWidth = strokePx,
                                                    cap = StrokeCap.Round
                                                )
                                            }
                                            if (!isLast) {
                                                drawLine(
                                                    color = branchColor,
                                                    start = Offset(cx, cy + dotR + gap),
                                                    end = Offset(cx, size.height),
                                                    strokeWidth = strokePx,
                                                    cap = StrokeCap.Round
                                                )
                                            }
                                            drawCircle(
                                                color = nodeColor.copy(alpha = 0.22f),
                                                radius = haloR,
                                                center = Offset(cx, cy)
                                            )
                                            drawCircle(
                                                color = nodeColor,
                                                radius = dotR,
                                                center = Offset(cx, cy)
                                            )
                                        }
                                        .padding(start = 22.dp, bottom = if (isLast) 2.dp else 8.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(StudioRoundedShape(12.dp))
                                            .background(p.bgPanel)
                                            .border(0.6.dp, p.borderHairline, StudioRoundedShape(12.dp))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        // Title + #hash + AUTO pill
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text(
                                                text = snap.label,
                                                color = p.textPrimary,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "#$shortHash",
                                                color = p.textSecondary,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.sp,
                                                modifier = Modifier
                                                    .clip(StudioRoundedShape(5.dp))
                                                    .background(p.bgSurface)
                                                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                            )
                                            if (snap.isAuto) {
                                                Text(
                                                    text = "AUTO",
                                                    color = p.accentPlay,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier
                                                        .clip(StudioRoundedShape(5.dp))
                                                        .background(p.accentPlay.copy(alpha = 0.16f))
                                                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                )
                                            }
                                        }

                                        // Timestamp + BPM
                                        val bpmLabel = if (snap.bpm % 1.0 == 0.0) {
                                            "${snap.bpm.toInt()} BPM"
                                        } else {
                                            "${String.format(Locale.US, "%.1f", snap.bpm)} BPM"
                                        }
                                        Text(
                                            text = "${snapTimeFmt.format(Date(snap.timestampMs))} · $bpmLabel",
                                            color = p.textMuted,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        // Stats + Live Diff Delta vs Current Project
                                        val statsText = if (isZh) {
                                            "${snap.trackCount}轨 · ${snap.clipCount}片段 · ${snap.noteCount}音符"
                                        } else {
                                            "${snap.trackCount} trk · ${snap.clipCount} clip · ${snap.noteCount} note"
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = statsText,
                                                color = p.textSecondary,
                                                fontSize = 10.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (deltaText.isNotEmpty()) {
                                                Text(
                                                    text = deltaText,
                                                    color = p.accentAmber,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .clip(StudioRoundedShape(5.dp))
                                                        .background(p.accentAmber.copy(alpha = 0.14f))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }

                                        // Action Row: Checkout + Delete
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 1.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(StudioRoundedShape(8.dp))
                                                    .background(p.accentPrimary.copy(alpha = 0.16f))
                                                    .clickable { onRestoreSnapshot(snap.id) }
                                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Restore,
                                                    contentDescription = null,
                                                    tint = p.accentPrimary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = if (isZh) "恢复此版本" else "Checkout",
                                                    color = p.accentPrimary,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(StudioRoundedShape(7.dp))
                                                    .background(p.bgSurface.copy(alpha = 0.7f))
                                                    .clickable { onDeleteSnapshot(snap.id) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Default.DeleteOutline,
                                                    contentDescription = if (isZh) "删除快照" else "Delete snapshot",
                                                    tint = p.accentArm,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Helpful safety footer note
                    Text(
                        text = if (isZh) {
                            "恢复前会自动备份当前状态，可随时切回"
                        } else {
                            "Current state is auto-backed up before checkout."
                        },
                        color = p.textMuted,
                        fontSize = 9.5.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(8.dp))
                            .background(p.bgDeepest.copy(alpha = 0.5f))
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HistorySegmentedTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    Box(
        modifier = modifier
            .height(28.dp)
            .clip(StudioRoundedShape(9.dp))
            .background(if (selected) p.accentPrimary.copy(alpha = 0.2f) else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) p.accentPrimary else p.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatSnapshotDiffDelta(
    snap: ProjectSnapshotMeta,
    currentTrackCount: Int,
    currentClipCount: Int,
    currentNoteCount: Int,
    isZh: Boolean
): String {
    val parts = mutableListOf<String>()
    val dTrack = snap.trackCount - currentTrackCount
    val dClip = snap.clipCount - currentClipCount
    val dNote = snap.noteCount - currentNoteCount

    if (dTrack != 0) {
        val sign = if (dTrack > 0) "+" else ""
        parts += if (isZh) "${sign}${dTrack}轨" else "${sign}${dTrack}T"
    }
    if (dClip != 0) {
        val sign = if (dClip > 0) "+" else ""
        parts += if (isZh) "${sign}${dClip}片段" else "${sign}${dClip}C"
    }
    if (dNote != 0) {
        val sign = if (dNote > 0) "+" else ""
        parts += if (isZh) "${sign}${dNote}音符" else "${sign}${dNote}N"
    }
    return parts.joinToString(" ")
}
