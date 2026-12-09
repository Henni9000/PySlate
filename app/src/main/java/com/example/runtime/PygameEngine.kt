package com.example.runtime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.max
import kotlin.math.min

sealed interface PyDrawOp {
    data class FillRect(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val colorArgb: Int,
        val strokeWidth: Float = 0f,
        val cornerRadius: Float = 0f
    ) : PyDrawOp

    data class Circle(
        val cx: Float,
        val cy: Float,
        val radius: Float,
        val colorArgb: Int,
        val strokeWidth: Float = 0f
    ) : PyDrawOp

    data class Ellipse(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val colorArgb: Int,
        val strokeWidth: Float = 0f
    ) : PyDrawOp

    data class Line(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val colorArgb: Int,
        val strokeWidth: Float = 1f
    ) : PyDrawOp

    data class Lines(
        val points: List<Pair<Float, Float>>,
        val closed: Boolean,
        val colorArgb: Int,
        val strokeWidth: Float = 1f
    ) : PyDrawOp

    data class Polygon(
        val points: List<Pair<Float, Float>>,
        val colorArgb: Int,
        val strokeWidth: Float = 0f
    ) : PyDrawOp

    data class Text(
        val x: Float,
        val y: Float,
        val text: String,
        val textSizePx: Float,
        val colorArgb: Int,
        val bgArgb: Int? = null,
        val bold: Boolean = false,
        val italic: Boolean = false
    ) : PyDrawOp
}

class PyRectData(
    var x: Float,
    var y: Float,
    var w: Float,
    var h: Float
) {
    val left: Float get() = x
    val top: Float get() = y
    val right: Float get() = x + w
    val bottom: Float get() = y + h
    val centerx: Float get() = x + w / 2f
    val centery: Float get() = y + h / 2f

    fun copyRect(): PyRectData = PyRectData(x, y, w, h)

    fun collidesWith(other: PyRectData): Boolean {
        return x < other.x + other.w &&
            x + w > other.x &&
            y < other.y + other.h &&
            y + h > other.y
    }

    fun containsPoint(px: Float, py: Float): Boolean {
        return px >= x && px <= x + w && py >= y && py <= y + h
    }
}

class PySurfaceData(
    val width: Int,
    val height: Int,
    var bgColorArgb: Int = Color.BLACK,
    val ops: MutableList<PyDrawOp> = mutableListOf(),
    val textRunMeta: PyDrawOp.Text? = null
) {
    fun clearWithColor(colorArgb: Int) {
        bgColorArgb = colorArgb
        ops.clear()
    }

    fun blitFrom(source: PySurfaceData, dx: Float, dy: Float) {
        if (source.textRunMeta != null) {
            val t = source.textRunMeta
            ops.add(t.copy(x = dx, y = dy))
            return
        }
        if (source.bgColorArgb != Color.TRANSPARENT) {
            ops.add(PyDrawOp.FillRect(dx, dy, source.width.toFloat(), source.height.toFloat(), source.bgColorArgb))
        }
        for (op in source.ops) {
            ops.add(offsetOp(op, dx, dy))
        }
    }

    private fun offsetOp(op: PyDrawOp, dx: Float, dy: Float): PyDrawOp = when (op) {
        is PyDrawOp.FillRect -> op.copy(x = op.x + dx, y = op.y + dy)
        is PyDrawOp.Circle -> op.copy(cx = op.cx + dx, cy = op.cy + dy)
        is PyDrawOp.Ellipse -> op.copy(x = op.x + dx, y = op.y + dy)
        is PyDrawOp.Line -> op.copy(x1 = op.x1 + dx, y1 = op.y1 + dy, x2 = op.x2 + dx, y2 = op.y2 + dy)
        is PyDrawOp.Lines -> op.copy(points = op.points.map { (px, py) -> (px + dx) to (py + dy) })
        is PyDrawOp.Polygon -> op.copy(points = op.points.map { (px, py) -> (px + dx) to (py + dy) })
        is PyDrawOp.Text -> op.copy(x = op.x + dx, y = op.y + dy)
    }

    fun renderToBitmap(): Bitmap {
        val w = width.coerceIn(1, 2048)
        val h = height.coerceIn(1, 2048)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        renderSurfaceOpsOnCanvas(canvas, bgColorArgb, ops)
        return bmp
    }

    fun saveToFile(target: File) {
        target.parentFile?.mkdirs()
        val bmp = renderToBitmap()
        val format = when (target.extension.lowercase()) {
            "jpg", "jpeg" -> Bitmap.CompressFormat.JPEG
            "webp" -> Bitmap.CompressFormat.WEBP_LOSSY
            else -> Bitmap.CompressFormat.PNG
        }
        FileOutputStream(target).use { out ->
            bmp.compress(format, 95, out)
        }
        bmp.recycle()
    }
}

fun renderSurfaceOpsOnCanvas(canvas: Canvas, bgColorArgb: Int, ops: List<PyDrawOp>) {
    canvas.drawColor(bgColorArgb)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    for (op in ops) {
        when (op) {
            is PyDrawOp.FillRect -> {
                paint.color = op.colorArgb
                paint.style = if (op.strokeWidth > 0f) Paint.Style.STROKE else Paint.Style.FILL
                paint.strokeWidth = op.strokeWidth
                val rect = RectF(op.x, op.y, op.x + op.w, op.y + op.h)
                if (op.cornerRadius > 0f) {
                    canvas.drawRoundRect(rect, op.cornerRadius, op.cornerRadius, paint)
                } else {
                    canvas.drawRect(rect, paint)
                }
            }
            is PyDrawOp.Circle -> {
                paint.color = op.colorArgb
                paint.style = if (op.strokeWidth > 0f) Paint.Style.STROKE else Paint.Style.FILL
                paint.strokeWidth = op.strokeWidth
                canvas.drawCircle(op.cx, op.cy, op.radius, paint)
            }
            is PyDrawOp.Ellipse -> {
                paint.color = op.colorArgb
                paint.style = if (op.strokeWidth > 0f) Paint.Style.STROKE else Paint.Style.FILL
                paint.strokeWidth = op.strokeWidth
                canvas.drawOval(RectF(op.x, op.y, op.x + op.w, op.y + op.h), paint)
            }
            is PyDrawOp.Line -> {
                paint.color = op.colorArgb
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = op.strokeWidth.coerceAtLeast(1f)
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(op.x1, op.y1, op.x2, op.y2, paint)
            }
            is PyDrawOp.Lines -> {
                if (op.points.size >= 2) {
                    paint.color = op.colorArgb
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = op.strokeWidth.coerceAtLeast(1f)
                    paint.strokeJoin = Paint.Join.ROUND
                    paint.strokeCap = Paint.Cap.ROUND
                    val path = Path()
                    path.moveTo(op.points[0].first, op.points[0].second)
                    for (idx in 1 until op.points.size) {
                        path.lineTo(op.points[idx].first, op.points[idx].second)
                    }
                    if (op.closed) path.close()
                    canvas.drawPath(path, paint)
                }
            }
            is PyDrawOp.Polygon -> {
                if (op.points.size >= 3) {
                    paint.color = op.colorArgb
                    paint.style = if (op.strokeWidth > 0f) Paint.Style.STROKE else Paint.Style.FILL
                    paint.strokeWidth = op.strokeWidth
                    val path = Path()
                    path.moveTo(op.points[0].first, op.points[0].second)
                    for (idx in 1 until op.points.size) {
                        path.lineTo(op.points[idx].first, op.points[idx].second)
                    }
                    path.close()
                    canvas.drawPath(path, paint)
                }
            }
            is PyDrawOp.Text -> {
                paint.textSize = op.textSizePx.coerceAtLeast(10f)
                paint.typeface = when {
                    op.bold && op.italic -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
                    op.bold -> Typeface.DEFAULT_BOLD
                    op.italic -> Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
                    else -> Typeface.SANS_SERIF
                }
                val fm = paint.fontMetrics
                val baselineY = op.y - fm.ascent
                if (op.bgArgb != null) {
                    val tw = paint.measureText(op.text)
                    val th = fm.descent - fm.ascent
                    paint.color = op.bgArgb
                    paint.style = Paint.Style.FILL
                    canvas.drawRect(op.x, op.y, op.x + tw, op.y + th, paint)
                }
                paint.color = op.colorArgb
                paint.style = Paint.Style.FILL
                canvas.drawText(op.text, op.x, baselineY, paint)
            }
        }
    }
}

data class PygameFrameState(
    val isOpen: Boolean = false,
    val title: String = "Pygame Window",
    val width: Int = 480,
    val height: Int = 640,
    val bgColorArgb: Int = Color.BLACK,
    val ops: List<PyDrawOp> = emptyList(),
    val fps: Float = 0f,
    val frameCount: Long = 0L
)

class PygameSession {
    companion object {
        const val QUIT = 256L
        const val KEYDOWN = 768L
        const val KEYUP = 769L
        const val MOUSEMOTION = 1024L
        const val MOUSEBUTTONDOWN = 1025L
        const val MOUSEBUTTONUP = 1026L

        const val K_BACKSPACE = 8L
        const val K_TAB = 9L
        const val K_RETURN = 13L
        const val K_ESCAPE = 27L
        const val K_SPACE = 32L
        const val K_UP = 273L
        const val K_DOWN = 274L
        const val K_RIGHT = 275L
        const val K_LEFT = 276L
        const val K_w = 119L
        const val K_a = 97L
        const val K_s = 115L
        const val K_d = 100L
    }

    private val eventClass = PyClass("Event", emptyList(), linkedMapOf())
    private val eventQueue = ConcurrentLinkedQueue<PyInstance>()
    private val pressedKeys = ConcurrentHashMap.newKeySet<Long>()

    @Volatile
    private var mouseX: Long = 0L

    @Volatile
    private var mouseY: Long = 0L

    @Volatile
    private var mouseLeftDown: Boolean = false

    @Volatile
    var quitRequested: Boolean = false
        private set

    @Volatile
    var isWindowOpen: Boolean = false
        private set

    @Volatile
    private var activeScreen: PySurfaceData? = null

    @Volatile
    private var startMillis: Long = System.currentTimeMillis()

    @Volatile
    private var windowTitle: String = "Pygame Window"

    private val _frameState = MutableStateFlow(PygameFrameState())
    val frameState: StateFlow<PygameFrameState> = _frameState.asStateFlow()

    fun reset() {
        eventQueue.clear()
        pressedKeys.clear()
        mouseX = 0L
        mouseY = 0L
        mouseLeftDown = false
        quitRequested = false
        isWindowOpen = false
        activeScreen = null
        windowTitle = "Pygame Window"
        startMillis = System.currentTimeMillis()
        _frameState.value = PygameFrameState()
    }

    fun closeWindow() {
        isWindowOpen = false
        _frameState.value = _frameState.value.copy(isOpen = false)
    }

    fun requestQuit() {
        quitRequested = true
        eventQueue.offer(makeEvent(QUIT))
    }

    fun enqueueTouchEvent(type: Long, x: Float, y: Float) {
        val lx = x.toLong().coerceAtLeast(0L)
        val ly = y.toLong().coerceAtLeast(0L)
        mouseX = lx
        mouseY = ly
        when (type) {
            MOUSEBUTTONDOWN -> mouseLeftDown = true
            MOUSEBUTTONUP -> mouseLeftDown = false
        }
        val ev = makeEvent(
            type = type,
            extra = mapOf(
                "pos" to PyTuple(listOf(lx, ly)),
                "button" to 1L
            )
        )
        eventQueue.offer(ev)
    }

    fun enqueueKeyEvent(keyCode: Long, isDown: Boolean) {
        if (isDown) pressedKeys.add(keyCode) else pressedKeys.remove(keyCode)
        val type = if (isDown) KEYDOWN else KEYUP
        eventQueue.offer(makeEvent(type = type, extra = mapOf("key" to keyCode)))
    }

    fun getCurrentSurfaceSnapshot(): PySurfaceData? {
        val screen = activeScreen ?: return null
        return PySurfaceData(
            width = screen.width,
            height = screen.height,
            bgColorArgb = screen.bgColorArgb,
            ops = screen.ops.toMutableList()
        )
    }

    private fun makeEvent(type: Long, extra: Map<String, Any?> = emptyMap()): PyInstance {
        val fields = linkedMapOf<String, Any?>("type" to type)
        fields.putAll(extra)
        return PyInstance(eventClass, fields)
    }

    fun buildPygameModule(workspaceDir: File?): PyModule {
        val members = linkedMapOf<String, Any?>()

        members["QUIT"] = QUIT
        members["KEYDOWN"] = KEYDOWN
        members["KEYUP"] = KEYUP
        members["MOUSEMOTION"] = MOUSEMOTION
        members["MOUSEBUTTONDOWN"] = MOUSEBUTTONDOWN
        members["MOUSEBUTTONUP"] = MOUSEBUTTONUP
        members["K_BACKSPACE"] = K_BACKSPACE
        members["K_TAB"] = K_TAB
        members["K_RETURN"] = K_RETURN
        members["K_ESCAPE"] = K_ESCAPE
        members["K_SPACE"] = K_SPACE
        members["K_UP"] = K_UP
        members["K_DOWN"] = K_DOWN
        members["K_RIGHT"] = K_RIGHT
        members["K_LEFT"] = K_LEFT
        members["K_w"] = K_w
        members["K_a"] = K_a
        members["K_s"] = K_s
        members["K_d"] = K_d
        for (ch in 'a'..'z') {
            members["K_$ch"] = ch.code.toLong()
        }
        for (d in '0'..'9') {
            members["K_$d"] = d.code.toLong()
        }
        members["RESIZABLE"] = 16L
        members["DOUBLEBUF"] = 1073741824L

        members["init"] = PyBuiltin("init") { _, _ ->
            startMillis = System.currentTimeMillis()
            quitRequested = false
            PyTuple(listOf(6L, 0L))
        }
        members["quit"] = PyBuiltin("quit") { _, _ ->
            closeWindow()
            null
        }
        members["Rect"] = PyBuiltin("Rect") { args, _ ->
            parseRectConstructorArgs(args)
        }
        members["Surface"] = PyBuiltin("Surface") { args, _ ->
            val (w, h) = parseSizePair(args.firstOrNull(), 200, 200)
            PySurfaceData(w, h, Color.TRANSPARENT)
        }
        members["Color"] = PyBuiltin("Color") { args, _ ->
            val c = parsePyColor(if (args.size == 1) args[0] else PyTuple(args))
            PyTuple(
                listOf(
                    Color.red(c).toLong(),
                    Color.green(c).toLong(),
                    Color.blue(c).toLong(),
                    Color.alpha(c).toLong()
                )
            )
        }

        // pygame.display
        members["display"] = PyModule("pygame.display", linkedMapOf(
            "set_mode" to PyBuiltin("set_mode") { args, _ ->
                val (w, h) = parseSizePair(args.firstOrNull(), 480, 640)
                val screen = PySurfaceData(w.coerceIn(64, 1920), h.coerceIn(64, 1920), Color.BLACK)
                activeScreen = screen
                isWindowOpen = true
                _frameState.value = PygameFrameState(
                    isOpen = true,
                    title = windowTitle,
                    width = screen.width,
                    height = screen.height,
                    bgColorArgb = screen.bgColorArgb,
                    ops = emptyList(),
                    fps = 0f,
                    frameCount = 0L
                )
                screen
            },
            "set_caption" to PyBuiltin("set_caption") { args, _ ->
                windowTitle = args.firstOrNull()?.toString() ?: "Pygame Window"
                _frameState.value = _frameState.value.copy(title = windowTitle)
                null
            },
            "get_surface" to PyBuiltin("get_surface") { _, _ -> activeScreen },
            "flip" to PyBuiltin("flip") { _, _ -> publishFrame(); null },
            "update" to PyBuiltin("update") { _, _ -> publishFrame(); null }
        ))

        // pygame.draw
        members["draw"] = PyModule("pygame.draw", linkedMapOf(
            "rect" to PyBuiltin("rect") { args, kwargs ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val color = parsePyColor(args.getOrNull(1))
                val r = coerceRect(args.getOrNull(2))
                val width = (kwargs["width"] ?: args.getOrNull(3))?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
                val borderRadius = (kwargs["border_radius"] ?: args.getOrNull(4))?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
                surf.ops.add(PyDrawOp.FillRect(r.x, r.y, r.w, r.h, color, width, borderRadius))
                r
            },
            "circle" to PyBuiltin("circle") { args, kwargs ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val color = parsePyColor(args.getOrNull(1))
                val (cx, cy) = parsePointPair(args.getOrNull(2))
                val radius = PythonStdlib.toDouble(args.getOrNull(3)).toFloat().coerceAtLeast(0f)
                val width = (kwargs["width"] ?: args.getOrNull(4))?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
                surf.ops.add(PyDrawOp.Circle(cx, cy, radius, color, width))
                PyRectData(cx - radius, cy - radius, radius * 2f, radius * 2f)
            },
            "line" to PyBuiltin("line") { args, kwargs ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val color = parsePyColor(args.getOrNull(1))
                val (x1, y1) = parsePointPair(args.getOrNull(2))
                val (x2, y2) = parsePointPair(args.getOrNull(3))
                val width = (kwargs["width"] ?: args.getOrNull(4))?.let { PythonStdlib.toDouble(it).toFloat() } ?: 1f
                surf.ops.add(PyDrawOp.Line(x1, y1, x2, y2, color, width))
                PyRectData(min(x1, x2), min(y1, y2), max(1f, kotlin.math.abs(x2 - x1)), max(1f, kotlin.math.abs(y2 - y1)))
            },
            "aaline" to PyBuiltin("aaline") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val color = parsePyColor(args.getOrNull(1))
                val (x1, y1) = parsePointPair(args.getOrNull(2))
                val (x2, y2) = parsePointPair(args.getOrNull(3))
                surf.ops.add(PyDrawOp.Line(x1, y1, x2, y2, color, 1.5f))
                PyRectData(min(x1, x2), min(y1, y2), max(1f, kotlin.math.abs(x2 - x1)), max(1f, kotlin.math.abs(y2 - y1)))
            },
            "lines" to PyBuiltin("lines") { args, kwargs ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val color = parsePyColor(args.getOrNull(1))
                val closed = PythonStdlib.isTruthy(args.getOrNull(2))
                val pts = parsePointList(args.getOrNull(3))
                val width = (kwargs["width"] ?: args.getOrNull(4))?.let { PythonStdlib.toDouble(it).toFloat() } ?: 1f
                surf.ops.add(PyDrawOp.Lines(pts, closed, color, width))
                boundingRect(pts)
            },
            "polygon" to PyBuiltin("polygon") { args, kwargs ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val color = parsePyColor(args.getOrNull(1))
                val pts = parsePointList(args.getOrNull(2))
                val width = (kwargs["width"] ?: args.getOrNull(3))?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
                surf.ops.add(PyDrawOp.Polygon(pts, color, width))
                boundingRect(pts)
            },
            "ellipse" to PyBuiltin("ellipse") { args, kwargs ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val color = parsePyColor(args.getOrNull(1))
                val r = coerceRect(args.getOrNull(2))
                val width = (kwargs["width"] ?: args.getOrNull(3))?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
                surf.ops.add(PyDrawOp.Ellipse(r.x, r.y, r.w, r.h, color, width))
                r
            }
        ))

        // pygame.font
        val fontCls = PyClass("Font", emptyList(), linkedMapOf())
        fun makeFontInstance(sizePx: Float, bold: Boolean, italic: Boolean): PyInstance {
            val paint = Paint().apply {
                textSize = sizePx.coerceAtLeast(10f)
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.SANS_SERIF
            }
            return PyInstance(fontCls, linkedMapOf(
                "render" to PyBuiltin("render") { args, _ ->
                    val txt = args.getOrNull(0)?.toString() ?: ""
                    val color = parsePyColor(args.getOrNull(2))
                    val bg = args.getOrNull(3)?.let { parsePyColor(it) }
                    val w = paint.measureText(txt).toInt().coerceAtLeast(1)
                    val fm = paint.fontMetrics
                    val h = (fm.descent - fm.ascent).toInt().coerceAtLeast(1)
                    PySurfaceData(
                        width = w,
                        height = h,
                        bgColorArgb = bg ?: Color.TRANSPARENT,
                        textRunMeta = PyDrawOp.Text(
                            x = 0f,
                            y = 0f,
                            text = txt,
                            textSizePx = sizePx.coerceAtLeast(10f),
                            colorArgb = color,
                            bgArgb = bg,
                            bold = bold,
                            italic = italic
                        )
                    )
                },
                "size" to PyBuiltin("size") { args, _ ->
                    val txt = args.firstOrNull()?.toString() ?: ""
                    val w = paint.measureText(txt).toLong()
                    val h = (paint.fontMetrics.descent - paint.fontMetrics.ascent).toLong()
                    PyTuple(listOf(w, h))
                }
            ))
        }
        members["font"] = PyModule("pygame.font", linkedMapOf(
            "init" to PyBuiltin("init") { _, _ -> null },
            "SysFont" to PyBuiltin("SysFont") { args, kwargs ->
                val size = (kwargs["size"] ?: args.getOrNull(1))?.let { PythonStdlib.toDouble(it).toFloat() } ?: 24f
                val bold = PythonStdlib.isTruthy(kwargs["bold"] ?: args.getOrNull(2))
                val italic = PythonStdlib.isTruthy(kwargs["italic"] ?: args.getOrNull(3))
                makeFontInstance(size, bold, italic)
            },
            "Font" to PyBuiltin("Font") { args, kwargs ->
                val size = (kwargs["size"] ?: args.getOrNull(1))?.let { PythonStdlib.toDouble(it).toFloat() } ?: 24f
                makeFontInstance(size, bold = false, italic = false)
            }
        ))

        // pygame.event
        members["event"] = PyModule("pygame.event", linkedMapOf(
            "get" to PyBuiltin("get") { _, _ ->
                val out = mutableListOf<Any?>()
                while (true) {
                    val ev = eventQueue.poll() ?: break
                    out.add(ev)
                }
                out
            },
            "pump" to PyBuiltin("pump") { _, _ -> null },
            "clear" to PyBuiltin("clear") { _, _ -> eventQueue.clear(); null }
        ))

        // pygame.key
        members["key"] = PyModule("pygame.key", linkedMapOf(
            "get_pressed" to PyBuiltin("get_pressed") { _, _ ->
                MutableList(512) { code -> code.toLong() in pressedKeys }
            }
        ))

        // pygame.mouse
        members["mouse"] = PyModule("pygame.mouse", linkedMapOf(
            "get_pos" to PyBuiltin("get_pos") { _, _ -> PyTuple(listOf(mouseX, mouseY)) },
            "get_pressed" to PyBuiltin("get_pressed") { _, _ -> PyTuple(listOf(mouseLeftDown, false, false)) }
        ))

        // pygame.time
        val clockCls = PyClass("Clock", emptyList(), linkedMapOf())
        members["time"] = PyModule("pygame.time", linkedMapOf(
            "Clock" to PyBuiltin("Clock") { _, _ ->
                var lastTickNs = System.nanoTime()
                var lastDtMs = 16.0
                var measuredFps = 60.0
                PyInstance(clockCls, linkedMapOf(
                    "tick" to PyBuiltin("tick") { args, _ ->
                        val targetFps = args.firstOrNull()?.let { PythonStdlib.toDouble(it) } ?: 0.0
                        if (targetFps > 0.0) {
                            val targetNs = (1_000_000_000.0 / targetFps).toLong()
                            val elapsedNs = System.nanoTime() - lastTickNs
                            val sleepMs = ((targetNs - elapsedNs) / 1_000_000L).coerceIn(0L, 1000L)
                            if (sleepMs > 0L) {
                                delay(sleepMs)
                            } else {
                                delay(1L)
                            }
                        } else {
                            delay(1L)
                        }
                        val nowNs = System.nanoTime()
                        val dtNs = (nowNs - lastTickNs).coerceAtLeast(1_000_000L)
                        lastTickNs = nowNs
                        lastDtMs = dtNs / 1_000_000.0
                        measuredFps = (1000.0 / lastDtMs).coerceIn(1.0, 240.0)
                        _frameState.value = _frameState.value.copy(fps = measuredFps.toFloat())
                        lastDtMs.toLong()
                    },
                    "get_fps" to PyBuiltin("get_fps") { _, _ -> measuredFps },
                    "get_time" to PyBuiltin("get_time") { _, _ -> lastDtMs.toLong() }
                ))
            },
            "get_ticks" to PyBuiltin("get_ticks") { _, _ -> (System.currentTimeMillis() - startMillis).coerceAtLeast(0L) },
            "wait" to PyBuiltin("wait") { args, _ ->
                val ms = args.firstOrNull()?.let { PythonStdlib.toLong(it).coerceIn(0L, 5000L) } ?: 0L
                delay(ms)
                ms
            },
            "delay" to PyBuiltin("delay") { args, _ ->
                val ms = args.firstOrNull()?.let { PythonStdlib.toLong(it).coerceIn(0L, 5000L) } ?: 0L
                delay(ms)
                ms
            }
        ))

        // pygame.image
        members["image"] = PyModule("pygame.image", linkedMapOf(
            "save" to PyBuiltin("save") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val path = args.getOrNull(1)?.toString() ?: "frame.png"
                val outFile = resolveWorkspaceFile(workspaceDir, path)
                surf.saveToFile(outFile)
                null
            }
        ))

        return PyModule("pygame", members)
    }

    fun buildPilModule(workspaceDir: File?): PyModule {
        val imageMod = PyModule("PIL.Image", linkedMapOf(
            "new" to PyBuiltin("new") { args, _ ->
                val (w, h) = parseSizePair(args.getOrNull(1), 256, 256)
                val color = args.getOrNull(2)?.let { parsePyColor(it) } ?: Color.BLACK
                PySurfaceData(w.coerceIn(1, 2048), h.coerceIn(1, 2048), color)
            }
        ))

        val drawCls = PyClass("ImageDraw", emptyList(), linkedMapOf())
        val imageDrawMod = PyModule("PIL.ImageDraw", linkedMapOf(
            "Draw" to PyBuiltin("Draw") { args, _ ->
                val surf = args.firstOrNull() as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: expected PIL Image", 0, "TypeError")
                PyInstance(drawCls, linkedMapOf(
                    "rectangle" to PyBuiltin("rectangle") { dArgs, kwargs ->
                        val r = coerceBoundingBox(dArgs.getOrNull(0))
                        val fill = kwargs["fill"]?.let { parsePyColor(it) }
                        val outline = kwargs["outline"]?.let { parsePyColor(it) }
                        val width = (kwargs["width"] as? Number)?.toFloat() ?: 1f
                        if (fill != null) surf.ops.add(PyDrawOp.FillRect(r.x, r.y, r.w, r.h, fill, 0f))
                        if (outline != null) surf.ops.add(PyDrawOp.FillRect(r.x, r.y, r.w, r.h, outline, width))
                        null
                    },
                    "ellipse" to PyBuiltin("ellipse") { dArgs, kwargs ->
                        val r = coerceBoundingBox(dArgs.getOrNull(0))
                        val fill = kwargs["fill"]?.let { parsePyColor(it) }
                        val outline = kwargs["outline"]?.let { parsePyColor(it) }
                        val width = (kwargs["width"] as? Number)?.toFloat() ?: 1f
                        if (fill != null) surf.ops.add(PyDrawOp.Ellipse(r.x, r.y, r.w, r.h, fill, 0f))
                        if (outline != null) surf.ops.add(PyDrawOp.Ellipse(r.x, r.y, r.w, r.h, outline, width))
                        null
                    },
                    "circle" to PyBuiltin("circle") { dArgs, kwargs ->
                        val (cx, cy) = parsePointPair(dArgs.getOrNull(0))
                        val radius = (dArgs.getOrNull(1) as? Number)?.toFloat() ?: 10f
                        val fill = kwargs["fill"]?.let { parsePyColor(it) }
                        val outline = kwargs["outline"]?.let { parsePyColor(it) }
                        val width = (kwargs["width"] as? Number)?.toFloat() ?: 1f
                        if (fill != null) surf.ops.add(PyDrawOp.Circle(cx, cy, radius, fill, 0f))
                        if (outline != null) surf.ops.add(PyDrawOp.Circle(cx, cy, radius, outline, width))
                        null
                    },
                    "line" to PyBuiltin("line") { dArgs, kwargs ->
                        val pts = parsePointList(dArgs.getOrNull(0))
                        val fill = (kwargs["fill"] ?: dArgs.getOrNull(1))?.let { parsePyColor(it) } ?: Color.WHITE
                        val width = (kwargs["width"] as? Number)?.toFloat() ?: 1f
                        surf.ops.add(PyDrawOp.Lines(pts, closed = false, fill, width))
                        null
                    },
                    "polygon" to PyBuiltin("polygon") { dArgs, kwargs ->
                        val pts = parsePointList(dArgs.getOrNull(0))
                        val fill = kwargs["fill"]?.let { parsePyColor(it) }
                        val outline = kwargs["outline"]?.let { parsePyColor(it) }
                        if (fill != null) surf.ops.add(PyDrawOp.Polygon(pts, fill, 0f))
                        if (outline != null) surf.ops.add(PyDrawOp.Polygon(pts, outline, 1.5f))
                        null
                    },
                    "text" to PyBuiltin("text") { dArgs, kwargs ->
                        val (x, y) = parsePointPair(dArgs.getOrNull(0))
                        val txt = dArgs.getOrNull(1)?.toString() ?: ""
                        val fill = (kwargs["fill"] ?: dArgs.getOrNull(2))?.let { parsePyColor(it) } ?: Color.WHITE
                        surf.ops.add(PyDrawOp.Text(x, y, txt, 20f, fill))
                        null
                    }
                ))
            }
        ))

        return PyModule("PIL", linkedMapOf(
            "Image" to imageMod,
            "ImageDraw" to imageDrawMod
        ))
    }

    private fun publishFrame() {
        val screen = activeScreen ?: return
        _frameState.value = _frameState.value.copy(
            isOpen = isWindowOpen,
            title = windowTitle,
            width = screen.width,
            height = screen.height,
            bgColorArgb = screen.bgColorArgb,
            ops = screen.ops.toList(),
            frameCount = _frameState.value.frameCount + 1L
        )
    }

    private fun parseSizePair(arg: Any?, defW: Int, defH: Int): Pair<Int, Int> {
        val items = (arg as? List<*>) ?: return defW to defH
        val w = items.getOrNull(0)?.let { PythonStdlib.toLong(it).toInt() } ?: defW
        val h = items.getOrNull(1)?.let { PythonStdlib.toLong(it).toInt() } ?: defH
        return w.coerceAtLeast(1) to h.coerceAtLeast(1)
    }

    private fun parsePointPair(arg: Any?): Pair<Float, Float> {
        val items = (arg as? List<*>) ?: return 0f to 0f
        val x = items.getOrNull(0)?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
        val y = items.getOrNull(1)?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
        return x to y
    }

    private fun parsePointList(arg: Any?): List<Pair<Float, Float>> {
        val items = (arg as? Iterable<*>) ?: return emptyList()
        val list = items.toList()
        // Support flat [x1, y1, x2, y2] as well as [(x1, y1), (x2, y2)]
        return if (list.isNotEmpty() && list[0] is Number) {
            list.chunked(2).mapNotNull { chunk ->
                if (chunk.size >= 2) {
                    PythonStdlib.toDouble(chunk[0]).toFloat() to PythonStdlib.toDouble(chunk[1]).toFloat()
                } else null
            }
        } else {
            list.map { parsePointPair(it) }
        }
    }

    private fun boundingRect(pts: List<Pair<Float, Float>>): PyRectData {
        if (pts.isEmpty()) return PyRectData(0f, 0f, 0f, 0f)
        val minX = pts.minOf { it.first }
        val minY = pts.minOf { it.second }
        val maxX = pts.maxOf { it.first }
        val maxY = pts.maxOf { it.second }
        return PyRectData(minX, minY, (maxX - minX).coerceAtLeast(1f), (maxY - minY).coerceAtLeast(1f))
    }

    private fun parseRectConstructorArgs(args: List<Any?>): PyRectData {
        return when {
            args.size >= 4 -> PyRectData(
                PythonStdlib.toDouble(args[0]).toFloat(),
                PythonStdlib.toDouble(args[1]).toFloat(),
                PythonStdlib.toDouble(args[2]).toFloat(),
                PythonStdlib.toDouble(args[3]).toFloat()
            )
            args.size == 2 -> {
                val (x, y) = parsePointPair(args[0])
                val (w, h) = parsePointPair(args[1])
                PyRectData(x, y, w, h)
            }
            args.size == 1 -> coerceRect(args[0])
            else -> PyRectData(0f, 0f, 0f, 0f)
        }
    }

    private fun coerceRect(arg: Any?): PyRectData = when (arg) {
        is PyRectData -> arg
        is List<*> -> PyRectData(
            PythonStdlib.toDouble(arg.getOrNull(0)).toFloat(),
            PythonStdlib.toDouble(arg.getOrNull(1)).toFloat(),
            PythonStdlib.toDouble(arg.getOrNull(2)).toFloat(),
            PythonStdlib.toDouble(arg.getOrNull(3)).toFloat()
        )
        else -> PyRectData(0f, 0f, 10f, 10f)
    }

    private fun coerceBoundingBox(arg: Any?): PyRectData {
        if (arg is PyRectData) return arg
        if (arg is List<*>) {
            if (arg.size == 2 && arg[0] is List<*> && arg[1] is List<*>) {
                val (x1, y1) = parsePointPair(arg[0])
                val (x2, y2) = parsePointPair(arg[1])
                return PyRectData(min(x1, x2), min(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))
            }
            if (arg.size >= 4) {
                val x1 = PythonStdlib.toDouble(arg[0]).toFloat()
                val y1 = PythonStdlib.toDouble(arg[1]).toFloat()
                val x2 = PythonStdlib.toDouble(arg[2]).toFloat()
                val y2 = PythonStdlib.toDouble(arg[3]).toFloat()
                return PyRectData(min(x1, x2), min(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))
            }
        }
        return PyRectData(0f, 0f, 10f, 10f)
    }
}

fun parsePyColor(arg: Any?): Int {
    if (arg is Int) return arg
    if (arg is Long) return arg.toInt()
    if (arg is List<*>) {
        val r = arg.getOrNull(0)?.let { PythonStdlib.toLong(it).toInt().coerceIn(0, 255) } ?: 255
        val g = arg.getOrNull(1)?.let { PythonStdlib.toLong(it).toInt().coerceIn(0, 255) } ?: 255
        val b = arg.getOrNull(2)?.let { PythonStdlib.toLong(it).toInt().coerceIn(0, 255) } ?: 255
        val a = arg.getOrNull(3)?.let { PythonStdlib.toLong(it).toInt().coerceIn(0, 255) } ?: 255
        return Color.argb(a, r, g, b)
    }
    if (arg is String) {
        val named = when (arg.trim().lowercase()) {
            "black" -> Color.BLACK
            "white" -> Color.WHITE
            "red" -> Color.RED
            "green" -> Color.GREEN
            "blue" -> Color.BLUE
            "yellow" -> Color.YELLOW
            "cyan" -> Color.CYAN
            "magenta" -> Color.MAGENTA
            "gray", "grey" -> Color.GRAY
            "orange" -> Color.rgb(255, 165, 0)
            "purple" -> Color.rgb(160, 32, 240)
            "pink" -> Color.rgb(255, 105, 180)
            "transparent" -> Color.TRANSPARENT
            else -> null
        }
        if (named != null) return named
        return runCatching { Color.parseColor(arg.trim()) }.getOrDefault(Color.WHITE)
    }
    return Color.WHITE
}

fun resolveWorkspaceFile(workspaceDir: File?, path: String): File {
    val clean = path.trim()
    val f = File(clean)
    return if (f.isAbsolute || workspaceDir == null) f else File(workspaceDir, clean)
}
