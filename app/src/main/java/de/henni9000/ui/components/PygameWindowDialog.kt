package de.henni9000.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.henni9000.runtime.PygameFrameState
import de.henni9000.runtime.PygameSession
import de.henni9000.runtime.renderSurfaceOpsOnCanvas
import de.henni9000.ui.theme.JetBrainsMonoFontFamily
import de.henni9000.ui.theme.SlateBg
import de.henni9000.ui.theme.SlateBorder
import de.henni9000.ui.theme.SlateLightGray
import de.henni9000.ui.theme.SlateMutedGray
import de.henni9000.ui.theme.SlateSurface
import de.henni9000.ui.theme.SlateSurfaceContainer
import de.henni9000.ui.theme.SlateSurfaceHigh
import de.henni9000.ui.theme.SlateWhite
import java.io.File
import kotlin.math.roundToInt

internal fun computeFittedCanvasSize(
    contentWidthPx: Int,
    contentHeightPx: Int,
    maxWidthDp: Float,
    maxHeightDp: Float
): Pair<Float, Float> {
    val safeW = contentWidthPx.coerceAtLeast(1).toFloat()
    val safeH = contentHeightPx.coerceAtLeast(1).toFloat()
    val availW = maxWidthDp.coerceAtLeast(1f)
    val availH = maxHeightDp.coerceAtLeast(1f)
    val scale = minOf(availW / safeW, availH / safeH)
    return (safeW * scale) to (safeH * scale)
}

@Composable
fun PygameWindowDialog(
    frameState: PygameFrameState,
    onTouchEvent: (Long, Float, Float) -> Unit,
    onKeyEvent: (Long, Boolean) -> Unit,
    onSaveSnapshot: () -> Unit,
    onCloseWindow: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    var showGamepad by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onCloseWindow,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            val dialogMaxWidthDp = (maxWidth.value * 0.98f).coerceAtMost(1000f).coerceAtLeast(180f)
            val dialogMaxHeightDp = (maxHeight.value * 0.96f).coerceAtLeast(180f)

            Surface(
                modifier = Modifier
                    .widthIn(max = dialogMaxWidthDp.dp)
                    .heightIn(max = dialogMaxHeightDp.dp)
                    .fillMaxWidth()
                    .testTag("pygame_window_dialog"),
                shape = RoundedCornerShape(16.dp),
                color = SlateSurface
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Clean Window Title Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (frameState.iconBitmap != null && !frameState.iconBitmap.isRecycled) {
                                Image(
                                    bitmap = frameState.iconBitmap.asImageBitmap(),
                                    contentDescription = "Window icon",
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                )
                            }
                            Text(
                                text = frameState.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = SlateWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (frameState.fps > 0f) {
                                Text(
                                    text = "${frameState.fps.roundToInt()} fps",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = SlateMutedGray
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!frameState.isStaticPlot) {
                                IconButton(
                                    onClick = { showGamepad = !showGamepad },
                                    modifier = Modifier.size(48.dp).testTag("pygame_gamepad_toggle")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Gamepad,
                                        contentDescription = "Toggle virtual controls",
                                        tint = if (showGamepad) accent else SlateMutedGray,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = onSaveSnapshot,
                                modifier = Modifier.size(48.dp).testTag("pygame_snapshot_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CameraAlt,
                                    contentDescription = "Save PNG snapshot to workspace",
                                    tint = SlateLightGray,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = onCloseWindow,
                                modifier = Modifier.size(48.dp).testTag("pygame_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Close Pygame window",
                                    tint = SlateWhite,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)

                    // Uniform aspect-preserving viewport canvas sized from actual remaining space
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .background(Color.Black)
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val (fittedW, fittedH) = computeFittedCanvasSize(
                            contentWidthPx = frameState.width,
                            contentHeightPx = frameState.height,
                            maxWidthDp = maxWidth.value.coerceAtLeast(1f),
                            maxHeightDp = maxHeight.value.coerceAtLeast(1f)
                        )
                        Canvas(
                            modifier = Modifier
                                .size(width = fittedW.dp, height = fittedH.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .pointerInput(frameState.width, frameState.height) {
                                    detectTapGestures(
                                        onPress = { offset ->
                                            val sx = (offset.x / size.width.coerceAtLeast(1)) * frameState.width
                                            val sy = (offset.y / size.height.coerceAtLeast(1)) * frameState.height
                                            onTouchEvent(PygameSession.MOUSEBUTTONDOWN, sx, sy)
                                            tryAwaitRelease()
                                            onTouchEvent(PygameSession.MOUSEBUTTONUP, sx, sy)
                                        }
                                    )
                                }
                                .pointerInput(frameState.width, frameState.height) {
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            val sx = (offset.x / size.width.coerceAtLeast(1)) * frameState.width
                                            val sy = (offset.y / size.height.coerceAtLeast(1)) * frameState.height
                                            onTouchEvent(PygameSession.MOUSEBUTTONDOWN, sx, sy)
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val sx = (change.position.x / size.width.coerceAtLeast(1)) * frameState.width
                                            val sy = (change.position.y / size.height.coerceAtLeast(1)) * frameState.height
                                            onTouchEvent(PygameSession.MOUSEMOTION, sx, sy)
                                        },
                                        onDragEnd = {
                                            onTouchEvent(PygameSession.MOUSEBUTTONUP, 0f, 0f)
                                        },
                                        onDragCancel = {
                                            onTouchEvent(PygameSession.MOUSEBUTTONUP, 0f, 0f)
                                        }
                                    )
                                }
                        ) {
                            val uniformScale = minOf(
                                size.width / frameState.width.coerceAtLeast(1).toFloat(),
                                size.height / frameState.height.coerceAtLeast(1).toFloat()
                            )
                            drawIntoCanvas { canvas ->
                                val nc = canvas.nativeCanvas
                                nc.save()
                                nc.scale(uniformScale, uniformScale)
                                renderSurfaceOpsOnCanvas(nc, frameState.bgColorArgb, frameState.ops)
                                nc.restore()
                            }
                        }
                    }

                if (showGamepad && !frameState.isStaticPlot) {
                    HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SlateBg)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VirtualKeyButton(
                                label = null,
                                icon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                                contentDescription = "Left Arrow"
                            ) { down -> onKeyEvent(PygameSession.K_LEFT, down) }
                            VirtualKeyButton(
                                label = null,
                                icon = Icons.Outlined.KeyboardArrowUp,
                                contentDescription = "Up Arrow"
                            ) { down -> onKeyEvent(PygameSession.K_UP, down) }
                            VirtualKeyButton(
                                label = null,
                                icon = Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "Down Arrow"
                            ) { down -> onKeyEvent(PygameSession.K_DOWN, down) }
                            VirtualKeyButton(
                                label = null,
                                icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = "Right Arrow"
                            ) { down -> onKeyEvent(PygameSession.K_RIGHT, down) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VirtualKeyButton(label = "SPACE", icon = null, contentDescription = "Space") { down ->
                                onKeyEvent(PygameSession.K_SPACE, down)
                            }
                            VirtualKeyButton(label = "ESC", icon = null, contentDescription = "Escape") { down ->
                                onKeyEvent(PygameSession.K_ESCAPE, down)
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (frameState.isStaticPlot) {
                                "${frameState.width}×${frameState.height} · ${frameState.sourceLabel}"
                            } else {
                                "${frameState.width}×${frameState.height} · ${frameState.sourceLabel} · Touch or gamepad"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMutedGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onCloseWindow),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (frameState.isStaticPlot) "Close" else "Stop",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun VirtualKeyButton(
    label: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    contentDescription: String,
    onStateChange: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(SlateSurfaceHigh)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onStateChange(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onStateChange(false)
                        }
                    }
                )
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = contentDescription, tint = SlateWhite, modifier = Modifier.size(20.dp))
        } else if (label != null) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = SlateWhite)
        }
    }
}

@Composable
fun ImagePreviewDialog(
    imageFile: File,
    onDismiss: () -> Unit
) {
    val bitmap = remember(imageFile.absolutePath, imageFile.lastModified()) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxDim / sampleSize > 2048) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(imageFile.absolutePath, decodeOpts)
        }.getOrNull()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            val dialogMaxW = (maxWidth.value * 0.96f).coerceAtMost(840f).coerceAtLeast(180f)
            val dialogMaxH = (maxHeight.value * 0.94f).coerceAtLeast(180f)
            Surface(
                modifier = Modifier
                    .widthIn(max = dialogMaxW.dp)
                    .heightIn(max = dialogMaxH.dp)
                    .fillMaxWidth()
                    .testTag("image_preview_dialog"),
                shape = RoundedCornerShape(16.dp),
                color = SlateSurface
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(imageFile.name, style = MaterialTheme.typography.titleSmall, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (bitmap != null) {
                                Text(
                                    "${bitmap.width}×${bitmap.height} · ${imageFile.length() / 1024} KB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMutedGray
                                )
                            }
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close preview", tint = SlateWhite)
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .background(SlateSurfaceContainer)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (bitmap != null) {
                            val (fw, fh) = computeFittedCanvasSize(
                                contentWidthPx = bitmap.width,
                                contentHeightPx = bitmap.height,
                                maxWidthDp = maxWidth.value.coerceAtLeast(1f),
                                maxHeightDp = maxHeight.value.coerceAtLeast(1f)
                            )
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = imageFile.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(width = fw.dp, height = fh.dp)
                            )
                        } else {
                            Text("Unable to decode image file.", style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
                        }
                    }
                }
            }
        }
    }
}
