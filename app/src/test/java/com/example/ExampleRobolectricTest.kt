package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.runtime.PyDrawOp
import com.example.runtime.PygameSession
import com.example.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("PySlate", appName)
    }

    @Test
    fun `pygame and pillow render frames and save png output`() = runBlocking {
        val tempDir = Files.createTempDirectory("pyslate_gfx_").toFile()
        try {
            val session = PygameSession()
            val interpreter = PythonInterpreter(
                workspaceDir = tempDir,
                installedPackages = emptySet(),
                onPrint = { _, _ -> },
                pygameSession = session
            )

            val script = """
                import pygame
                from PIL import Image, ImageDraw

                pygame.init()
                screen = pygame.display.set_mode((320, 240))
                pygame.display.set_caption("Test Game")
                screen.fill((10, 20, 30))
                pygame.draw.rect(screen, (255, 100, 50), pygame.Rect(20, 30, 80, 40))
                pygame.display.flip()

                img = Image.new("RGB", (64, 64), (20, 30, 40))
                draw = ImageDraw.Draw(img)
                draw.circle((32, 32), 16, fill=(255, 255, 255))
                img.save("art.png")
                pygame.quit()
            """.trimIndent()

            interpreter.executeScript("gfx.py", script)

            val frame = session.frameState.value
            assertEquals("Test Game", frame.title)
            assertEquals(320, frame.width)
            assertEquals(240, frame.height)
            assertTrue(frame.ops.any { it is PyDrawOp.FillRect })
            assertTrue("Generated PNG should exist", File(tempDir, "art.png").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
