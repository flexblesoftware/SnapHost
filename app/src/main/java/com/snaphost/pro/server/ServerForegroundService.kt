package com.snaphost.pro.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.snaphost.pro.MainActivity
import com.snaphost.pro.R
import com.snaphost.pro.model.ProjectType
import com.snaphost.pro.model.ServerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class ServerForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "snaphost_server_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.snaphost.pro.action.START_SERVER"
        const val ACTION_REBUILD = "com.snaphost.pro.action.REBUILD_SERVER"
        const val ACTION_STOP = "com.snaphost.pro.action.STOP_SERVER"

        const val EXTRA_PROJECT_ID = "extra_project_id"
        const val EXTRA_PROJECT_NAME = "extra_project_name"
        const val EXTRA_PROJECT_PATH = "extra_project_path"
        const val EXTRA_PROJECT_TYPE = "extra_project_type"
        const val EXTRA_SPA_FALLBACK = "extra_spa_fallback"

        fun startServer(
            context: Context,
            projectId: String,
            projectName: String,
            projectPath: String,
            projectType: ProjectType,
            spaFallback: Boolean
        ) {
            val intent = Intent(context, ServerForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PROJECT_ID, projectId)
                putExtra(EXTRA_PROJECT_NAME, projectName)
                putExtra(EXTRA_PROJECT_PATH, projectPath)
                putExtra(EXTRA_PROJECT_TYPE, projectType.name)
                putExtra(EXTRA_SPA_FALLBACK, spaFallback)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun rebuildServer(
            context: Context,
            projectId: String,
            projectName: String,
            projectPath: String,
            projectType: ProjectType,
            spaFallback: Boolean
        ) {
            val intent = Intent(context, ServerForegroundService::class.java).apply {
                action = ACTION_REBUILD
                putExtra(EXTRA_PROJECT_ID, projectId)
                putExtra(EXTRA_PROJECT_NAME, projectName)
                putExtra(EXTRA_PROJECT_PATH, projectPath)
                putExtra(EXTRA_PROJECT_TYPE, projectType.name)
                putExtra(EXTRA_SPA_FALLBACK, spaFallback)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopServer(context: Context) {
            val intent = Intent(context, ServerForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var startupJob: Job? = null
    private var staticServer: StaticHttpServer? = null
    private lateinit var nodeEngine: NodeServerEngine

    override fun onCreate() {
        super.onCreate()
        nodeEngine = NodeServerEngine(applicationContext)
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopActiveServers()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, ACTION_REBUILD -> {
                val projectId = intent.getStringExtra(EXTRA_PROJECT_ID) ?: return START_NOT_STICKY
                val projectName = intent.getStringExtra(EXTRA_PROJECT_NAME) ?: "Workspace"
                val projectPath = intent.getStringExtra(EXTRA_PROJECT_PATH) ?: return START_NOT_STICKY
                val typeName = intent.getStringExtra(EXTRA_PROJECT_TYPE) ?: ProjectType.STATIC_HTML.name
                val projectType = ProjectType.valueOf(typeName)
                val spaFallback = intent.getBooleanExtra(EXTRA_SPA_FALLBACK, true)

                promoteForeground(projectName, "Starting localhost server...")
                launchServer(projectId, projectName, File(projectPath), projectType, spaFallback)
            }
        }
        return START_STICKY
    }

    private fun launchServer(
        projectId: String,
        projectName: String,
        projectDir: File,
        projectType: ProjectType,
        spaFallback: Boolean
    ) {
        startupJob?.cancel()
        stopActiveServers(resetState = false)

        val port = ServerController.findAvailablePort(3000, 3020)
        val url = "http://localhost:$port"

        ServerController.updateState {
            it.copy(
                status = ServerStatus.STARTING,
                activeProjectId = projectId,
                activeProjectName = projectName,
                projectType = projectType,
                port = port,
                url = null,
                statusDetail = "Initializing runtime on port $port...",
                errorMessage = null
            )
        }

        startupJob = serviceScope.launch {
            try {
                if (projectType == ProjectType.STATIC_HTML) {
                    val server = StaticHttpServer(
                        rootDir = projectDir,
                        port = port,
                        spaFallbackEnabled = spaFallback,
                        onLog = { line -> ServerController.appendLog(line) }
                    )
                    staticServer = server
                    server.start(serviceScope)
                    ServerController.updateState {
                        it.copy(
                            status = ServerStatus.RUNNING,
                            port = port,
                            url = url,
                            statusDetail = "Static HTTP server live at $url",
                            errorMessage = null
                        )
                    }
                    updateNotification(projectName, url)
                } else {
                    if (nodeEngine.shouldRunNpmInstall(projectDir)) {
                        ServerController.updateState {
                            it.copy(
                                status = ServerStatus.INSTALLING,
                                statusDetail = "Installing npm dependencies..."
                            )
                        }
                        updateNotification(projectName, "Running npm install...")
                        val code = nodeEngine.runNpmInstall(projectDir, port) { line ->
                            ServerController.appendLog(line)
                        }
                        if (code != 0) {
                            throw IllegalStateException("npm install failed with exit code $code.")
                        }
                    } else {
                        ServerController.appendLog("[npm] node_modules matches package.json hash; skipping install.")
                    }

                    ServerController.updateState {
                        it.copy(
                            status = ServerStatus.STARTING,
                            statusDetail = "Starting Node.js dev server..."
                        )
                    }

                    var markedRunning = false
                    nodeEngine.startDevServer(
                        scope = serviceScope,
                        projectDir = projectDir,
                        port = port,
                        onLog = { line ->
                            ServerController.appendLog(line)
                            if (!markedRunning &&
                                (line.contains("http://", ignoreCase = true) ||
                                    line.contains("ready in", ignoreCase = true) ||
                                    line.contains("listening", ignoreCase = true))
                            ) {
                                markedRunning = true
                                ServerController.updateState {
                                    it.copy(
                                        status = ServerStatus.RUNNING,
                                        port = port,
                                        url = url,
                                        statusDetail = "Dev server live at $url",
                                        errorMessage = null
                                    )
                                }
                                updateNotification(projectName, url)
                            }
                        },
                        onExit = { exitCode ->
                            if (exitCode != 0 && exitCode != 143) {
                                ServerController.updateState {
                                    it.copy(
                                        status = ServerStatus.ERROR,
                                        url = null,
                                        statusDetail = "Server exited with code $exitCode",
                                        errorMessage = "Dev server exited unexpectedly with code $exitCode."
                                    )
                                }
                                updateNotification(projectName, "Server exited ($exitCode)")
                            }
                        }
                    )

                    // Fallback readiness marker if bundler outputs silent start
                    delay(2500)
                    if (!markedRunning && ServerController.serverState.value.status == ServerStatus.STARTING) {
                        markedRunning = true
                        ServerController.updateState {
                            it.copy(
                                status = ServerStatus.RUNNING,
                                port = port,
                                url = url,
                                statusDetail = "Server live at $url",
                                errorMessage = null
                            )
                        }
                        updateNotification(projectName, url)
                    }
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Unable to start server."
                ServerController.appendLog("[error] $msg")
                ServerController.updateState {
                    it.copy(
                        status = ServerStatus.ERROR,
                        url = null,
                        statusDetail = "Server error",
                        errorMessage = msg
                    )
                }
                updateNotification(projectName, "Error: $msg")
            }
        }
    }

    private fun stopActiveServers(resetState: Boolean = true) {
        staticServer?.stop()
        staticServer = null
        nodeEngine.stop()
        if (resetState) {
            ServerController.updateState {
                it.copy(
                    status = ServerStatus.STOPPED,
                    activeProjectId = null,
                    activeProjectName = null,
                    projectType = null,
                    url = null,
                    statusDetail = "Server stopped",
                    errorMessage = null
                )
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "SnapHost Localhost Server",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps your localhost web server active while previewing in Chrome"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun promoteForeground(projectName: String, contentText: String) {
        val notification = buildNotification(projectName, contentText, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(projectName: String, urlOrStatus: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val url = if (urlOrStatus.startsWith("http://")) urlOrStatus else null
        nm.notify(NOTIFICATION_ID, buildNotification(projectName, urlOrStatus, url))
    }

    private fun buildNotification(projectName: String, detail: String, url: String?): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ServerForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_snaphost_logo)
            .setContentTitle("SnapHost: $projectName")
            .setContentText(detail)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(R.drawable.ic_stop, "Stop Server", stopIntent)

        if (url != null) {
            val chromeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage("com.android.chrome")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val openChromePending = PendingIntent.getActivity(
                this,
                2,
                chromeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(R.drawable.ic_chrome, "Open Chrome", openChromePending)
        }

        return builder.build()
    }

    override fun onDestroy() {
        startupJob?.cancel()
        stopActiveServers()
        serviceScope.cancel()
        super.onDestroy()
    }
}
