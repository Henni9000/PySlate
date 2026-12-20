package de.henni9000.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.henni9000.ui.theme.JetBrainsMonoFontFamily
import de.henni9000.ui.theme.SlateBg
import de.henni9000.ui.theme.SlateBorder
import de.henni9000.ui.theme.SlateLightGray
import de.henni9000.ui.theme.SlateMutedGray
import de.henni9000.ui.theme.SlateSuccess
import de.henni9000.ui.theme.SlateSurface
import de.henni9000.ui.theme.SlateSurfaceContainer
import de.henni9000.ui.theme.SlateWarning
import de.henni9000.ui.theme.SlateWhite
import de.henni9000.update.ApkInstallState
import de.henni9000.update.AppReleaseInfo
import de.henni9000.update.AppVersion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import java.util.Locale

@Composable
fun AppUpdateDialog(
    currentVersion: AppVersion,
    release: AppReleaseInfo,
    installState: ApkInstallState,
    onInstallApk: (String, String) -> Unit,
    onSaveToDownloads: (String, String) -> Unit = onInstallApk,
    onRequestInstallPermission: () -> Unit,
    onRetryInstall: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenReleasePage: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val hasDirectApk = release.apkDownloadUrl != null
    val requiresManualReinstall = release.version.requiresManualReinstallFrom(currentVersion)
    val noticeText = release.updateNotice?.takeIf { it.isNotBlank() } ?: if (requiresManualReinstall) {
        val epochLabel = release.version.normalizedEpoch ?: "new"
        "Major update boundary (_$epochLabel) detected. Direct in-app installation is blocked for this update.\n\n1. Tap 'Save APK to Downloads' (or download from GitHub Releases).\n2. Uninstall your older PySlate version first.\n3. Open your Downloads folder and install ${release.version.formattedTag} manually."
    } else null
    val isDownloadingOrVerifying = installState is ApkInstallState.Downloading ||
        installState is ApkInstallState.Verifying ||
        installState is ApkInstallState.LaunchingInstaller

    AlertDialog(
        onDismissRequest = {
            if (!isDownloadingOrVerifying) onDismiss()
        },
        containerColor = SlateSurface,
        titleContentColor = SlateWhite,
        textContentColor = SlateLightGray,
        modifier = Modifier.testTag("app_update_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (requiresManualReinstall) Icons.Outlined.WarningAmber else Icons.Outlined.SystemUpdateAlt,
                    contentDescription = null,
                    tint = if (requiresManualReinstall) SlateWarning else accent
                )
                Text(
                    text = "Update Available · ${release.version.formattedTag}",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SlateBg)
                        .border(1.dp, SlateBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${currentVersion.formattedTag} → ${release.version.formattedTag}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (requiresManualReinstall) SlateWarning else accent
                    )
                    if (requiresManualReinstall) {
                        Text(
                            text = "epoch _${release.version.normalizedEpoch}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = SlateWarning
                        )
                    } else if (release.isPreRelease) {
                        Text(
                            text = "pre-release",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMutedGray
                        )
                    }
                }

                if (noticeText != null &&
                    (installState is ApkInstallState.Idle || installState is ApkInstallState.SavedToDownloads)
                ) {
                    val bannerTint = if (requiresManualReinstall) SlateWarning else accent
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(bannerTint.copy(alpha = 0.10f))
                            .border(1.dp, bannerTint.copy(alpha = 0.42f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 11.dp, vertical = 9.dp)
                            .testTag("update_notice_banner"),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (requiresManualReinstall) Icons.Outlined.WarningAmber else Icons.Outlined.Info,
                                contentDescription = null,
                                tint = bannerTint,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (requiresManualReinstall) {
                                    "Manual Reinstall Required (Epoch _${release.version.normalizedEpoch})"
                                } else {
                                    "Update Notice"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = bannerTint
                            )
                        }
                        Text(
                            text = noticeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateLightGray
                        )
                    }
                }

                ApkInstallAnimationStage(
                    installState = installState,
                    accent = accent,
                    targetVersionTag = release.version.formattedTag,
                    hasDirectApk = hasDirectApk,
                    requiresManualReinstall = requiresManualReinstall
                )

                if (installState is ApkInstallState.Idle) {
                    if (release.releaseName.isNotBlank() && release.releaseName != release.rawTag) {
                        Text(
                            text = release.releaseName,
                            style = MaterialTheme.typography.labelLarge,
                            color = SlateWhite
                        )
                    }
                    val notes = release.changelog.ifBlank {
                        if (requiresManualReinstall) {
                            "A breaking security/structure update is ready. Save the APK to your Downloads folder, uninstall the old app, and install the new build."
                        } else {
                            "A newer build of PySlate is ready. Download and install the APK directly inside PySlate."
                        }
                    }
                    Text(
                        text = if (notes.length > 360) notes.take(360).trimEnd() + "…" else notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateLightGray
                    )
                }
            }
        },
        confirmButton = {
            when (installState) {
                is ApkInstallState.Idle -> {
                    Button(
                        onClick = {
                            val apkUrl = release.apkDownloadUrl
                            if (apkUrl != null) {
                                if (requiresManualReinstall) {
                                    onSaveToDownloads(apkUrl, release.version.formattedTag)
                                } else {
                                    onInstallApk(apkUrl, release.version.formattedTag)
                                }
                            } else {
                                onOpenReleasePage?.invoke(release.htmlUrl)
                                onDismiss()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (requiresManualReinstall && hasDirectApk) SlateWarning else accent,
                            contentColor = if (requiresManualReinstall && hasDirectApk) SlateBg else MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(
                                if (requiresManualReinstall && hasDirectApk) "update_save_downloads_button" else "update_download_button"
                            )
                    ) {
                        Icon(
                            imageVector = when {
                                !hasDirectApk -> Icons.AutoMirrored.Outlined.OpenInNew
                                requiresManualReinstall -> Icons.Outlined.CloudDownload
                                else -> Icons.Outlined.InstallMobile
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                !hasDirectApk -> "Open Release"
                                requiresManualReinstall -> "Save APK to Downloads"
                                else -> "Download & Install"
                            }
                        )
                    }
                }
                is ApkInstallState.Downloading -> {
                    Button(
                        onClick = onCancelDownload,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SlateSurfaceContainer,
                            contentColor = SlateLightGray
                        ),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("update_cancel_download_button")
                    ) {
                        Text("Cancel")
                    }
                }
                is ApkInstallState.Verifying, is ApkInstallState.LaunchingInstaller -> {
                    Button(
                        onClick = {},
                        enabled = false,
                        colors = ButtonDefaults.buttonColors(
                            disabledContainerColor = accent.copy(alpha = 0.24f),
                            disabledContentColor = accent
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Preparing...")
                    }
                }
                is ApkInstallState.NeedsInstallPermission -> {
                    Button(
                        onClick = onRequestInstallPermission,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SlateWarning,
                            contentColor = SlateBg
                        ),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("update_allow_install_button")
                    ) {
                        Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Allow & Install")
                    }
                }
                is ApkInstallState.InstallerOpened -> {
                    Button(
                        onClick = onRetryInstall,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SlateSuccess,
                            contentColor = SlateBg
                        ),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("update_reopen_installer_button")
                    ) {
                        Icon(Icons.Outlined.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Install Again")
                    }
                }
                is ApkInstallState.SavedToDownloads -> {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SlateSuccess,
                            contentColor = SlateBg
                        ),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("update_saved_done_button")
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Done")
                    }
                }
                is ApkInstallState.Failed -> {
                    Button(
                        onClick = {
                            val retryUrl = installState.apkUrl ?: release.apkDownloadUrl
                            if (retryUrl != null) {
                                if (requiresManualReinstall) {
                                    onSaveToDownloads(retryUrl, release.version.formattedTag)
                                } else {
                                    onInstallApk(retryUrl, release.version.formattedTag)
                                }
                            } else {
                                onOpenReleasePage?.invoke(release.htmlUrl)
                                onDismiss()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("update_retry_button")
                    ) {
                        Text("Retry")
                    }
                }
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onOpenReleasePage != null &&
                    ((hasDirectApk && installState is ApkInstallState.Idle) || installState is ApkInstallState.SavedToDownloads)
                ) {
                    TextButton(
                        onClick = {
                            onOpenReleasePage(release.htmlUrl)
                            onDismiss()
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("GitHub", color = SlateLightGray)
                    }
                }
                if (!isDownloadingOrVerifying && installState !is ApkInstallState.SavedToDownloads) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            if (installState is ApkInstallState.InstallerOpened) "Close" else "Later",
                            color = SlateMutedGray
                        )
                    }
                }
            }
        }
    )
}

@Composable
fun ApkInstallAnimationStage(
    installState: ApkInstallState,
    accent: Color,
    targetVersionTag: String,
    hasDirectApk: Boolean,
    requiresManualReinstall: Boolean = false
) {
    val errorColor = MaterialTheme.colorScheme.error
    val stageColor = when (installState) {
        is ApkInstallState.Verifying,
        is ApkInstallState.LaunchingInstaller,
        is ApkInstallState.InstallerOpened,
        is ApkInstallState.SavedToDownloads -> SlateSuccess
        is ApkInstallState.NeedsInstallPermission -> SlateWarning
        is ApkInstallState.Failed -> errorColor
        is ApkInstallState.Idle -> if (requiresManualReinstall) SlateWarning else accent
        else -> accent
    }

    val infiniteTransition = rememberInfiniteTransition(label = "apk_updater_motion")
    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_angle"
    )
    val pulseFraction by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_wave"
    )
    val bobOffset by infiniteTransition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bob_offset"
    )

    val rawProgress = when (installState) {
        is ApkInstallState.Idle -> 0f
        is ApkInstallState.Downloading -> installState.progressFraction ?: 0.28f
        is ApkInstallState.Verifying -> 0.92f
        is ApkInstallState.NeedsInstallPermission -> 0.94f
        is ApkInstallState.LaunchingInstaller,
        is ApkInstallState.InstallerOpened,
        is ApkInstallState.SavedToDownloads -> 1f
        is ApkInstallState.Failed -> 0f
    }
    val animatedSweep by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "animated_sweep"
    )

    val stagePopScale by animateFloatAsState(
        targetValue = when (installState) {
            is ApkInstallState.LaunchingInstaller,
            is ApkInstallState.InstallerOpened,
            is ApkInstallState.SavedToDownloads -> 1.08f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "stage_pop_scale"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SlateBg)
            .border(1.dp, stageColor.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(stageColor.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width / 2f, size.height * 0.42f),
                        radius = size.minDimension * 0.72f
                    )
                )
            }
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .testTag("apk_install_animation_stage"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(92.dp)
                .graphicsLayer {
                    scaleX = stagePopScale
                    scaleY = stagePopScale
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(92.dp)) {
                val strokePx = 5.dp.toPx()
                val arcInset = strokePx + 6.dp.toPx()
                val arcSize = Size(size.width - arcInset * 2f, size.height - arcInset * 2f)
                val arcTopLeft = Offset(arcInset, arcInset)
                val center = Offset(size.width / 2f, size.height / 2f)

                // Expanding shockwave rings during verification & launch
                if (installState is ApkInstallState.Verifying ||
                    installState is ApkInstallState.LaunchingInstaller ||
                    installState is ApkInstallState.InstallerOpened ||
                    installState is ApkInstallState.SavedToDownloads
                ) {
                    val maxRadius = size.minDimension / 2f
                    val ringRadius = (maxRadius * 0.56f) + (maxRadius * 0.42f * pulseFraction)
                    drawCircle(
                        color = stageColor.copy(alpha = (1f - pulseFraction) * 0.48f),
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }

                // Base track ring
                drawArc(
                    color = SlateSurfaceContainer,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                // Active progress or idle orbit arc
                when (installState) {
                    is ApkInstallState.Idle -> {
                        drawArc(
                            color = stageColor.copy(alpha = 0.55f),
                            startAngle = orbitAngle - 90f,
                            sweepAngle = 72f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx * 0.85f, cap = StrokeCap.Round)
                        )
                    }
                    is ApkInstallState.Downloading -> {
                        val indeterminate = installState.progressFraction == null
                        val start = if (indeterminate) orbitAngle - 90f else -90f
                        val sweep = if (indeterminate) 110f else (animatedSweep * 360f).coerceAtLeast(8f)
                        drawArc(
                            brush = Brush.sweepGradient(
                                colors = listOf(stageColor.copy(alpha = 0.45f), stageColor, stageColor)
                            ),
                            startAngle = start,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )

                        // Glowing comet dot at leading edge
                        val tipAngleRad = ((start + sweep) * PI / 180.0)
                        val r = arcSize.width / 2f
                        val dotX = center.x + (r * cos(tipAngleRad)).toFloat()
                        val dotY = center.y + (r * sin(tipAngleRad)).toFloat()
                        drawCircle(
                            color = SlateWhite,
                            radius = 3.5.dp.toPx(),
                            center = Offset(dotX, dotY)
                        )
                    }
                    is ApkInstallState.Verifying -> {
                        drawArc(
                            color = stageColor,
                            startAngle = orbitAngle - 90f,
                            sweepAngle = 220f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                    is ApkInstallState.NeedsInstallPermission,
                    is ApkInstallState.LaunchingInstaller,
                    is ApkInstallState.InstallerOpened,
                    is ApkInstallState.SavedToDownloads -> {
                        drawArc(
                            color = stageColor,
                            startAngle = -90f,
                            sweepAngle = animatedSweep * 360f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                    is ApkInstallState.Failed -> {
                        drawArc(
                            color = stageColor.copy(alpha = 0.7f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                }
            }

            // Inner glowing emblem morphing with state
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .graphicsLayer {
                        translationY = if (installState is ApkInstallState.Idle ||
                            installState is ApkInstallState.Downloading
                        ) bobOffset.dp.toPx() else 0f
                    }
                    .clip(CircleShape)
                    .background(stageColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = installState::class,
                    transitionSpec = {
                        (scaleIn(initialScale = 0.7f) + fadeIn(tween(180)))
                            .togetherWith(scaleOut(targetScale = 0.8f) + fadeOut(tween(120)))
                    },
                    label = "apk_icon_transition"
                ) { cls ->
                    val icon = when (cls) {
                        ApkInstallState.Idle::class -> if (hasDirectApk && !requiresManualReinstall) Icons.Outlined.Android else Icons.Outlined.CloudDownload
                        ApkInstallState.Downloading::class -> Icons.Outlined.CloudDownload
                        ApkInstallState.Verifying::class -> Icons.Outlined.VerifiedUser
                        ApkInstallState.NeedsInstallPermission::class -> Icons.Outlined.Security
                        ApkInstallState.LaunchingInstaller::class -> Icons.Outlined.RocketLaunch
                        ApkInstallState.InstallerOpened::class -> Icons.Outlined.CheckCircle
                        ApkInstallState.SavedToDownloads::class -> Icons.Outlined.CheckCircle
                        else -> Icons.Outlined.ErrorOutline
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = stageColor,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }

        // Dynamic stage title & byte telemetry
        when (installState) {
            is ApkInstallState.Idle -> {
                Text(
                    text = when {
                        !hasDirectApk -> "Download from GitHub Ready"
                        requiresManualReinstall -> "Save APK to Downloads Ready"
                        else -> "Direct In-App APK Install Ready"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = SlateWhite
                )
                Text(
                    text = when {
                        !hasDirectApk -> "Open GitHub Releases to download $targetVersionTag."
                        requiresManualReinstall -> "Direct install is disabled for this epoch change. PySlate will save $targetVersionTag into your Downloads folder."
                        else -> "PySlate will download, verify, and open the Android installer for $targetVersionTag."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMutedGray
                )
            }
            is ApkInstallState.Downloading -> {
                val pct = installState.progressFraction?.let { "${(it * 100f).roundToInt()}%" } ?: "..."
                val downloadedMb = formatBytesLabel(installState.bytesRead)
                val totalLabel = if (installState.totalBytes > 0L) " / ${formatBytesLabel(installState.totalBytes)}" else ""
                Text(
                    text = "Downloading $targetVersionTag · $pct",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = SlateWhite
                )
                if (installState.progressFraction != null) {
                    LinearProgressIndicator(
                        progress = { animatedSweep },
                        color = stageColor,
                        trackColor = SlateSurfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        color = stageColor,
                        trackColor = SlateSurfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }
                Text(
                    text = "$downloadedMb$totalLabel transferred",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = SlateMutedGray
                )
            }
            is ApkInstallState.Verifying -> {
                Text(
                    text = "Verifying APK Package...",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = SlateSuccess
                )
                Text(
                    text = "Checked archive header (${formatBytesLabel(installState.fileSizeBytes)})",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = SlateLightGray
                )
            }
            is ApkInstallState.NeedsInstallPermission -> {
                Text(
                    text = "Permission Required to Install",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = SlateWarning
                )
                Text(
                    text = "Tap 'Allow & Install' and enable 'Allow from this source' for PySlate. Installation starts automatically when you return.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateLightGray
                )
            }
            is ApkInstallState.LaunchingInstaller -> {
                Text(
                    text = "Launching Android Package Installer...",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = SlateSuccess
                )
                Text(
                    text = "Handing verified package $targetVersionTag to Android",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateLightGray
                )
            }
            is ApkInstallState.InstallerOpened -> {
                Text(
                    text = "Installer Ready!",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = SlateSuccess
                )
                Text(
                    text = "Confirm 'Update' in the Android prompt to finish installing PySlate $targetVersionTag.\n\nTip: If Android reports 'Package conflicts with an existing package', uninstall the older instance first so the signing certificates align.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateLightGray
                )
            }
            is ApkInstallState.SavedToDownloads -> {
                Text(
                    text = "Saved to Downloads!",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = SlateSuccess
                )
                Text(
                    text = "Saved ${installState.fileName} to ${installState.savedLocationLabel}.\n\nNext steps:\n1. Uninstall your older PySlate app.\n2. Open your Files / Downloads folder and tap ${installState.fileName} to install cleanly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateLightGray
                )
            }
            is ApkInstallState.Failed -> {
                Text(
                    text = "Update Failed",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = errorColor
                )
                Text(
                    text = installState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateLightGray
                )
            }
        }
    }
}

private fun formatBytesLabel(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
