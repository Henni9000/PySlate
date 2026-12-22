package de.henni9000.runtime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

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
        val italic: Boolean = false,
        val rotationDeg: Float = 0f
    ) : PyDrawOp

    data class DrawBitmap(
        val bitmap: Bitmap,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val rotationDeg: Float = 0f,
        val scaleX: Float = 1f,
        val scaleY: Float = 1f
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
    val textRunMeta: PyDrawOp.Text? = null,
    val bitmap: Bitmap? = null,
    val rotationDeg: Float = 0f,
    val bitmapScaleX: Float = 1f,
    val bitmapScaleY: Float = 1f
) {
    fun clearWithColor(colorArgb: Int) {
        bgColorArgb = colorArgb
        ops.clear()
    }

    fun copySurface(): PySurfaceData {
        return PySurfaceData(
            width = width,
            height = height,
            bgColorArgb = bgColorArgb,
            ops = ops.toMutableList(),
            textRunMeta = textRunMeta,
            bitmap = bitmap,
            rotationDeg = rotationDeg,
            bitmapScaleX = bitmapScaleX,
            bitmapScaleY = bitmapScaleY
        )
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
        if (source.bitmap != null) {
            ops.add(
                PyDrawOp.DrawBitmap(
                    bitmap = source.bitmap,
                    x = dx,
                    y = dy,
                    width = source.width.toFloat(),
                    height = source.height.toFloat(),
                    rotationDeg = source.rotationDeg,
                    scaleX = source.bitmapScaleX,
                    scaleY = source.bitmapScaleY
                )
            )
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
        is PyDrawOp.DrawBitmap -> op.copy(x = op.x + dx, y = op.y + dy)
    }

    fun renderToBitmap(): Bitmap {
        val w = width.coerceIn(1, 2048)
        val h = height.coerceIn(1, 2048)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (bgColorArgb != Color.TRANSPARENT) {
            bmp.eraseColor(bgColorArgb)
        }
        val canvas = Canvas(bmp)
        val combinedOps = buildList {
            if (bitmap != null) {
                add(
                    PyDrawOp.DrawBitmap(
                        bitmap = bitmap,
                        x = 0f,
                        y = 0f,
                        width = width.toFloat(),
                        height = height.toFloat(),
                        rotationDeg = rotationDeg,
                        scaleX = bitmapScaleX,
                        scaleY = bitmapScaleY
                    )
                )
            }
            addAll(ops)
        }
        renderSurfaceOpsOnCanvas(canvas, bgColorArgb, combinedOps)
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
    if (bgColorArgb != Color.TRANSPARENT) {
        canvas.drawColor(bgColorArgb)
    }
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
                if (op.rotationDeg != 0f) {
                    canvas.save()
                    canvas.rotate(op.rotationDeg, op.x, op.y)
                }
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
                if (op.rotationDeg != 0f) {
                    canvas.restore()
                }
            }
            is PyDrawOp.DrawBitmap -> {
                if (!op.bitmap.isRecycled) {
                    canvas.save()
                    canvas.translate(op.x + op.width / 2f, op.y + op.height / 2f)
                    if (op.rotationDeg != 0f) canvas.rotate(op.rotationDeg)
                    if (op.scaleX != 1f || op.scaleY != 1f) canvas.scale(op.scaleX, op.scaleY)
                    paint.isFilterBitmap = true
                    canvas.drawBitmap(op.bitmap, -op.bitmap.width / 2f, -op.bitmap.height / 2f, paint)
                    canvas.restore()
                }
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
    val frameCount: Long = 0L,
    val iconBitmap: Bitmap? = null,
    val isStaticPlot: Boolean = false,
    val sourceLabel: String = "Pygame"
)

class PygameSession {
    companion object {
        const val QUIT = 256L
        const val KEYDOWN = 768L
        const val KEYUP = 769L
        const val MOUSEMOTION = 1024L
        const val MOUSEBUTTONDOWN = 1025L
        const val MOUSEBUTTONUP = 1026L
        const val VIDEORESIZE = 32778L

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
    var keepWindowOpenAfterExit: Boolean = false
        private set

    @Volatile
    private var activeScreen: PySurfaceData? = null

    @Volatile
    private var startMillis: Long = System.currentTimeMillis()

    @Volatile
    private var windowTitle: String = "Pygame Window"

    @Volatile
    private var windowIcon: Bitmap? = null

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
        keepWindowOpenAfterExit = false
        activeScreen = null
        windowTitle = "Pygame Window"
        windowIcon = null
        startMillis = System.currentTimeMillis()
        _frameState.value = PygameFrameState()
    }

    fun closeWindow() {
        isWindowOpen = false
        keepWindowOpenAfterExit = false
        _frameState.value = _frameState.value.copy(isOpen = false, isStaticPlot = false)
    }

    fun closePygameWindow() {
        quitRequested = true
        pressedKeys.clear()
        mouseLeftDown = false
        if (!keepWindowOpenAfterExit) {
            isWindowOpen = false
            _frameState.value = _frameState.value.copy(isOpen = false, isStaticPlot = false)
        }
    }

    fun showStaticSurface(
        surface: PySurfaceData,
        title: String = "Figure 1",
        sourceLabel: String = "Matplotlib Figure"
    ) {
        quitRequested = false
        windowTitle = title
        windowIcon = null
        activeScreen = surface
        isWindowOpen = true
        keepWindowOpenAfterExit = true
        _frameState.value = PygameFrameState(
            isOpen = true,
            title = title,
            width = surface.width,
            height = surface.height,
            bgColorArgb = surface.bgColorArgb,
            ops = surface.ops.toList(),
            fps = 0f,
            frameCount = _frameState.value.frameCount + 1L,
            iconBitmap = null,
            isStaticPlot = true,
            sourceLabel = sourceLabel
        )
    }

    fun showInteractiveSurface(
        surface: PySurfaceData,
        title: String = "Window",
        sourceLabel: String = "GUI Window",
        keepOpen: Boolean = true
    ) {
        quitRequested = false
        windowTitle = title
        windowIcon = null
        activeScreen = surface
        isWindowOpen = true
        keepWindowOpenAfterExit = keepOpen
        _frameState.value = PygameFrameState(
            isOpen = true,
            title = title,
            width = surface.width,
            height = surface.height,
            bgColorArgb = surface.bgColorArgb,
            ops = surface.ops.toList(),
            fps = 0f,
            frameCount = _frameState.value.frameCount + 1L,
            iconBitmap = null,
            isStaticPlot = false,
            sourceLabel = sourceLabel
        )
    }

    fun pollEvents(): List<PyInstance> {
        val out = mutableListOf<PyInstance>()
        while (true) {
            val ev = eventQueue.poll() ?: break
            out.add(ev)
        }
        return out
    }

    fun requestQuit() {
        quitRequested = true
        eventQueue.offer(makeEvent(QUIT))
    }

    fun enqueueResizeEvent(width: Int, height: Int) {
        val w = width.toLong().coerceAtLeast(1L)
        val h = height.toLong().coerceAtLeast(1L)
        eventQueue.offer(
            makeEvent(
                type = VIDEORESIZE,
                extra = mapOf(
                    "w" to w,
                    "h" to h,
                    "size" to PyTuple(listOf(w, h))
                )
            )
        )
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
        return screen.copySurface()
    }

    private fun makeEvent(type: Long, extra: Map<String, Any?> = emptyMap()): PyInstance {
        val fields = linkedMapOf<String, Any?>("type" to type)
        fields.putAll(extra)
        return PyInstance(eventClass, fields)
    }

    fun buildPygameModule(workspaceDir: File?, interp: PythonInterpreter? = null): PyModule {
        val members = linkedMapOf<String, Any?>()

        members["QUIT"] = QUIT
        members["KEYDOWN"] = KEYDOWN
        members["KEYUP"] = KEYUP
        members["MOUSEMOTION"] = MOUSEMOTION
        members["MOUSEBUTTONDOWN"] = MOUSEBUTTONDOWN
        members["MOUSEBUTTONUP"] = MOUSEBUTTONUP
        members["VIDEORESIZE"] = VIDEORESIZE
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
        members["SCALED"] = 512L
        members["NOFRAME"] = 32L
        members["FULLSCREEN"] = -2147483648L
        members["SRCALPHA"] = 65536L

        // pygame.Color class (supports Color(r, g, b[, a]), Color("#hex"), and Color.from_hex("#hex"))
        val colorCls = PyClass("Color", emptyList(), linkedMapOf())
        fun makeColorInstance(argb: Int): PyInstance {
            val r = Color.red(argb).toLong()
            val g = Color.green(argb).toLong()
            val b = Color.blue(argb).toLong()
            val a = Color.alpha(argb).toLong()
            return PyInstance(
                colorCls,
                linkedMapOf(
                    "r" to r,
                    "g" to g,
                    "b" to b,
                    "a" to a,
                    "_argb" to argb,
                    "_backing_list" to listOf(r, g, b, a)
                )
            )
        }
        colorCls.members["__getitem__"] = PyBuiltin("__getitem__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin 0L
            val list = self.fields["_backing_list"] as? List<*> ?: return@PyBuiltin 0L
            var idx = PythonStdlib.toLong(args.getOrNull(1)).toInt()
            if (idx < 0) idx += list.size
            list.getOrNull(idx) ?: throw PyInterpreterException("IndexError: Color index out of range", 0, "IndexError")
        }
        colorCls.members["__len__"] = PyBuiltin("__len__") { _, _ -> 4L }
        colorCls.members["__str__"] = PyBuiltin("__str__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin "(0, 0, 0, 255)"
            "(${self.fields["r"]}, ${self.fields["g"]}, ${self.fields["b"]}, ${self.fields["a"]})"
        }
        colorCls.members["from_hex"] = PyBuiltin("from_hex", isStatic = true) { args, _ ->
            val hex = args.firstOrNull()?.toString() ?: "#000000"
            makeColorInstance(parseHexColorString(hex))
        }
        colorCls.members["__call_override__"] = PyBuiltin("Color") { args, _ ->
            val c = if (args.size == 1) parsePyColor(args[0]) else parsePyColor(args)
            makeColorInstance(c)
        }

        // pygame.math module + Vector2
        val mathMod = buildMathModule()
        members["math"] = mathMod
        members["Vector2"] = mathMod.members["Vector2"]

        members["init"] = PyBuiltin("init") { _, _ ->
            startMillis = System.currentTimeMillis()
            quitRequested = false
            PyTuple(listOf(6L, 0L))
        }
        members["quit"] = PyBuiltin("quit") { _, _ ->
            closePygameWindow()
            null
        }
        members["Rect"] = PyBuiltin("Rect") { args, _ ->
            parseRectConstructorArgs(args)
        }
        members["FRect"] = PyBuiltin("FRect") { args, _ ->
            parseRectConstructorArgs(args)
        }
        members["Surface"] = PyBuiltin("Surface") { args, _ ->
            val (w, h) = parseSizePair(args.firstOrNull(), 200, 200)
            PySurfaceData(w.coerceIn(1, 2048), h.coerceIn(1, 2048), Color.TRANSPARENT)
        }
        members["Color"] = colorCls

        // pygame.display
        val displayInfoCls = PyClass("DisplayInfo", emptyList(), linkedMapOf())
        members["display"] = PyModule("pygame.display", linkedMapOf(
            "set_mode" to PyBuiltin("set_mode") { args, _ ->
                val (w, h) = parseSizePair(args.firstOrNull(), 480, 640)
                val screen = PySurfaceData(w.coerceIn(64, 1920), h.coerceIn(64, 1920), Color.BLACK)
                activeScreen = screen
                isWindowOpen = true
                keepWindowOpenAfterExit = false
                _frameState.value = PygameFrameState(
                    isOpen = true,
                    title = windowTitle,
                    width = screen.width,
                    height = screen.height,
                    bgColorArgb = screen.bgColorArgb,
                    ops = emptyList(),
                    fps = _frameState.value.fps,
                    frameCount = _frameState.value.frameCount,
                    iconBitmap = windowIcon,
                    isStaticPlot = false
                )
                screen
            },
            "set_caption" to PyBuiltin("set_caption") { args, _ ->
                windowTitle = args.firstOrNull()?.toString() ?: "Pygame Window"
                _frameState.value = _frameState.value.copy(title = windowTitle)
                null
            },
            "set_icon" to PyBuiltin("set_icon") { args, _ ->
                val surf = args.firstOrNull() as? PySurfaceData
                if (surf != null) {
                    val icon = surf.bitmap ?: runCatching { surf.renderToBitmap() }.getOrNull()
                    windowIcon = icon
                    _frameState.value = _frameState.value.copy(iconBitmap = icon)
                }
                null
            },
            "get_current_refresh_rate" to PyBuiltin("get_current_refresh_rate") { _, _ -> 60L },
            "get_desktop_sizes" to PyBuiltin("get_desktop_sizes") { _, _ ->
                mutableListOf(PyTuple(listOf(1280L, 720L)))
            },
            "Info" to PyBuiltin("Info") { _, _ ->
                val cur = activeScreen
                PyInstance(
                    displayInfoCls,
                    linkedMapOf(
                        "current_w" to (cur?.width?.toLong() ?: 1280L),
                        "current_h" to (cur?.height?.toLong() ?: 720L)
                    )
                )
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
                PyRectData(min(x1, x2), min(y1, y2), max(1f, abs(x2 - x1)), max(1f, abs(y2 - y1)))
            },
            "aaline" to PyBuiltin("aaline") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val color = parsePyColor(args.getOrNull(1))
                val (x1, y1) = parsePointPair(args.getOrNull(2))
                val (x2, y2) = parsePointPair(args.getOrNull(3))
                surf.ops.add(PyDrawOp.Line(x1, y1, x2, y2, color, 1.5f))
                PyRectData(min(x1, x2), min(y1, y2), max(1f, abs(x2 - x1)), max(1f, abs(y2 - y1)))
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

        // pygame.gfxdraw
        members["gfxdraw"] = buildGfxDrawModule()

        // pygame.transform
        members["transform"] = buildTransformModule()

        // pygame.sprite
        members["sprite"] = buildSpriteModule(interp)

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
                        val dtNs = (nowNs - lastTickNs).coerceIn(1_000_000L, 250_000_000L)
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
            "load" to PyBuiltin("load") { args, _ ->
                val path = args.firstOrNull()?.toString()
                    ?: throw PyInterpreterException("TypeError: pygame.image.load() missing filename", 0, "TypeError")
                val file = resolveWorkspaceFile(workspaceDir, path, interp?.sandboxedExtensionMode == true)
                if (!file.exists() || !file.isFile) {
                    throw PyInterpreterException(
                        "FileNotFoundError: No file '$path' found in project (import files/folders in Sidebar)",
                        0,
                        "FileNotFoundError"
                    )
                }
                val bmp = decodeBitmapBounded(file)
                    ?: throw PyInterpreterException("RuntimeError: Unable to decode image '${file.name}'", 0, "RuntimeError")
                PySurfaceData(
                    width = bmp.width.coerceIn(1, 2048),
                    height = bmp.height.coerceIn(1, 2048),
                    bgColorArgb = Color.TRANSPARENT,
                    bitmap = bmp
                )
            },
            "save" to PyBuiltin("save") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val path = args.getOrNull(1)?.toString() ?: "frame.png"
                val outFile = resolveWorkspaceFile(workspaceDir, path, interp?.sandboxedExtensionMode == true)
                surf.saveToFile(outFile)
                null
            }
        ))

        return PyModule("pygame", members)
    }

    private fun buildMathModule(): PyModule {
        val vec2Cls = PyClass("Vector2", emptyList(), linkedMapOf())

        fun extractXY(arg: Any?): Pair<Double, Double> = when (arg) {
            is PyInstance -> {
                val vx = arg.fields["x"]
                val vy = arg.fields["y"]
                if (vx != null && vy != null) {
                    PythonStdlib.toDouble(vx) to PythonStdlib.toDouble(vy)
                } else 0.0 to 0.0
            }
            is List<*> -> PythonStdlib.toDouble(arg.getOrNull(0)) to PythonStdlib.toDouble(arg.getOrNull(1))
            is Number -> arg.toDouble() to arg.toDouble()
            else -> 0.0 to 0.0
        }

        fun makeVec2(x: Double, y: Double): PyInstance =
            PyInstance(vec2Cls, linkedMapOf("x" to x, "y" to y))

        fun vecX(inst: PyInstance): Double = PythonStdlib.toDouble(inst.fields["x"])
        fun vecY(inst: PyInstance): Double = PythonStdlib.toDouble(inst.fields["y"])
        fun setVec(inst: PyInstance, x: Double, y: Double) {
            inst.fields["x"] = x
            inst.fields["y"] = y
        }

        vec2Cls.members["__init__"] = PyBuiltin("__init__") { args, kwargs ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val positional = args.drop(1)
            val (x, y) = when {
                kwargs.containsKey("x") || kwargs.containsKey("y") ->
                    PythonStdlib.toDouble(kwargs["x"]) to PythonStdlib.toDouble(kwargs["y"])
                positional.isEmpty() -> 0.0 to 0.0
                positional.size == 1 -> extractXY(positional[0])
                else -> PythonStdlib.toDouble(positional[0]) to PythonStdlib.toDouble(positional[1])
            }
            setVec(self, x, y)
            null
        }
        vec2Cls.members["update"] = PyBuiltin("update") { args, kwargs ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val positional = args.drop(1)
            val (x, y) = when {
                kwargs.containsKey("x") || kwargs.containsKey("y") ->
                    PythonStdlib.toDouble(kwargs["x"]) to PythonStdlib.toDouble(kwargs["y"])
                positional.isEmpty() -> 0.0 to 0.0
                positional.size == 1 -> extractXY(positional[0])
                else -> PythonStdlib.toDouble(positional[0]) to PythonStdlib.toDouble(positional[1])
            }
            setVec(self, x, y)
            null
        }
        vec2Cls.members["copy"] = PyBuiltin("copy") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin makeVec2(0.0, 0.0)
            makeVec2(vecX(self), vecY(self))
        }
        vec2Cls.members["length"] = PyBuiltin("length") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin 0.0
            hypot(vecX(self), vecY(self))
        }
        vec2Cls.members["magnitude"] = vec2Cls.members["length"]
        vec2Cls.members["length_squared"] = PyBuiltin("length_squared") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin 0.0
            val vx = vecX(self); val vy = vecY(self)
            vx * vx + vy * vy
        }
        vec2Cls.members["magnitude_squared"] = vec2Cls.members["length_squared"]
        vec2Cls.members["normalize"] = PyBuiltin("normalize") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin makeVec2(0.0, 0.0)
            val vx = vecX(self); val vy = vecY(self)
            val len = hypot(vx, vy)
            if (len == 0.0) makeVec2(0.0, 0.0) else makeVec2(vx / len, vy / len)
        }
        vec2Cls.members["normalize_ip"] = PyBuiltin("normalize_ip") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val vx = vecX(self); val vy = vecY(self)
            val len = hypot(vx, vy)
            if (len != 0.0) setVec(self, vx / len, vy / len)
            null
        }
        vec2Cls.members["scale_to_length"] = PyBuiltin("scale_to_length") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val targetLen = PythonStdlib.toDouble(args.getOrNull(1))
            val vx = vecX(self); val vy = vecY(self)
            val len = hypot(vx, vy)
            if (len != 0.0) {
                val factor = targetLen / len
                setVec(self, vx * factor, vy * factor)
            }
            null
        }
        vec2Cls.members["clamp_magnitude"] = PyBuiltin("clamp_magnitude") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin makeVec2(0.0, 0.0)
            val rest = args.drop(1)
            val minLen: Double
            val maxLen: Double
            if (rest.size >= 2) {
                minLen = PythonStdlib.toDouble(rest[0]).coerceAtLeast(0.0)
                maxLen = PythonStdlib.toDouble(rest[1]).coerceAtLeast(minLen)
            } else {
                minLen = 0.0
                maxLen = PythonStdlib.toDouble(rest.getOrNull(0)).coerceAtLeast(0.0)
            }
            val vx = vecX(self); val vy = vecY(self)
            val len = hypot(vx, vy)
            if (len == 0.0) makeVec2(0.0, 0.0)
            else if (len > maxLen) makeVec2(vx * (maxLen / len), vy * (maxLen / len))
            else if (len < minLen) makeVec2(vx * (minLen / len), vy * (minLen / len))
            else makeVec2(vx, vy)
        }
        vec2Cls.members["clamp_magnitude_ip"] = PyBuiltin("clamp_magnitude_ip") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val rest = args.drop(1)
            val minLen: Double
            val maxLen: Double
            if (rest.size >= 2) {
                minLen = PythonStdlib.toDouble(rest[0]).coerceAtLeast(0.0)
                maxLen = PythonStdlib.toDouble(rest[1]).coerceAtLeast(minLen)
            } else {
                minLen = 0.0
                maxLen = PythonStdlib.toDouble(rest.getOrNull(0)).coerceAtLeast(0.0)
            }
            val vx = vecX(self); val vy = vecY(self)
            val len = hypot(vx, vy)
            if (len > 0.0) {
                if (len > maxLen) setVec(self, vx * (maxLen / len), vy * (maxLen / len))
                else if (len < minLen) setVec(self, vx * (minLen / len), vy * (minLen / len))
            }
            null
        }
        // Works as BOTH `v1.distance_to(v2)` (PyBoundBuiltin passes [v1, v2]) AND `Vector2.distance_to(v1, v2)`
        vec2Cls.members["distance_to"] = PyBuiltin("distance_to") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val (bx, by) = extractXY(args.getOrNull(1))
            hypot(bx - ax, by - ay)
        }
        vec2Cls.members["distance_squared_to"] = PyBuiltin("distance_squared_to") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val (bx, by) = extractXY(args.getOrNull(1))
            val dx = bx - ax; val dy = by - ay
            dx * dx + dy * dy
        }
        vec2Cls.members["dot"] = PyBuiltin("dot") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val (bx, by) = extractXY(args.getOrNull(1))
            ax * bx + ay * by
        }
        vec2Cls.members["cross"] = PyBuiltin("cross") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val (bx, by) = extractXY(args.getOrNull(1))
            ax * by - ay * bx
        }
        vec2Cls.members["angle_to"] = PyBuiltin("angle_to") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val (bx, by) = extractXY(args.getOrNull(1))
            Math.toDegrees(atan2(by, bx) - atan2(ay, ax))
        }
        vec2Cls.members["rotate"] = PyBuiltin("rotate") { args, _ ->
            val (vx, vy) = extractXY(args.getOrNull(0))
            val rad = Math.toRadians(PythonStdlib.toDouble(args.getOrNull(1)))
            val c = cos(rad); val s = sin(rad)
            makeVec2(vx * c - vy * s, vx * s + vy * c)
        }
        vec2Cls.members["rotate_ip"] = PyBuiltin("rotate_ip") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val vx = vecX(self); val vy = vecY(self)
            val rad = Math.toRadians(PythonStdlib.toDouble(args.getOrNull(1)))
            val c = cos(rad); val s = sin(rad)
            setVec(self, vx * c - vy * s, vx * s + vy * c)
            null
        }
        vec2Cls.members["rotate_rad"] = PyBuiltin("rotate_rad") { args, _ ->
            val (vx, vy) = extractXY(args.getOrNull(0))
            val rad = PythonStdlib.toDouble(args.getOrNull(1))
            val c = cos(rad); val s = sin(rad)
            makeVec2(vx * c - vy * s, vx * s + vy * c)
        }
        vec2Cls.members["rotate_rad_ip"] = PyBuiltin("rotate_rad_ip") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val vx = vecX(self); val vy = vecY(self)
            val rad = PythonStdlib.toDouble(args.getOrNull(1))
            val c = cos(rad); val s = sin(rad)
            setVec(self, vx * c - vy * s, vx * s + vy * c)
            null
        }
        vec2Cls.members["lerp"] = PyBuiltin("lerp") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val (bx, by) = extractXY(args.getOrNull(1))
            val t = PythonStdlib.toDouble(args.getOrNull(2))
            makeVec2(ax + (bx - ax) * t, ay + (by - ay) * t)
        }
        vec2Cls.members["reflect"] = PyBuiltin("reflect") { args, _ ->
            val (vx, vy) = extractXY(args.getOrNull(0))
            val (nx, ny) = extractXY(args.getOrNull(1))
            val dot = vx * nx + vy * ny
            makeVec2(vx - 2.0 * dot * nx, vy - 2.0 * dot * ny)
        }
        vec2Cls.members["__add__"] = PyBuiltin("__add__") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val (bx, by) = extractXY(args.getOrNull(1))
            makeVec2(ax + bx, ay + by)
        }
        vec2Cls.members["__radd__"] = PyBuiltin("__radd__") { args, _ ->
            val (bx, by) = extractXY(args.getOrNull(0))
            val (ax, ay) = extractXY(args.getOrNull(1))
            makeVec2(ax + bx, ay + by)
        }
        vec2Cls.members["__sub__"] = PyBuiltin("__sub__") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val (bx, by) = extractXY(args.getOrNull(1))
            makeVec2(ax - bx, ay - by)
        }
        vec2Cls.members["__rsub__"] = PyBuiltin("__rsub__") { args, _ ->
            val (bx, by) = extractXY(args.getOrNull(0))
            val (ax, ay) = extractXY(args.getOrNull(1))
            makeVec2(ax - bx, ay - by)
        }
        vec2Cls.members["__mul__"] = PyBuiltin("__mul__") { args, _ ->
            val self = args.getOrNull(0)
            val other = args.getOrNull(1)
            val (ax, ay) = extractXY(self)
            if (other is Number) {
                val s = other.toDouble()
                makeVec2(ax * s, ay * s)
            } else {
                val (bx, by) = extractXY(other)
                ax * bx + ay * by
            }
        }
        vec2Cls.members["__rmul__"] = PyBuiltin("__rmul__") { args, _ ->
            val self = args.getOrNull(0)
            val other = args.getOrNull(1)
            val (bx, by) = extractXY(self)
            if (other is Number) {
                val s = other.toDouble()
                makeVec2(bx * s, by * s)
            } else {
                val (ax, ay) = extractXY(other)
                ax * bx + ay * by
            }
        }
        vec2Cls.members["__truediv__"] = PyBuiltin("__truediv__") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val d = PythonStdlib.toDouble(args.getOrNull(1))
            if (d == 0.0) throw PyInterpreterException("ZeroDivisionError: Vector2 division by zero", 0, "ZeroDivisionError")
            makeVec2(ax / d, ay / d)
        }
        vec2Cls.members["__floordiv__"] = PyBuiltin("__floordiv__") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            val d = PythonStdlib.toDouble(args.getOrNull(1))
            if (d == 0.0) throw PyInterpreterException("ZeroDivisionError: Vector2 floor division by zero", 0, "ZeroDivisionError")
            makeVec2(kotlin.math.floor(ax / d), kotlin.math.floor(ay / d))
        }
        vec2Cls.members["__neg__"] = PyBuiltin("__neg__") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            makeVec2(-ax, -ay)
        }
        vec2Cls.members["__pos__"] = PyBuiltin("__pos__") { args, _ ->
            val (ax, ay) = extractXY(args.getOrNull(0))
            makeVec2(ax, ay)
        }
        vec2Cls.members["__eq__"] = PyBuiltin("__eq__") { args, _ ->
            val left = args.getOrNull(0)
            val right = args.getOrNull(1)
            if (right !is PyInstance && right !is List<*>) return@PyBuiltin false
            if (right is List<*> && right.size != 2) return@PyBuiltin false
            if (right is PyInstance && right.pyClass !== vec2Cls && !right.fields.containsKey("x")) return@PyBuiltin false
            val (ax, ay) = extractXY(left)
            val (bx, by) = extractXY(right)
            abs(ax - bx) < 1e-6 && abs(ay - by) < 1e-6
        }
        vec2Cls.members["__getitem__"] = PyBuiltin("__getitem__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin 0.0
            var idx = PythonStdlib.toLong(args.getOrNull(1)).toInt()
            if (idx < 0) idx += 2
            when (idx) {
                0 -> vecX(self)
                1 -> vecY(self)
                else -> throw PyInterpreterException("IndexError: Vector2 index out of range", 0, "IndexError")
            }
        }
        vec2Cls.members["__setitem__"] = PyBuiltin("__setitem__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            var idx = PythonStdlib.toLong(args.getOrNull(1)).toInt()
            if (idx < 0) idx += 2
            val valD = PythonStdlib.toDouble(args.getOrNull(2))
            when (idx) {
                0 -> self.fields["x"] = valD
                1 -> self.fields["y"] = valD
                else -> throw PyInterpreterException("IndexError: Vector2 index out of range", 0, "IndexError")
            }
            null
        }
        vec2Cls.members["__len__"] = PyBuiltin("__len__") { _, _ -> 2L }
        vec2Cls.members["__iter__"] = PyBuiltin("__iter__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin emptyList<Double>()
            listOf(vecX(self), vecY(self))
        }
        vec2Cls.members["__str__"] = PyBuiltin("__str__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin "[0, 0]"
            "[${vecX(self)}, ${vecY(self)}]"
        }

        return PyModule("pygame.math", linkedMapOf(
            "Vector2" to vec2Cls,
            "lerp" to PyBuiltin("lerp") { args, _ ->
                val a = PythonStdlib.toDouble(args.getOrNull(0))
                val b = PythonStdlib.toDouble(args.getOrNull(1))
                val t = PythonStdlib.toDouble(args.getOrNull(2))
                a + (b - a) * t
            },
            "clamp" to PyBuiltin("clamp") { args, _ ->
                val v = PythonStdlib.toDouble(args.getOrNull(0))
                val lo = PythonStdlib.toDouble(args.getOrNull(1))
                val hi = PythonStdlib.toDouble(args.getOrNull(2))
                v.coerceIn(lo, hi)
            }
        ))
    }

    private fun buildTransformModule(): PyModule {
        fun applyRotozoom(src: PySurfaceData, angleDeg: Float, scaleVal: Float): PySurfaceData {
            val baseBmp = src.bitmap ?: src.renderToBitmap()
            val newRot = src.rotationDeg - angleDeg
            val newScaleX = src.bitmapScaleX * scaleVal
            val newScaleY = src.bitmapScaleY * scaleVal
            val bw = baseBmp.width * abs(newScaleX)
            val bh = baseBmp.height * abs(newScaleY)
            val rad = Math.toRadians(newRot.toDouble())
            val cosA = abs(cos(rad))
            val sinA = abs(sin(rad))
            val newW = (bw * cosA + bh * sinA).roundToInt().coerceAtLeast(1)
            val newH = (bw * sinA + bh * cosA).roundToInt().coerceAtLeast(1)
            return PySurfaceData(
                width = newW,
                height = newH,
                bgColorArgb = Color.TRANSPARENT,
                bitmap = baseBmp,
                rotationDeg = newRot,
                bitmapScaleX = newScaleX,
                bitmapScaleY = newScaleY
            )
        }

        return PyModule("pygame.transform", linkedMapOf(
            "rotozoom" to PyBuiltin("rotozoom") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val angle = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val scale = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                applyRotozoom(surf, angle, scale)
            },
            "rotate" to PyBuiltin("rotate") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val angle = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                applyRotozoom(surf, angle, 1f)
            },
            "scale" to PyBuiltin("scale") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val (tw, th) = parseSizePair(args.getOrNull(1), surf.width, surf.height)
                val baseBmp = surf.bitmap ?: surf.renderToBitmap()
                PySurfaceData(
                    width = tw,
                    height = th,
                    bgColorArgb = Color.TRANSPARENT,
                    bitmap = baseBmp,
                    rotationDeg = surf.rotationDeg,
                    bitmapScaleX = tw.toFloat() / baseBmp.width.coerceAtLeast(1).toFloat(),
                    bitmapScaleY = th.toFloat() / baseBmp.height.coerceAtLeast(1).toFloat()
                )
            },
            "smoothscale" to PyBuiltin("smoothscale") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val (tw, th) = parseSizePair(args.getOrNull(1), surf.width, surf.height)
                val baseBmp = surf.bitmap ?: surf.renderToBitmap()
                PySurfaceData(
                    width = tw,
                    height = th,
                    bgColorArgb = Color.TRANSPARENT,
                    bitmap = baseBmp,
                    rotationDeg = surf.rotationDeg,
                    bitmapScaleX = tw.toFloat() / baseBmp.width.coerceAtLeast(1).toFloat(),
                    bitmapScaleY = th.toFloat() / baseBmp.height.coerceAtLeast(1).toFloat()
                )
            },
            "flip" to PyBuiltin("flip") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val flipX = PythonStdlib.isTruthy(args.getOrNull(1))
                val flipY = PythonStdlib.isTruthy(args.getOrNull(2))
                val baseBmp = surf.bitmap ?: surf.renderToBitmap()
                PySurfaceData(
                    width = surf.width,
                    height = surf.height,
                    bgColorArgb = Color.TRANSPARENT,
                    bitmap = baseBmp,
                    rotationDeg = surf.rotationDeg,
                    bitmapScaleX = if (flipX) -surf.bitmapScaleX else surf.bitmapScaleX,
                    bitmapScaleY = if (flipY) -surf.bitmapScaleY else surf.bitmapScaleY
                )
            }
        ))
    }

    private fun buildGfxDrawModule(): PyModule {
        return PyModule("pygame.gfxdraw", linkedMapOf(
            "circle" to PyBuiltin("circle") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData
                    ?: throw PyInterpreterException("TypeError: argument 1 must be pygame.Surface", 0, "TypeError")
                val x = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val y = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val r = PythonStdlib.toDouble(args.getOrNull(3)).toFloat().coerceAtLeast(0f)
                val color = parsePyColor(args.getOrNull(4))
                surf.ops.add(PyDrawOp.Circle(x, y, r, color, strokeWidth = 1.5f))
                null
            },
            "aacircle" to PyBuiltin("aacircle") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val x = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val y = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val r = PythonStdlib.toDouble(args.getOrNull(3)).toFloat().coerceAtLeast(0f)
                val color = parsePyColor(args.getOrNull(4))
                surf.ops.add(PyDrawOp.Circle(x, y, r, color, strokeWidth = 1.5f))
                null
            },
            "filled_circle" to PyBuiltin("filled_circle") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val x = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val y = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val r = PythonStdlib.toDouble(args.getOrNull(3)).toFloat().coerceAtLeast(0f)
                val color = parsePyColor(args.getOrNull(4))
                surf.ops.add(PyDrawOp.Circle(x, y, r, color, strokeWidth = 0f))
                null
            },
            "box" to PyBuiltin("box") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val r = coerceRect(args.getOrNull(1))
                val color = parsePyColor(args.getOrNull(2))
                surf.ops.add(PyDrawOp.FillRect(r.x, r.y, r.w, r.h, color, 0f))
                null
            },
            "rectangle" to PyBuiltin("rectangle") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val r = coerceRect(args.getOrNull(1))
                val color = parsePyColor(args.getOrNull(2))
                surf.ops.add(PyDrawOp.FillRect(r.x, r.y, r.w, r.h, color, 1.5f))
                null
            },
            "line" to PyBuiltin("line") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val x1 = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val y1 = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val x2 = PythonStdlib.toDouble(args.getOrNull(3)).toFloat()
                val y2 = PythonStdlib.toDouble(args.getOrNull(4)).toFloat()
                val color = parsePyColor(args.getOrNull(5))
                surf.ops.add(PyDrawOp.Line(x1, y1, x2, y2, color, 1.5f))
                null
            },
            "hline" to PyBuiltin("hline") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val x1 = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val x2 = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val y = PythonStdlib.toDouble(args.getOrNull(3)).toFloat()
                val color = parsePyColor(args.getOrNull(4))
                surf.ops.add(PyDrawOp.Line(x1, y, x2, y, color, 1.5f))
                null
            },
            "vline" to PyBuiltin("vline") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val x = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val y1 = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val y2 = PythonStdlib.toDouble(args.getOrNull(3)).toFloat()
                val color = parsePyColor(args.getOrNull(4))
                surf.ops.add(PyDrawOp.Line(x, y1, x, y2, color, 1.5f))
                null
            },
            "pixel" to PyBuiltin("pixel") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val x = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val y = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val color = parsePyColor(args.getOrNull(3))
                surf.ops.add(PyDrawOp.FillRect(x, y, 1.5f, 1.5f, color, 0f))
                null
            },
            "polygon" to PyBuiltin("polygon") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val pts = parsePointList(args.getOrNull(1))
                val color = parsePyColor(args.getOrNull(2))
                surf.ops.add(PyDrawOp.Polygon(pts, color, 1.5f))
                null
            },
            "filled_polygon" to PyBuiltin("filled_polygon") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val pts = parsePointList(args.getOrNull(1))
                val color = parsePyColor(args.getOrNull(2))
                surf.ops.add(PyDrawOp.Polygon(pts, color, 0f))
                null
            },
            "ellipse" to PyBuiltin("ellipse") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val cx = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val cy = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val rx = PythonStdlib.toDouble(args.getOrNull(3)).toFloat()
                val ry = PythonStdlib.toDouble(args.getOrNull(4)).toFloat()
                val color = parsePyColor(args.getOrNull(5))
                surf.ops.add(PyDrawOp.Ellipse(cx - rx, cy - ry, rx * 2f, ry * 2f, color, 1.5f))
                null
            },
            "aaellipse" to PyBuiltin("aaellipse") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val cx = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val cy = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val rx = PythonStdlib.toDouble(args.getOrNull(3)).toFloat()
                val ry = PythonStdlib.toDouble(args.getOrNull(4)).toFloat()
                val color = parsePyColor(args.getOrNull(5))
                surf.ops.add(PyDrawOp.Ellipse(cx - rx, cy - ry, rx * 2f, ry * 2f, color, 1.5f))
                null
            },
            "filled_ellipse" to PyBuiltin("filled_ellipse") { args, _ ->
                val surf = args.getOrNull(0) as? PySurfaceData ?: return@PyBuiltin null
                val cx = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                val cy = PythonStdlib.toDouble(args.getOrNull(2)).toFloat()
                val rx = PythonStdlib.toDouble(args.getOrNull(3)).toFloat()
                val ry = PythonStdlib.toDouble(args.getOrNull(4)).toFloat()
                val color = parsePyColor(args.getOrNull(5))
                surf.ops.add(PyDrawOp.Ellipse(cx - rx, cy - ry, rx * 2f, ry * 2f, color, 0f))
                null
            }
        ))
    }

    private fun buildSpriteModule(interp: PythonInterpreter?): PyModule {
        val spriteCls = PyClass("Sprite", emptyList(), linkedMapOf())
        val groupCls = PyClass("Group", emptyList(), linkedMapOf())

        @Suppress("UNCHECKED_CAST")
        fun spriteGroups(sprite: PyInstance): MutableList<PyInstance> {
            return (sprite.fields["_groups"] as? MutableList<PyInstance>)
                ?: mutableListOf<PyInstance>().also { sprite.fields["_groups"] = it }
        }

        @Suppress("UNCHECKED_CAST")
        fun groupSprites(group: PyInstance): MutableList<Any?> {
            return (group.fields["_backing_list"] as? MutableList<Any?>)
                ?: mutableListOf<Any?>().also { group.fields["_backing_list"] = it }
        }

        fun flattenArgs(items: List<Any?>, out: MutableList<PyInstance>) {
            for (item in items) {
                when (item) {
                    is PyInstance -> out.add(item)
                    is Iterable<*> -> flattenArgs(item.toList(), out)
                }
            }
        }

        fun addSpriteToGroup(sprite: PyInstance, group: PyInstance) {
            val list = groupSprites(group)
            if (list.none { it === sprite }) list.add(sprite)
            val groups = spriteGroups(sprite)
            if (groups.none { it === group }) groups.add(group)
        }

        fun removeSpriteFromGroup(sprite: PyInstance, group: PyInstance) {
            groupSprites(group).removeAll { it === sprite }
            spriteGroups(sprite).removeAll { it === group }
        }

        spriteCls.members["__init__"] = PyBuiltin("__init__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            self.fields.putIfAbsent("_groups", mutableListOf<PyInstance>())
            val groups = mutableListOf<PyInstance>()
            flattenArgs(args.drop(1), groups)
            for (g in groups) addSpriteToGroup(self, g)
            null
        }
        spriteCls.members["add"] = PyBuiltin("add") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val groups = mutableListOf<PyInstance>()
            flattenArgs(args.drop(1), groups)
            for (g in groups) addSpriteToGroup(self, g)
            null
        }
        spriteCls.members["remove"] = PyBuiltin("remove") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val groups = mutableListOf<PyInstance>()
            flattenArgs(args.drop(1), groups)
            for (g in groups) removeSpriteFromGroup(self, g)
            null
        }
        spriteCls.members["kill"] = PyBuiltin("kill") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            for (g in spriteGroups(self).toList()) {
                removeSpriteFromGroup(self, g)
            }
            null
        }
        spriteCls.members["alive"] = PyBuiltin("alive") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin false
            spriteGroups(self).isNotEmpty()
        }
        spriteCls.members["groups"] = PyBuiltin("groups") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin mutableListOf<Any?>()
            spriteGroups(self).toMutableList<Any?>()
        }
        spriteCls.members["update"] = PyBuiltin("update") { _, _ -> null }

        groupCls.members["__init__"] = PyBuiltin("__init__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            self.fields.putIfAbsent("_backing_list", mutableListOf<Any?>())
            val sprites = mutableListOf<PyInstance>()
            flattenArgs(args.drop(1), sprites)
            for (s in sprites) addSpriteToGroup(s, self)
            null
        }
        groupCls.members["add"] = PyBuiltin("add") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val sprites = mutableListOf<PyInstance>()
            flattenArgs(args.drop(1), sprites)
            for (s in sprites) addSpriteToGroup(s, self)
            null
        }
        groupCls.members["remove"] = PyBuiltin("remove") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val sprites = mutableListOf<PyInstance>()
            flattenArgs(args.drop(1), sprites)
            for (s in sprites) removeSpriteFromGroup(s, self)
            null
        }
        groupCls.members["empty"] = PyBuiltin("empty") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            for (s in groupSprites(self).filterIsInstance<PyInstance>().toList()) {
                removeSpriteFromGroup(s, self)
            }
            null
        }
        groupCls.members["has"] = PyBuiltin("has") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin false
            val list = groupSprites(self)
            val targets = mutableListOf<PyInstance>()
            flattenArgs(args.drop(1), targets)
            targets.all { t -> list.any { it === t } }
        }
        groupCls.members["sprites"] = PyBuiltin("sprites") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin mutableListOf<Any?>()
            groupSprites(self).toMutableList()
        }
        groupCls.members["copy"] = PyBuiltin("copy") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin PyInstance(groupCls, linkedMapOf("_backing_list" to mutableListOf<Any?>()))
            val copyInst = PyInstance(groupCls, linkedMapOf("_backing_list" to mutableListOf<Any?>()))
            groupSprites(self).filterIsInstance<PyInstance>().forEach { addSpriteToGroup(it, copyInst) }
            copyInst
        }
        groupCls.members["__len__"] = PyBuiltin("__len__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin 0L
            groupSprites(self).size.toLong()
        }
        groupCls.members["__iter__"] = PyBuiltin("__iter__") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin emptyList<Any?>()
            groupSprites(self).toList()
        }
        groupCls.members["update"] = PyBuiltin("update") { args, kwargs ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin null
            val callArgs = args.drop(1)
            val snapshot = groupSprites(self).toList()
            for (sprite in snapshot) {
                if (sprite is PyInstance) {
                    val fn = interp?.resolveAttr(sprite, "update", 0)
                    if (fn != null) {
                        interp.callCallable(fn, callArgs, kwargs, 0)
                    }
                }
            }
            null
        }
        groupCls.members["draw"] = PyBuiltin("draw") { args, _ ->
            val self = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin mutableListOf<Any?>()
            val surface = args.getOrNull(1) as? PySurfaceData
                ?: throw PyInterpreterException("TypeError: Group.draw() expects a Surface", 0, "TypeError")
            val drawnRects = mutableListOf<Any?>()
            val snapshot = groupSprites(self)
            for (item in snapshot) {
                val sprite = item as? PyInstance ?: continue
                val img = (sprite.fields["image"] ?: sprite.fields["surf"]) as? PySurfaceData ?: continue
                val rectObj = sprite.fields["rect"]
                val (dx, dy) = when (rectObj) {
                    is PyRectData -> rectObj.x to rectObj.y
                    is List<*> -> PythonStdlib.toDouble(rectObj.getOrNull(0)).toFloat() to PythonStdlib.toDouble(rectObj.getOrNull(1)).toFloat()
                    else -> 0f to 0f
                }
                surface.blitFrom(img, dx, dy)
                drawnRects.add(PyRectData(dx, dy, img.width.toFloat(), img.height.toFloat()))
            }
            drawnRects
        }

        return PyModule("pygame.sprite", linkedMapOf(
            "Sprite" to spriteCls,
            "Group" to groupCls,
            "GroupSingle" to groupCls,
            "RenderPlain" to groupCls,
            "RenderUpdates" to groupCls,
            "spritecollide" to PyBuiltin("spritecollide") { args, _ ->
                val target = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin mutableListOf<Any?>()
                val group = args.getOrNull(1) as? PyInstance ?: return@PyBuiltin mutableListOf<Any?>()
                val doKill = PythonStdlib.isTruthy(args.getOrNull(2))
                val tRect = target.fields["rect"] as? PyRectData ?: return@PyBuiltin mutableListOf<Any?>()
                val hits = mutableListOf<Any?>()
                for (s in groupSprites(group).toList()) {
                    val inst = s as? PyInstance ?: continue
                    val r = inst.fields["rect"] as? PyRectData ?: continue
                    if (tRect.collidesWith(r)) {
                        hits.add(inst)
                        if (doKill) {
                            for (g in spriteGroups(inst).toList()) removeSpriteFromGroup(inst, g)
                        }
                    }
                }
                hits
            },
            "groupcollide" to PyBuiltin("groupcollide") { args, _ ->
                val g1 = args.getOrNull(0) as? PyInstance ?: return@PyBuiltin linkedMapOf<Any?, Any?>()
                val g2 = args.getOrNull(1) as? PyInstance ?: return@PyBuiltin linkedMapOf<Any?, Any?>()
                val kill1 = PythonStdlib.isTruthy(args.getOrNull(2))
                val kill2 = PythonStdlib.isTruthy(args.getOrNull(3))
                val out = linkedMapOf<Any?, Any?>()
                for (s1 in groupSprites(g1).filterIsInstance<PyInstance>().toList()) {
                    val r1 = s1.fields["rect"] as? PyRectData ?: continue
                    val hits = mutableListOf<Any?>()
                    for (s2 in groupSprites(g2).filterIsInstance<PyInstance>().toList()) {
                        val r2 = s2.fields["rect"] as? PyRectData ?: continue
                        if (r1.collidesWith(r2)) {
                            hits.add(s2)
                            if (kill2) {
                                for (g in spriteGroups(s2).toList()) removeSpriteFromGroup(s2, g)
                            }
                        }
                    }
                    if (hits.isNotEmpty()) {
                        out[s1] = hits
                        if (kill1) {
                            for (g in spriteGroups(s1).toList()) removeSpriteFromGroup(s1, g)
                        }
                    }
                }
                out
            }
        ))
    }

    fun buildPilModule(workspaceDir: File?, sandboxed: Boolean = false): PyModule {
        val imageMod = PyModule("PIL.Image", linkedMapOf(
            "new" to PyBuiltin("new") { args, _ ->
                val (w, h) = parseSizePair(args.getOrNull(1), 256, 256)
                val color = args.getOrNull(2)?.let { parsePyColor(it) } ?: Color.BLACK
                PySurfaceData(w.coerceIn(1, 2048), h.coerceIn(1, 2048), color)
            },
            "open" to PyBuiltin("open") { args, _ ->
                val path = args.firstOrNull()?.toString() ?: ""
                val file = resolveWorkspaceFile(workspaceDir, path, sandboxed)
                if (!file.exists()) throw PyInterpreterException("FileNotFoundError: '$path'", 0, "FileNotFoundError")
                val bmp = decodeBitmapBounded(file)
                    ?: throw PyInterpreterException("RuntimeError: Cannot decode '${file.name}'", 0, "RuntimeError")
                PySurfaceData(bmp.width.coerceIn(1, 2048), bmp.height.coerceIn(1, 2048), Color.TRANSPARENT, bitmap = bmp)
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
            frameCount = _frameState.value.frameCount + 1L,
            iconBitmap = windowIcon
        )
    }

    private fun parseSizePair(arg: Any?, defW: Int, defH: Int): Pair<Int, Int> {
        if (arg is PyInstance && arg.fields.containsKey("x") && arg.fields.containsKey("y")) {
            val w = PythonStdlib.toLong(arg.fields["x"]).toInt()
            val h = PythonStdlib.toLong(arg.fields["y"]).toInt()
            return w.coerceAtLeast(1) to h.coerceAtLeast(1)
        }
        val items = (arg as? List<*>) ?: return defW to defH
        val w = items.getOrNull(0)?.let { PythonStdlib.toLong(it).toInt() } ?: defW
        val h = items.getOrNull(1)?.let { PythonStdlib.toLong(it).toInt() } ?: defH
        return w.coerceAtLeast(1) to h.coerceAtLeast(1)
    }

    private fun parsePointPair(arg: Any?): Pair<Float, Float> {
        if (arg is PyInstance && arg.fields.containsKey("x") && arg.fields.containsKey("y")) {
            val x = PythonStdlib.toDouble(arg.fields["x"]).toFloat()
            val y = PythonStdlib.toDouble(arg.fields["y"]).toFloat()
            return x to y
        }
        val items = (arg as? List<*>) ?: return 0f to 0f
        val x = items.getOrNull(0)?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
        val y = items.getOrNull(1)?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
        return x to y
    }

    private fun parsePointList(arg: Any?): List<Pair<Float, Float>> {
        val items = (arg as? Iterable<*>) ?: return emptyList()
        val list = items.toList()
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
                return PyRectData(min(x1, x2), min(y1, y2), abs(x2 - x1), abs(y2 - y1))
            }
            if (arg.size >= 4) {
                val x1 = PythonStdlib.toDouble(arg[0]).toFloat()
                val y1 = PythonStdlib.toDouble(arg[1]).toFloat()
                val x2 = PythonStdlib.toDouble(arg[2]).toFloat()
                val y2 = PythonStdlib.toDouble(arg[3]).toFloat()
                return PyRectData(min(x1, x2), min(y1, y2), abs(x2 - x1), abs(y2 - y1))
            }
        }
        return PyRectData(0f, 0f, 10f, 10f)
    }
}

private fun parseHexColorString(raw: String): Int {
    val clean = raw.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
    return when (clean.length) {
        6 -> {
            val rgb = clean.toLongOrNull(16)?.toInt() ?: return Color.WHITE
            Color.argb(255, (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
        }
        8 -> {
            val rgba = clean.toLongOrNull(16)?.toInt() ?: return Color.WHITE
            val r = (rgba shr 24) and 0xFF
            val g = (rgba shr 16) and 0xFF
            val b = (rgba shr 8) and 0xFF
            val a = rgba and 0xFF
            Color.argb(a, r, g, b)
        }
        3 -> {
            val r = clean[0].toString().repeat(2).toIntOrNull(16) ?: 255
            val g = clean[1].toString().repeat(2).toIntOrNull(16) ?: 255
            val b = clean[2].toString().repeat(2).toIntOrNull(16) ?: 255
            Color.argb(255, r, g, b)
        }
        4 -> {
            val r = clean[0].toString().repeat(2).toIntOrNull(16) ?: 255
            val g = clean[1].toString().repeat(2).toIntOrNull(16) ?: 255
            val b = clean[2].toString().repeat(2).toIntOrNull(16) ?: 255
            val a = clean[3].toString().repeat(2).toIntOrNull(16) ?: 255
            Color.argb(a, r, g, b)
        }
        else -> Color.WHITE
    }
}

fun parsePyColor(arg: Any?): Int {
    if (arg is Int) return arg
    if (arg is Long) return arg.toInt()
    if (arg is PyInstance) {
        val argb = arg.fields["_argb"]
        if (argb is Int) return argb
        if (arg.fields.containsKey("r") && arg.fields.containsKey("g") && arg.fields.containsKey("b")) {
            val r = PythonStdlib.toLong(arg.fields["r"]).toInt().coerceIn(0, 255)
            val g = PythonStdlib.toLong(arg.fields["g"]).toInt().coerceIn(0, 255)
            val b = PythonStdlib.toLong(arg.fields["b"]).toInt().coerceIn(0, 255)
            val a = arg.fields["a"]?.let { PythonStdlib.toLong(it).toInt().coerceIn(0, 255) } ?: 255
            return Color.argb(a, r, g, b)
        }
    }
    if (arg is List<*>) {
        val r = arg.getOrNull(0)?.let { PythonStdlib.toLong(it).toInt().coerceIn(0, 255) } ?: 255
        val g = arg.getOrNull(1)?.let { PythonStdlib.toLong(it).toInt().coerceIn(0, 255) } ?: 255
        val b = arg.getOrNull(2)?.let { PythonStdlib.toLong(it).toInt().coerceIn(0, 255) } ?: 255
        val a = arg.getOrNull(3)?.let { PythonStdlib.toLong(it).toInt().coerceIn(0, 255) } ?: 255
        return Color.argb(a, r, g, b)
    }
    if (arg is String) {
        val trimmed = arg.trim()
        val named = when (trimmed.lowercase()) {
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
        if (trimmed.startsWith("#") || trimmed.startsWith("0x", ignoreCase = true)) {
            return parseHexColorString(trimmed)
        }
        return runCatching { Color.parseColor(trimmed) }.getOrDefault(Color.WHITE)
    }
    return Color.WHITE
}

fun resolveWorkspaceFile(workspaceDir: File?, path: String, sandboxed: Boolean = false): File {
    return PythonStdlib.resolveFile(workspaceDir, path.trim(), sandboxed)
}

internal fun decodeBitmapBounded(file: File, maxDecodeDim: Int = 2048, maxHeaderDim: Int = 16384): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val rawW = bounds.outWidth
    val rawH = bounds.outHeight
    if (rawW <= 0 || rawH <= 0) {
        return BitmapFactory.decodeFile(file.absolutePath)
    }
    if (rawW > maxHeaderDim || rawH > maxHeaderDim) {
        throw PyInterpreterException(
            "MemoryError: Image dimensions ${rawW}x${rawH} exceed safety limit (${maxHeaderDim}px)",
            0,
            "MemoryError"
        )
    }
    var sampleSize = 1
    while (rawW / sampleSize > maxDecodeDim || rawH / sampleSize > maxDecodeDim) {
        sampleSize *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeFile(file.absolutePath, opts)
}
