package com.nothingsync.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nothingsync.app.BuildConfig
import com.nothingsync.app.ui.components.DotMatrixDivider
import com.nothingsync.app.ui.components.NothingBadge
import com.nothingsync.app.ui.components.NothingCard
import com.nothingsync.app.ui.components.NothingSectionHeader
import com.nothingsync.app.ui.components.NothingSwitch
import com.nothingsync.app.ui.theme.NothingColors
import com.nothingsync.app.util.OppoSetupStatus
import com.nothingsync.app.util.ReleaseInfo
import com.nothingsync.app.util.UpdateManager
import com.nothingsync.app.util.UpdateUiState

@Composable
fun OppoSetupScreen(
    status: OppoSetupStatus,
    isNotifListenerBound: Boolean,
    excludeFromRecents: Boolean,
    lastTriggerDiagnostic: String,
    updateState: UpdateUiState,
    onRequestPhoneState: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onOpenBatteryOptimization: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenOppoAutoLaunch: () -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onToggleExcludeFromRecents: (Boolean) -> Unit,
    onToggleAutoLaunchConfirmed: (Boolean) -> Unit,
    onRunHardwareTorchTest: () -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onInstallUpdate: () -> Unit
) {
    val allReady = status.completedCount == status.totalRequiredCount
    val profile = status.deviceProfile

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(NothingColors.Background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Readiness Overview Banner
        item(key = "readiness_card") {
            NothingCard(
                borderColor = if (allReady) NothingColors.StatusGreen else NothingColors.BorderStrong
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${profile.osLabel} SURVIVAL CHECKLIST",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            letterSpacing = 1.5.sp,
                            color = NothingColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = profile.deviceSummary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = NothingColors.TextMuted
                        )
                    }

                    NothingBadge(
                        text = "${status.completedCount}/${status.totalRequiredCount} READY",
                        textColor = if (allReady) NothingColors.StatusGreen else NothingColors.TextPrimary,
                        borderColor = if (allReady) NothingColors.StatusGreen else NothingColors.NothingRed,
                        backgroundColor = if (allReady) NothingColors.StatusGreenDim else NothingColors.NothingRedDim
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Dynamic LED Status Segments matching required steps for this phone & Android version
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    status.requiredSteps.forEach { ready ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(
                                    if (ready) NothingColors.StatusGreen else NothingColors.NothingRed
                                )
                        )
                    }
                }
            }
        }

        // 1B. In-App GitHub Releases Updater Card (Seamless In-Place Upgrade)
        item(key = "app_update_card") {
            AppUpdateCard(
                state = updateState,
                onCheckUpdate = onCheckUpdate,
                onDownloadUpdate = onDownloadUpdate,
                onInstallUpdate = onInstallUpdate
            )
        }

        item(key = "checklist_header") {
            NothingSectionHeader(title = "REQUIRED PERMISSIONS & BACKGROUND RULES")
        }

        // 2. Checklist Items
        item(key = "check_phone_state") {
            ChecklistItemCard(
                title = "Phone State Permission",
                tag = "READ_PHONE_STATE",
                description = "Wakes NothingSync strictly when an incoming call rings — zero background service while idle.",
                isGranted = status.hasPhoneStatePermission,
                actionLabel = if (status.hasPhoneStatePermission) "GRANTED" else "GRANT",
                onAction = onRequestPhoneState
            )
        }

        if (status.requiresPostNotifications) {
            item(key = "check_post_notifications") {
                ChecklistItemCard(
                    title = "Post Notifications",
                    tag = "ANDROID 13+",
                    description = "Required on Android 13–15 so the short-lived flash service runs reliably during incoming calls and alerts.",
                    isGranted = status.hasPostNotificationsPermission,
                    actionLabel = if (status.hasPostNotificationsPermission) "GRANTED" else "ALLOW",
                    onAction = onRequestPostNotifications
                )
            }
        }

        item(key = "check_write_settings") {
            ChecklistItemCard(
                title = "Modify System Settings",
                tag = "WRITE_SETTINGS",
                description = "Allows setting any Nothing tone directly as your device Ringtone or Notification sound.",
                isGranted = status.canWriteSystemSettings,
                actionLabel = if (status.canWriteSystemSettings) "ALLOWED" else "ALLOW",
                onAction = onOpenWriteSettings
            )
        }

        item(key = "check_battery_opt") {
            ChecklistItemCard(
                title = "Ignore Battery Optimization",
                tag = "DOZE EXEMPT",
                description = "Prevents Android Doze and OEM battery savers from delaying or blocking LED pulses when the screen is off.",
                isGranted = status.isBatteryOptimizationIgnored,
                actionLabel = if (status.isBatteryOptimizationIgnored) "EXEMPT" else "ALLOW",
                onAction = onOpenBatteryOptimization
            )
        }

        item(key = "check_notif_listener") {
            ChecklistItemCard(
                title = "Notification Access",
                tag = if (isNotifListenerBound) "OS-BOUND LIVE" else "LISTENER",
                description = "Android OS binds and auto-restarts GlyphNotificationListener so WhatsApp, Telegram & SMS alerts survive.",
                isGranted = status.isNotificationAccessEnabled,
                actionLabel = if (status.isNotificationAccessEnabled) "MANAGE" else "ENABLE",
                onAction = onOpenNotificationAccess
            )
        }

        if (profile.requiresOemAutoLaunch) {
            item(key = "check_oppo_autolaunch") {
                NothingCard(
                    borderColor = if (status.isAutoLaunchConfirmed) NothingColors.Border else NothingColors.BorderStrong
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusLedDot(isGreen = status.isAutoLaunchConfirmed)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = profile.autoLaunchTitle,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = NothingColors.TextPrimary
                                )
                                NothingBadge(text = profile.autoLaunchBadge)
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = profile.autoLaunchDescription,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = NothingColors.TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Surface(
                            onClick = onOpenOppoAutoLaunch,
                            shape = RoundedCornerShape(10.dp),
                            color = NothingColors.NothingRed
                        ) {
                            Text(
                                text = "OPEN",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 1.sp,
                                color = NothingColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    DotMatrixDivider()
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onToggleAutoLaunchConfirmed(!status.isAutoLaunchConfirmed) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(
                                    if (status.isAutoLaunchConfirmed) NothingColors.StatusGreen else NothingColors.Background
                                )
                                .border(
                                    1.dp,
                                    if (status.isAutoLaunchConfirmed) NothingColors.StatusGreen else NothingColors.BorderStrong,
                                    RoundedCornerShape(5.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (status.isAutoLaunchConfirmed) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = NothingColors.Background,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = profile.autoLaunchCheckLabel,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = if (status.isAutoLaunchConfirmed) NothingColors.StatusGreen else NothingColors.TextSecondary
                        )
                    }
                }
            }
        }

        // Optional: Display Over Other Apps (for minimal Screen-Only notification effects)
        item(key = "check_overlay_permission") {
            ChecklistItemCard(
                title = "Screen Effects Overlay",
                tag = if (status.canDrawOverlays) "READY" else "OPTIONAL",
                description = "Required only if you enable Screen-Only or Dual beat-synced notification effects without flashlight.",
                isGranted = status.canDrawOverlays,
                actionLabel = if (status.canDrawOverlays) "ALLOWED" else "ALLOW",
                onAction = onOpenOverlayPermission
            )
        }

        // Smart Anti-Swipe Survival Engine (solves accidentally swiping NothingSync out of Recent Apps)
        item(key = "anti_swipe_card") {
            NothingCard(
                borderColor = if (excludeFromRecents) NothingColors.StatusGreen else NothingColors.Border
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleExcludeFromRecents(!excludeFromRecents) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Anti-Swipe Protection",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = NothingColors.TextPrimary
                            )
                            NothingBadge(
                                text = if (excludeFromRecents) "PROTECTED" else "OFF",
                                textColor = if (excludeFromRecents) NothingColors.StatusGreen else NothingColors.TextMuted,
                                borderColor = if (excludeFromRecents) NothingColors.StatusGreen else NothingColors.Border
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Hides NothingSync from Recent Apps so Clear All or accidental swipes can't kill it. Backed by Boot Receiver + 15-min JobScheduler auto-rebind.",
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = NothingColors.TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    NothingSwitch(
                        checked = excludeFromRecents,
                        onCheckedChange = onToggleExcludeFromRecents
                    )
                }
            }
        }

        // 3. Visual Reminder: OEM Recents Lock Tip
        item(key = "recents_lock_guide") {
            NothingCard {
                NothingSectionHeader(
                    title = "OPTIONAL TIP: LOCK IN RECENTS",
                    trailing = {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = NothingColors.NothingRed,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ColorOsRecentsLockIllustration(
                        modifier = Modifier.size(width = 86.dp, height = 112.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StepBullet(
                            index = "01",
                            text = "Keep Anti-Swipe Protection ON above so you never swipe NothingSync away by mistake."
                        )
                        StepBullet(
                            index = "02",
                            text = profile.recentsLockHint
                        )
                        StepBullet(
                            index = "03",
                            text = "Background auto-rebind runs every 15 min & after reboot with zero idle drain."
                        )
                    }
                }
            }
        }

        // 4. Hardware Rear Camera LED Diagnostic Card
        item(key = "hardware_diag") {
            NothingCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "REAR CAMERA LED DIAGNOSTICS",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 1.2.sp,
                            color = NothingColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = if (status.hasRearFlashHardware) {
                                "Camera ID ${status.rearFlashCameraId} • Torch Ready (45ms hardware floor)"
                            } else {
                                "No rear flash hardware detected"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = if (status.hasRearFlashHardware) {
                                NothingColors.StatusGreen
                            } else {
                                NothingColors.NothingRed
                            }
                        )
                    }

                    Surface(
                        onClick = onRunHardwareTorchTest,
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.Background,
                        border = BorderStroke(1.dp, NothingColors.BorderStrong)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FlashlightOn,
                                contentDescription = "Pulse LED test",
                                tint = NothingColors.NothingRed,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "PULSE TEST",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = NothingColors.TextPrimary
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                DotMatrixDivider()
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "LAST TRIGGER: $lastTriggerDiagnostic",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = NothingColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        item(key = "setup_bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ChecklistItemCard(
    title: String,
    tag: String,
    description: String,
    isGranted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    NothingCard(
        borderColor = if (isGranted) NothingColors.Border else NothingColors.BorderStrong
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusLedDot(isGreen = isGranted)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = NothingColors.TextPrimary
                    )
                    NothingBadge(
                        text = tag,
                        textColor = if (isGranted) NothingColors.StatusGreen else NothingColors.TextMuted
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = description,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = NothingColors.TextSecondary
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Surface(
                onClick = onAction,
                shape = RoundedCornerShape(10.dp),
                color = if (isGranted) NothingColors.Background else NothingColors.NothingRed,
                border = if (isGranted) BorderStroke(1.dp, NothingColors.StatusGreen) else null
            ) {
                Text(
                    text = actionLabel,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                    color = if (isGranted) NothingColors.StatusGreen else NothingColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun StatusLedDot(isGreen: Boolean) {
    val dotColor = if (isGreen) NothingColors.StatusGreen else NothingColors.NothingRed
    val ringColor = if (isGreen) NothingColors.StatusGreenDim else NothingColors.NothingRedDim
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(ringColor),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
    }
}

@Composable
private fun StepBullet(index: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = index,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            color = NothingColors.NothingRed
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = NothingColors.TextSecondary
        )
    }
}

/**
 * Minimalist geometric illustration of the ColorOS 11 Recents card lock action.
 */
@Composable
private fun ColorOsRecentsLockIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Phone bezel outline
        drawRoundRect(
            color = NothingColors.Background,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
        )
        drawRoundRect(
            color = NothingColors.BorderStrong,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
            style = Stroke(width = 1.5.dp.toPx())
        )

        // Recents app card inside phone
        val cardLeft = w * 0.14f
        val cardTop = h * 0.16f
        val cardW = w * 0.72f
        val cardH = h * 0.64f
        drawRoundRect(
            color = NothingColors.CardElevated,
            topLeft = Offset(cardLeft, cardTop),
            size = Size(cardW, cardH),
            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
        )
        drawRoundRect(
            color = NothingColors.Border,
            topLeft = Offset(cardLeft, cardTop),
            size = Size(cardW, cardH),
            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
            style = Stroke(width = 1.dp.toPx())
        )

        // Top-right Lock badge on the Recents card
        val badgeCenter = Offset(cardLeft + cardW - 10.dp.toPx(), cardTop + 10.dp.toPx())
        drawCircle(
            color = NothingColors.NothingRed,
            radius = 7.dp.toPx(),
            center = badgeCenter
        )
        // Mini padlock shackle + body inside badge
        drawArc(
            color = Color.White,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(badgeCenter.x - 2.5.dp.toPx(), badgeCenter.y - 4.dp.toPx()),
            size = Size(5.dp.toPx(), 5.dp.toPx()),
            style = Stroke(width = 1.2.dp.toPx())
        )
        drawRect(
            color = Color.White,
            topLeft = Offset(badgeCenter.x - 3.dp.toPx(), badgeCenter.y - 1.dp.toPx()),
            size = Size(6.dp.toPx(), 4.5.dp.toPx())
        )

        // Dashed swipe-down guide inside card
        drawLine(
            color = NothingColors.NothingRed.copy(alpha = 0.7f),
            start = Offset(w / 2f, cardTop + cardH * 0.34f),
            end = Offset(w / 2f, cardTop + cardH * 0.72f),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
        )
        // Arrow head pointing down
        val tipY = cardTop + cardH * 0.76f
        drawLine(
            color = NothingColors.NothingRed,
            start = Offset(w / 2f - 4.dp.toPx(), tipY - 5.dp.toPx()),
            end = Offset(w / 2f, tipY),
            strokeWidth = 1.5.dp.toPx()
        )
        drawLine(
            color = NothingColors.NothingRed,
            start = Offset(w / 2f + 4.dp.toPx(), tipY - 5.dp.toPx()),
            end = Offset(w / 2f, tipY),
            strokeWidth = 1.5.dp.toPx()
        )

        // Bottom Clear-All pill hint
        drawRoundRect(
            color = NothingColors.Border,
            topLeft = Offset(w * 0.30f, h * 0.87f),
            size = Size(w * 0.40f, 4.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
    }
}

@Composable
private fun AppUpdateCard(
    state: UpdateUiState,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onInstallUpdate: () -> Unit
) {
    val highlightRed = state is UpdateUiState.UpdateAvailable || state is UpdateUiState.Downloading
    val highlightGreen = state is UpdateUiState.UpToDate || state is UpdateUiState.ReadyToInstall

    NothingCard(
        borderColor = when {
            highlightRed -> NothingColors.NothingRed
            highlightGreen -> NothingColors.StatusGreen
            else -> NothingColors.Border
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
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
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = if (highlightRed) NothingColors.NothingRed else NothingColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "APP UPDATE",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 1.4.sp,
                            color = NothingColors.TextPrimary
                        )
                        NothingBadge(text = "v${BuildConfig.VERSION_NAME}")
                        NothingBadge(
                            text = BuildConfig.EDITION_LABEL,
                            textColor = NothingColors.TextMuted,
                            borderColor = NothingColors.Border
                        )
                    }
                    Text(
                        text = "github.com/${UpdateManager.repoSlug}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = NothingColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            when (state) {
                UpdateUiState.Checking -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = NothingColors.NothingRed
                    )
                }

                is UpdateUiState.Downloading -> {
                    NothingBadge(
                        text = "${(state.progress * 100).toInt()}%",
                        textColor = NothingColors.TextPrimary,
                        borderColor = NothingColors.NothingRed,
                        backgroundColor = NothingColors.NothingRedDim
                    )
                }

                is UpdateUiState.UpdateAvailable -> {
                    Surface(
                        onClick = { onDownloadUpdate(state.release) },
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.NothingRed
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = NothingColors.TextPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "UPDATE",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 0.8.sp,
                                color = NothingColors.TextPrimary
                            )
                        }
                    }
                }

                is UpdateUiState.ReadyToInstall -> {
                    Surface(
                        onClick = onInstallUpdate,
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.StatusGreen
                    ) {
                        Text(
                            text = "INSTALL",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp,
                            color = NothingColors.Background,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                else -> {
                    Surface(
                        onClick = onCheckUpdate,
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.Background,
                        border = BorderStroke(1.dp, NothingColors.BorderStrong)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Check for updates",
                                tint = NothingColors.TextPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "CHECK",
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

        when (state) {
            is UpdateUiState.UpToDate -> {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Up to date (v${state.currentVersion}) — future updates install in-place without uninstalling.",
                    fontSize = 11.sp,
                    color = NothingColors.StatusGreen
                )
            }

            is UpdateUiState.UpdateAvailable -> {
                Spacer(modifier = Modifier.height(10.dp))
                DotMatrixDivider()
                Spacer(modifier = Modifier.height(8.dp))
                val sizeMb = if (state.release.apkSizeBytes > 0L) {
                    String.format(" • %.1f MB", state.release.apkSizeBytes / (1024f * 1024f))
                } else ""
                Text(
                    text = "NEW VERSION ${state.release.tagName}$sizeMb",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = NothingColors.NothingRed
                )
                if (state.release.releaseNotes.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = state.release.releaseNotes,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = NothingColors.TextSecondary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            is UpdateUiState.Downloading -> {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { state.progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = NothingColors.NothingRed,
                    trackColor = NothingColors.Border
                )
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = String.format(
                        "Downloading %s... %.1f / %.1f MB",
                        state.release.tagName,
                        state.downloadedMb,
                        state.totalMb
                    ),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = NothingColors.TextSecondary
                )
            }

            is UpdateUiState.ReadyToInstall -> {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${state.release.tagName} downloaded. Tap INSTALL to upgrade in-place (settings preserved).",
                    fontSize = 11.sp,
                    color = NothingColors.StatusGreen
                )
            }

            is UpdateUiState.Error -> {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = state.message,
                    fontSize = 11.sp,
                    color = NothingColors.NothingRed
                )
            }

            else -> Unit
        }
    }
}
