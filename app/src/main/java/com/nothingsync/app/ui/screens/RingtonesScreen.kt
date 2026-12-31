package com.nothingsync.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RingVolume
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nothingsync.app.data.FlashTimeline
import com.nothingsync.app.data.PreferencesStore
import com.nothingsync.app.data.Sensitivity
import com.nothingsync.app.data.SyncMode
import com.nothingsync.app.data.ToneCategory
import com.nothingsync.app.data.ToneItem
import com.nothingsync.app.data.ToneSource
import com.nothingsync.app.ui.components.DotMatrixDivider
import com.nothingsync.app.ui.components.DotMatrixTimelineBar
import com.nothingsync.app.ui.components.LivePulsingDot
import com.nothingsync.app.ui.components.NothingBadge
import com.nothingsync.app.ui.components.NothingCard
import com.nothingsync.app.ui.components.NothingSectionHeader
import com.nothingsync.app.ui.theme.NothingColors
import kotlin.math.roundToInt

@Composable
fun RingtonesScreen(
    tones: List<ToneItem>,
    selectedCategory: ToneCategory,
    selectedCallToneId: String,
    selectedNotifToneId: String,
    playingToneId: String?,
    analyzingToneId: String?,
    playbackProgress: Float,
    isTorchLit: Boolean,
    sensitivity: Sensitivity,
    syncOffsetMs: Int,
    timelines: Map<String, FlashTimeline>,
    onSelectCategory: (ToneCategory) -> Unit,
    onTogglePlay: (ToneItem) -> Unit,
    onSensitivityChange: (Sensitivity) -> Unit,
    onSyncOffsetChange: (Int) -> Unit,
    onSetCallSync: (ToneItem) -> Unit,
    onSetNotifSync: (ToneItem) -> Unit,
    onSetSystemTone: (ToneItem, Boolean) -> Unit,
    onImportAudioClick: () -> Unit,
    onDeleteImported: (ToneItem) -> Unit
) {
    val filteredTones = tones.filter { it.category == selectedCategory }
    val activeCallTone = tones.firstOrNull { it.id == selectedCallToneId }
    val activeNotifTone = tones.firstOrNull { it.id == selectedNotifToneId }
    val focalTone = tones.firstOrNull { it.id == playingToneId } ?: activeCallTone ?: filteredTones.firstOrNull()
    val focalTimeline = focalTone?.let { timelines[it.id] }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(NothingColors.Background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Sync Telemetry & Sensitivity Control Card
        item(key = "telemetry_card") {
            NothingCard(
                borderColor = if (playingToneId != null) NothingColors.NothingRed else NothingColors.Border
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LivePulsingDot(
                            isActive = playingToneId != null || isTorchLit,
                            isTorchLit = isTorchLit,
                            dotSize = 9.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = when {
                                    isTorchLit -> "LED FLASH ACTIVE"
                                    playingToneId != null -> "LIVE SYNC PREVIEW"
                                    else -> "FLASH ENGINE READY"
                                },
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                letterSpacing = 1.4.sp,
                                color = if (playingToneId != null || isTorchLit) {
                                    NothingColors.TextPrimary
                                } else {
                                    NothingColors.TextSecondary
                                }
                            )
                            Text(
                                text = "CALL: ${activeCallTone?.displayName ?: "—"}  •  NOTIF: ${activeNotifTone?.displayName ?: "—"}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = NothingColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        onClick = onImportAudioClick,
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.Background,
                        border = BorderStroke(1.dp, NothingColors.BorderStrong)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Import audio",
                                tint = NothingColors.TextPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "IMPORT",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 1.sp,
                                color = NothingColors.TextPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Dot-Matrix Timeline Visualizer
                DotMatrixTimelineBar(
                    timeline = focalTimeline,
                    progress = if (playingToneId != null && focalTone?.id == playingToneId) playbackProgress else 0f,
                    isPlaying = playingToneId != null && focalTone?.id == playingToneId,
                    isTorchLit = isTorchLit
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = focalTone?.displayName?.uppercase() ?: "SELECT A TONE",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                        color = NothingColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (focalTimeline != null) {
                            NothingBadge(
                                text = focalTimeline.mode.badge,
                                textColor = if (focalTimeline.mode == SyncMode.GLYPH_METADATA) {
                                    NothingColors.NothingRed
                                } else {
                                    NothingColors.TextPrimary
                                },
                                borderColor = if (focalTimeline.mode == SyncMode.GLYPH_METADATA) {
                                    NothingColors.NothingRed
                                } else {
                                    NothingColors.BorderStrong
                                }
                            )
                            NothingBadge(text = "${focalTimeline.activePulseCount} PULSES")
                        }
                        NothingBadge(text = "45MS SAFE")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                DotMatrixDivider()
                Spacer(modifier = Modifier.height(10.dp))

                // Sensitivity Slider (Low / Medium / High)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "BEAT SENSITIVITY",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.4.sp,
                        color = NothingColors.TextSecondary
                    )
                    NothingBadge(
                        text = sensitivity.label,
                        textColor = NothingColors.TextPrimary,
                        borderColor = NothingColors.NothingRed,
                        backgroundColor = NothingColors.NothingRedDim
                    )
                }

                Slider(
                    value = sensitivity.ordinal.toFloat(),
                    onValueChange = { raw ->
                        val next = Sensitivity.fromIndex(raw.roundToInt())
                        if (next != sensitivity) onSensitivityChange(next)
                    },
                    valueRange = 0f..2f,
                    steps = 1,
                    colors = SliderDefaults.colors(
                        thumbColor = NothingColors.NothingRed,
                        activeTrackColor = NothingColors.NothingRed,
                        inactiveTrackColor = NothingColors.Border,
                        activeTickColor = NothingColors.TextPrimary,
                        inactiveTickColor = NothingColors.BorderStrong
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Sensitivity.entries.forEach { level ->
                        val selected = level == sensitivity
                        Text(
                            text = level.shortLabel,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 10.sp,
                            letterSpacing = 1.sp,
                            color = if (selected) NothingColors.TextPrimary else NothingColors.TextMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onSensitivityChange(level) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                DotMatrixDivider()
                Spacer(modifier = Modifier.height(10.dp))

                // Bidirectional Real Incoming Call Sync Calibration (-1500ms Earlier .. +1500ms Later)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CALL SYNC TIMING",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 1.4.sp,
                            color = NothingColors.TextSecondary
                        )
                        Text(
                            text = "← Earlier (-ms) if flash lags • Later (+ms) if flash leads →",
                            fontSize = 10.sp,
                            color = NothingColors.TextMuted
                        )
                    }
                    val offsetLabel = when {
                        syncOffsetMs > 0 -> "+${syncOffsetMs}MS"
                        syncOffsetMs < 0 -> "${syncOffsetMs}MS"
                        else -> "0MS AUTO"
                    }
                    NothingBadge(
                        text = offsetLabel,
                        textColor = NothingColors.TextPrimary,
                        borderColor = if (syncOffsetMs != 0) NothingColors.NothingRed else NothingColors.BorderStrong,
                        backgroundColor = if (syncOffsetMs != 0) NothingColors.NothingRedDim else NothingColors.Background
                    )
                }

                Slider(
                    value = syncOffsetMs.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw / 50f).roundToInt() * 50)
                            .coerceIn(PreferencesStore.MIN_SYNC_OFFSET_MS, PreferencesStore.MAX_SYNC_OFFSET_MS)
                        if (snapped != syncOffsetMs) onSyncOffsetChange(snapped)
                    },
                    valueRange = PreferencesStore.MIN_SYNC_OFFSET_MS.toFloat()..PreferencesStore.MAX_SYNC_OFFSET_MS.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = NothingColors.TextPrimary,
                        activeTrackColor = NothingColors.NothingRed,
                        inactiveTrackColor = NothingColors.Border
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OffsetStepChip(label = "-50MS EARLIER") {
                        onSyncOffsetChange(syncOffsetMs - 50)
                    }
                    OffsetStepChip(label = "0MS AUTO") {
                        onSyncOffsetChange(PreferencesStore.DEFAULT_SYNC_OFFSET_MS)
                    }
                    OffsetStepChip(label = "+50MS LATER") {
                        onSyncOffsetChange(syncOffsetMs + 50)
                    }
                }
            }
        }

        // 2. Category Filter Chips
        item(key = "categories") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(ToneCategory.entries) { category ->
                    val count = tones.count { it.category == category }
                    val selected = category == selectedCategory
                    Surface(
                        onClick = { onSelectCategory(category) },
                        shape = RoundedCornerShape(20.dp),
                        color = if (selected) NothingColors.TextPrimary else NothingColors.CardSurface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) NothingColors.TextPrimary else NothingColors.Border
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(NothingColors.NothingRed)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = "${category.label} ($count)",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                letterSpacing = 1.sp,
                                color = if (selected) NothingColors.Background else NothingColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // 3. Tone Count Section Header
        item(key = "tones_header") {
            NothingSectionHeader(
                title = "${selectedCategory.label} LIBRARY",
                trailing = {
                    Text(
                        text = "${filteredTones.size} FILES",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = NothingColors.TextMuted
                    )
                }
            )
        }

        // 4. Empty Imported Placeholder
        if (filteredTones.isEmpty()) {
            item(key = "empty_state") {
                NothingCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (selectedCategory == ToneCategory.IMPORTED) {
                                "NO IMPORTED TONES YET"
                            } else {
                                "NO AUDIO FILES IN THIS FOLDER"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = NothingColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap IMPORT above to add custom .mp3 or Nothing Glyph .ogg files from storage.",
                            fontSize = 12.sp,
                            color = NothingColors.TextSecondary
                        )
                    }
                }
            }
        }

        // 5. Tone Cards
        items(filteredTones, key = { it.id }) { tone ->
            val isPlaying = playingToneId == tone.id
            val isAnalyzing = analyzingToneId == tone.id
            val isCallActive = selectedCallToneId == tone.id
            val isNotifActive = selectedNotifToneId == tone.id
            val timeline = timelines[tone.id]

            ToneRowCard(
                tone = tone,
                isPlaying = isPlaying,
                isAnalyzing = isAnalyzing,
                isTorchLit = isPlaying && isTorchLit,
                isCallSyncSelected = isCallActive,
                isNotifSyncSelected = isNotifActive,
                timeline = timeline,
                preferNotificationSystemAction = selectedCategory == ToneCategory.NOTIFICATIONS,
                onTogglePlay = { onTogglePlay(tone) },
                onSetCallSync = { onSetCallSync(tone) },
                onSetNotifSync = { onSetNotifSync(tone) },
                onSetSystemTone = { asRingtone -> onSetSystemTone(tone, asRingtone) },
                onDelete = if (tone.source == ToneSource.IMPORTED_FILE) {
                    { onDeleteImported(tone) }
                } else {
                    null
                }
            )
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ToneRowCard(
    tone: ToneItem,
    isPlaying: Boolean,
    isAnalyzing: Boolean,
    isTorchLit: Boolean,
    isCallSyncSelected: Boolean,
    isNotifSyncSelected: Boolean,
    timeline: FlashTimeline?,
    preferNotificationSystemAction: Boolean,
    onTogglePlay: () -> Unit,
    onSetCallSync: () -> Unit,
    onSetNotifSync: () -> Unit,
    onSetSystemTone: (Boolean) -> Unit,
    onDelete: (() -> Unit)?
) {
    val borderColor = when {
        isPlaying -> NothingColors.NothingRed
        isCallSyncSelected || isNotifSyncSelected -> NothingColors.BorderStrong
        else -> NothingColors.Border
    }

    NothingCard(borderColor = borderColor) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Play / Stop + Flash button
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (isPlaying) NothingColors.NothingRed else NothingColors.Background)
                    .border(
                        1.dp,
                        if (isPlaying) NothingColors.NothingRed else NothingColors.BorderStrong,
                        CircleShape
                    )
                    .clickable(onClick = onTogglePlay),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isAnalyzing -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = NothingColors.NothingRed
                        )
                    }
                    isPlaying -> {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "Stop preview",
                            tint = NothingColors.TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play and flash preview",
                            tint = NothingColors.TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = tone.displayName,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = NothingColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isPlaying) {
                        LivePulsingDot(
                            isActive = true,
                            isTorchLit = isTorchLit,
                            dotSize = 6.dp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    NothingBadge(text = tone.extension)
                    if (tone.durationMs > 0L) {
                        Text(
                            text = formatDuration(tone.durationMs),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = NothingColors.TextMuted
                        )
                    }
                    if (timeline != null) {
                        NothingBadge(
                            text = timeline.mode.badge,
                            textColor = if (timeline.mode == SyncMode.GLYPH_METADATA) {
                                NothingColors.NothingRed
                            } else {
                                NothingColors.TextSecondary
                            }
                        )
                    }
                    if (isCallSyncSelected) {
                        NothingBadge(
                            text = "CALL",
                            textColor = NothingColors.TextPrimary,
                            borderColor = NothingColors.NothingRed,
                            backgroundColor = NothingColors.NothingRedDim
                        )
                    }
                    if (isNotifSyncSelected) {
                        NothingBadge(
                            text = "NOTIF",
                            textColor = NothingColors.TextPrimary,
                            borderColor = NothingColors.TextPrimary,
                            backgroundColor = NothingColors.CardElevated
                        )
                    }
                }
            }

            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete imported tone",
                        tint = NothingColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Action pills row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToneActionPill(
                label = if (isCallSyncSelected) "CALL ACTIVE" else "CALL SYNC",
                icon = Icons.Rounded.Call,
                highlighted = isCallSyncSelected,
                modifier = Modifier.weight(1f),
                onClick = onSetCallSync
            )
            ToneActionPill(
                label = if (isNotifSyncSelected) "NOTIF ACTIVE" else "NOTIF SYNC",
                icon = Icons.Rounded.NotificationsActive,
                highlighted = isNotifSyncSelected,
                accentColor = NothingColors.TextPrimary,
                modifier = Modifier.weight(1f),
                onClick = onSetNotifSync
            )
            ToneActionPill(
                label = if (preferNotificationSystemAction) "SET NOTIF" else "SET RING",
                icon = Icons.Rounded.RingVolume,
                highlighted = false,
                modifier = Modifier.weight(1f),
                onClick = { onSetSystemTone(!preferNotificationSystemAction) }
            )
        }
    }
}

@Composable
private fun ToneActionPill(
    label: String,
    icon: ImageVector,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    accentColor: Color = NothingColors.NothingRed,
    onClick: () -> Unit
) {
    val bg = when {
        highlighted && accentColor == NothingColors.NothingRed -> NothingColors.NothingRedDim
        highlighted -> NothingColors.CardElevated
        else -> NothingColors.Background
    }
    val border = if (highlighted) accentColor else NothingColors.Border
    val contentColor = if (highlighted) NothingColors.TextPrimary else NothingColors.TextSecondary

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(9.dp),
        color = bg,
        border = BorderStroke(1.dp, border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) accentColor else NothingColors.TextMuted,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 0.6.sp,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OffsetStepChip(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = NothingColors.Background,
        border = BorderStroke(1.dp, NothingColors.Border)
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            letterSpacing = 0.8.sp,
            color = NothingColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

private fun formatDuration(durationMs: Long): String {
    if (durationMs < 1000L) return "${durationMs}ms"
    val totalSec = durationMs / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return if (mins > 0) {
        String.format("%d:%02d", mins, secs)
    } else {
        String.format("0:%02d", secs)
    }
}
