package de.henni9000.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import de.henni9000.MainActivity
import de.henni9000.R
import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class BackgroundRunStatus(
    val isRunning: Boolean = false,
    val scriptName: String = "",
    val elapsedSeconds: Long = 0L,
    val outputLines: List<String> = emptyList()
)

class PythonRunnerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var executionJob: Job? = null
    private var tickerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopExecution("Stopped from notification")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val scriptName = intent.getStringExtra(EXTRA_SCRIPT_NAME) ?: "script.py"
                val scriptContent = intent.getStringExtra(EXTRA_SCRIPT_CONTENT) ?: ""
                val workspacePath = intent.getStringExtra(EXTRA_WORKSPACE_PATH)
                val maxRate = intent.getIntExtra(EXTRA_MAX_RATE, 500)
                startForeground(NOTIFICATION_ID, buildNotification(scriptName, 0L))
                launchScript(scriptName, scriptContent, workspacePath, maxRate)
            }
        }
        return START_NOT_STICKY
    }

    private fun launchScript(
        scriptName: String,
        scriptContent: String,
        workspacePath: String?,
        maxLinesPerSec: Int
    ) {
        executionJob?.cancel()
        tickerJob?.cancel()
        _status.value = BackgroundRunStatus(
            isRunning = true,
            scriptName = scriptName,
            elapsedSeconds = 0L,
            outputLines = listOf("[Background Service] Started $scriptName")
        )

        tickerJob = serviceScope.launch {
            var secs = 0L
            while (isActive && _status.value.isRunning) {
                delay(1000L)
                if (!isActive) break
                secs++
                _status.update { cur -> if (cur.isRunning) cur.copy(elapsedSeconds = secs) else cur }
                val mgr = getSystemService(NotificationManager::class.java)
                mgr.notify(NOTIFICATION_ID, buildNotification(scriptName, secs))
            }
        }

        val currentTicker = tickerJob
        executionJob = serviceScope.launch {
            val myJob = currentCoroutineContext()[Job]
            var windowStart = System.currentTimeMillis()
            var windowCount = 0
            val workspaceDir = workspacePath?.let { File(it) }
            val interpreter = PythonInterpreter(
                workspaceDir = workspaceDir,
                installedPackages = emptySet(),
                onPrint = { text, isErr ->
                    val now = System.currentTimeMillis()
                    if (now - windowStart > 1000L) {
                        windowStart = now
                        windowCount = 0
                    }
                    windowCount++
                    if (windowCount > maxLinesPerSec) {
                        throw InterruptedException("Watchdog terminated runaway output (>$maxLinesPerSec lines/sec)")
                    }
                    val prefix = if (isErr) "[stderr] " else ""
                    _status.update { cur ->
                        cur.copy(outputLines = (cur.outputLines + "$prefix$text").takeLast(200))
                    }
                }
            )
            try {
                interpreter.executeScript(scriptName, scriptContent)
                if (executionJob === myJob) {
                    _status.update { cur ->
                        cur.copy(
                            isRunning = false,
                            outputLines = (cur.outputLines + "[Background Service] Completed cleanly").takeLast(200)
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (executionJob === myJob) {
                    _status.update { cur ->
                        cur.copy(
                            isRunning = false,
                            outputLines = (cur.outputLines + "[Background Service] ${e.message ?: "Stopped"}").takeLast(200)
                        )
                    }
                }
            } finally {
                if (executionJob === myJob) {
                    currentTicker?.cancel()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun stopExecution(reason: String) {
        val jobToCancel = executionJob
        val tickerToCancel = tickerJob
        executionJob = null
        tickerJob = null
        jobToCancel?.cancel()
        tickerToCancel?.cancel()
        _status.update { cur ->
            cur.copy(
                isRunning = false,
                outputLines = (cur.outputLines + "[Background Service] $reason").takeLast(200)
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.fg_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.fg_channel_desc)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(scriptName: String, elapsedSeconds: Long): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, PythonRunnerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("PySlate Running: $scriptName")
            .setContentText("Active background execution (${elapsedSeconds}s)")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.stop_script), stopIntent)
            .build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "pyslate_bg_runner"
        const val NOTIFICATION_ID = 4107
        const val ACTION_START = "de.henni9000.action.START_PYTHON_BG"
        const val ACTION_STOP = "de.henni9000.action.STOP_PYTHON_BG"
        const val EXTRA_SCRIPT_NAME = "extra_script_name"
        const val EXTRA_SCRIPT_CONTENT = "extra_script_content"
        const val EXTRA_WORKSPACE_PATH = "extra_workspace_path"
        const val EXTRA_MAX_RATE = "extra_max_rate"

        private val _status = MutableStateFlow(BackgroundRunStatus())
        val status: StateFlow<BackgroundRunStatus> = _status.asStateFlow()

        fun startScript(
            context: Context,
            scriptName: String,
            scriptContent: String,
            workspacePath: String?,
            maxRate: Int
        ) {
            val intent = Intent(context, PythonRunnerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SCRIPT_NAME, scriptName)
                putExtra(EXTRA_SCRIPT_CONTENT, scriptContent)
                putExtra(EXTRA_WORKSPACE_PATH, workspacePath)
                putExtra(EXTRA_MAX_RATE, maxRate)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopScript(context: Context) {
            val intent = Intent(context, PythonRunnerService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
