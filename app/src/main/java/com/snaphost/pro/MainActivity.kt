package com.snaphost.pro

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.snaphost.pro.model.ServerStatus
import com.snaphost.pro.ui.screens.DashboardScreen
import com.snaphost.pro.ui.screens.EditorScreen
import com.snaphost.pro.ui.screens.SettingsScreen
import com.snaphost.pro.ui.screens.TerminalScreen
import com.snaphost.pro.ui.screens.UpdateDialog
import com.snaphost.pro.ui.theme.SnapHostColors
import com.snaphost.pro.ui.theme.SnapHostTheme
import com.snaphost.pro.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onResume() {
        super.onResume()
        viewModel.resumePendingApkInstall()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val settings by viewModel.settings.collectAsState()
            val projects by viewModel.projects.collectAsState()
            val selectedWorkspace by viewModel.selectedWorkspace.collectAsState()
            val fileTree by viewModel.fileTree.collectAsState()
            val openTabs by viewModel.openTabs.collectAsState()
            val activeTabPath by viewModel.activeTabPath.collectAsState()
            val serverState by viewModel.serverState.collectAsState()
            val terminalLogs by viewModel.terminalLogs.collectAsState()
            val importProgress by viewModel.importProgress.collectAsState()
            val bannerError by viewModel.bannerError.collectAsState()
            val updateInfo by viewModel.updateInfo.collectAsState()
            val downloadState by viewModel.downloadState.collectAsState()
            val isCheckingUpdate by viewModel.isCheckingUpdate.collectAsState()
            val isRunningCommand by viewModel.isRunningCommand.collectAsState()
            val pendingApkInstallPath by viewModel.pendingApkInstallPath.collectAsState()

            var selectedNavTab by rememberSaveable { mutableIntStateOf(0) }

            val notificationPermLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { _ -> }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }

            val folderPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree()
            ) { uri ->
                if (uri != null) viewModel.importFolder(uri)
            }

            val zipPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) viewModel.importZip(uri)
            }

            SnapHostTheme(darkTheme = settings.isDarkTheme) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        Column {
                            TopAppBar(
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                title = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_snaphost_logo),
                                            contentDescription = null,
                                            tint = Color.Unspecified,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Text(
                                            text = "SnapHost",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp
                                        )
                                        if (serverState.status == ServerStatus.RUNNING) {
                                            Surface(
                                                shape = RoundedCornerShape(99.dp),
                                                color = SnapHostColors.Emerald.copy(alpha = 0.16f)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(6.dp)
                                                            .clip(CircleShape)
                                                            .background(SnapHostColors.Emerald)
                                                    )
                                                    Text(
                                                        text = ":${serverState.port}",
                                                        color = SnapHostColors.Emerald,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                actions = {
                                    IconButton(onClick = { viewModel.toggleTheme() }) {
                                        Icon(
                                            painter = painterResource(
                                                if (settings.isDarkTheme) R.drawable.ic_sun else R.drawable.ic_moon
                                            ),
                                            contentDescription = "Toggle Theme",
                                            modifier = Modifier.size(20.dp),
                                            tint = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        }
                    },
                    bottomBar = {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                                val items = listOf(
                                    Triple("Projects", R.drawable.ic_server, 0),
                                    Triple("Editor", R.drawable.ic_code, 1),
                                    Triple("Terminal", R.drawable.ic_terminal, 2),
                                    Triple("Settings", R.drawable.ic_settings, 3)
                                )
                                items.forEach { (label, iconRes, index) ->
                                    NavigationBarItem(
                                        selected = selectedNavTab == index,
                                        onClick = { selectedNavTab = index },
                                        icon = {
                                            Icon(
                                                painter = painterResource(iconRes),
                                                contentDescription = label,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        },
                                        label = { Text(label, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (bannerError != null) {
                            Surface(
                                color = SnapHostColors.Rose.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, SnapHostColors.Rose.copy(alpha = 0.4f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = bannerError ?: "",
                                        color = SnapHostColors.Rose,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    IconButton(
                                        onClick = { viewModel.dismissError() },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_close),
                                            contentDescription = "Dismiss",
                                            tint = SnapHostColors.Rose,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            when (selectedNavTab) {
                                0 -> DashboardScreen(
                                    projects = projects,
                                    serverState = serverState,
                                    importProgress = importProgress,
                                    onImportFolderClick = { folderPicker.launch(null) },
                                    onImportZipClick = {
                                        zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed"))
                                    },
                                    onStartProject = { viewModel.startServer(it) },
                                    onRebuildProject = { viewModel.runAndRebuild(it) },
                                    onStopServer = { viewModel.stopServer() },
                                    onOpenEditor = { ws ->
                                        viewModel.openWorkspaceInEditor(ws)
                                        selectedNavTab = 1
                                    },
                                    onDeleteProject = { viewModel.deleteProject(it) }
                                )

                                1 -> EditorScreen(
                                    workspace = selectedWorkspace,
                                    fileTree = fileTree,
                                    openTabs = openTabs,
                                    activeTabPath = activeTabPath,
                                    isDarkTheme = settings.isDarkTheme,
                                    onOpenFile = { viewModel.openFile(it) },
                                    onSelectTab = { viewModel.selectTab(it) },
                                    onCloseTab = { viewModel.closeTab(it) },
                                    onContentChanged = { viewModel.updateActiveTabContent(it) },
                                    onSaveActiveTab = { viewModel.saveActiveTab() },
                                    onRunAndRebuild = {
                                        viewModel.runAndRebuild()
                                        selectedNavTab = 2
                                    },
                                    onCreateFile = { viewModel.createNewFile(it) },
                                    onCreateFolder = { viewModel.createNewFolder(it) },
                                    onRenameEntry = { path, name -> viewModel.renameEntry(path, name) },
                                    onDeleteEntry = { viewModel.deleteEntry(it) }
                                )

                                2 -> TerminalScreen(
                                    logs = terminalLogs,
                                    serverState = serverState,
                                    isRunningCommand = isRunningCommand,
                                    onRunCommand = { viewModel.executeTerminalCommand(it) },
                                    onClearLogs = { viewModel.clearTerminalLogs() }
                                )

                                3 -> SettingsScreen(
                                    settings = settings,
                                    isCheckingUpdate = isCheckingUpdate,
                                    onToggleTheme = { viewModel.toggleTheme() },
                                    onToggleSpaFallback = { viewModel.setSpaFallback(it) },
                                    onCheckForUpdates = { viewModel.checkForUpdates(silent = false) }
                                )
                            }
                        }
                    }
                }

                if (updateInfo != null) {
                    UpdateDialog(
                        updateInfo = updateInfo!!,
                        downloadState = downloadState,
                        needsUnknownSourcesPermission = pendingApkInstallPath != null,
                        onDownloadAndInstall = { url -> viewModel.startUpdateDownload(url) },
                        onCancelDownload = { viewModel.cancelUpdateDownload() },
                        onOpenUnknownSourcesSettings = {
                            startActivity(viewModel.updateManager.buildManageUnknownSourcesIntent())
                        },
                        onDismiss = { viewModel.dismissUpdateDialog() }
                    )
                }
            }
        }
    }
}
