package de.henni9000.runtime

import android.graphics.Color
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val TAB10_PALETTE = intArrayOf(
    Color.rgb(31, 119, 180),   // C0 blue
    Color.rgb(255, 127, 14),   // C1 orange
    Color.rgb(44, 160, 44),    // C2 green
    Color.rgb(214, 39, 40),    // C3 red
    Color.rgb(148, 103, 189),  // C4 purple
    Color.rgb(140, 86, 75),    // C5 brown
    Color.rgb(227, 119, 194),  // C6 pink
    Color.rgb(127, 127, 127),  // C7 gray
    Color.rgb(188, 189, 34),   // C8 olive
    Color.rgb(23, 190, 207)    // C9 cyan
)

private enum class MplLineStyle { SOLID, DASHED, DOTTED, DASHDOT, NONE }
private enum class MplMarker { NONE, CIRCLE, SQUARE, TRIANGLE, STAR, DOT, CROSS }

private sealed interface MplSeries {
    val label: String?

    data class LineSeries(
        val xs: List<Double>,
        val ys: List<Double>,
        val colorArgb: Int,
        val lineStyle: MplLineStyle,
        val lineWidth: Float,
        val marker: MplMarker,
        val markerSize: Float,
        override val label: String?
    ) : MplSeries

    data class ScatterSeries(
        val xs: List<Double>,
        val ys: List<Double>,
        val colors: List<Int>,
        val radii: List<Float>,
        override val label: String?
    ) : MplSeries

    data class BarSeries(
        val positions: List<Double>,
        val heights: List<Double>,
        val barWidth: Double,
        val colorArgb: Int,
        val horizontal: Boolean,
        override val label: String?
    ) : MplSeries

    data class AxLineSeries(
        val isHorizontal: Boolean,
        val coord: Double,
        val colorArgb: Int,
        val lineStyle: MplLineStyle,
        val lineWidth: Float,
        override val label: String?
    ) : MplSeries

    data class FillBetweenSeries(
        val xs: List<Double>,
        val y1s: List<Double>,
        val y2s: List<Double>,
        val colorArgb: Int,
        override val label: String?
    ) : MplSeries

    data class PieSeries(
        val values: List<Double>,
        val labels: List<String>,
        val colors: List<Int>,
        val autopct: String?,
        val startAngleDeg: Double,
        val explodes: List<Double>
    ) : MplSeries {
        override val label: String? = null
    }

    data class TextAnnotation(
        val x: Double,
        val y: Double,
        val text: String,
        val colorArgb: Int,
        val fontSizePx: Float
    ) : MplSeries {
        override val label: String? = null
    }
}

private data class MplRenderTheme(
    val figureBgArgb: Int = Color.WHITE,
    val axesBgArgb: Int = Color.WHITE,
    val spineColorArgb: Int = Color.rgb(40, 44, 52),
    val textColorArgb: Int = Color.rgb(17, 24, 39),
    val defaultGridEnabled: Boolean = false,
    val gridColorArgb: Int = Color.rgb(218, 224, 232),
    val gridLineStyle: MplLineStyle = MplLineStyle.SOLID,
    val autolayout: Boolean = false,
    val defaultLineWidth: Float = 2.5f
)

private class MplAxesState {
    var title: String = ""
    var xlabel: String = ""
    var ylabel: String = ""
    var gridEnabledOverride: Boolean? = null
    var gridColorOverride: Int? = null
    var gridLineStyleOverride: MplLineStyle? = null
    var legendEnabled: Boolean = false
    var xlimOverride: Pair<Double, Double>? = null
    var ylimOverride: Pair<Double, Double>? = null
    var customXTicks: List<Double>? = null
    var customXTickLabels: List<String>? = null
    var customYTicks: List<Double>? = null
    var customYTickLabels: List<String>? = null
    var categoricalXLabels: List<String>? = null
    var categoricalYLabels: List<String>? = null
    var colorCursor: Int = 0
    val series = mutableListOf<MplSeries>()

    fun nextAutoColor(): Int = TAB10_PALETTE[(colorCursor++) % TAB10_PALETTE.size]

    fun clear() {
        title = ""
        xlabel = ""
        ylabel = ""
        gridEnabledOverride = null
        gridColorOverride = null
        gridLineStyleOverride = null
        legendEnabled = false
        xlimOverride = null
        ylimOverride = null
        customXTicks = null
        customXTickLabels = null
        customYTicks = null
        customYTickLabels = null
        categoricalXLabels = null
        categoricalYLabels = null
        colorCursor = 0
        series.clear()
    }
}

private class MplFigureState(
    val number: Int,
    var widthPx: Int = 800,
    var heightPx: Int = 600
) {
    var suptitle: String = ""
    var tightLayoutRequested: Boolean = false
    var nRows: Int = 1
    var nCols: Int = 1
    val axesList = mutableListOf(MplAxesState())
    var activeAxesIndex: Int = 0

    fun currentAxes(): MplAxesState {
        if (axesList.isEmpty()) axesList.add(MplAxesState())
        return axesList[activeAxesIndex.coerceIn(0, axesList.lastIndex)]
    }

    fun resetGrid(rows: Int, cols: Int) {
        nRows = rows.coerceIn(1, 6)
        nCols = cols.coerceIn(1, 6)
        axesList.clear()
        repeat(nRows * nCols) { axesList.add(MplAxesState()) }
        activeAxesIndex = 0
    }

    fun ensureGrid(rows: Int, cols: Int, index1Based: Int): MplAxesState {
        val r = rows.coerceIn(1, 6)
        val c = cols.coerceIn(1, 6)
        if (r != nRows || c != nCols || axesList.size != r * c) {
            resetGrid(r, c)
        }
        activeAxesIndex = (index1Based - 1).coerceIn(0, axesList.lastIndex)
        return axesList[activeAxesIndex]
    }

    fun renderSurface(theme: MplRenderTheme = MplRenderTheme()): PySurfaceData {
        val surf = PySurfaceData(widthPx.coerceIn(240, 2048), heightPx.coerceIn(180, 2048), theme.figureBgArgb)
        val useTight = theme.autolayout || tightLayoutRequested
        val topTitleSpace = if (suptitle.isNotBlank()) (if (useTight) 46f else 44f) else (if (useTight) 16f else 12f)
        val outerPadX = if (useTight) 10f else 0f
        val outerPadBottom = if (useTight) 8f else 0f
        if (suptitle.isNotBlank()) {
            val sz = 22f
            val estW = suptitle.length * sz * 0.56f
            val tx = ((widthPx - estW) / 2f).coerceIn(8f, (widthPx - 40f).coerceAtLeast(8f))
            surf.ops.add(PyDrawOp.Text(tx, 10f, suptitle, sz, theme.textColorArgb, bold = true))
        }

        val cellW = (widthPx.toFloat() - outerPadX * 2f) / nCols
        val cellH = (heightPx.toFloat() - topTitleSpace - outerPadBottom) / nRows
        for (idx in axesList.indices) {
            val r = idx / nCols
            val c = idx % nCols
            val cellLeft = outerPadX + c * cellW
            val cellTop = topTitleSpace + r * cellH
            renderAxesIntoCell(surf, axesList[idx], cellLeft, cellTop, cellW, cellH, theme)
        }
        return surf
    }
}

private fun defaultRcParamsMap(): LinkedHashMap<Any?, Any?> = linkedMapOf(
    "figure.autolayout" to false,
    "figure.facecolor" to "white",
    "axes.facecolor" to "white",
    "axes.edgecolor" to "#282c34",
    "axes.labelcolor" to "#282c34",
    "text.color" to "#111827",
    "axes.grid" to false,
    "grid.color" to "#dae0e8",
    "grid.linestyle" to "-",
    "lines.linewidth" to 2.5,
    "font.size" to 12.0
)

private fun applyMplStylePreset(styleName: String, rcParams: MutableMap<Any?, Any?>) {
    when (styleName.trim().lowercase(Locale.US)) {
        "default", "classic", "_mpl-gallery" -> {
            rcParams["figure.facecolor"] = "white"
            rcParams["axes.facecolor"] = "white"
            rcParams["axes.edgecolor"] = "#282c34"
            rcParams["axes.labelcolor"] = "#282c34"
            rcParams["text.color"] = "#111827"
            rcParams["axes.grid"] = false
            rcParams["grid.color"] = "#dae0e8"
            rcParams["grid.linestyle"] = "-"
            if (styleName.trim().equals("_mpl-gallery", ignoreCase = true)) {
                rcParams["lines.linewidth"] = 2.0
            }
        }
        "ggplot" -> {
            rcParams["figure.facecolor"] = "white"
            rcParams["axes.facecolor"] = "#ebebeb"
            rcParams["axes.edgecolor"] = "#cccccc"
            rcParams["axes.labelcolor"] = "#333333"
            rcParams["text.color"] = "#1f2937"
            rcParams["axes.grid"] = true
            rcParams["grid.color"] = "white"
            rcParams["grid.linestyle"] = "-"
        }
        "bmh" -> {
            rcParams["figure.facecolor"] = "white"
            rcParams["axes.facecolor"] = "#eeeeee"
            rcParams["axes.edgecolor"] = "#bcbcbc"
            rcParams["axes.labelcolor"] = "#282c34"
            rcParams["text.color"] = "#111827"
            rcParams["axes.grid"] = true
            rcParams["grid.color"] = "#bcbcbc"
            rcParams["grid.linestyle"] = "--"
        }
        "dark_background" -> {
            rcParams["figure.facecolor"] = "#0f172a"
            rcParams["axes.facecolor"] = "#1e293b"
            rcParams["axes.edgecolor"] = "#cbd5e1"
            rcParams["axes.labelcolor"] = "#f8fafc"
            rcParams["text.color"] = "#f8fafc"
            rcParams["axes.grid"] = false
            rcParams["grid.color"] = "#334155"
            rcParams["grid.linestyle"] = "-"
        }
        "seaborn-v0_8", "seaborn", "seaborn-v0_8-darkgrid", "seaborn-darkgrid" -> {
            rcParams["figure.facecolor"] = "white"
            rcParams["axes.facecolor"] = "#eaeaf2"
            rcParams["axes.edgecolor"] = "#cbd5e1"
            rcParams["axes.labelcolor"] = "#282c34"
            rcParams["text.color"] = "#111827"
            rcParams["axes.grid"] = true
            rcParams["grid.color"] = "white"
            rcParams["grid.linestyle"] = "-"
        }
        "seaborn-v0_8-whitegrid", "seaborn-whitegrid" -> {
            rcParams["figure.facecolor"] = "white"
            rcParams["axes.facecolor"] = "white"
            rcParams["axes.edgecolor"] = "#cbd5e1"
            rcParams["axes.labelcolor"] = "#282c34"
            rcParams["text.color"] = "#111827"
            rcParams["axes.grid"] = true
            rcParams["grid.color"] = "#e2e8f0"
            rcParams["grid.linestyle"] = "-"
        }
        "fivethirtyeight" -> {
            rcParams["figure.facecolor"] = "#f0f0f0"
            rcParams["axes.facecolor"] = "#f0f0f0"
            rcParams["axes.edgecolor"] = "#cbcbcb"
            rcParams["axes.labelcolor"] = "#333333"
            rcParams["text.color"] = "#111827"
            rcParams["axes.grid"] = true
            rcParams["grid.color"] = "#cbcbcb"
            rcParams["grid.linestyle"] = "-"
            rcParams["lines.linewidth"] = 3.0
        }
    }
}

private fun themeFromRcParams(rcParams: Map<Any?, Any?>): MplRenderTheme {
    return MplRenderTheme(
        figureBgArgb = parseMplColor(rcParams["figure.facecolor"] ?: "white"),
        axesBgArgb = parseMplColor(rcParams["axes.facecolor"] ?: "white"),
        spineColorArgb = parseMplColor(rcParams["axes.edgecolor"] ?: "#282c34"),
        textColorArgb = parseMplColor(rcParams["text.color"] ?: "#111827"),
        defaultGridEnabled = PythonStdlib.isTruthy(rcParams["axes.grid"]),
        gridColorArgb = parseMplColor(rcParams["grid.color"] ?: "#dae0e8"),
        gridLineStyle = parseLineStyle(rcParams["grid.linestyle"] ?: "-"),
        autolayout = PythonStdlib.isTruthy(rcParams["figure.autolayout"]),
        defaultLineWidth = PythonStdlib.toDouble(rcParams["lines.linewidth"] ?: 2.5).toFloat().coerceIn(0.8f, 10f)
    )
}

internal fun PygameSession.buildMatplotlibModule(
    workspaceDir: File?,
    interp: PythonInterpreter? = null
): PyModule {
    val session = this
    var figureCounter = 1
    var currentFigure = MplFigureState(figureCounter)
    val figures = linkedMapOf(1 to currentFigure)
    val rcParams = defaultRcParamsMap()

    val styleMod = PyModule("matplotlib.style", linkedMapOf(
        "available" to mutableListOf(
            "_mpl-gallery",
            "default",
            "classic",
            "ggplot",
            "bmh",
            "dark_background",
            "seaborn-v0_8",
            "seaborn-v0_8-whitegrid",
            "seaborn-v0_8-darkgrid",
            "fivethirtyeight"
        ),
        "use" to PyBuiltin("use") { args, _ ->
            val arg = args.firstOrNull()
            when (arg) {
                is Iterable<*> -> arg.forEach { entry ->
                    if (entry != null) applyMplStylePreset(entry.toString(), rcParams)
                }
                else -> if (arg != null) applyMplStylePreset(arg.toString(), rcParams)
            }
            null
        }
    ))

    val axesCls = PyClass("Axes", emptyList(), linkedMapOf())
    val figureCls = PyClass("Figure", emptyList(), linkedMapOf())

    fun newFigure(wPx: Int = 800, hPx: Int = 600): MplFigureState {
        val id = if (figures.isEmpty()) 1 else (figures.keys.max() + 1)
        val fig = MplFigureState(id, wPx, hPx)
        figures[id] = fig
        currentFigure = fig
        return fig
    }

    fun parseSizeFromKwargs(kwargs: Map<String, Any?>, defW: Int = 800, defH: Int = 600): Pair<Int, Int> {
        val dpi = kwargs["dpi"]?.let { PythonStdlib.toDouble(it) }?.takeIf { it > 10.0 } ?: 100.0
        val figsize = kwargs["figsize"] as? List<*>
        return if (figsize != null && figsize.size >= 2) {
            val fw = PythonStdlib.toDouble(figsize[0]).coerceIn(1.5, 20.0)
            val fh = PythonStdlib.toDouble(figsize[1]).coerceIn(1.5, 20.0)
            (fw * dpi).roundToInt().coerceIn(240, 2048) to (fh * dpi).roundToInt().coerceIn(180, 2048)
        } else {
            defW to defH
        }
    }

    fun wrapAxes(ax: MplAxesState): PyInstance {
        return PyInstance(axesCls, linkedMapOf(
            "plot" to PyBuiltin("plot") { args, kwargs -> applyPlotCall(ax, args, kwargs); mutableListOf<Any?>() },
            "scatter" to PyBuiltin("scatter") { args, kwargs -> applyScatterCall(ax, args, kwargs); null },
            "bar" to PyBuiltin("bar") { args, kwargs -> applyBarCall(ax, args, kwargs, horizontal = false); null },
            "barh" to PyBuiltin("barh") { args, kwargs -> applyBarCall(ax, args, kwargs, horizontal = true); null },
            "hist" to PyBuiltin("hist") { args, kwargs -> applyHistCall(ax, args, kwargs); null },
            "pie" to PyBuiltin("pie") { args, kwargs -> applyPieCall(ax, args, kwargs); null },
            "axhline" to PyBuiltin("axhline") { args, kwargs -> applyAxLineCall(ax, args, kwargs, horizontal = true); null },
            "axvline" to PyBuiltin("axvline") { args, kwargs -> applyAxLineCall(ax, args, kwargs, horizontal = false); null },
            "fill_between" to PyBuiltin("fill_between") { args, kwargs -> applyFillBetweenCall(ax, args, kwargs); null },
            "text" to PyBuiltin("text") { args, kwargs -> applyTextCall(ax, args, kwargs); null },
            "set_title" to PyBuiltin("set_title") { args, _ -> ax.title = args.firstOrNull()?.toString() ?: ""; null },
            "set_xlabel" to PyBuiltin("set_xlabel") { args, _ -> ax.xlabel = args.firstOrNull()?.toString() ?: ""; null },
            "set_ylabel" to PyBuiltin("set_ylabel") { args, _ -> ax.ylabel = args.firstOrNull()?.toString() ?: ""; null },
            "set_xlim" to PyBuiltin("set_xlim") { args, kwargs -> ax.xlimOverride = parseLimPair(args, kwargs, "left", "right"); null },
            "set_ylim" to PyBuiltin("set_ylim") { args, kwargs -> ax.ylimOverride = parseLimPair(args, kwargs, "bottom", "top"); null },
            "set_xticks" to PyBuiltin("set_xticks") { args, _ ->
                args.firstOrNull()?.let { arg ->
                    val vals = toDoubleList(arg)
                    ax.customXTicks = vals
                }
                args.getOrNull(1)?.let { lbls -> ax.customXTickLabels = toStringList(lbls) }
                null
            },
            "set_yticks" to PyBuiltin("set_yticks") { args, _ ->
                args.firstOrNull()?.let { arg -> ax.customYTicks = toDoubleList(arg) }
                args.getOrNull(1)?.let { lbls -> ax.customYTickLabels = toStringList(lbls) }
                null
            },
            "set_xticklabels" to PyBuiltin("set_xticklabels") { args, _ ->
                args.firstOrNull()?.let { ax.customXTickLabels = toStringList(it) }; null
            },
            "set_yticklabels" to PyBuiltin("set_yticklabels") { args, _ ->
                args.firstOrNull()?.let { ax.customYTickLabels = toStringList(it) }; null
            },
            "grid" to PyBuiltin("grid") { args, kwargs -> applyGridCall(ax, args, kwargs); null },
            "legend" to PyBuiltin("legend") { _, _ -> ax.legendEnabled = true; null },
            "clear" to PyBuiltin("clear") { _, _ -> ax.clear(); null },
            "cla" to PyBuiltin("cla") { _, _ -> ax.clear(); null }
        ))
    }

    fun wrapFigure(fig: MplFigureState): PyInstance {
        return PyInstance(figureCls, linkedMapOf(
            "suptitle" to PyBuiltin("suptitle") { args, _ -> fig.suptitle = args.firstOrNull()?.toString() ?: ""; null },
            "add_subplot" to PyBuiltin("add_subplot") { args, _ ->
                val (r, c, idx) = parseSubplotSpec(args)
                wrapAxes(fig.ensureGrid(r, c, idx))
            },
            "tight_layout" to PyBuiltin("tight_layout") { _, _ -> fig.tightLayoutRequested = true; null },
            "subplots_adjust" to PyBuiltin("subplots_adjust") { _, _ -> null },
            "clf" to PyBuiltin("clf") { _, _ -> fig.resetGrid(1, 1); null },
            "savefig" to PyBuiltin("savefig") { args, _ ->
                val rawPath = args.firstOrNull()?.toString() ?: "figure.png"
                val outFile = resolveWorkspaceFile(workspaceDir, rawPath, interp?.sandboxedExtensionMode == true)
                fig.renderSurface(themeFromRcParams(rcParams)).saveToFile(outFile)
                null
            },
            "show" to PyBuiltin("show") { _, _ ->
                val title = fig.suptitle.ifBlank { fig.axesList.firstOrNull()?.title?.ifBlank { "Figure ${fig.number}" } ?: "Figure ${fig.number}" }
                session.showStaticSurface(fig.renderSurface(themeFromRcParams(rcParams)), title)
                null
            }
        ))
    }

    val pyplotMod = PyModule("matplotlib.pyplot", linkedMapOf(
        "figure" to PyBuiltin("figure") { _, kwargs ->
            val (w, h) = parseSizeFromKwargs(kwargs)
            wrapFigure(newFigure(w, h))
        },
        "subplots" to PyBuiltin("subplots") { args, kwargs ->
            val nrows = (kwargs["nrows"] ?: args.getOrNull(0))?.let { PythonStdlib.toLong(it).toInt() } ?: 1
            val ncols = (kwargs["ncols"] ?: args.getOrNull(1))?.let { PythonStdlib.toLong(it).toInt() } ?: 1
            val (w, h) = parseSizeFromKwargs(kwargs)
            val fig = newFigure(w, h)
            fig.resetGrid(nrows, ncols)
            val figObj = wrapFigure(fig)
            val axesObj: Any? = when {
                fig.nRows == 1 && fig.nCols == 1 -> wrapAxes(fig.axesList[0])
                fig.nRows == 1 || fig.nCols == 1 -> fig.axesList.map { wrapAxes(it) }.toMutableList()
                else -> (0 until fig.nRows).map { r ->
                    (0 until fig.nCols).map { c -> wrapAxes(fig.axesList[r * fig.nCols + c]) }.toMutableList<Any?>()
                }.toMutableList<Any?>()
            }
            PyTuple(listOf(figObj, axesObj))
        },
        "subplot" to PyBuiltin("subplot") { args, _ ->
            val (r, c, idx) = parseSubplotSpec(args)
            wrapAxes(currentFigure.ensureGrid(r, c, idx))
        },
        "gcf" to PyBuiltin("gcf") { _, _ -> wrapFigure(currentFigure) },
        "gca" to PyBuiltin("gca") { _, _ -> wrapAxes(currentFigure.currentAxes()) },
        "plot" to PyBuiltin("plot") { args, kwargs -> applyPlotCall(currentFigure.currentAxes(), args, kwargs); mutableListOf<Any?>() },
        "scatter" to PyBuiltin("scatter") { args, kwargs -> applyScatterCall(currentFigure.currentAxes(), args, kwargs); null },
        "bar" to PyBuiltin("bar") { args, kwargs -> applyBarCall(currentFigure.currentAxes(), args, kwargs, horizontal = false); null },
        "barh" to PyBuiltin("barh") { args, kwargs -> applyBarCall(currentFigure.currentAxes(), args, kwargs, horizontal = true); null },
        "hist" to PyBuiltin("hist") { args, kwargs -> applyHistCall(currentFigure.currentAxes(), args, kwargs); null },
        "pie" to PyBuiltin("pie") { args, kwargs -> applyPieCall(currentFigure.currentAxes(), args, kwargs); null },
        "axhline" to PyBuiltin("axhline") { args, kwargs -> applyAxLineCall(currentFigure.currentAxes(), args, kwargs, horizontal = true); null },
        "axvline" to PyBuiltin("axvline") { args, kwargs -> applyAxLineCall(currentFigure.currentAxes(), args, kwargs, horizontal = false); null },
        "fill_between" to PyBuiltin("fill_between") { args, kwargs -> applyFillBetweenCall(currentFigure.currentAxes(), args, kwargs); null },
        "text" to PyBuiltin("text") { args, kwargs -> applyTextCall(currentFigure.currentAxes(), args, kwargs); null },
        "title" to PyBuiltin("title") { args, _ -> currentFigure.currentAxes().title = args.firstOrNull()?.toString() ?: ""; null },
        "suptitle" to PyBuiltin("suptitle") { args, _ -> currentFigure.suptitle = args.firstOrNull()?.toString() ?: ""; null },
        "xlabel" to PyBuiltin("xlabel") { args, _ -> currentFigure.currentAxes().xlabel = args.firstOrNull()?.toString() ?: ""; null },
        "ylabel" to PyBuiltin("ylabel") { args, _ -> currentFigure.currentAxes().ylabel = args.firstOrNull()?.toString() ?: ""; null },
        "xlim" to PyBuiltin("xlim") { args, kwargs ->
            currentFigure.currentAxes().xlimOverride = parseLimPair(args, kwargs, "left", "right")
            currentFigure.currentAxes().xlimOverride?.let { PyTuple(listOf(it.first, it.second)) }
        },
        "ylim" to PyBuiltin("ylim") { args, kwargs ->
            currentFigure.currentAxes().ylimOverride = parseLimPair(args, kwargs, "bottom", "top")
            currentFigure.currentAxes().ylimOverride?.let { PyTuple(listOf(it.first, it.second)) }
        },
        "xticks" to PyBuiltin("xticks") { args, _ ->
            val ax = currentFigure.currentAxes()
            args.firstOrNull()?.let { ax.customXTicks = toDoubleList(it) }
            args.getOrNull(1)?.let { ax.customXTickLabels = toStringList(it) }
            null
        },
        "yticks" to PyBuiltin("yticks") { args, _ ->
            val ax = currentFigure.currentAxes()
            args.firstOrNull()?.let { ax.customYTicks = toDoubleList(it) }
            args.getOrNull(1)?.let { ax.customYTickLabels = toStringList(it) }
            null
        },
        "grid" to PyBuiltin("grid") { args, kwargs -> applyGridCall(currentFigure.currentAxes(), args, kwargs); null },
        "legend" to PyBuiltin("legend") { _, _ -> currentFigure.currentAxes().legendEnabled = true; null },
        "tight_layout" to PyBuiltin("tight_layout") { _, _ -> currentFigure.tightLayoutRequested = true; null },
        "cla" to PyBuiltin("cla") { _, _ -> currentFigure.currentAxes().clear(); null },
        "clf" to PyBuiltin("clf") { _, _ -> currentFigure.resetGrid(1, 1); null },
        "close" to PyBuiltin("close") { args, _ ->
            val target = args.firstOrNull()
            if (target?.toString() == "all") {
                figures.clear()
                currentFigure = newFigure()
            } else {
                figures.remove(currentFigure.number)
                currentFigure = figures.values.lastOrNull() ?: newFigure()
            }
            if (session.keepWindowOpenAfterExit) {
                session.closeWindow()
            }
            null
        },
        "savefig" to PyBuiltin("savefig") { args, _ ->
            val rawPath = args.firstOrNull()?.toString() ?: "figure.png"
            val outFile = resolveWorkspaceFile(workspaceDir, rawPath, interp?.sandboxedExtensionMode == true)
            currentFigure.renderSurface(themeFromRcParams(rcParams)).saveToFile(outFile)
            null
        },
        "show" to PyBuiltin("show") { _, _ ->
            val fig = currentFigure
            val figTitle = fig.suptitle.ifBlank {
                fig.axesList.firstOrNull()?.title?.ifBlank { "Figure ${fig.number}" } ?: "Figure ${fig.number}"
            }
            session.showStaticSurface(fig.renderSurface(themeFromRcParams(rcParams)), figTitle)
            null
        },
        "style" to styleMod,
        "rcParams" to rcParams
    ))

    return PyModule("matplotlib", linkedMapOf(
        "__version__" to "3.8.0-pyslate",
        "pyplot" to pyplotMod,
        "style" to styleMod,
        "rcParams" to rcParams
    ))
}

private fun parseSubplotSpec(args: List<Any?>): Triple<Int, Int, Int> {
    if (args.size == 1) {
        val code = PythonStdlib.toLong(args[0]).toInt()
        if (code in 111..999) {
            return Triple(code / 100, (code / 10) % 10, code % 10)
        }
        return Triple(1, 1, 1)
    }
    val r = args.getOrNull(0)?.let { PythonStdlib.toLong(it).toInt() } ?: 1
    val c = args.getOrNull(1)?.let { PythonStdlib.toLong(it).toInt() } ?: 1
    val idx = args.getOrNull(2)?.let { PythonStdlib.toLong(it).toInt() } ?: 1
    return Triple(r, c, idx)
}

private fun toDoubleList(arg: Any?): List<Double> {
    return when (arg) {
        is Iterable<*> -> arg.map { PythonStdlib.toDouble(it) }
        is Number -> listOf(arg.toDouble())
        else -> emptyList()
    }
}

private fun toStringList(arg: Any?): List<String> {
    return when (arg) {
        is Iterable<*> -> arg.map { it?.toString() ?: "" }
        else -> emptyList()
    }
}

private fun parseLimPair(args: List<Any?>, kwargs: Map<String, Any?>, minKey: String, maxKey: String): Pair<Double, Double>? {
    if (args.size >= 2) {
        return PythonStdlib.toDouble(args[0]) to PythonStdlib.toDouble(args[1])
    }
    if (args.size == 1 && args[0] is List<*>) {
        val pair = args[0] as List<*>
        if (pair.size >= 2) return PythonStdlib.toDouble(pair[0]) to PythonStdlib.toDouble(pair[1])
    }
    val lo = kwargs[minKey]?.let { PythonStdlib.toDouble(it) }
    val hi = kwargs[maxKey]?.let { PythonStdlib.toDouble(it) }
    if (lo != null && hi != null) return lo to hi
    return null
}

private fun parseMplColor(arg: Any?, alphaOverride: Float? = null): Int {
    val base = when (arg) {
        is String -> when (arg.trim().lowercase(Locale.US)) {
            "b" -> Color.rgb(31, 119, 180)
            "g" -> Color.rgb(44, 160, 44)
            "r" -> Color.rgb(214, 39, 40)
            "c" -> Color.rgb(23, 190, 207)
            "m" -> Color.rgb(191, 0, 191)
            "y" -> Color.rgb(191, 191, 0)
            "k" -> Color.BLACK
            "w" -> Color.WHITE
            "tab:blue" -> TAB10_PALETTE[0]
            "tab:orange" -> TAB10_PALETTE[1]
            "tab:green" -> TAB10_PALETTE[2]
            "tab:red" -> TAB10_PALETTE[3]
            "tab:purple" -> TAB10_PALETTE[4]
            "tab:brown" -> TAB10_PALETTE[5]
            "tab:pink" -> TAB10_PALETTE[6]
            "tab:gray", "tab:grey" -> TAB10_PALETTE[7]
            "tab:olive" -> TAB10_PALETTE[8]
            "tab:cyan" -> TAB10_PALETTE[9]
            else -> parsePyColor(arg)
        }
        is List<*> -> {
            val vals = arg.mapNotNull { (it as? Number)?.toDouble() }
            if (vals.size >= 3 && vals.take(3).all { it <= 1.0 } && vals.any { it > 0.0 && it < 1.0 }) {
                val r = (vals[0] * 255.0).roundToInt().coerceIn(0, 255)
                val g = (vals[1] * 255.0).roundToInt().coerceIn(0, 255)
                val b = (vals[2] * 255.0).roundToInt().coerceIn(0, 255)
                val a = if (vals.size >= 4) (vals[3] * 255.0).roundToInt().coerceIn(0, 255) else 255
                Color.argb(a, r, g, b)
            } else {
                parsePyColor(arg)
            }
        }
        else -> parsePyColor(arg)
    }
    return if (alphaOverride != null) {
        val a = (alphaOverride.coerceIn(0f, 1f) * 255f).roundToInt()
        Color.argb(a, Color.red(base), Color.green(base), Color.blue(base))
    } else base
}

private data class ParsedFmtString(
    val colorArgb: Int?,
    val lineStyle: MplLineStyle?,
    val marker: MplMarker?
)

private fun parseFormatString(fmt: String): ParsedFmtString {
    var col: Int? = null
    var ls: MplLineStyle? = null
    var mk: MplMarker? = null
    var rest = fmt.trim()
    when {
        rest.contains("-.") -> { ls = MplLineStyle.DASHDOT; rest = rest.replace("-.", "") }
        rest.contains("--") -> { ls = MplLineStyle.DASHED; rest = rest.replace("--", "") }
        rest.contains(":") -> { ls = MplLineStyle.DOTTED; rest = rest.replace(":", "") }
        rest.contains("-") -> { ls = MplLineStyle.SOLID; rest = rest.replace("-", "") }
    }
    for (ch in rest) {
        when (ch) {
            'b', 'g', 'r', 'c', 'm', 'y', 'k', 'w' -> col = parseMplColor(ch.toString())
            'o' -> mk = MplMarker.CIRCLE
            's' -> mk = MplMarker.SQUARE
            '^', 'v' -> mk = MplMarker.TRIANGLE
            '*' -> mk = MplMarker.STAR
            '.' -> mk = MplMarker.DOT
            'x', '+' -> mk = MplMarker.CROSS
        }
    }
    if (mk != null && ls == null) ls = MplLineStyle.NONE
    return ParsedFmtString(col, ls, mk)
}

private fun parseLineStyle(raw: Any?): MplLineStyle = when (raw?.toString()?.trim()?.lowercase(Locale.US)) {
    "--", "dashed" -> MplLineStyle.DASHED
    ":", "dotted" -> MplLineStyle.DOTTED
    "-.", "dashdot" -> MplLineStyle.DASHDOT
    "none", "", " " -> MplLineStyle.NONE
    else -> MplLineStyle.SOLID
}

private fun parseMarker(raw: Any?): MplMarker = when (raw?.toString()?.trim()) {
    "o" -> MplMarker.CIRCLE
    "s" -> MplMarker.SQUARE
    "^", "v" -> MplMarker.TRIANGLE
    "*" -> MplMarker.STAR
    "." -> MplMarker.DOT
    "x", "+" -> MplMarker.CROSS
    else -> MplMarker.NONE
}

private fun applyPlotCall(ax: MplAxesState, args: List<Any?>, kwargs: Map<String, Any?>) {
    val alpha = kwargs["alpha"]?.let { PythonStdlib.toDouble(it).toFloat() }
    val explicitColor = (kwargs["color"] ?: kwargs["c"])?.let { parseMplColor(it, alpha) }
    val explicitLs = (kwargs["linestyle"] ?: kwargs["ls"])?.let { parseLineStyle(it) }
    val explicitLw = (kwargs["linewidth"] ?: kwargs["lw"])?.let { PythonStdlib.toDouble(it).toFloat() } ?: 2.5f
    val explicitMarker = kwargs["marker"]?.let { parseMarker(it) }
    val explicitMs = (kwargs["markersize"] ?: kwargs["ms"])?.let { PythonStdlib.toDouble(it).toFloat() } ?: 6f
    val label = kwargs["label"]?.toString()

    if (args.isEmpty()) return
    var i = 0
    while (i < args.size) {
        val first = args[i]
        val second = args.getOrNull(i + 1)
        val third = args.getOrNull(i + 2)
        val xs: List<Double>
        val ys: List<Double>
        var fmt: ParsedFmtString? = null
        when {
            second == null || second is String -> {
                ys = toDoubleList(first)
                xs = ys.indices.map { it.toDouble() }
                if (second is String) fmt = parseFormatString(second)
                i += if (second is String) 2 else 1
            }
            third is String -> {
                xs = toDoubleList(first)
                ys = toDoubleList(second)
                fmt = parseFormatString(third)
                i += 3
            }
            else -> {
                xs = toDoubleList(first)
                ys = toDoubleList(second)
                i += 2
            }
        }
        val baseCol = explicitColor ?: fmt?.colorArgb ?: ax.nextAutoColor()
        val finalCol = if (alpha != null && explicitColor == null) {
            Color.argb((alpha.coerceIn(0f, 1f) * 255f).roundToInt(), Color.red(baseCol), Color.green(baseCol), Color.blue(baseCol))
        } else baseCol
        val finalLs = explicitLs ?: fmt?.lineStyle ?: MplLineStyle.SOLID
        val finalMk = explicitMarker ?: fmt?.marker ?: MplMarker.NONE
        val count = min(xs.size, ys.size)
        if (count > 0) {
            ax.series.add(
                MplSeries.LineSeries(
                    xs = xs.take(count),
                    ys = ys.take(count),
                    colorArgb = finalCol,
                    lineStyle = finalLs,
                    lineWidth = explicitLw,
                    marker = finalMk,
                    markerSize = explicitMs,
                    label = if (i >= args.size) label else null
                )
            )
        }
    }
}

private fun applyScatterCall(ax: MplAxesState, args: List<Any?>, kwargs: Map<String, Any?>) {
    val xs = toDoubleList(args.getOrNull(0))
    val ys = toDoubleList(args.getOrNull(1))
    val n = min(xs.size, ys.size)
    if (n == 0) return

    val alpha = kwargs["alpha"]?.let { PythonStdlib.toDouble(it).toFloat() }
    val sizeArg = kwargs["s"]
    val radii: List<Float> = when (sizeArg) {
        is Iterable<*> -> {
            val sList = sizeArg.map { PythonStdlib.toDouble(it) }
            List(n) { idx -> (sqrt(sList.getOrElse(idx) { 36.0 }.coerceAtLeast(1.0)) * 0.85).toFloat().coerceIn(2.5f, 20f) }
        }
        is Number -> {
            val r = (sqrt(sizeArg.toDouble().coerceAtLeast(1.0)) * 0.85).toFloat().coerceIn(2.5f, 20f)
            List(n) { r }
        }
        else -> List(n) { 5.5f }
    }

    val colorArg = kwargs["c"] ?: kwargs["color"]
    val colors: List<Int> = when {
        colorArg is Iterable<*> -> {
            val items = colorArg.toList()
            if (items.isNotEmpty() && items.all { it is Number }) {
                val nums = items.map { PythonStdlib.toDouble(it) }
                val lo = nums.min()
                val hi = nums.max()
                val span = (hi - lo).takeIf { it > 0.0 } ?: 1.0
                List(n) { idx ->
                    val t = ((nums.getOrElse(idx) { lo } - lo) / span).coerceIn(0.0, 1.0)
                    val a = ((alpha ?: 1f) * 255f).roundToInt().coerceIn(0, 255)
                    val r = (68 + t * (253 - 68)).roundToInt()
                    val g = (1 + t * (231 - 1)).roundToInt()
                    val b = (84 + (1.0 - t) * 140).roundToInt().coerceIn(0, 255)
                    Color.argb(a, r, g, b)
                }
            } else {
                List(n) { idx -> parseMplColor(items.getOrElse(idx) { "C0" }, alpha) }
            }
        }
        colorArg != null -> {
            val col = parseMplColor(colorArg, alpha)
            List(n) { col }
        }
        else -> {
            val base = ax.nextAutoColor()
            val col = if (alpha != null) Color.argb((alpha.coerceIn(0f, 1f) * 255f).roundToInt(), Color.red(base), Color.green(base), Color.blue(base)) else base
            List(n) { col }
        }
    }

    ax.series.add(MplSeries.ScatterSeries(xs.take(n), ys.take(n), colors, radii, kwargs["label"]?.toString()))
}

private fun applyBarCall(ax: MplAxesState, args: List<Any?>, kwargs: Map<String, Any?>, horizontal: Boolean) {
    val rawPos = (args.getOrNull(0) as? Iterable<*>)?.toList() ?: return
    val vals = toDoubleList(args.getOrNull(1))
    val n = min(rawPos.size, vals.size)
    if (n == 0) return

    val positions: List<Double>
    if (rawPos.any { it is String }) {
        val labels = rawPos.take(n).map { it?.toString() ?: "" }
        if (horizontal) ax.categoricalYLabels = labels else ax.categoricalXLabels = labels
        positions = (0 until n).map { it.toDouble() }
    } else {
        positions = rawPos.take(n).map { PythonStdlib.toDouble(it) }
    }
    val width = (kwargs[if (horizontal) "height" else "width"] ?: args.getOrNull(2))?.let { PythonStdlib.toDouble(it) } ?: 0.72
    val alpha = kwargs["alpha"]?.let { PythonStdlib.toDouble(it).toFloat() }
    val col = (kwargs["color"] ?: kwargs["c"])?.let { parseMplColor(it, alpha) } ?: ax.nextAutoColor().let {
        if (alpha != null) Color.argb((alpha.coerceIn(0f, 1f) * 255f).roundToInt(), Color.red(it), Color.green(it), Color.blue(it)) else it
    }
    ax.series.add(
        MplSeries.BarSeries(
            positions = positions,
            heights = vals.take(n),
            barWidth = width.coerceIn(0.05, 100.0),
            colorArgb = col,
            horizontal = horizontal,
            label = kwargs["label"]?.toString()
        )
    )
}

private fun applyHistCall(ax: MplAxesState, args: List<Any?>, kwargs: Map<String, Any?>) {
    val data = toDoubleList(args.firstOrNull()).filter { !it.isNaN() && !it.isInfinite() }
    if (data.isEmpty()) return
    val bins = (kwargs["bins"] ?: args.getOrNull(1))?.let { PythonStdlib.toLong(it).toInt() }?.coerceIn(1, 200) ?: 10
    val lo = data.min()
    val hi = data.max()
    val span = if (hi > lo) hi - lo else 1.0
    val step = span / bins
    val counts = DoubleArray(bins)
    for (v in data) {
        val b = ((v - lo) / step).toInt().coerceIn(0, bins - 1)
        counts[b] += 1.0
    }
    val density = PythonStdlib.isTruthy(kwargs["density"])
    if (density && data.isNotEmpty()) {
        for (i in counts.indices) counts[i] /= (data.size * step)
    }
    val centers = (0 until bins).map { i -> lo + (i + 0.5) * step }
    val alpha = kwargs["alpha"]?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0.85f
    val col = (kwargs["color"] ?: kwargs["c"])?.let { parseMplColor(it, alpha) } ?: ax.nextAutoColor().let {
        Color.argb((alpha.coerceIn(0f, 1f) * 255f).roundToInt(), Color.red(it), Color.green(it), Color.blue(it))
    }
    ax.series.add(
        MplSeries.BarSeries(
            positions = centers,
            heights = counts.toList(),
            barWidth = step * 0.94,
            colorArgb = col,
            horizontal = false,
            label = kwargs["label"]?.toString()
        )
    )
}

private fun applyPieCall(ax: MplAxesState, args: List<Any?>, kwargs: Map<String, Any?>) {
    val vals = toDoubleList(args.firstOrNull()).map { it.coerceAtLeast(0.0) }
    if (vals.isEmpty() || vals.sum() <= 0.0) return
    val labels = (kwargs["labels"] as? Iterable<*>)?.map { it?.toString() ?: "" } ?: List(vals.size) { "" }
    val colors = (kwargs["colors"] as? Iterable<*>)?.map { parseMplColor(it) }
        ?: vals.indices.map { idx -> TAB10_PALETTE[idx % TAB10_PALETTE.size] }
    val autopct = kwargs["autopct"]?.toString()
    val startDeg = kwargs["startangle"]?.let { PythonStdlib.toDouble(it) } ?: 0.0
    val explode = (kwargs["explode"] as? Iterable<*>)?.map { PythonStdlib.toDouble(it) } ?: List(vals.size) { 0.0 }
    ax.series.add(MplSeries.PieSeries(vals, labels, colors, autopct, startDeg, explode))
}

private fun applyAxLineCall(ax: MplAxesState, args: List<Any?>, kwargs: Map<String, Any?>, horizontal: Boolean) {
    val coord = args.firstOrNull()?.let { PythonStdlib.toDouble(it) }
        ?: kwargs[if (horizontal) "y" else "x"]?.let { PythonStdlib.toDouble(it) }
        ?: 0.0
    val col = (kwargs["color"] ?: kwargs["c"])?.let { parseMplColor(it) } ?: TAB10_PALETTE[0]
    val ls = parseLineStyle(kwargs["linestyle"] ?: kwargs["ls"] ?: "-")
    val lw = (kwargs["linewidth"] ?: kwargs["lw"])?.let { PythonStdlib.toDouble(it).toFloat() } ?: 1.8f
    ax.series.add(MplSeries.AxLineSeries(horizontal, coord, col, ls, lw, kwargs["label"]?.toString()))
}

private fun applyFillBetweenCall(ax: MplAxesState, args: List<Any?>, kwargs: Map<String, Any?>) {
    val xs = toDoubleList(args.getOrNull(0))
    val y1s = toDoubleList(args.getOrNull(1))
    val n = min(xs.size, y1s.size)
    if (n < 2) return
    val y2Arg = args.getOrNull(2) ?: kwargs["y2"]
    val y2s = when (y2Arg) {
        is Iterable<*> -> toDoubleList(y2Arg).take(n)
        is Number -> List(n) { y2Arg.toDouble() }
        else -> List(n) { 0.0 }
    }
    val alpha = kwargs["alpha"]?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0.28f
    val col = (kwargs["color"] ?: kwargs["c"])?.let { parseMplColor(it, alpha) } ?: ax.nextAutoColor().let {
        Color.argb((alpha.coerceIn(0f, 1f) * 255f).roundToInt(), Color.red(it), Color.green(it), Color.blue(it))
    }
    ax.series.add(MplSeries.FillBetweenSeries(xs.take(n), y1s.take(n), y2s, col, kwargs["label"]?.toString()))
}

private fun applyTextCall(ax: MplAxesState, args: List<Any?>, kwargs: Map<String, Any?>) {
    if (args.size < 3) return
    val x = PythonStdlib.toDouble(args[0])
    val y = PythonStdlib.toDouble(args[1])
    val s = args[2]?.toString() ?: ""
    val col = (kwargs["color"] ?: kwargs["c"])?.let { parseMplColor(it) } ?: Color.rgb(20, 24, 31)
    val fs = (kwargs["fontsize"] ?: kwargs["size"])?.let { PythonStdlib.toDouble(it).toFloat() } ?: 14f
    ax.series.add(MplSeries.TextAnnotation(x, y, s, col, fs.coerceIn(10f, 36f)))
}

private fun applyGridCall(ax: MplAxesState, args: List<Any?>, kwargs: Map<String, Any?>) {
    val vis = args.firstOrNull() ?: kwargs["visible"]
    ax.gridEnabledOverride = if (vis == null) true else PythonStdlib.isTruthy(vis)
    kwargs["color"]?.let { ax.gridColorOverride = parseMplColor(it) }
    kwargs["linestyle"]?.let { ax.gridLineStyleOverride = parseLineStyle(it) }
}

private fun renderAxesIntoCell(
    surf: PySurfaceData,
    ax: MplAxesState,
    cellLeft: Float,
    cellTop: Float,
    cellWidth: Float,
    cellHeight: Float,
    theme: MplRenderTheme
) {
    val pieSeries = ax.series.filterIsInstance<MplSeries.PieSeries>().lastOrNull()
    if (pieSeries != null && ax.series.size == ax.series.count { it is MplSeries.PieSeries }) {
        renderPieCell(surf, ax, pieSeries, cellLeft, cellTop, cellWidth, cellHeight)
        return
    }

    val titleSize = 18f
    val labelSize = 15f
    val tickSize = 13f

    val marginLeft = if (ax.ylabel.isNotBlank()) 86f else 62f
    val marginRight = 24f
    val marginTop = if (ax.title.isNotBlank()) 40f else 18f
    val marginBottom = if (ax.xlabel.isNotBlank()) 62f else 42f

    val plotLeft = cellLeft + marginLeft
    val plotTop = cellTop + marginTop
    val plotWidth = (cellWidth - marginLeft - marginRight).coerceAtLeast(60f)
    val plotHeight = (cellHeight - marginTop - marginBottom).coerceAtLeast(50f)
    val plotRight = plotLeft + plotWidth
    val plotBottom = plotTop + plotHeight

    if (theme.axesBgArgb != theme.figureBgArgb) {
        surf.ops.add(PyDrawOp.FillRect(plotLeft, plotTop, plotWidth, plotHeight, theme.axesBgArgb, strokeWidth = 0f))
    }

    // Compute data bounds
    var minX = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY
    var minY = Double.POSITIVE_INFINITY
    var maxY = Double.NEGATIVE_INFINITY

    fun includeX(x: Double) {
        if (!x.isNaN() && !x.isInfinite()) {
            if (x < minX) minX = x
            if (x > maxX) maxX = x
        }
    }

    fun includeY(y: Double) {
        if (!y.isNaN() && !y.isInfinite()) {
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
    }

    for (s in ax.series) {
        when (s) {
            is MplSeries.LineSeries -> { s.xs.forEach(::includeX); s.ys.forEach(::includeY) }
            is MplSeries.ScatterSeries -> { s.xs.forEach(::includeX); s.ys.forEach(::includeY) }
            is MplSeries.BarSeries -> {
                if (s.horizontal) {
                    includeX(0.0)
                    s.heights.forEach(::includeX)
                    s.positions.forEach { p -> includeY(p - s.barWidth * 0.6); includeY(p + s.barWidth * 0.6) }
                } else {
                    includeY(0.0)
                    s.heights.forEach(::includeY)
                    s.positions.forEach { p -> includeX(p - s.barWidth * 0.6); includeX(p + s.barWidth * 0.6) }
                }
            }
            is MplSeries.FillBetweenSeries -> {
                s.xs.forEach(::includeX); s.y1s.forEach(::includeY); s.y2s.forEach(::includeY)
            }
            is MplSeries.AxLineSeries -> {
                if (s.isHorizontal) includeY(s.coord) else includeX(s.coord)
            }
            is MplSeries.TextAnnotation -> { includeX(s.x); includeY(s.y) }
            is MplSeries.PieSeries -> Unit
        }
    }

    if (minX.isInfinite() || maxX.isInfinite()) { minX = 0.0; maxX = 1.0 }
    if (minY.isInfinite() || maxY.isInfinite()) { minY = 0.0; maxY = 1.0 }

    if (ax.xlimOverride != null) {
        minX = ax.xlimOverride!!.first
        maxX = ax.xlimOverride!!.second
    } else {
        if (abs(maxX - minX) < 1e-12) { minX -= 1.0; maxX += 1.0 }
        else {
            val pad = (maxX - minX) * 0.04
            minX -= pad; maxX += pad
        }
    }
    if (ax.ylimOverride != null) {
        minY = ax.ylimOverride!!.first
        maxY = ax.ylimOverride!!.second
    } else {
        if (abs(maxY - minY) < 1e-12) { minY -= 1.0; maxY += 1.0 }
        else {
            val pad = (maxY - minY) * 0.05
            if (minY != 0.0) minY -= pad else minY = 0.0
            maxY += pad
        }
    }

    fun toPxX(x: Double): Float = (plotLeft + ((x - minX) / (maxX - minX)) * plotWidth).toFloat()
    fun toPxY(y: Double): Float = (plotBottom - ((y - minY) / (maxY - minY)) * plotHeight).toFloat()

    // Ticks
    val xTicks = ax.customXTicks ?: if (ax.categoricalXLabels != null) {
        ax.categoricalXLabels!!.indices.map { it.toDouble() }
    } else {
        computeNiceTicks(minX, maxX, 6)
    }
    val yTicks = ax.customYTicks ?: if (ax.categoricalYLabels != null) {
        ax.categoricalYLabels!!.indices.map { it.toDouble() }
    } else {
        computeNiceTicks(minY, maxY, 6)
    }

    // Gridlines
    val showGrid = ax.gridEnabledOverride ?: theme.defaultGridEnabled
    if (showGrid) {
        val gColor = ax.gridColorOverride ?: theme.gridColorArgb
        val gStyle = ax.gridLineStyleOverride ?: theme.gridLineStyle
        for (xt in xTicks) {
            val px = toPxX(xt)
            if (px in plotLeft..plotRight) {
                addStyledLine(surf, px, plotTop, px, plotBottom, gColor, gStyle, 1.1f)
            }
        }
        for (yt in yTicks) {
            val py = toPxY(yt)
            if (py in plotTop..plotBottom) {
                addStyledLine(surf, plotLeft, py, plotRight, py, gColor, gStyle, 1.1f)
            }
        }
    }

    // Series rendering
    for (s in ax.series) {
        when (s) {
            is MplSeries.FillBetweenSeries -> {
                val poly = mutableListOf<Pair<Float, Float>>()
                for (k in s.xs.indices) {
                    poly.add(toPxX(s.xs[k]).coerceIn(plotLeft, plotRight) to toPxY(s.y1s[k]).coerceIn(plotTop, plotBottom))
                }
                for (k in s.xs.indices.reversed()) {
                    poly.add(toPxX(s.xs[k]).coerceIn(plotLeft, plotRight) to toPxY(s.y2s[k]).coerceIn(plotTop, plotBottom))
                }
                if (poly.size >= 3) surf.ops.add(PyDrawOp.Polygon(poly, s.colorArgb, 0f))
            }
            is MplSeries.BarSeries -> {
                if (s.horizontal) {
                    val xZero = toPxX(0.0).coerceIn(plotLeft, plotRight)
                    for (k in s.positions.indices) {
                        val yCenter = toPxY(s.positions[k])
                        val yHalf = abs(toPxY(s.positions[k] + s.barWidth / 2.0) - yCenter).coerceAtLeast(2f)
                        val xVal = toPxX(s.heights[k]).coerceIn(plotLeft, plotRight)
                        val rx = min(xZero, xVal)
                        val rw = abs(xVal - xZero).coerceAtLeast(1f)
                        val ry = (yCenter - yHalf).coerceIn(plotTop, plotBottom)
                        val rh = (yHalf * 2f).coerceAtMost(plotBottom - ry)
                        surf.ops.add(PyDrawOp.FillRect(rx, ry, rw, rh, s.colorArgb, 0f))
                    }
                } else {
                    val yZero = toPxY(0.0).coerceIn(plotTop, plotBottom)
                    for (k in s.positions.indices) {
                        val xCenter = toPxX(s.positions[k])
                        val xHalf = abs(toPxX(s.positions[k] + s.barWidth / 2.0) - xCenter).coerceAtLeast(2f)
                        val yVal = toPxY(s.heights[k]).coerceIn(plotTop, plotBottom)
                        val ry = min(yZero, yVal)
                        val rh = abs(yVal - yZero).coerceAtLeast(1f)
                        val rx = (xCenter - xHalf).coerceIn(plotLeft, plotRight)
                        val rw = (xHalf * 2f).coerceAtMost(plotRight - rx)
                        surf.ops.add(PyDrawOp.FillRect(rx, ry, rw, rh, s.colorArgb, 0f))
                    }
                }
            }
            is MplSeries.AxLineSeries -> {
                if (s.isHorizontal) {
                    val py = toPxY(s.coord)
                    if (py in plotTop..plotBottom) addStyledLine(surf, plotLeft, py, plotRight, py, s.colorArgb, s.lineStyle, s.lineWidth)
                } else {
                    val px = toPxX(s.coord)
                    if (px in plotLeft..plotRight) addStyledLine(surf, px, plotTop, px, plotBottom, s.colorArgb, s.lineStyle, s.lineWidth)
                }
            }
            is MplSeries.LineSeries -> {
                val pts = s.xs.indices.mapNotNull { idx ->
                    val xv = s.xs[idx]; val yv = s.ys[idx]
                    if (xv.isNaN() || yv.isNaN()) null
                    else toPxX(xv).coerceIn(plotLeft, plotRight) to toPxY(yv).coerceIn(plotTop, plotBottom)
                }
                if (pts.size >= 2 && s.lineStyle != MplLineStyle.NONE) {
                    if (s.lineStyle == MplLineStyle.SOLID) {
                        surf.ops.add(PyDrawOp.Lines(pts, closed = false, s.colorArgb, s.lineWidth))
                    } else {
                        for (k in 0 until pts.size - 1) {
                            addStyledLine(surf, pts[k].first, pts[k].second, pts[k + 1].first, pts[k + 1].second, s.colorArgb, s.lineStyle, s.lineWidth)
                        }
                    }
                }
                if (s.marker != MplMarker.NONE) {
                    for ((px, py) in pts) {
                        addMarkerOp(surf, px, py, s.marker, s.markerSize, s.colorArgb)
                    }
                }
            }
            is MplSeries.ScatterSeries -> {
                for (k in s.xs.indices) {
                    val xv = s.xs[k]; val yv = s.ys[k]
                    if (!xv.isNaN() && !yv.isNaN()) {
                        val px = toPxX(xv).coerceIn(plotLeft, plotRight)
                        val py = toPxY(yv).coerceIn(plotTop, plotBottom)
                        surf.ops.add(PyDrawOp.Circle(px, py, s.radii[k], s.colors[k], 0f))
                    }
                }
            }
            is MplSeries.TextAnnotation -> {
                val px = toPxX(s.x).coerceIn(plotLeft, plotRight - 20f)
                val py = toPxY(s.y).coerceIn(plotTop, plotBottom - 16f)
                surf.ops.add(PyDrawOp.Text(px, py, s.text, s.fontSizePx, s.colorArgb))
            }
            is MplSeries.PieSeries -> Unit
        }
    }

    // Axes box spines
    val spineColor = theme.spineColorArgb
    surf.ops.add(PyDrawOp.FillRect(plotLeft, plotTop, plotWidth, plotHeight, spineColor, strokeWidth = 1.6f))

    // X ticks & labels
    xTicks.forEachIndexed { idx, xt ->
        val px = toPxX(xt)
        if (px in (plotLeft - 1f)..(plotRight + 1f)) {
            surf.ops.add(PyDrawOp.Line(px, plotBottom, px, plotBottom + 5f, spineColor, 1.5f))
            val lbl = ax.customXTickLabels?.getOrNull(idx)
                ?: ax.categoricalXLabels?.getOrNull(xt.roundToInt())
                ?: formatTickNumber(xt)
            val estW = lbl.length * tickSize * 0.56f
            surf.ops.add(PyDrawOp.Text((px - estW / 2f).coerceIn(cellLeft + 4f, cellLeft + cellWidth - estW - 4f), plotBottom + 7f, lbl, tickSize, theme.textColorArgb))
        }
    }

    // Y ticks & labels
    yTicks.forEachIndexed { idx, yt ->
        val py = toPxY(yt)
        if (py in (plotTop - 1f)..(plotBottom + 1f)) {
            surf.ops.add(PyDrawOp.Line(plotLeft - 5f, py, plotLeft, py, spineColor, 1.5f))
            val lbl = ax.customYTickLabels?.getOrNull(idx)
                ?: ax.categoricalYLabels?.getOrNull(yt.roundToInt())
                ?: formatTickNumber(yt)
            val estW = lbl.length * tickSize * 0.56f
            surf.ops.add(PyDrawOp.Text((plotLeft - 8f - estW).coerceAtLeast(cellLeft + 24f), py - tickSize * 0.6f, lbl, tickSize, theme.textColorArgb))
        }
    }

    // Title
    if (ax.title.isNotBlank()) {
        val estW = ax.title.length * titleSize * 0.56f
        val tx = (plotLeft + (plotWidth - estW) / 2f).coerceIn(cellLeft + 8f, cellLeft + cellWidth - 20f)
        surf.ops.add(PyDrawOp.Text(tx, cellTop + 8f, ax.title, titleSize, theme.textColorArgb, bold = true))
    }

    // X label
    if (ax.xlabel.isNotBlank()) {
        val estW = ax.xlabel.length * labelSize * 0.56f
        val tx = (plotLeft + (plotWidth - estW) / 2f).coerceIn(cellLeft + 8f, cellLeft + cellWidth - 20f)
        surf.ops.add(PyDrawOp.Text(tx, plotBottom + 28f, ax.xlabel, labelSize, theme.textColorArgb))
    }

    // Y label (rotated vertically along the left margin so it never collides with subplot title)
    if (ax.ylabel.isNotBlank()) {
        val estW = ax.ylabel.length * labelSize * 0.54f
        val yPos = (plotTop + (plotHeight + estW) / 2f).coerceIn(plotTop + 20f, plotBottom + 12f)
        surf.ops.add(PyDrawOp.Text(cellLeft + 8f, yPos, ax.ylabel, labelSize, theme.textColorArgb, rotationDeg = -90f))
    }

    // Legend box
    if (ax.legendEnabled) {
        val labeled = ax.series.mapNotNull { s ->
            val lbl = s.label ?: return@mapNotNull null
            val col = when (s) {
                is MplSeries.LineSeries -> s.colorArgb
                is MplSeries.ScatterSeries -> s.colors.firstOrNull() ?: TAB10_PALETTE[0]
                is MplSeries.BarSeries -> s.colorArgb
                is MplSeries.AxLineSeries -> s.colorArgb
                is MplSeries.FillBetweenSeries -> s.colorArgb
                else -> TAB10_PALETTE[0]
            }
            lbl to col
        }
        if (labeled.isNotEmpty()) {
            val itemH = 22f
            val maxChars = labeled.maxOf { it.first.length }
            val boxW = (34f + maxChars * 8.2f).coerceIn(90f, plotWidth * 0.55f)
            val boxH = labeled.size * itemH + 12f
            val boxX = (plotRight - boxW - 10f).coerceAtLeast(plotLeft + 6f)
            val boxY = plotTop + 10f
            surf.ops.add(PyDrawOp.FillRect(boxX, boxY, boxW, boxH, Color.argb(235, 255, 255, 255), 0f, cornerRadius = 6f))
            surf.ops.add(PyDrawOp.FillRect(boxX, boxY, boxW, boxH, Color.rgb(203, 213, 225), strokeWidth = 1.2f, cornerRadius = 6f))
            labeled.forEachIndexed { idx, (lbl, col) ->
                val iy = boxY + 10f + idx * itemH
                surf.ops.add(PyDrawOp.Line(boxX + 10f, iy + 7f, boxX + 26f, iy + 7f, col, 3.2f))
                surf.ops.add(PyDrawOp.Text(boxX + 32f, iy, lbl, 13f, Color.rgb(30, 41, 59)))
            }
        }
    }
}

private fun renderPieCell(
    surf: PySurfaceData,
    ax: MplAxesState,
    pie: MplSeries.PieSeries,
    cellLeft: Float,
    cellTop: Float,
    cellWidth: Float,
    cellHeight: Float
) {
    val topPad = if (ax.title.isNotBlank()) 38f else 14f
    if (ax.title.isNotBlank()) {
        val sz = 18f
        val estW = ax.title.length * sz * 0.56f
        surf.ops.add(PyDrawOp.Text(cellLeft + (cellWidth - estW) / 2f, cellTop + 8f, ax.title, sz, Color.rgb(17, 24, 39), bold = true))
    }
    val availW = cellWidth - 40f
    val availH = cellHeight - topPad - 24f
    val radius = (min(availW, availH) * 0.36f).coerceAtLeast(30f)
    val cx = cellLeft + cellWidth / 2f
    val cy = cellTop + topPad + availH / 2f

    val total = pie.values.sum().takeIf { it > 0.0 } ?: return
    var angleDeg = pie.startAngleDeg
    for (idx in pie.values.indices) {
        val v = pie.values[idx]
        if (v <= 0.0) continue
        val sweepDeg = (v / total) * 360.0
        val midRad = Math.toRadians(angleDeg + sweepDeg / 2.0)
        val expOffset = (pie.explodes.getOrElse(idx) { 0.0 } * radius).toFloat()
        val wcx = cx + (cos(midRad) * expOffset).toFloat()
        val wcy = cy - (sin(midRad) * expOffset).toFloat()

        val steps = max(8, (sweepDeg / 4.0).roundToInt())
        val poly = ArrayList<Pair<Float, Float>>(steps + 2)
        poly.add(wcx to wcy)
        for (s in 0..steps) {
            val aRad = Math.toRadians(angleDeg + sweepDeg * (s.toDouble() / steps))
            poly.add((wcx + cos(aRad) * radius).toFloat() to (wcy - sin(aRad) * radius).toFloat())
        }
        val sliceColor = pie.colors.getOrElse(idx) { TAB10_PALETTE[idx % TAB10_PALETTE.size] }
        surf.ops.add(PyDrawOp.Polygon(poly, sliceColor, 0f))
        surf.ops.add(PyDrawOp.Lines(poly + (wcx to wcy), closed = true, Color.WHITE, 1.8f))

        val lbl = pie.labels.getOrElse(idx) { "" }
        if (lbl.isNotBlank()) {
            val lr = radius * 1.18f
            val lx = wcx + (cos(midRad) * lr).toFloat() - lbl.length * 4f
            val ly = wcy - (sin(midRad) * lr).toFloat() - 8f
            surf.ops.add(PyDrawOp.Text(lx.coerceIn(cellLeft + 4f, cellLeft + cellWidth - 40f), ly, lbl, 13f, Color.rgb(30, 41, 59)))
        }
        if (!pie.autopct.isNullOrBlank()) {
            val pct = (v / total) * 100.0
            val pctText = runCatching {
                val cleanFmt = pie.autopct.replace("%%", "%")
                String.format(Locale.US, cleanFmt, pct)
            }.getOrDefault("%.1f%%".format(Locale.US, pct))
            val pr = radius * 0.6f
            val px = wcx + (cos(midRad) * pr).toFloat() - pctText.length * 3.8f
            val py = wcy - (sin(midRad) * pr).toFloat() - 7f
            surf.ops.add(PyDrawOp.Text(px, py, pctText, 12f, Color.WHITE, bold = true))
        }
        angleDeg += sweepDeg
    }
}

private fun addStyledLine(
    surf: PySurfaceData,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    colorArgb: Int,
    style: MplLineStyle,
    strokeWidth: Float
) {
    if (style == MplLineStyle.NONE) return
    if (style == MplLineStyle.SOLID) {
        surf.ops.add(PyDrawOp.Line(x1, y1, x2, y2, colorArgb, strokeWidth))
        return
    }
    val dist = hypot((x2 - x1).toDouble(), (y2 - y1).toDouble()).toFloat()
    if (dist < 1f) return
    val ux = (x2 - x1) / dist
    val uy = (y2 - y1) / dist
    val dashLen = when (style) {
        MplLineStyle.DASHED -> 10f
        MplLineStyle.DOTTED -> 3f
        MplLineStyle.DASHDOT -> 10f
        MplLineStyle.SOLID, MplLineStyle.NONE -> dist
    }
    val gapLen = when (style) {
        MplLineStyle.DASHED -> 6f
        MplLineStyle.DOTTED -> 5f
        MplLineStyle.DASHDOT -> 5f
        MplLineStyle.SOLID, MplLineStyle.NONE -> 0f
    }
    var pos = 0f
    var toggle = 0
    while (pos < dist) {
        val seg = if (style == MplLineStyle.DASHDOT && toggle % 2 == 1) 3f else dashLen
        val endPos = (pos + seg).coerceAtMost(dist)
        surf.ops.add(PyDrawOp.Line(x1 + ux * pos, y1 + uy * pos, x1 + ux * endPos, y1 + uy * endPos, colorArgb, strokeWidth))
        pos = endPos + gapLen
        toggle++
    }
}

private fun addMarkerOp(surf: PySurfaceData, cx: Float, cy: Float, marker: MplMarker, size: Float, colorArgb: Int) {
    val r = (size * 0.65f).coerceIn(2.5f, 12f)
    when (marker) {
        MplMarker.CIRCLE -> surf.ops.add(PyDrawOp.Circle(cx, cy, r, colorArgb, 0f))
        MplMarker.DOT -> surf.ops.add(PyDrawOp.Circle(cx, cy, (r * 0.55f).coerceAtLeast(2f), colorArgb, 0f))
        MplMarker.SQUARE -> surf.ops.add(PyDrawOp.FillRect(cx - r, cy - r, r * 2f, r * 2f, colorArgb, 0f))
        MplMarker.TRIANGLE -> surf.ops.add(
            PyDrawOp.Polygon(listOf(cx to (cy - r), (cx - r) to (cy + r), (cx + r) to (cy + r)), colorArgb, 0f)
        )
        MplMarker.STAR -> {
            surf.ops.add(PyDrawOp.Circle(cx, cy, r, colorArgb, 0f))
            surf.ops.add(PyDrawOp.Line(cx - r * 1.2f, cy, cx + r * 1.2f, cy, colorArgb, 2f))
            surf.ops.add(PyDrawOp.Line(cx, cy - r * 1.2f, cx, cy + r * 1.2f, colorArgb, 2f))
        }
        MplMarker.CROSS -> {
            surf.ops.add(PyDrawOp.Line(cx - r, cy - r, cx + r, cy + r, colorArgb, 2f))
            surf.ops.add(PyDrawOp.Line(cx - r, cy + r, cx + r, cy - r, colorArgb, 2f))
        }
        MplMarker.NONE -> Unit
    }
}

private fun computeNiceTicks(minV: Double, maxV: Double, maxTicks: Int): List<Double> {
    val range = niceNum(maxV - minV, round = false)
    val step = niceNum(range / (maxTicks - 1).coerceAtLeast(1), round = true).takeIf { it > 0.0 } ?: 1.0
    val tickStart = floor(minV / step) * step
    val tickEnd = ceil(maxV / step) * step
    val out = mutableListOf<Double>()
    var t = tickStart
    var guard = 0
    while (t <= tickEnd + step * 0.5 && guard++ < 32) {
        val clean = if (abs(t) < step * 1e-9) 0.0 else t
        if (clean >= minV - step * 1e-6 && clean <= maxV + step * 1e-6) {
            out.add(clean)
        }
        t += step
    }
    return out
}

private fun niceNum(range: Double, round: Boolean): Double {
    if (range <= 0.0 || range.isNaN() || range.isInfinite()) return 1.0
    val exp = floor(log10(range))
    val frac = range / 10.0.pow(exp)
    val niceFrac = if (round) {
        when {
            frac < 1.5 -> 1.0
            frac < 3.0 -> 2.0
            frac < 7.0 -> 5.0
            else -> 10.0
        }
    } else {
        when {
            frac <= 1.0 -> 1.0
            frac <= 2.0 -> 2.0
            frac <= 5.0 -> 5.0
            else -> 10.0
        }
    }
    return niceFrac * 10.0.pow(exp)
}

private fun formatTickNumber(v: Double): String {
    if (abs(v) < 1e-12) return "0"
    val rounded = v.roundToInt().toDouble()
    if (abs(v - rounded) < 1e-9 && abs(v) < 1e9) {
        return rounded.toLong().toString()
    }
    return String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
}
