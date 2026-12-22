package de.henni9000.runtime

import android.graphics.Color
import kotlinx.coroutines.delay

/**
 * Pure-Kotlin implementation of Python's `tkinter` GUI toolkit, rendering widgets and Canvas
 * primitives into PySlate's scalable aspect-fit [PygameSession] window with touch dispatch.
 */
object PythonTkinterModule {

    private data class WidgetNode(
        val kind: String,
        var parent: WidgetNode? = null,
        var text: String = "",
        var bg: Int? = null,
        var fg: Int = Color.BLACK,
        var width: Int = 0,
        var height: Int = 0,
        var fontSize: Float = 16f,
        var command: Any? = null,
        var textVar: PyInstance? = null,
        var entryText: String = "",
        var layoutMode: String = "",
        var placedX: Float = 0f,
        var placedY: Float = 0f,
        var gridRow: Int = 0,
        var gridCol: Int = 0,
        val children: MutableList<WidgetNode> = mutableListOf(),
        val canvasOps: MutableList<PyDrawOp> = mutableListOf(),
        var lastBounds: PyRectData = PyRectData(0f, 0f, 0f, 0f),
        val bindings: MutableMap<String, Any?> = linkedMapOf()
    )

    fun createModule(name: String, interp: PythonInterpreter): PyModule? {
        val lower = name.lowercase()
        val session = interp.pygameSession ?: PygameSession()

        val constantsMod = PyModule("tkinter.constants", linkedMapOf(
            "N" to "n", "S" to "s", "E" to "e", "W" to "w",
            "NE" to "ne", "NW" to "nw", "SE" to "se", "SW" to "sw",
            "CENTER" to "center", "LEFT" to "left", "RIGHT" to "right",
            "TOP" to "top", "BOTTOM" to "bottom",
            "BOTH" to "both", "X" to "x", "Y" to "y", "NONE" to "none",
            "HORIZONTAL" to "horizontal", "VERTICAL" to "vertical",
            "END" to "end", "NORMAL" to "normal", "DISABLED" to "disabled",
            "TRUE" to true, "FALSE" to false, "YES" to 1L, "NO" to 0L
        ))

        val msgBoxMod = PyModule("tkinter.messagebox", linkedMapOf(
            "showinfo" to PyBuiltin("showinfo") { args, _ ->
                interp.emitPrint("[INFO] ${args.getOrNull(0) ?: ""}: ${args.getOrNull(1) ?: ""}", false)
                "ok"
            },
            "showwarning" to PyBuiltin("showwarning") { args, _ ->
                interp.emitPrint("[WARNING] ${args.getOrNull(0) ?: ""}: ${args.getOrNull(1) ?: ""}", false)
                "ok"
            },
            "showerror" to PyBuiltin("showerror") { args, _ ->
                interp.emitPrint("[ERROR] ${args.getOrNull(0) ?: ""}: ${args.getOrNull(1) ?: ""}", true)
                "ok"
            },
            "askyesno" to PyBuiltin("askyesno") { _, _ -> true },
            "askokcancel" to PyBuiltin("askokcancel") { _, _ -> true }
        ))

        if (lower == "tkinter.constants") return constantsMod
        if (lower == "tkinter.messagebox") return msgBoxMod

        val varCls = PyClass("Variable", emptyList(), linkedMapOf())
        fun makeVar(defaultVal: Any?): PyInstance {
            var cur: Any? = defaultVal
            return PyInstance(varCls, linkedMapOf(
                "get" to PyBuiltin("get") { _, _ -> cur },
                "set" to PyBuiltin("set") { args, _ -> cur = args.firstOrNull(); null }
            ))
        }

        val rootNode = WidgetNode("Tk", bg = Color.rgb(240, 240, 240), width = 480, height = 360)
        val nodeByInstance = java.util.IdentityHashMap<PyInstance, WidgetNode>()
        var winTitle = "tk"
        var running = false

        fun parseGeom(geom: String) {
            val match = Regex("""(\d+)x(\d+)""").find(geom) ?: return
            rootNode.width = match.groupValues[1].toIntOrNull()?.coerceIn(100, 2048) ?: rootNode.width
            rootNode.height = match.groupValues[2].toIntOrNull()?.coerceIn(100, 2048) ?: rootNode.height
        }

        suspend fun renderWidgetTree(): PySurfaceData {
            val surf = PySurfaceData(rootNode.width, rootNode.height, rootNode.bg ?: Color.rgb(240, 240, 240))
            suspend fun layoutAndDraw(node: WidgetNode, x: Float, y: Float, availW: Float, availH: Float) {
                var curY = y + 8f
                for (child in node.children) {
                    val labelTxt = child.textVar?.let { tv ->
                        (tv.fields["get"] as? PyBuiltin)?.invoke(emptyList(), emptyMap())
                    }?.toString() ?: child.text
                    when (child.kind) {
                        "Canvas" -> {
                            val cw = if (child.width > 0) child.width.toFloat() else (availW - 16f).coerceAtLeast(100f)
                            val ch = if (child.height > 0) child.height.toFloat() else (availH - (curY - y) - 8f).coerceAtLeast(80f)
                            val cx = if (child.layoutMode == "place") x + child.placedX else x + (availW - cw) / 2f
                            val cy = if (child.layoutMode == "place") y + child.placedY else curY
                            child.lastBounds = PyRectData(cx, cy, cw, ch)
                            surf.ops.add(PyDrawOp.FillRect(cx, cy, cw, ch, child.bg ?: Color.WHITE, 0f))
                            for (op in child.canvasOps) {
                                surf.ops.add(offsetOp(op, cx, cy))
                            }
                            if (child.layoutMode != "place") curY += ch + 8f
                        }
                        "Label" -> {
                            val h = 30f
                            val lx = if (child.layoutMode == "place") x + child.placedX else x + 12f
                            val ly = if (child.layoutMode == "place") y + child.placedY else curY
                            child.lastBounds = PyRectData(lx, ly, availW - 24f, h)
                            child.bg?.let { surf.ops.add(PyDrawOp.FillRect(lx, ly, availW - 24f, h, it, 0f)) }
                            surf.ops.add(PyDrawOp.Text(lx + 6f, ly + 6f, labelTxt, child.fontSize, child.fg))
                            if (child.layoutMode != "place") curY += h + 6f
                        }
                        "Button" -> {
                            val bw = (availW - 40f).coerceIn(100f, 260f)
                            val bh = 38f
                            val bx = if (child.layoutMode == "place") x + child.placedX else x + (availW - bw) / 2f
                            val by = if (child.layoutMode == "place") y + child.placedY else curY
                            child.lastBounds = PyRectData(bx, by, bw, bh)
                            surf.ops.add(PyDrawOp.FillRect(bx, by, bw, bh, child.bg ?: Color.rgb(59, 130, 246), 0f))
                            surf.ops.add(PyDrawOp.Text(bx + 14f, by + 10f, labelTxt.ifEmpty { "Button" }, child.fontSize, if (child.bg == null) Color.WHITE else child.fg))
                            if (child.layoutMode != "place") curY += bh + 8f
                        }
                        "Entry" -> {
                            val ew = (availW - 32f).coerceAtLeast(100f)
                            val eh = 34f
                            val ex = if (child.layoutMode == "place") x + child.placedX else x + 16f
                            val ey = if (child.layoutMode == "place") y + child.placedY else curY
                            child.lastBounds = PyRectData(ex, ey, ew, eh)
                            surf.ops.add(PyDrawOp.FillRect(ex, ey, ew, eh, Color.WHITE, 0f))
                            surf.ops.add(PyDrawOp.FillRect(ex, ey, ew, eh, Color.rgb(148, 163, 184), 1.5f))
                            surf.ops.add(PyDrawOp.Text(ex + 8f, ey + 8f, child.entryText, child.fontSize, Color.BLACK))
                            if (child.layoutMode != "place") curY += eh + 8f
                        }
                        "Frame" -> {
                            val fx = if (child.layoutMode == "place") x + child.placedX else x + 6f
                            val fy = if (child.layoutMode == "place") y + child.placedY else curY
                            val fw = if (child.width > 0) child.width.toFloat() else (availW - 12f)
                            val fh = if (child.height > 0) child.height.toFloat() else (availH - (curY - y) - 8f).coerceAtLeast(40f)
                            child.bg?.let { surf.ops.add(PyDrawOp.FillRect(fx, fy, fw, fh, it, 0f)) }
                            layoutAndDraw(child, fx, fy, fw, fh)
                            if (child.layoutMode != "place") curY += fh + 6f
                        }
                    }
                }
            }
            layoutAndDraw(rootNode, 0f, 0f, rootNode.width.toFloat(), rootNode.height.toFloat())
            return surf
        }

        val widgetCls = PyClass("Widget", emptyList(), linkedMapOf())
        fun makeWidgetInstance(node: WidgetNode): PyInstance {
            val fields = linkedMapOf<String, Any?>(
                "pack" to PyBuiltin("pack") { _, _ -> node.layoutMode = "pack"; null },
                "grid" to PyBuiltin("grid") { _, kwargs ->
                    node.layoutMode = "grid"
                    node.gridRow = kwargs["row"]?.let { PythonStdlib.toLong(it).toInt() } ?: 0
                    node.gridCol = kwargs["column"]?.let { PythonStdlib.toLong(it).toInt() } ?: 0
                    null
                },
                "place" to PyBuiltin("place") { _, kwargs ->
                    node.layoutMode = "place"
                    node.placedX = kwargs["x"]?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
                    node.placedY = kwargs["y"]?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
                    null
                },
                "config" to PyBuiltin("config") { _, kwargs -> applyWidgetConfig(node, kwargs); null },
                "configure" to PyBuiltin("configure") { _, kwargs -> applyWidgetConfig(node, kwargs); null },
                "bind" to PyBuiltin("bind") { args, _ ->
                    val seq = args.getOrNull(0)?.toString() ?: ""
                    val fn = args.getOrNull(1)
                    if (fn != null) node.bindings[seq] = fn
                    null
                },
                "get" to PyBuiltin("get") { _, _ -> node.entryText },
                "delete" to PyBuiltin("delete") { _, _ -> node.entryText = ""; null },
                "insert" to PyBuiltin("insert") { args, _ ->
                    val txt = args.getOrNull(1)?.toString() ?: args.getOrNull(0)?.toString() ?: ""
                    node.entryText += txt
                    null
                },
                "destroy" to PyBuiltin("destroy") { _, _ ->
                    if (node.kind == "Tk") {
                        running = false
                        session.closeWindow()
                    }
                    null
                },
                "update" to PyBuiltin("update") { _, _ ->
                    session.showInteractiveSurface(renderWidgetTree(), winTitle, sourceLabel = "Tkinter Window")
                    null
                },
                "update_idletasks" to PyBuiltin("update_idletasks") { _, _ ->
                    session.showInteractiveSurface(renderWidgetTree(), winTitle, sourceLabel = "Tkinter Window")
                    null
                }
            )
            if (node.kind == "Tk") {
                fields["title"] = PyBuiltin("title") { args, _ ->
                    if (args.isEmpty()) winTitle else { winTitle = args[0]?.toString() ?: winTitle; null }
                }
                fields["geometry"] = PyBuiltin("geometry") { args, _ ->
                    if (args.isEmpty()) "${rootNode.width}x${rootNode.height}"
                    else { parseGeom(args[0]?.toString() ?: ""); null }
                }
                fields["resizable"] = PyBuiltin("resizable") { _, _ -> null }
                fields["quit"] = PyBuiltin("quit") { _, _ -> running = false; null }
                fields["mainloop"] = PyBuiltin("mainloop") { _, _ ->
                    running = true
                    session.showInteractiveSurface(renderWidgetTree(), winTitle, sourceLabel = "Tkinter Window", keepOpen = true)
                    // Non-blocking in headless unit tests (no active UI loop); live dispatch if attached
                    if (interp.appContext != null) {
                        while (running && session.isWindowOpen && !session.quitRequested) {
                            interp.checkExecutionLimits(0)
                            val events = session.pollEvents()
                            var changed = false
                            for (ev in events) {
                                val t = ev.fields["type"] as? Long ?: continue
                                if (t == PygameSession.QUIT) {
                                    running = false
                                    break
                                }
                                if (t == PygameSession.MOUSEBUTTONDOWN) {
                                    val pos = ev.fields["pos"] as? List<*> ?: continue
                                    val mx = PythonStdlib.toDouble(pos.getOrNull(0)).toFloat()
                                    val my = PythonStdlib.toDouble(pos.getOrNull(1)).toFloat()
                                    val targets = mutableListOf<WidgetNode>()
                                    fun collectHitTargets(n: WidgetNode) {
                                        for (c in n.children.asReversed()) {
                                            collectHitTargets(c)
                                            targets.add(c)
                                        }
                                    }
                                    collectHitTargets(rootNode)
                                    for (child in targets) {
                                        val b = child.lastBounds
                                        if (mx >= b.x && mx <= b.x + b.w && my >= b.y && my <= b.y + b.h) {
                                            if (child.kind == "Button" && child.command != null) {
                                                interp.callCallable(child.command, emptyList(), emptyMap(), 0)
                                                changed = true
                                            }
                                            child.bindings["<Button-1>"]?.let { cb ->
                                                val evObj = PyInstance(widgetCls, linkedMapOf("x" to (mx - b.x).toDouble(), "y" to (my - b.y).toDouble()))
                                                interp.callCallable(cb, listOf(evObj), emptyMap(), 0)
                                                changed = true
                                            }
                                            break
                                        }
                                    }
                                }
                            }
                            if (changed) {
                                session.showInteractiveSurface(renderWidgetTree(), winTitle, sourceLabel = "Tkinter Window", keepOpen = true)
                            }
                            delay(24L)
                        }
                    }
                    null
                }
            }
            if (node.kind == "Canvas") {
                fields["create_rectangle"] = PyBuiltin("create_rectangle") { args, kwargs ->
                    val (x1, y1, x2, y2) = parse4(args)
                    val fill = kwargs["fill"]?.let { parsePyColor(it) }
                    val outline = kwargs["outline"]?.let { parsePyColor(it) } ?: Color.BLACK
                    val w = kwargs["width"]?.let { PythonStdlib.toDouble(it).toFloat() } ?: 1f
                    if (fill != null) node.canvasOps.add(PyDrawOp.FillRect(minOf(x1, x2), minOf(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1), fill, 0f))
                    node.canvasOps.add(PyDrawOp.FillRect(minOf(x1, x2), minOf(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1), outline, w))
                    node.canvasOps.size.toLong()
                }
                fields["create_oval"] = PyBuiltin("create_oval") { args, kwargs ->
                    val (x1, y1, x2, y2) = parse4(args)
                    val fill = kwargs["fill"]?.let { parsePyColor(it) }
                    val outline = kwargs["outline"]?.let { parsePyColor(it) } ?: Color.BLACK
                    val w = kwargs["width"]?.let { PythonStdlib.toDouble(it).toFloat() } ?: 1f
                    val rx = minOf(x1, x2); val ry = minOf(y1, y2)
                    val rw = kotlin.math.abs(x2 - x1); val rh = kotlin.math.abs(y2 - y1)
                    if (fill != null) node.canvasOps.add(PyDrawOp.Ellipse(rx, ry, rw, rh, fill, 0f))
                    node.canvasOps.add(PyDrawOp.Ellipse(rx, ry, rw, rh, outline, w))
                    node.canvasOps.size.toLong()
                }
                fields["create_line"] = PyBuiltin("create_line") { args, kwargs ->
                    val (x1, y1, x2, y2) = parse4(args)
                    val fill = kwargs["fill"]?.let { parsePyColor(it) } ?: Color.BLACK
                    val w = kwargs["width"]?.let { PythonStdlib.toDouble(it).toFloat() } ?: 1f
                    node.canvasOps.add(PyDrawOp.Line(x1, y1, x2, y2, fill, w))
                    node.canvasOps.size.toLong()
                }
                fields["create_text"] = PyBuiltin("create_text") { args, kwargs ->
                    val x = PythonStdlib.toDouble(args.getOrNull(0)).toFloat()
                    val y = PythonStdlib.toDouble(args.getOrNull(1)).toFloat()
                    val txt = kwargs["text"]?.toString() ?: ""
                    val fill = kwargs["fill"]?.let { parsePyColor(it) } ?: Color.BLACK
                    node.canvasOps.add(PyDrawOp.Text(x, y, txt, 16f, fill))
                    node.canvasOps.size.toLong()
                }
                fields["delete"] = PyBuiltin("delete") { _, _ -> node.canvasOps.clear(); null }
            }
            val inst = PyInstance(widgetCls, fields)
            nodeByInstance[inst] = node
            return inst
        }

        fun createChild(kind: String, args: List<Any?>, kwargs: Map<String, Any?>): PyInstance {
            val parentNode = (args.firstOrNull() as? PyInstance)?.let { nodeByInstance[it] } ?: rootNode
            val child = WidgetNode(kind, parent = parentNode)
            applyWidgetConfig(child, kwargs)
            parentNode.children.add(child)
            return makeWidgetInstance(child)
        }

        val members = linkedMapOf<String, Any?>(
            "__name__" to "tkinter",
            "Tk" to PyBuiltin("Tk") { _, _ -> makeWidgetInstance(rootNode) },
            "Toplevel" to PyBuiltin("Toplevel") { _, _ -> makeWidgetInstance(rootNode) },
            "Frame" to PyBuiltin("Frame") { args, kwargs -> createChild("Frame", args, kwargs) },
            "Label" to PyBuiltin("Label") { args, kwargs -> createChild("Label", args, kwargs) },
            "Button" to PyBuiltin("Button") { args, kwargs -> createChild("Button", args, kwargs) },
            "Entry" to PyBuiltin("Entry") { args, kwargs -> createChild("Entry", args, kwargs) },
            "Canvas" to PyBuiltin("Canvas") { args, kwargs -> createChild("Canvas", args, kwargs) },
            "StringVar" to PyBuiltin("StringVar") { args, kwargs -> makeVar(kwargs["value"] ?: args.firstOrNull() ?: "") },
            "IntVar" to PyBuiltin("IntVar") { args, kwargs -> makeVar(kwargs["value"] ?: args.firstOrNull() ?: 0L) },
            "DoubleVar" to PyBuiltin("DoubleVar") { args, kwargs -> makeVar(kwargs["value"] ?: args.firstOrNull() ?: 0.0) },
            "BooleanVar" to PyBuiltin("BooleanVar") { args, kwargs -> makeVar(kwargs["value"] ?: args.firstOrNull() ?: false) },
            "constants" to constantsMod,
            "messagebox" to msgBoxMod
        )
        constantsMod.members.forEach { (k, v) -> members.putIfAbsent(k, v) }
        val tkMod = PyModule("tkinter", members)
        return if (lower == "tkinter.ttk") {
            PyModule("tkinter.ttk", linkedMapOf(
                "Frame" to members["Frame"],
                "Label" to members["Label"],
                "Button" to members["Button"],
                "Entry" to members["Entry"]
            ))
        } else tkMod
    }

    private fun applyWidgetConfig(node: WidgetNode, kwargs: Map<String, Any?>) {
        kwargs["text"]?.let { node.text = it.toString() }
        kwargs["bg"]?.let { node.bg = parsePyColor(it) }
        kwargs["background"]?.let { node.bg = parsePyColor(it) }
        kwargs["fg"]?.let { node.fg = parsePyColor(it) }
        kwargs["foreground"]?.let { node.fg = parsePyColor(it) }
        kwargs["width"]?.let { node.width = PythonStdlib.toLong(it).toInt() }
        kwargs["height"]?.let { node.height = PythonStdlib.toLong(it).toInt() }
        kwargs["command"]?.let { node.command = it }
        (kwargs["textvariable"] as? PyInstance)?.let { node.textVar = it }
    }

    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)

    private fun parse4(args: List<Any?>): Quad {
        val list = if (args.size == 1 && args[0] is List<*>) args[0] as List<*> else args
        return Quad(
            a = list.getOrNull(0)?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f,
            b = list.getOrNull(1)?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f,
            c = list.getOrNull(2)?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f,
            d = list.getOrNull(3)?.let { PythonStdlib.toDouble(it).toFloat() } ?: 0f
        )
    }

    private fun offsetOp(op: PyDrawOp, dx: Float, dy: Float): PyDrawOp = when (op) {
        is PyDrawOp.FillRect -> op.copy(x = op.x + dx, y = op.y + dy)
        is PyDrawOp.Ellipse -> op.copy(x = op.x + dx, y = op.y + dy)
        is PyDrawOp.Circle -> op.copy(cx = op.cx + dx, cy = op.cy + dy)
        is PyDrawOp.Line -> op.copy(x1 = op.x1 + dx, y1 = op.y1 + dy, x2 = op.x2 + dx, y2 = op.y2 + dy)
        is PyDrawOp.Lines -> op.copy(points = op.points.map { (px, py) -> (px + dx) to (py + dy) })
        is PyDrawOp.Polygon -> op.copy(points = op.points.map { (px, py) -> (px + dx) to (py + dy) })
        is PyDrawOp.Text -> op.copy(x = op.x + dx, y = op.y + dy)
        else -> op
    }
}
