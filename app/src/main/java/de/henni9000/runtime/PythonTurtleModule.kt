package de.henni9000.runtime

import android.graphics.Color
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Pure-Kotlin implementation of Python's `turtle` graphics module, rendering onto a
 * scalable [PySurfaceData] shown inside PySlate's aspect-preserving window dialog.
 */
object PythonTurtleModule {

    private class TurtleState(
        var x: Double = 0.0,
        var y: Double = 0.0,
        var headingDeg: Double = 0.0, // standard mode: 0 = east, 90 = north
        var penDown: Boolean = true,
        var penSize: Double = 1.0,
        var penColor: Int = Color.BLACK,
        var fillColor: Int = Color.BLACK,
        var isFilling: Boolean = false,
        var visible: Boolean = true,
        var speedVal: Long = 3L,
        var shapeName: String = "classic"
    ) {
        val fillPoints = mutableListOf<Pair<Float, Float>>()
    }

    fun createModule(interp: PythonInterpreter): PyModule {
        val session = interp.pygameSession ?: PygameSession()
        var width = 640
        var height = 480
        var bgColor = Color.WHITE
        var winTitle = "Python Turtle Graphics"
        var surface = PySurfaceData(width, height, bgColor)
        val turtleCls = PyClass("Turtle", emptyList(), linkedMapOf())
        val screenCls = PyClass("Screen", emptyList(), linkedMapOf())
        val allTurtles = mutableListOf<TurtleState>()
        var windowOpened = false

        fun toScreen(tx: Double, ty: Double): Pair<Float, Float> =
            (width / 2f + tx.toFloat()) to (height / 2f - ty.toFloat())

        fun normalizeAngle(deg: Double): Double {
            var a = deg % 360.0
            if (a < 0.0) a += 360.0
            return a
        }

        fun publishIfOpen(force: Boolean = false) {
            if (force || windowOpened) {
                windowOpened = true
                session.showStaticSurface(surface, winTitle, sourceLabel = "Turtle Graphics")
            }
        }

        fun rebuildSize(newW: Int, newH: Int) {
            width = newW.coerceIn(100, 2048)
            height = newH.coerceIn(100, 2048)
            val oldOps = surface.ops.toList()
            surface = PySurfaceData(width, height, bgColor).apply { ops.addAll(oldOps) }
            publishIfOpen(false)
        }

        fun makeTurtleInstance(): PyInstance {
            val st = TurtleState()
            allTurtles.add(st)

            fun moveTo(nx: Double, ny: Double) {
                val (sx0, sy0) = toScreen(st.x, st.y)
                val (sx1, sy1) = toScreen(nx, ny)
                if (st.penDown) {
                    surface.ops.add(PyDrawOp.Line(sx0, sy0, sx1, sy1, st.penColor, st.penSize.toFloat().coerceAtLeast(1f)))
                }
                if (st.isFilling) {
                    if (st.fillPoints.isEmpty()) st.fillPoints.add(sx0 to sy0)
                    st.fillPoints.add(sx1 to sy1)
                }
                st.x = nx
                st.y = ny
                publishIfOpen(false)
            }

            fun forwardBy(dist: Double) {
                val rad = st.headingDeg * PI / 180.0
                moveTo(st.x + dist * cos(rad), st.y + dist * sin(rad))
            }

            val methods = linkedMapOf<String, Any?>(
                "forward" to PyBuiltin("forward") { args, _ -> forwardBy(PythonStdlib.toDouble(args.firstOrNull())); null },
                "fd" to PyBuiltin("fd") { args, _ -> forwardBy(PythonStdlib.toDouble(args.firstOrNull())); null },
                "backward" to PyBuiltin("backward") { args, _ -> forwardBy(-PythonStdlib.toDouble(args.firstOrNull())); null },
                "bk" to PyBuiltin("bk") { args, _ -> forwardBy(-PythonStdlib.toDouble(args.firstOrNull())); null },
                "back" to PyBuiltin("back") { args, _ -> forwardBy(-PythonStdlib.toDouble(args.firstOrNull())); null },
                "right" to PyBuiltin("right") { args, _ ->
                    st.headingDeg = normalizeAngle(st.headingDeg - PythonStdlib.toDouble(args.firstOrNull()))
                    null
                },
                "rt" to PyBuiltin("rt") { args, _ ->
                    st.headingDeg = normalizeAngle(st.headingDeg - PythonStdlib.toDouble(args.firstOrNull()))
                    null
                },
                "left" to PyBuiltin("left") { args, _ ->
                    st.headingDeg = normalizeAngle(st.headingDeg + PythonStdlib.toDouble(args.firstOrNull()))
                    null
                },
                "lt" to PyBuiltin("lt") { args, _ ->
                    st.headingDeg = normalizeAngle(st.headingDeg + PythonStdlib.toDouble(args.firstOrNull()))
                    null
                },
                "goto" to PyBuiltin("goto") { args, _ ->
                    val (nx, ny) = parseCoordPair(args)
                    moveTo(nx, ny)
                    null
                },
                "setpos" to PyBuiltin("setpos") { args, _ ->
                    val (nx, ny) = parseCoordPair(args)
                    moveTo(nx, ny)
                    null
                },
                "setposition" to PyBuiltin("setposition") { args, _ ->
                    val (nx, ny) = parseCoordPair(args)
                    moveTo(nx, ny)
                    null
                },
                "setx" to PyBuiltin("setx") { args, _ -> moveTo(PythonStdlib.toDouble(args.firstOrNull()), st.y); null },
                "sety" to PyBuiltin("sety") { args, _ -> moveTo(st.x, PythonStdlib.toDouble(args.firstOrNull())); null },
                "home" to PyBuiltin("home") { _, _ -> moveTo(0.0, 0.0); st.headingDeg = 0.0; null },
                "setheading" to PyBuiltin("setheading") { args, _ ->
                    st.headingDeg = normalizeAngle(PythonStdlib.toDouble(args.firstOrNull()))
                    null
                },
                "seth" to PyBuiltin("seth") { args, _ ->
                    st.headingDeg = normalizeAngle(PythonStdlib.toDouble(args.firstOrNull()))
                    null
                },
                "penup" to PyBuiltin("penup") { _, _ -> st.penDown = false; null },
                "pu" to PyBuiltin("pu") { _, _ -> st.penDown = false; null },
                "up" to PyBuiltin("up") { _, _ -> st.penDown = false; null },
                "pendown" to PyBuiltin("pendown") { _, _ -> st.penDown = true; null },
                "pd" to PyBuiltin("pd") { _, _ -> st.penDown = true; null },
                "down" to PyBuiltin("down") { _, _ -> st.penDown = true; null },
                "isdown" to PyBuiltin("isdown") { _, _ -> st.penDown },
                "pensize" to PyBuiltin("pensize") { args, _ ->
                    if (args.isEmpty()) st.penSize
                    else { st.penSize = PythonStdlib.toDouble(args[0]).coerceAtLeast(1.0); null }
                },
                "width" to PyBuiltin("width") { args, _ ->
                    if (args.isEmpty()) st.penSize
                    else { st.penSize = PythonStdlib.toDouble(args[0]).coerceAtLeast(1.0); null }
                },
                "pencolor" to PyBuiltin("pencolor") { args, _ ->
                    if (args.isEmpty()) formatColorName(st.penColor)
                    else { st.penColor = parseTurtleColor(args); null }
                },
                "fillcolor" to PyBuiltin("fillcolor") { args, _ ->
                    if (args.isEmpty()) formatColorName(st.fillColor)
                    else { st.fillColor = parseTurtleColor(args); null }
                },
                "color" to PyBuiltin("color") { args, _ ->
                    when (args.size) {
                        0 -> PyTuple(listOf(formatColorName(st.penColor), formatColorName(st.fillColor)))
                        1 -> {
                            val c = parseTurtleColor(args)
                            st.penColor = c
                            st.fillColor = c
                            null
                        }
                        else -> {
                            st.penColor = parseTurtleColor(listOf(args[0]))
                            st.fillColor = parseTurtleColor(listOf(args[1]))
                            null
                        }
                    }
                },
                "begin_fill" to PyBuiltin("begin_fill") { _, _ ->
                    st.isFilling = true
                    st.fillPoints.clear()
                    st.fillPoints.add(toScreen(st.x, st.y))
                    null
                },
                "end_fill" to PyBuiltin("end_fill") { _, _ ->
                    if (st.isFilling && st.fillPoints.size >= 3) {
                        surface.ops.add(PyDrawOp.Polygon(st.fillPoints.toList(), st.fillColor, 0f))
                    }
                    st.isFilling = false
                    st.fillPoints.clear()
                    publishIfOpen(false)
                    null
                },
                "circle" to PyBuiltin("circle") { args, _ ->
                    val radius = PythonStdlib.toDouble(args.getOrNull(0))
                    val extent = args.getOrNull(1)?.let { PythonStdlib.toDouble(it) } ?: 360.0
                    val steps = args.getOrNull(2)?.let { PythonStdlib.toLong(it).coerceIn(1L, 1024L).toInt() } ?: 36
                    val w = extent / steps
                    val l = 2.0 * radius * sin(Math.toRadians(w / 2.0))
                    st.headingDeg = normalizeAngle(st.headingDeg + w / 2.0)
                    repeat(steps) {
                        forwardBy(l)
                        st.headingDeg = normalizeAngle(st.headingDeg + w)
                    }
                    st.headingDeg = normalizeAngle(st.headingDeg - w / 2.0)
                    null
                },
                "dot" to PyBuiltin("dot") { args, _ ->
                    val diam = args.getOrNull(0)?.let { PythonStdlib.toDouble(it).toFloat() }
                        ?: maxOf(st.penSize.toFloat() + 4f, st.penSize.toFloat() * 2f)
                    val col = if (args.size >= 2) parseTurtleColor(listOf(args[1])) else st.penColor
                    val (sx, sy) = toScreen(st.x, st.y)
                    surface.ops.add(PyDrawOp.Circle(sx, sy, diam / 2f, col, 0f))
                    publishIfOpen(false)
                    null
                },
                "write" to PyBuiltin("write") { args, _ ->
                    val txt = args.firstOrNull()?.toString() ?: ""
                    val (sx, sy) = toScreen(st.x, st.y)
                    surface.ops.add(PyDrawOp.Text(sx, sy, txt, 16f, st.penColor))
                    publishIfOpen(false)
                    null
                },
                "clear" to PyBuiltin("clear") { _, _ ->
                    surface.clearWithColor(bgColor)
                    publishIfOpen(false)
                    null
                },
                "reset" to PyBuiltin("reset") { _, _ ->
                    surface.clearWithColor(bgColor)
                    st.x = 0.0; st.y = 0.0; st.headingDeg = 0.0
                    st.penDown = true; st.penSize = 1.0; st.penColor = Color.BLACK; st.fillColor = Color.BLACK
                    publishIfOpen(false)
                    null
                },
                "hideturtle" to PyBuiltin("hideturtle") { _, _ -> st.visible = false; null },
                "ht" to PyBuiltin("ht") { _, _ -> st.visible = false; null },
                "showturtle" to PyBuiltin("showturtle") { _, _ -> st.visible = true; null },
                "st" to PyBuiltin("st") { _, _ -> st.visible = true; null },
                "isvisible" to PyBuiltin("isvisible") { _, _ -> st.visible },
                "speed" to PyBuiltin("speed") { args, _ ->
                    if (args.isEmpty()) st.speedVal
                    else { st.speedVal = PythonStdlib.toLong(args[0]); null }
                },
                "shape" to PyBuiltin("shape") { args, _ ->
                    if (args.isEmpty()) st.shapeName
                    else { st.shapeName = args[0]?.toString() ?: "classic"; null }
                },
                "position" to PyBuiltin("position") { _, _ -> PyTuple(listOf(st.x, st.y)) },
                "pos" to PyBuiltin("pos") { _, _ -> PyTuple(listOf(st.x, st.y)) },
                "xcor" to PyBuiltin("xcor") { _, _ -> st.x },
                "ycor" to PyBuiltin("ycor") { _, _ -> st.y },
                "heading" to PyBuiltin("heading") { _, _ -> st.headingDeg },
                "distance" to PyBuiltin("distance") { args, _ ->
                    val (tx, ty) = parseCoordPair(args)
                    hypot(tx - st.x, ty - st.y)
                },
                "towards" to PyBuiltin("towards") { args, _ ->
                    val (tx, ty) = parseCoordPair(args)
                    normalizeAngle(Math.toDegrees(atan2(ty - st.y, tx - st.x)))
                }
            )
            return PyInstance(turtleCls, methods)
        }

        val defaultTurtle = makeTurtleInstance()
        val screenInst = PyInstance(screenCls, linkedMapOf(
            "setup" to PyBuiltin("setup") { args, kwargs ->
                val nw = (kwargs["width"] ?: args.getOrNull(0))?.let { PythonStdlib.toLong(it).toInt() } ?: width
                val nh = (kwargs["height"] ?: args.getOrNull(1))?.let { PythonStdlib.toLong(it).toInt() } ?: height
                rebuildSize(nw, nh)
                null
            },
            "bgcolor" to PyBuiltin("bgcolor") { args, _ ->
                if (args.isEmpty()) formatColorName(bgColor)
                else {
                    bgColor = parseTurtleColor(args)
                    surface.clearWithColor(bgColor)
                    publishIfOpen(false)
                    null
                }
            },
            "title" to PyBuiltin("title") { args, _ ->
                winTitle = args.firstOrNull()?.toString() ?: winTitle
                publishIfOpen(false)
                null
            },
            "window_width" to PyBuiltin("window_width") { _, _ -> width.toLong() },
            "window_height" to PyBuiltin("window_height") { _, _ -> height.toLong() },
            "clear" to PyBuiltin("clear") { _, _ ->
                surface.clearWithColor(bgColor)
                publishIfOpen(false)
                null
            },
            "update" to PyBuiltin("update") { _, _ -> publishIfOpen(true); null },
            "tracer" to PyBuiltin("tracer") { _, _ -> null },
            "exitonclick" to PyBuiltin("exitonclick") { _, _ -> publishIfOpen(true); null },
            "mainloop" to PyBuiltin("mainloop") { _, _ -> publishIfOpen(true); null },
            "bye" to PyBuiltin("bye") { _, _ -> session.closeWindow(); null }
        ))

        turtleCls.members["__call_override__"] = PyBuiltin("Turtle") { _, _ -> makeTurtleInstance() }
        screenCls.members["__call_override__"] = PyBuiltin("Screen") { _, _ -> screenInst }

        val modMembers = linkedMapOf<String, Any?>(
            "__name__" to "turtle",
            "Turtle" to turtleCls,
            "Screen" to screenCls,
            "done" to PyBuiltin("done") { _, _ -> publishIfOpen(true); null },
            "mainloop" to PyBuiltin("mainloop") { _, _ -> publishIfOpen(true); null },
            "exitonclick" to PyBuiltin("exitonclick") { _, _ -> publishIfOpen(true); null },
            "setup" to screenInst.fields["setup"],
            "bgcolor" to screenInst.fields["bgcolor"],
            "title" to screenInst.fields["title"],
            "window_width" to screenInst.fields["window_width"],
            "window_height" to screenInst.fields["window_height"],
            "tracer" to screenInst.fields["tracer"],
            "update" to screenInst.fields["update"],
            "bye" to screenInst.fields["bye"]
        )
        defaultTurtle.fields.forEach { (k, v) -> modMembers.putIfAbsent(k, v) }
        return PyModule("turtle", modMembers)
    }

    private fun parseCoordPair(args: List<Any?>): Pair<Double, Double> {
        val first = args.firstOrNull()
        return when {
            args.size >= 2 -> PythonStdlib.toDouble(first) to PythonStdlib.toDouble(args[1])
            first is List<*> -> PythonStdlib.toDouble(first.getOrNull(0)) to PythonStdlib.toDouble(first.getOrNull(1))
            else -> 0.0 to 0.0
        }
    }

    private fun parseTurtleColor(args: List<Any?>): Int {
        if (args.size >= 3) {
            val r = PythonStdlib.toDouble(args[0])
            val g = PythonStdlib.toDouble(args[1])
            val b = PythonStdlib.toDouble(args[2])
            return if (r <= 1.0 && g <= 1.0 && b <= 1.0) {
                Color.rgb((r * 255).toInt().coerceIn(0, 255), (g * 255).toInt().coerceIn(0, 255), (b * 255).toInt().coerceIn(0, 255))
            } else {
                Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
            }
        }
        val v = args.firstOrNull() ?: return Color.BLACK
        return if (v is List<*>) parseTurtleColor(v) else parsePyColor(v)
    }

    private fun formatColorName(argb: Int): String = when (argb) {
        Color.BLACK -> "black"
        Color.WHITE -> "white"
        Color.RED -> "red"
        Color.GREEN -> "green"
        Color.BLUE -> "blue"
        Color.YELLOW -> "yellow"
        else -> String.format(Locale.ROOT, "#%02x%02x%02x", Color.red(argb), Color.green(argb), Color.blue(argb))
    }
}
