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

    @Test
    fun boidsSimulationWithMatplotlibSubplotShowAndPygameQuit_worksEndToEnd() = runBlocking {
        val ws = tempFolder.newFolder("boids_mpl")
        val textures = File(ws, "textures").apply { mkdirs() }
        // Create valid tiny PNGs for textures/boid.png and textures/icon.png
        val boidBmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        boidBmp.eraseColor(Color.CYAN)
        File(textures, "boid.png").outputStream().use { boidBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        boidBmp.recycle()
        val iconBmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        iconBmp.eraseColor(Color.BLUE)
        File(textures, "icon.png").outputStream().use { iconBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        iconBmp.recycle()

        val session = PygameSession()
        val errors = mutableListOf<String>()
        val prints = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { msg, isErr -> if (isErr) errors.add(msg) else prints.add(msg) },
            pygameSession = session
        )

        // Pre-enqueue a resize, SPACE (debug_draw), mouse down/up, and QUIT after a few frames
        session.enqueueKeyEvent(PygameSession.K_SPACE, true)
        session.enqueueTouchEvent(PygameSession.MOUSEBUTTONDOWN, 320f, 180f)
        session.enqueueResizeEvent(960, 540)

        val script = """
            import math
            import pygame
            import pygame.gfxdraw
            import matplotlib.pyplot as graph
            from os.path import join
            from random import randint

            class Boid(pygame.sprite.Sprite):
                def __init__(self, groups):
                    super().__init__(groups)
                    self.surf = pygame.image.load(join("textures", "boid.png")).convert_alpha()
                    self.rect = self.surf.get_frect(center = (randint(0, screen_width), randint(0, screen_height)))
                    self.angle = randint(0, 360)
                    self.acceleration = (pygame.math.Vector2(math.sin(math.radians(self.angle)), math.cos(math.radians(self.angle))))
                    self.velocity = pygame.math.Vector2()
                    self.separation = pygame.math.Vector2()
                    self.alignment = pygame.math.Vector2()
                    self.cohesion = pygame.math.Vector2()
                    self.guidance = pygame.math.Vector2()
                    self.max_speed = 10
                    self.turning_speed = 0.7
                    self.view_distance = 50
                    self.wrapscreen = True

                def update(self, delta_time):
                    index_counter = 0
                    average_position = pygame.math.Vector2(0)
                    average_velocity = pygame.math.Vector2(0)
                    average_distance = pygame.math.Vector2(0)
                    for boid in all_sprites:
                        distance = pygame.math.Vector2.distance_to(pygame.math.Vector2(self.rect.x, self.rect.y), (boid.rect.x, boid.rect.y))
                        if distance <= self.view_distance and boid != self and distance != 0:
                            index_counter += 1
                            average_position += boid.rect.center
                            average_velocity += boid.velocity
                            average_distance += pygame.math.Vector2(boid.rect.x - self.rect.x, boid.rect.y - self.rect.y) / -distance
                        if index_counter != 0 and distance != 0:
                            self.cohesion = (average_position / index_counter) - self.rect.center
                            self.alignment = (average_velocity / index_counter) - self.velocity
                            self.separation = (average_distance / index_counter)
                        if self.cohesion != (0,0) and self.alignment != (0,0) and self.separation != (0, 0) and distance != 0:
                            self.cohesion.clamp_magnitude_ip(self.turning_speed)
                            self.alignment.clamp_magnitude_ip(self.turning_speed)

                    if debug_draw:
                        pygame.gfxdraw.circle(screen, int(self.rect.center[0]), int(self.rect.center[1]), self.view_distance, (255, 0, 0))

                    if mouse_guidance:
                        self.guidance = pygame.math.Vector2(pygame.mouse.get_pos()[0] - self.rect.x, pygame.mouse.get_pos()[1] - self.rect.y)
                        self.guidance.clamp_magnitude_ip(self.turning_speed * 4)
                        self.alignment = pygame.math.Vector2(0)
                        self.cohesion = pygame.math.Vector2(0)
                        self.separation = pygame.math.Vector2(0)
                    else:
                        self.guidance = pygame.math.Vector2(0)

                    self.acceleration += (self.separation + self.alignment + self.cohesion) / 3 + self.velocity + self.guidance
                    self.acceleration.clamp_magnitude_ip(self.max_speed)
                    self.velocity += self.acceleration
                    self.velocity.clamp_magnitude_ip(self.max_speed)

                    self.rect.center += self.velocity * 25 * delta_time
                    self.angle = math.degrees(math.atan2(-self.velocity.x, -self.velocity.y))
                    self.image = pygame.transform.rotozoom(self.surf, self.angle - 45, 1)

                    if self.wrapscreen:
                        if self.rect.x > screen_width:
                            self.rect.x -= screen_width
                        elif self.rect.x < 0:
                            self.rect.x += screen_width
                        if self.rect.y > screen_height:
                            self.rect.y -= screen_height
                        elif self.rect.y < 0:
                            self.rect.y += screen_height

            pygame.init()
            screen_width, screen_height = 1280, 720
            screen = pygame.display.set_mode((screen_width, screen_height), pygame.RESIZABLE)
            debug_draw = False
            mouse_guidance = False
            font = pygame.font.Font(None, 25)
            pygame.display.set_caption("Boids Simulation")
            pygame.display.set_icon(pygame.image.load(join("textures", "icon.png")).convert_alpha())
            clock = pygame.time.Clock()
            framerate = 5000
            running = True

            all_sprites = pygame.sprite.Group()
            starting_boid_count = 4
            max_boid_count = 6
            for boids in range(starting_boid_count):
                Boid(all_sprites)

            fps_array = []
            frametime_array = []
            boid_count_array = []
            frame_i = 0

            while running:
                delta_time = clock.tick(framerate) / 1000
                fps = round(clock.get_fps(), 0)
                debug_fps_surf = font.render("FPS: " + str(fps), True, "magenta")
                frametime = round(clock.get_time(), 10)
                debug_frametime = font.render("ms/Frame: " + str(frametime), True, "magenta")
                boid_count = 0
                for boid in all_sprites:
                    boid_count += 1
                debug_boidcount = font.render("Boids: " + str(boid_count), True, "magenta")

                for event in pygame.event.get():
                    if event.type == pygame.QUIT:
                        running = False
                    if event.type == pygame.VIDEORESIZE:
                        screen_width = event.w
                        screen_height = event.h
                        screen = pygame.display.set_mode((screen_width, screen_height), pygame.RESIZABLE)
                    if event.type == pygame.KEYDOWN:
                        if event.key == pygame.K_SPACE:
                            debug_draw = not debug_draw
                        if event.key == pygame.K_b:
                            Boid(all_sprites)
                if pygame.mouse.get_pressed()[0]:
                    mouse_guidance = True
                else:
                    mouse_guidance = False

                screen.fill(pygame.Color.from_hex("#4b6584"))
                all_sprites.update(delta_time)
                all_sprites.draw(screen)
                if debug_draw:
                    screen.blit(debug_fps_surf, (8, 8))
                    screen.blit(debug_frametime, (8, 30))
                    screen.blit(debug_boidcount, (8, 52))
                pygame.display.update()

                fps_array.append(fps)
                frametime_array.append(frametime)
                boid_count_array.append(boid_count)
                frame_i += 1
                if frame_i == 2:
                    Boid(all_sprites)
                if frame_i >= max_boid_count:
                    running = False

            graph.style.use('_mpl-gallery')
            graph.subplot(2, 1, 1)
            graph.plot(boid_count_array, fps_array)
            graph.title('FPS vs Boids')
            graph.ylabel('FPS')
            graph.subplot(2, 1, 2)
            graph.plot(boid_count_array, frametime_array)
            graph.xlabel('Boid Count')
            graph.ylabel('ms / Frame')
            graph.rcParams.update({'figure.autolayout': True})
            graph.show()
            pygame.quit()
            print("done", len(fps_array), screen_width, screen_height, debug_draw, mouse_guidance)
        """.trimIndent()

        interp.executeScript("boids_test.py", script)

        assertTrue("Unexpected errors: $errors", errors.isEmpty())
        assertEquals(listOf("done 6 960 540 True True"), prints)

        // Crucially: pygame.quit() after graph.show() MUST NOT close the static Matplotlib figure!
        val state = session.frameState.value
        assertTrue(state.isOpen)
        assertTrue(state.isStaticPlot)
        assertTrue(session.keepWindowOpenAfterExit)
        assertEquals(0f, state.fps)
        assertEquals(null, state.iconBitmap)
        assertEquals("FPS vs Boids", state.title)
        assertTrue(state.ops.any { it is PyDrawOp.Lines })
        assertTrue(state.ops.any { it is PyDrawOp.Text && it.rotationDeg == -90f })

        val snapshotBmp = session.getCurrentSurfaceSnapshot()?.renderToBitmap()
        assertNotNull(snapshotBmp)
        assertEquals(800, snapshotBmp!!.width)
        assertEquals(600, snapshotBmp.height)
    }

    @Test
    fun styleUseDarkAndEmptyPlotAndInstanceIdentity_workCleanly() = runBlocking {
        val ws = tempFolder.newFolder("mpl_styles_identity")
        val session = PygameSession()
        val prints = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> prints.add(msg) },
            pygameSession = session
        )

        val code = """
            import matplotlib
            import matplotlib.pyplot as graph

            class Thing:
                def __init__(self, x):
                    self.x = x
                    self.self_ref = self

            a = Thing(1)
            b = Thing(1)
            print(a == a, a != b, a == b)

            assert '_mpl-gallery' in graph.style.available
            graph.style.use('dark_background')
            assert matplotlib.rcParams['axes.facecolor'] == '#1e293b'
            graph.rcParams['axes.grid'] = True

            graph.subplot(2, 1, 1)
            graph.plot([], [])
            graph.title('Empty Plot')
            graph.subplot(2, 1, 2)
            graph.plot([1, 2, 3], [2, 4, 3])
            graph.savefig('dark_plot.png')
            graph.close('all')
        """.trimIndent()

        interp.executeScript("styles_identity.py", code)
        assertEquals(listOf("True True False"), prints)

        val outFile = File(ws, "dark_plot.png")
        assertTrue(outFile.exists())
        val bmp = BitmapFactory.decodeFile(outFile.absolutePath)
        assertNotNull(bmp)
        // dark_background figure facecolor (#0f172a)
        assertEquals(Color.rgb(15, 23, 42), bmp!!.getPixel(2, 2))
    }

    @Test
    fun pygameVector2GfxdrawAndMatplotlibAlias_directApiParity() = runBlocking {
        val ws = tempFolder.newFolder("ws_boids_direct")
        val session = PygameSession()
        val lines = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> lines.add(msg) },
            pygameSession = session
        )
        interp.executeScript(
            "boids_direct.py",
            """
            import math
            import pygame
            import pygame.gfxdraw
            import matplotlib.pyplot as graph
            from os.path import join

            pygame.init()
            screen = pygame.display.set_mode((320, 200), pygame.RESIZABLE)
            surf = pygame.Surface((24, 24)).convert_alpha()
            rect = surf.get_frect(center=(160, 100))
            v1 = pygame.math.Vector2(rect.x, rect.y)
            v2 = pygame.math.Vector2(180, 100)
            dist_corner = pygame.math.Vector2.distance_to(v1, v2)
            dist_center = pygame.math.Vector2.distance_to(pygame.math.Vector2(rect.center[0], rect.center[1]), v2)
            v2.clamp_magnitude_ip(10)
            rotated = pygame.transform.rotozoom(surf, 45, 1)
            pygame.gfxdraw.circle(screen, int(rect.center[0]), int(rect.center[1]), 20, (255, 0, 0))

            graph.plot([1, 2, 3], [10, 20, 30])
            graph.title("Boids FPS")
            graph.show()

            print(join("textures", "boid.png"))
            print(round(dist_corner, 1), round(dist_center, 1), round(v2.length(), 1), rotated.get_width() > 0)
            """.trimIndent()
        )
        assertEquals("textures/boid.png", lines[0])
        assertEquals("34.2 20.0 10.0 True", lines[1])
    }
}
