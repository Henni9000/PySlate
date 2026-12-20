package de.henni9000

import de.henni9000.runtime.PygameSession
import de.henni9000.runtime.PythonInterpreter
import de.henni9000.ui.components.computeFittedCanvasSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * Verifies interactive Python `input()` / `sys.stdin` behavior matching vanilla Python 3,
 * window-opening libraries (`turtle`, `tkinter`, `PIL.Image.show()`), and responsive
 * aspect-ratio-preserving canvas scaling across diverse screen sizes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PythonInputAndWindowScalingTest {

    @Test
    fun input_matches_vanilla_python_with_queued_lines_and_prompt() = runBlocking {
        val out = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> out.add(msg) }
        )
        interp.queueInput("Ada")
        interp.queueInput("36\n")
        interp.executeScript(
            "test_input.py",
            """
            name = input("Name: ")
            age = int(input("Age: "))
            print(f"{name} is {age}")
            """.trimIndent()
        )
        assertEquals(listOf("Name: ", "Age: ", "Ada is 36"), out)
    }

    @Test
    fun input_suspends_for_interactive_console_callback_and_supports_empty_enter() = runBlocking {
        val out = mutableListOf<String>()
        val promptsSeen = mutableListOf<String>()
        val responses = ArrayDeque(listOf("World", ""))
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> out.add(msg) },
            onInputRequest = { prompt ->
                promptsSeen.add(prompt)
                responses.removeFirst()
            }
        )
        interp.executeScript(
            "interactive.py",
            """
            who = input("Who? ")
            blank = input("Press Enter: ")
            print(f"hi {who}|{len(blank)}")
            """.trimIndent()
        )
        assertEquals(listOf("Who? ", "Press Enter: "), promptsSeen)
        assertEquals(listOf("hi World|0"), out)
    }

    @Test
    fun input_raises_eof_error_when_stdin_closed_and_type_error_for_extra_args() = runBlocking {
        val out = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> out.add(msg) },
            onInputRequest = { null }
        )
        interp.executeScript(
            "eof_test.py",
            """
            try:
                input("EOF? ")
            except EOFError:
                print("GOT_EOF")
            try:
                input("a", "b")
            except TypeError:
                print("GOT_TYPE_ERR")
            """.trimIndent()
        )
        assertEquals(listOf("GOT_EOF", "GOT_TYPE_ERR"), out)
    }

    @Test
    fun input_truly_awaits_async_user_submission() = runBlocking {
        val deferredPrompt = CompletableDeferred<String>()
        val deferredAnswer = CompletableDeferred<String>()
        val out = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> out.add(msg) },
            onInputRequest = { prompt ->
                deferredPrompt.complete(prompt)
                deferredAnswer.await()
            }
        )
        val job = async {
            interp.executeScript(
                "async_in.py",
                """
                x = input("Enter x: ")
                print("got:" + x)
                """.trimIndent()
            )
        }
        assertEquals("Enter x: ", deferredPrompt.await())
        assertTrue(job.isActive)
        deferredAnswer.complete("42")
        job.await()
        assertEquals(listOf("got:42"), out)
    }

    @Test
    fun sys_stdin_readline_works_with_queued_input() = runBlocking {
        val out = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> out.add(msg) }
        )
        interp.queueInput("first")
        interp.queueInput("second")
        interp.executeScript(
            "stdin_test.py",
            """
            import sys
            a = sys.stdin.readline()
            b = sys.stdin.readline(3)
            print(repr(a), repr(b))
            """.trimIndent()
        )
        assertEquals(listOf("'first\\n' 'sec'"), out)
    }

    @Test
    fun window_canvas_scales_proportionally_across_all_aspect_ratios_without_clipping() {
        val screenSizes = listOf(
            360f to 640f,   // small portrait phone
            412f to 915f,   // tall portrait phone
            800f to 360f,   // landscape phone
            1024f to 768f,  // tablet landscape
            240f to 280f    // tiny split-screen pane
        )
        val windowSizes = listOf(
            1920 to 300,    // ultrawide banner
            250 to 1200,    // ultra-tall strip
            800 to 600,     // classic 4:3 desktop
            1280 to 720,    // 16:9 HD
            400 to 400      // square
        )
        for ((availW, availH) in screenSizes) {
            for ((winW, winH) in windowSizes) {
                val (fitW, fitH) = computeFittedCanvasSize(winW, winH, availW, availH)
                assertTrue("Width overflow for $winW×$winH in $availW×$availH", fitW <= availW + 0.01f)
                assertTrue("Height overflow for $winW×$winH in $availW×$availH", fitH <= availH + 0.01f)
                assertTrue("Positive dims", fitW > 0f && fitH > 0f)
                val origRatio = winW.toFloat() / winH.toFloat()
                val fitRatio = fitW / fitH
                assertTrue(
                    "Aspect ratio distorted: orig=$origRatio fit=$fitRatio",
                    abs(origRatio - fitRatio) < 0.01f
                )
            }
        }
    }

    @Test
    fun turtle_and_tkinter_and_pil_show_open_scalable_windows() = runBlocking {
        val session = PygameSession()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { _, _ -> },
            pygameSession = session
        )
        interp.executeScript(
            "turtle_win.py",
            """
            import turtle
            turtle.setup(900, 300)
            turtle.title("Wide Turtle")
            turtle.forward(120)
            turtle.done()
            """.trimIndent()
        )
        assertTrue(session.frameState.value.isOpen)
        assertEquals(900, session.frameState.value.width)
        assertEquals(300, session.frameState.value.height)
        assertEquals("Turtle Graphics", session.frameState.value.sourceLabel)
        assertTrue(session.frameState.value.ops.isNotEmpty())

        session.reset()
        interp.executeScript(
            "tk_win.py",
            """
            import tkinter as tk
            root = tk.Tk()
            root.title("Demo GUI")
            root.geometry("500x700")
            lbl = tk.Label(root, text="Hello")
            lbl.pack()
            c = tk.Canvas(root, width=300, height=200)
            c.create_rectangle(10, 10, 80, 60, fill="red")
            c.pack()
            root.mainloop()
            """.trimIndent()
        )
        assertTrue(session.frameState.value.isOpen)
        assertEquals(500, session.frameState.value.width)
        assertEquals(700, session.frameState.value.height)
        assertEquals("Tkinter Window", session.frameState.value.sourceLabel)

        session.reset()
        interp.executeScript(
            "pil_win.py",
            """
            from PIL import Image, ImageDraw
            img = Image.new("RGB", (640, 200), "black")
            d = ImageDraw.Draw(img)
            d.rectangle((10, 10, 100, 100), fill="blue")
            img.show("Banner")
            """.trimIndent()
        )
        assertTrue(session.frameState.value.isOpen)
        assertEquals(640, session.frameState.value.width)
        assertEquals(200, session.frameState.value.height)
        assertEquals("PIL Image", session.frameState.value.sourceLabel)
    }
}
