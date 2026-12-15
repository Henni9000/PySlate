package de.henni9000

import android.graphics.BitmapFactory
import android.graphics.Color
import de.henni9000.runtime.ImportResolver
import de.henni9000.runtime.PyDrawOp
import de.henni9000.runtime.PyInterpreterException
import de.henni9000.runtime.PygameSession
import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MatplotlibRobolectricTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun importResolver_recognizesMatplotlibAsBundledRuntimeModule() {
        val source = """
            import matplotlib.pyplot as plt
            from matplotlib import pyplot
        """.trimIndent()
        val imports = ImportResolver.extractTopLevelImports(source)
        assertEquals(listOf("matplotlib"), imports)
        assertTrue("matplotlib" in ImportResolver.BUILTIN_RUNTIME_MODULES)
    }

    @Test
    fun pyplot_linePlotAndSavefigProducesValidDecodedBitmap() = runBlocking {
        val ws = tempFolder.newFolder("mpl_line")
        val session = PygameSession()
        val prints = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> prints.add(msg) },
            pygameSession = session
        )

        val code = """
            import matplotlib.pyplot as plt
            plt.plot([1, 2, 3, 4], [2, 5, 3, 8], 'r--o', label='Signal')
            plt.title('Sensor Trend')
            plt.xlabel('Time')
            plt.ylabel('Amplitude')
            plt.grid(True)
            plt.legend()
            plt.savefig('line_chart.png')
            print('saved')
        """.trimIndent()

        interp.executeScript("plot_test.py", code)
        assertEquals(listOf("saved"), prints)

        val outFile = File(ws, "line_chart.png")
        assertTrue(outFile.exists())
        assertTrue(outFile.length() > 500L)

        val bmp = BitmapFactory.decodeFile(outFile.absolutePath)
        assertNotNull(bmp)
        assertEquals(800, bmp!!.width)
        assertEquals(600, bmp.height)
        assertEquals(Color.WHITE, bmp.getPixel(5, 5))
    }

    @Test
    fun pyplot_subplotsGridAndShowKeepsStaticWindowOpen() = runBlocking {
        val ws = tempFolder.newFolder("mpl_subplots")
        val session = PygameSession()
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { _, _ -> },
            pygameSession = session
        )

        val code = """
            from matplotlib import pyplot as plt

            fig, axs = plt.subplots(2, 2, figsize=(6, 4), dpi=100)
            axs[0][0].plot([0, 1, 2], [0, 1, 4], label='Quadratic')
            axs[0][0].set_title('Line')
            axs[0][1].scatter([1, 2, 3], [3, 1, 4], s=50, c='tab:orange')
            axs[0][1].set_title('Scatter')
            axs[1][0].bar(['A', 'B', 'C'], [5, 9, 3], color='tab:green')
            axs[1][0].set_title('Bar')
            axs[1][1].pie([40, 35, 25], labels=['X', 'Y', 'Z'], autopct='%1.1f%%')
            axs[1][1].set_title('Pie')
            fig.suptitle('Dashboard')
            fig.tight_layout()
            fig.savefig('grid.png')
            plt.show()
        """.trimIndent()

        interp.executeScript("subplots.py", code)

        val gridFile = File(ws, "grid.png")
        assertTrue(gridFile.exists())
        val bmp = BitmapFactory.decodeFile(gridFile.absolutePath)
        assertNotNull(bmp)
        assertEquals(600, bmp!!.width)
        assertEquals(400, bmp.height)

        val state = session.frameState.value
        assertTrue(state.isOpen)
        assertTrue(session.keepWindowOpenAfterExit)
        assertEquals("Dashboard", state.title)
        assertTrue(state.ops.any { it is PyDrawOp.Lines })
        assertTrue(state.ops.any { it is PyDrawOp.Circle })
        assertTrue(state.ops.any { it is PyDrawOp.FillRect })
        assertTrue(state.ops.any { it is PyDrawOp.Polygon })

        session.closeWindow()
        assertFalse(session.frameState.value.isOpen)
        assertFalse(session.keepWindowOpenAfterExit)
    }

    @Test
    fun pyplot_histBarhFillBetweenAndFromImportWork() = runBlocking {
        val ws = tempFolder.newFolder("mpl_hist")
        val session = PygameSession()
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { _, _ -> },
            pygameSession = session
        )

        val code = """
            from matplotlib.pyplot import figure, hist, fill_between, axhline, axvline, barh, savefig

            figure(figsize=(5, 4), dpi=100)
            hist([1, 2, 2, 3, 3, 3, 4, 5], bins=4)
            fill_between([1, 2, 3], [1, 2, 1], [0, 0, 0], alpha=0.3)
            axhline(1.5, linestyle='--')
            axvline(2.5, linestyle=':')
            barh(['P', 'Q'], [2, 3])
            savefig('combo.png')
        """.trimIndent()

        interp.executeScript("combo.py", code)
        val outFile = File(ws, "combo.png")
        assertTrue(outFile.exists())
        val bmp = BitmapFactory.decodeFile(outFile.absolutePath)
        assertNotNull(bmp)
        assertEquals(500, bmp!!.width)
        assertEquals(400, bmp.height)
    }

    @Test
    fun sandboxedExtensionMode_blocksMatplotlibImport() = runBlocking {
        val ws = tempFolder.newFolder("mpl_sandbox")
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { _, _ -> },
            sandboxedExtensionMode = true
        )

        var caughtType = ""
        try {
            interp.executeScript("ext.py", "import matplotlib.pyplot as plt\n")
        } catch (e: PyInterpreterException) {
            caughtType = e.errorType
        }
        assertEquals("PermissionError", caughtType)
    }
}
