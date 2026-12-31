package com.nothingsync.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.nothingsync.app.data.InstalledAppItem
import com.nothingsync.app.data.NotifOutputMode
import com.nothingsync.app.data.ScreenEffectColor
import com.nothingsync.app.data.ScreenEffectStyle
import com.nothingsync.app.data.SmartGuardsConfig
import com.nothingsync.app.data.ToneCategory
import com.nothingsync.app.data.ToneItem
import com.nothingsync.app.ui.components.DotMatrixDivider
import com.nothingsync.app.ui.components.NothingBadge
import com.nothingsync.app.ui.components.NothingCard
import com.nothingsync.app.ui.components.NothingSectionHeader
import com.nothingsync.app.ui.components.NothingSwitch
import com.nothingsync.app.ui.components.QuietHoursTimeDialog
import com.nothingsync.app.ui.theme.NothingColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AppsScreen(
    guards: SmartGuardsConfig,
    tones: List<ToneItem>,
    selectedNotifToneId: String,
    playingToneId: String?,
    installedApps: List<InstalledAppItem>,
    enabledPackages: Set<String>,
    isLoadingApps: Boolean,
    isNotifListenerEnabled: Boolean,
    canDrawOverlays: Boolean,
    onUpdateGuards: ((SmartGuardsConfig) -> SmartGuardsConfig) -> Unit,
    onSelectNotifTone: (ToneItem) -> Unit,
    onTogglePlayTone: (ToneItem) -> Unit,
    onPreviewScreenEffect: () -> Unit,
    onTestNotifService: () -> Unit,
    onToggleApp: (String, Boolean) -> Unit,
    onOpenNotifAccess: () -> Unit,
    onOpenOverlayPermission: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var editingStartTime by remember { mutableStateOf(false) }
    var editingEndTime by remember { mutableStateOf(false) }

    val notifTones = remember(tones) {
        val primary = tones.filter {
            it.category == ToneCategory.NOTIFICATIONS || it.category == ToneCategory.IMPORTED
        }
        primary.ifEmpty { tones }
    }
    val selectedNotifTone = tones.firstOrNull { it.id == selectedNotifToneId } ?: notifTones.firstOrNull()

    val filteredApps = remember(installedApps, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) installedApps
        else installedApps.filter {
            it.label.contains(q, ignoreCase = true) ||
                it.packageName.contains(q, ignoreCase = true)
        }
    }

    if (editingStartTime) {
        QuietHoursTimeDialog(
            title = "Quiet Hours Start",
            initialMinutesOfDay = guards.quietStartMinutes,
            onDismiss = { editingStartTime = false },
            onConfirm = { minutes ->
                onUpdateGuards { it.copy(quietStartMinutes = minutes) }
                editingStartTime = false
            }
        )
    }

    if (editingEndTime) {
        QuietHoursTimeDialog(
            title = "Quiet Hours End",
            initialMinutesOfDay = guards.quietEndMinutes,
            onDismiss = { editingEndTime = false },
            onConfirm = { minutes ->
                onUpdateGuards { it.copy(quietEndMinutes = minutes) }
                editingEndTime = false
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(NothingColors.Background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Banner if Notification Access isn't granted yet
        if (!isNotifListenerEnabled) {
            item(key = "notif_access_warning") {
                NothingCard(
                    borderColor = NothingColors.NothingRed,
                    backgroundColor = NothingColors.CardSurface
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "NOTIFICATION ACCESS REQUIRED",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                letterSpacing = 1.2.sp,
                                color = NothingColors.NothingRed
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = "Enable NothingSync in Notification Access so Android keeps app flash alerts alive on ColorOS 11.",
                                fontSize = 12.sp,
                                color = NothingColors.TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Surface(
                            onClick = onOpenNotifAccess,
                            shape = RoundedCornerShape(10.dp),
                            color = NothingColors.NothingRed
                        ) {
                            Text(
                                text = "ENABLE",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 1.sp,
                                color = NothingColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        // 1. Smart Guards Card
        item(key = "smart_guards") {
            NothingCard {
                NothingSectionHeader(title = "SMART GUARDS & TRIGGERS")
                Spacer(modifier = Modifier.height(10.dp))

                GuardToggleRow(
                    icon = Icons.Rounded.PhoneInTalk,
                    title = "Incoming Call Flash Sync",
                    subtitle = "Zero-idle-drain BroadcastReceiver for phone rings",
                    checked = guards.callSyncEnabled,
                    onCheckedChange = { enabled -> onUpdateGuards { it.copy(callSyncEnabled = enabled) } }
                )

                DotMatrixDivider(modifier = Modifier.padding(vertical = 6.dp))

                GuardToggleRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "App Notification Flash Sync",
                    subtitle = "OS-bound NotificationListener for selected apps",
                    checked = guards.notifSyncEnabled,
                    onCheckedChange = { enabled -> onUpdateGuards { it.copy(notifSyncEnabled = enabled) } }
                )

                DotMatrixDivider(modifier = Modifier.padding(vertical = 6.dp))

                GuardToggleRow(
                    icon = Icons.Rounded.ScreenLockPortrait,
                    title = "Screen-Off Only (Notifications)",
                    subtitle = "Skip notification flash while screen is awake",
                    checked = guards.screenOffOnlyNotifications,
                    onCheckedChange = { enabled ->
                        onUpdateGuards { it.copy(screenOffOnlyNotifications = enabled) }
                    }
                )

                DotMatrixDivider(modifier = Modifier.padding(vertical = 6.dp))

                GuardToggleRow(
                    icon = Icons.Rounded.Sensors,
                    title = "Pocket Mode",
                    subtitle = "Proximity sensor check skips flash in pocket or face-down",
                    checked = guards.pocketModeEnabled,
                    onCheckedChange = { enabled -> onUpdateGuards { it.copy(pocketModeEnabled = enabled) } }
                )

                DotMatrixDivider(modifier = Modifier.padding(vertical = 6.dp))

                GuardToggleRow(
                    icon = Icons.Rounded.DarkMode,
                    title = "Quiet Hours (DND)",
                    subtitle = "Silence all LED flash sync between ${guards.formatStartTime()} and ${guards.formatEndTime()}",
                    checked = guards.quietHoursEnabled,
                    onCheckedChange = { enabled -> onUpdateGuards { it.copy(quietHoursEnabled = enabled) } }
                )

                if (guards.quietHoursEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuietTimeChip(
                            label = "START",
                            timeText = guards.formatStartTime(),
                            modifier = Modifier.weight(1f),
                            onClick = { editingStartTime = true }
                        )
                        QuietTimeChip(
                            label = "END",
                            timeText = guards.formatEndTime(),
                            modifier = Modifier.weight(1f),
                            onClick = { editingEndTime = true }
                        )
                    }
                }
            }
        }

        // 2. Notification Tone Pattern Picker Card
        item(key = "notif_pattern_card") {
            NothingCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        NothingSectionHeader(title = "NOTIFICATION PATTERN")
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = selectedNotifTone?.displayName ?: "Default Glyph Pulse",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = NothingColors.TextPrimary
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selectedNotifTone != null) {
                            val isPlaying = playingToneId == selectedNotifTone.id
                            Surface(
                                onClick = { onTogglePlayTone(selectedNotifTone) },
                                shape = CircleShape,
                                color = if (isPlaying) NothingColors.NothingRed else NothingColors.Background,
                                border = BorderStroke(
                                    1.dp,
                                    if (isPlaying) NothingColors.NothingRed else NothingColors.BorderStrong
                                )
                            ) {
                                Box(
                                    modifier = Modifier.size(36.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = "Preview notification tone",
                                        tint = NothingColors.TextPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Surface(
                            onClick = onTestNotifService,
                            shape = RoundedCornerShape(10.dp),
                            color = NothingColors.Background,
                            border = BorderStroke(1.dp, NothingColors.NothingRed)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = "Test notification flash",
                                    tint = NothingColors.NothingRed,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "TEST",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    color = NothingColors.TextPrimary
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(notifTones, key = { it.id }) { tone ->
                        val active = tone.id == selectedNotifToneId
                        Surface(
                            onClick = { onSelectNotifTone(tone) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) NothingColors.NothingRedDim else NothingColors.Background,
                            border = BorderStroke(
                                1.dp,
                                if (active) NothingColors.NothingRed else NothingColors.Border
                            )
                        ) {
                            Text(
                                text = tone.displayName,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 11.sp,
                                color = if (active) NothingColors.TextPrimary else NothingColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2B. Minimal Beat-Synced Screen Effects Card (No-Flash Mode + Top & Edge Styles)
        item(key = "screen_effects_card") {
            ScreenEffectsSelectorCard(
                guards = guards,
                canDrawOverlays = canDrawOverlays,
                onSelectMode = { mode -> onUpdateGuards { it.copy(notifOutputMode = mode) } },
                onSelectStyle = { style -> onUpdateGuards { it.copy(screenEffectStyle = style) } },
                onSelectColor = { color -> onUpdateGuards { it.copy(screenEffectColor = color) } },
                onPreviewEffect = onPreviewScreenEffect,
                onGrantOverlay = onOpenOverlayPermission
            )
        }

        // 3. Installed Apps Header & Search
        item(key = "apps_header") {
            val activeInstalledCount = installedApps.count { it.packageName in enabledPackages }
            NothingSectionHeader(
                title = "MONITORED APPS",
                trailing = {
                    NothingBadge(
                        text = "$activeInstalledCount ACTIVE",
                        textColor = if (activeInstalledCount > 0) NothingColors.TextPrimary else NothingColors.TextMuted,
                        borderColor = if (activeInstalledCount > 0) NothingColors.NothingRed else NothingColors.Border
                    )
                }
            )
        }

        item(key = "apps_search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Search WhatsApp, Telegram, SMS, Instagram...",
                        fontSize = 13.sp,
                        color = NothingColors.TextMuted
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = NothingColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = NothingColors.CardSurface,
                    unfocusedContainerColor = NothingColors.CardSurface,
                    focusedBorderColor = NothingColors.BorderStrong,
                    unfocusedBorderColor = NothingColors.Border,
                    focusedTextColor = NothingColors.TextPrimary,
                    unfocusedTextColor = NothingColors.TextPrimary,
                    cursorColor = NothingColors.NothingRed
                )
            )
        }

        if (isLoadingApps && installedApps.isEmpty()) {
            item(key = "apps_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = NothingColors.NothingRed
                    )
                }
            }
        } else {
            items(filteredApps, key = { it.packageName }) { appItem ->
                val enabled = appItem.packageName in enabledPackages
                AppToggleCard(
                    item = appItem,
                    enabled = enabled,
                    onToggle = { next -> onToggleApp(appItem.packageName, next) }
                )
            }
        }

        item(key = "apps_bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GuardToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(NothingColors.Background)
                .border(1.dp, NothingColors.Border, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) NothingColors.NothingRed else NothingColors.TextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = NothingColors.TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = NothingColors.TextSecondary
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        NothingSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun QuietTimeChip(
    label: String,
    timeText: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = NothingColors.Background,
        border = BorderStroke(1.dp, NothingColors.BorderStrong)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = NothingColors.TextMuted
            )
            Text(
                text = timeText,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = NothingColors.TextPrimary
            )
        }
    }
}

@Composable
private fun AppToggleCard(
    item: InstalledAppItem,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val iconBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = item.packageName) {
        value = withContext(Dispatchers.IO) {
            try {
                context.packageManager.getApplicationIcon(item.packageName)
                    .toBitmap(width = 72, height = 72)
                    .asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }

    NothingCard(
        borderColor = if (enabled) NothingColors.BorderStrong else NothingColors.Border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle(!enabled) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NothingColors.Background)
                    .border(1.dp, NothingColors.Border, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = iconBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = item.label,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(7.dp))
                    )
                } else {
                    Text(
                        text = item.label.take(1).uppercase(),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = NothingColors.TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.label,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = NothingColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.isRecommended) {
                        NothingBadge(
                            text = "POPULAR",
                            textColor = NothingColors.TextMuted
                        )
                    }
                }
                Text(
                    text = item.packageName,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = NothingColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))
            NothingSwitch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun ScreenEffectsSelectorCard(
    guards: SmartGuardsConfig,
    canDrawOverlays: Boolean,
    onSelectMode: (NotifOutputMode) -> Unit,
    onSelectStyle: (ScreenEffectStyle) -> Unit,
    onSelectColor: (ScreenEffectColor) -> Unit,
    onPreviewEffect: () -> Unit,
    onGrantOverlay: () -> Unit
) {
    val usesScreen = guards.notifOutputMode != NotifOutputMode.FLASH_ONLY
    val topStyles = ScreenEffectStyle.entries.filter { it.zoneLabel == "TOP" }
    val edgeStyles = ScreenEffectStyle.entries.filter { it.zoneLabel == "EDGE" }

    NothingCard(
        borderColor = if (usesScreen) NothingColors.BorderStrong else NothingColors.Border
    ) {
        NothingSectionHeader(
            title = "NOTIFICATION OUTPUT & SCREEN EFFECTS",
            trailing = {
                NothingBadge(
                    text = guards.notifOutputMode.shortLabel,
                    textColor = NothingColors.TextPrimary,
                    borderColor = NothingColors.NothingRed,
                    backgroundColor = NothingColors.NothingRedDim
                )
            }
        )

        Spacer(modifier = Modifier.height(10.dp))

        // 3-Way Segmented Mode Selector: FLASH | SCREEN (No Flash) | BOTH
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NotifOutputMode.entries.forEach { mode ->
                val selected = guards.notifOutputMode == mode
                Surface(
                    onClick = { onSelectMode(mode) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) NothingColors.NothingRedDim else NothingColors.Background,
                    border = BorderStroke(
                        1.dp,
                        if (selected) NothingColors.NothingRed else NothingColors.Border
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = mode.shortLabel,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp,
                            color = if (selected) NothingColors.TextPrimary else NothingColors.TextSecondary
                        )
                        Text(
                            text = when (mode) {
                                NotifOutputMode.FLASH_ONLY -> "LED only"
                                NotifOutputMode.SCREEN_ONLY -> "No flash"
                                NotifOutputMode.BOTH -> "Smart dual"
                            },
                            fontSize = 9.sp,
                            color = NothingColors.TextMuted
                        )
                    }
                }
            }
        }

        if (usesScreen) {
            Spacer(modifier = Modifier.height(10.dp))

            if (!canDrawOverlays) {
                Surface(
                    onClick = onGrantOverlay,
                    shape = RoundedCornerShape(10.dp),
                    color = NothingColors.NothingRedDim,
                    border = BorderStroke(1.dp, NothingColors.NothingRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Grant 'Display over other apps' for screen effects",
                            fontSize = 11.sp,
                            color = NothingColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "ALLOW",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = NothingColors.NothingRed
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            // TOP EFFECTS ROW
            Text(
                text = "TOP EFFECTS (NOTCH / STATUS STRIP)",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 1.2.sp,
                color = NothingColors.TextMuted
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                topStyles.forEach { style ->
                    EffectStyleTile(
                        style = style,
                        color = guards.screenEffectColor,
                        selected = guards.screenEffectStyle == style,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelectStyle(style) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // EDGE EFFECTS ROW
            Text(
                text = "EDGE EFFECTS (SCREEN BEZELS)",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 1.2.sp,
                color = NothingColors.TextMuted
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                edgeStyles.forEach { style ->
                    EffectStyleTile(
                        style = style,
                        color = guards.screenEffectColor,
                        selected = guards.screenEffectStyle == style,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelectStyle(style) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            DotMatrixDivider()
            Spacer(modifier = Modifier.height(10.dp))

            // Color Selector + Preview Screen Effect (No Flash) Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ScreenEffectColor.entries.forEach { c ->
                        val active = guards.screenEffectColor == c
                        Surface(
                            onClick = { onSelectColor(c) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) NothingColors.CardElevated else NothingColors.Background,
                            border = BorderStroke(
                                1.dp,
                                if (active) NothingColors.TextPrimary else NothingColors.Border
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color(c.primaryArgb))
                                        .border(
                                            1.dp,
                                            if (c == ScreenEffectColor.RED_WHITE) Color(c.secondaryArgb) else Color.Transparent,
                                            CircleShape
                                        )
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = c.label,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    color = if (active) NothingColors.TextPrimary else NothingColors.TextMuted
                                )
                            }
                        }
                    }
                }

                Surface(
                    onClick = onPreviewEffect,
                    shape = RoundedCornerShape(10.dp),
                    color = NothingColors.NothingRed
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Preview screen effect without flash",
                            tint = NothingColors.TextPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "PREVIEW",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp,
                            color = NothingColors.TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EffectStyleTile(
    style: ScreenEffectStyle,
    color: ScreenEffectColor,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val accent = Color(color.primaryArgb)
    val accent2 = Color(color.secondaryArgb)

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) NothingColors.CardElevated else NothingColors.Background,
        border = BorderStroke(
            1.dp,
            if (selected) NothingColors.NothingRed else NothingColors.Border
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Minimalist miniature phone screen preview illustrating exact footprint
            Canvas(modifier = Modifier.size(width = 34.dp, height = 52.dp)) {
                val w = size.width
                val h = size.height
                drawRoundRect(
                    color = NothingColors.Background,
                    topLeft = Offset.Zero,
                    size = Size(w, h),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
                drawRoundRect(
                    color = NothingColors.BorderStrong,
                    topLeft = Offset.Zero,
                    size = Size(w, h),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )

                val stroke = 2.dp.toPx()
                when (style) {
                    ScreenEffectStyle.CAMERA_HALO -> {
                        drawArc(
                            color = accent,
                            startAngle = 15f,
                            sweepAngle = 150f,
                            useCenter = false,
                            topLeft = Offset(w * 0.30f, 1.dp.toPx()),
                            size = Size(w * 0.40f, 11.dp.toPx()),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        drawCircle(accent2, radius = 1.3.dp.toPx(), center = Offset(w * 0.22f, 7.dp.toPx()))
                        drawCircle(accent2, radius = 1.3.dp.toPx(), center = Offset(w * 0.78f, 7.dp.toPx()))
                    }

                    ScreenEffectStyle.TOP_DOT_BAR -> {
                        for (i in 0 until 7) {
                            val x = 5.dp.toPx() + i * ((w - 10.dp.toPx()) / 6f)
                            drawCircle(
                                color = if (i == 3) accent2 else accent,
                                radius = if (i in 2..4) 1.5.dp.toPx() else 1.dp.toPx(),
                                center = Offset(x, 5.dp.toPx())
                            )
                        }
                    }

                    ScreenEffectStyle.GLYPH_PILL -> {
                        drawRoundRect(
                            color = NothingColors.CardSurface,
                            topLeft = Offset(w * 0.18f, 6.dp.toPx()),
                            size = Size(w * 0.64f, 7.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                        drawRoundRect(
                            color = accent,
                            topLeft = Offset(w * 0.18f, 6.dp.toPx()),
                            size = Size(w * 0.64f, 7.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            style = Stroke(width = 0.9.dp.toPx())
                        )
                        for (i in 0 until 3) {
                            val x = w * 0.32f + i * (w * 0.18f)
                            drawCircle(accent, radius = 1.2.dp.toPx(), center = Offset(x, 9.5.dp.toPx()))
                        }
                    }

                    ScreenEffectStyle.EDGE_LINE -> {
                        drawLine(
                            color = accent,
                            start = Offset(1.5.dp.toPx(), h * 0.18f),
                            end = Offset(1.5.dp.toPx(), h * 0.82f),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = accent,
                            start = Offset(w - 1.5.dp.toPx(), h * 0.18f),
                            end = Offset(w - 1.5.dp.toPx(), h * 0.82f),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                    }

                    ScreenEffectStyle.CORNER_ARCS -> {
                        val a = 12.dp.toPx()
                        val pad = 2.dp.toPx()
                        drawArc(accent, 185f, 80f, false, Offset(pad, pad), Size(a, a), style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(accent, 275f, 80f, false, Offset(w - pad - a, pad), Size(a, a), style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(accent, 5f, 80f, false, Offset(w - pad - a, h - pad - a), Size(a, a), style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(accent, 95f, 80f, false, Offset(pad, h - pad - a), Size(a, a), style = Stroke(stroke, cap = StrokeCap.Round))
                    }

                    ScreenEffectStyle.EDGE_DOTS -> {
                        for (i in 0 until 6) {
                            val y = h * 0.20f + i * (h * 0.60f / 5f)
                            val r = if (i in 2..3) 1.5.dp.toPx() else 1.dp.toPx()
                            drawCircle(accent, radius = r, center = Offset(3.dp.toPx(), y))
                            drawCircle(accent, radius = r, center = Offset(w - 3.dp.toPx(), y))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = style.shortLabel,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 8.5.sp,
                letterSpacing = 0.5.sp,
                color = if (selected) NothingColors.TextPrimary else NothingColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
