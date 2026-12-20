package de.henni9000.ui.inspect

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class UiAuditFinding(
    val screenName: String,
    val severity: String, // "WARN" | "INFO"
    val category: String, // "TOUCH_TARGET" | "CLIPPED" | "OVERLAP" | "BLANK_RENDER"
    val element: String,
    val detail: String
)

data class UiSnapshotResult(
    val screenName: String,
    val pngFile: File,
    val widthPx: Int,
    val heightPx: Int,
    val findings: List<UiAuditFinding>
)

object UiSnapshotInspector {

    fun outputDir(): File {
        val candidates = listOf(
            File("build/ui-snapshots"),
            File("app/build/ui-snapshots")
        )
        val dir = candidates.firstOrNull { it.parentFile?.exists() == true } ?: candidates.first()
        dir.mkdirs()
        return dir
    }

    fun captureAndAudit(
        screenName: String,
        nodeInteraction: SemanticsNodeInteraction,
        density: Float
    ): UiSnapshotResult {
        val rootNode = nodeInteraction.fetchSemanticsNode()
        val targetView = (rootNode.root as? androidx.compose.ui.platform.ViewRootForTest)?.view
            ?: throw IllegalStateException("Could not resolve ViewRootForTest for $screenName")
        val width = targetView.width.coerceAtLeast(1)
        val height = targetView.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val bmpWidth = bitmap.width
        val bmpHeight = bitmap.height
        val pngFile = File(outputDir(), "$screenName.png")
        val findings = mutableListOf<UiAuditFinding>()
        try {
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.parseColor("#121214"))
            targetView.draw(canvas)

            FileOutputStream(pngFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }

            if (isMostlyUniformBitmap(bitmap)) {
                findings.add(
                    UiAuditFinding(
                        screenName = screenName,
                        severity = "WARN",
                        category = "BLANK_RENDER",
                        element = screenName,
                        detail = "Rendered bitmap has very low color variance (${bmpWidth}x${bmpHeight})"
                    )
                )
            }
        } finally {
            bitmap.recycle()
        }

        findings += auditSemanticsTree(screenName, rootNode, density)

        return UiSnapshotResult(
            screenName = screenName,
            pngFile = pngFile,
            widthPx = bmpWidth,
            heightPx = bmpHeight,
            findings = findings
        )
    }

    fun writeAuditReport(
        results: List<UiSnapshotResult>,
        fileName: String = "audit_report.md"
    ): File {
        val reportFile = File(outputDir(), fileName)
        val sb = StringBuilder()
        sb.appendLine("# PySlate Visual UI Audit Report")
        sb.appendLine()
        sb.appendLine("Captured ${results.size} rendered UI snapshots:")
        sb.appendLine()
        results.forEach { res ->
            sb.appendLine("## ${res.screenName} (${res.widthPx}x${res.heightPx} px)")
            sb.appendLine("- PNG: `${res.pngFile.absolutePath}`")
            if (res.findings.isEmpty()) {
                sb.appendLine("- Audit: Clean (no touch-target, clipping, or overlap warnings)")
            } else {
                res.findings.forEach { f ->
                    sb.appendLine("- **[${f.severity}] ${f.category}** `${f.element}` — ${f.detail}")
                }
            }
            sb.appendLine()
        }
        reportFile.writeText(sb.toString())
        return reportFile
    }

    private fun auditSemanticsTree(
        screenName: String,
        root: SemanticsNode,
        density: Float
    ): List<UiAuditFinding> {
        val findings = mutableListOf<UiAuditFinding>()
        val rootBounds = root.boundsInRoot
        val safeDensity = density.coerceAtLeast(1f)

        data class ClickableInfo(val label: String, val bounds: Rect)
        val clickableNodes = mutableListOf<ClickableInfo>()

        fun describe(node: SemanticsNode): String {
            val tag = node.config.getOrNull(SemanticsProperties.TestTag)
            val text = node.config.getOrNull(SemanticsProperties.Text)
                ?.joinToString(" ") { it.text }
                ?.take(36)
            val desc = node.config.getOrNull(SemanticsProperties.ContentDescription)
                ?.joinToString(" ")
                ?.take(36)
            return listOfNotNull(tag?.let { "#$it" }, text?.takeIf { it.isNotBlank() }, desc?.takeIf { it.isNotBlank() })
                .joinToString(" / ")
                .ifBlank { "node#${node.id}" }
        }

        fun visit(node: SemanticsNode) {
            val bounds = node.boundsInRoot
            val wDp = bounds.width / safeDensity
            val hDp = bounds.height / safeDensity

            val isClickable = node.config.contains(SemanticsActions.OnClick)
            val label = describe(node)

            if (isClickable && bounds.width > 0f && bounds.height > 0f) {
                clickableNodes.add(ClickableInfo(label, bounds))
                if (wDp < 44f || hDp < 44f) {
                    findings.add(
                        UiAuditFinding(
                            screenName = screenName,
                            severity = if (wDp < 36f || hDp < 36f) "WARN" else "INFO",
                            category = "TOUCH_TARGET",
                            element = label,
                            detail = "${wDp.roundToInt()}dp x ${hDp.roundToInt()}dp (< 48dp accessibility target)"
                        )
                    )
                }
            }

            // Detect clipped/off-screen visible elements (skip zero-sized or horizontally scrollable containers' scrolled children)
            val isVisible = bounds.width > 2f && bounds.height > 2f
            if (isVisible && node.id != root.id) {
                val clippedRight = bounds.right > rootBounds.right + 2f && bounds.left < rootBounds.right
                val clippedBottom = bounds.bottom > rootBounds.bottom + 2f && bounds.top < rootBounds.bottom
                if (clippedRight || clippedBottom) {
                    // Only flag non-scrollable text/button clipping where left/top started inside
                    if (isClickable || node.config.contains(SemanticsProperties.Text)) {
                        findings.add(
                            UiAuditFinding(
                                screenName = screenName,
                                severity = "INFO",
                                category = "CLIPPED",
                                element = label,
                                detail = "Bounds [${bounds.left.roundToInt()}..${bounds.right.roundToInt()}, ${bounds.top.roundToInt()}..${bounds.bottom.roundToInt()}] extend past root [${rootBounds.width.roundToInt()}x${rootBounds.height.roundToInt()}]"
                            )
                        )
                    }
                }
            }

            node.children.forEach { child -> visit(child) }
        }

        visit(root)

        // Pairwise overlap check only for sibling/unrelated clickable controls of comparable size
        for (i in clickableNodes.indices) {
            val a = clickableNodes[i]
            for (j in (i + 1) until clickableNodes.size) {
                val b = clickableNodes[j]
                if (containsRect(a.bounds, b.bounds) || containsRect(b.bounds, a.bounds)) continue
                val interW = min(a.bounds.right, b.bounds.right) - max(a.bounds.left, b.bounds.left)
                val interH = min(a.bounds.bottom, b.bounds.bottom) - max(a.bounds.top, b.bounds.top)
                if (interW > 6f && interH > 6f) {
                    findings.add(
                        UiAuditFinding(
                            screenName = screenName,
                            severity = "WARN",
                            category = "OVERLAP",
                            element = "${a.label} <-> ${b.label}",
                            detail = "Overlapping clickable bounds (${interW.roundToInt()}x${interH.roundToInt()} px)"
                        )
                    )
                }
            }
        }

        return findings
    }

    private fun containsRect(outer: Rect, inner: Rect): Boolean =
        inner.left >= outer.left - 2f &&
            inner.right <= outer.right + 2f &&
            inner.top >= outer.top - 2f &&
            inner.bottom <= outer.bottom + 2f

    private fun isMostlyUniformBitmap(bitmap: Bitmap): Boolean {
        val stepX = max(1, bitmap.width / 24)
        val stepY = max(1, bitmap.height / 24)
        val first = bitmap.getPixel(0, 0)
        var diffCount = 0
        var total = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                total++
                if (bitmap.getPixel(x, y) != first) diffCount++
                x += stepX
            }
            y += stepY
        }
        return diffCount < (total * 0.02)
    }
}
