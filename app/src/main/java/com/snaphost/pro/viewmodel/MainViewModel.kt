package com.snaphost.pro.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.snaphost.pro.data.ProjectImporter
import com.snaphost.pro.data.SettingsStore
import com.snaphost.pro.data.UserSettings
import com.snaphost.pro.model.DownloadState
import com.snaphost.pro.model.EditorTab
import com.snaphost.pro.model.FileNode
import com.snaphost.pro.model.ImportProgress
import com.snaphost.pro.model.ProjectWorkspace
import com.snaphost.pro.model.ServerState
import com.snaphost.pro.model.UpdateInfo
import com.snaphost.pro.server.NodeServerEngine
import com.snaphost.pro.server.ServerController
import com.snaphost.pro.server.ServerForegroundService
import com.snaphost.pro.update.UpdateManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val settingsStore = SettingsStore(context)
    private val importer = ProjectImporter(context)
    private val nodeEngine = NodeServerEngine(context)
    val updateManager = UpdateManager(context)

    val settings: StateFlow<UserSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    val serverState: StateFlow<ServerState> = ServerController.serverState
    val terminalLogs: StateFlow<List<String>> = ServerController.logs
    val downloadState: StateFlow<DownloadState> = updateManager.downloadState

    private val _projects = MutableStateFlow<List<ProjectWorkspace>>(emptyList())
    val projects: StateFlow<List<ProjectWorkspace>> = _projects.asStateFlow()

    private val _selectedWorkspace = MutableStateFlow<ProjectWorkspace?>(null)
    val selectedWorkspace: StateFlow<ProjectWorkspace?> = _selectedWorkspace.asStateFlow()

    private val _fileTree = MutableStateFlow<List<FileNode>>(emptyList())
    val fileTree: StateFlow<List<FileNode>> = _fileTree.asStateFlow()

    private val _openTabs = MutableStateFlow<List<EditorTab>>(emptyList())
    val openTabs: StateFlow<List<EditorTab>> = _openTabs.asStateFlow()

    private val _activeTabPath = MutableStateFlow<String?>(null)
    val activeTabPath: StateFlow<String?> = _activeTabPath.asStateFlow()

    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress.asStateFlow()

    private val _bannerError = MutableStateFlow<String?>(null)
    val bannerError: StateFlow<String?> = _bannerError.asStateFlow()

    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateInfo?> = _updateInfo.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _isRunningCommand = MutableStateFlow(false)
    val isRunningCommand: StateFlow<Boolean> = _isRunningCommand.asStateFlow()

    private val _pendingApkInstallPath = MutableStateFlow<String?>(null)
    val pendingApkInstallPath: StateFlow<String?> = _pendingApkInstallPath.asStateFlow()

    init {
        refreshWorkspaces()
        autoCheckForUpdates()
    }

    fun dismissError() {
        _bannerError.value = null
    }

    fun toggleTheme() {
        viewModelScope.launch {
            settingsStore.setDarkTheme(!settings.value.isDarkTheme)
        }
    }

    fun setSpaFallback(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setSpaFallback(enabled)
        }
    }

    fun refreshWorkspaces() {
        viewModelScope.launch {
            val list = importer.scanWorkspaces()
            _projects.value = list
            if (_selectedWorkspace.value == null && list.isNotEmpty()) {
                openWorkspaceInEditor(list.first())
            }
        }
    }

    fun importFolder(uri: Uri) {
        viewModelScope.launch {
            _bannerError.value = null
            try {
                val workspace = importer.importFromFolderUri(uri) { prog ->
                    _importProgress.value = prog
                }
                _importProgress.value = null
                refreshWorkspaces()
                openWorkspaceInEditor(workspace)
            } catch (e: Exception) {
                _importProgress.value = null
                _bannerError.value = e.message ?: "Folder import failed."
            }
        }
    }

    fun importZip(uri: Uri) {
        viewModelScope.launch {
            _bannerError.value = null
            try {
                val workspace = importer.importFromZipUri(uri) { prog ->
                    _importProgress.value = prog
                }
                _importProgress.value = null
                refreshWorkspaces()
                openWorkspaceInEditor(workspace)
            } catch (e: Exception) {
                _importProgress.value = null
                _bannerError.value = e.message ?: "ZIP import failed."
            }
        }
    }

    fun openWorkspaceInEditor(workspace: ProjectWorkspace) {
        _selectedWorkspace.value = workspace
        _openTabs.value = emptyList()
        _activeTabPath.value = null
        viewModelScope.launch {
            val rootDir = File(workspace.path)
            val tree = importer.buildFileTree(rootDir)
            _fileTree.value = tree
            val defaultEntry = listOf(
                "src/App.jsx", "src/App.tsx", "src/App.js", "index.html", "package.json"
            ).firstOrNull { File(rootDir, it).isFile }
            if (defaultEntry != null) {
                openFile(defaultEntry)
            }
        }
    }

    fun refreshFileTree() {
        val ws = _selectedWorkspace.value ?: return
        viewModelScope.launch {
            _fileTree.value = importer.buildFileTree(File(ws.path))
        }
    }

    fun openFile(relativePath: String) {
        val ws = _selectedWorkspace.value ?: return
        val existing = _openTabs.value.find { it.relativePath == relativePath }
        if (existing != null) {
            _activeTabPath.value = relativePath
            return
        }

        val file = File(ws.path, relativePath)
        if (!file.isFile) return

        val binaryExts = setOf("png", "jpg", "jpeg", "gif", "webp", "ico", "woff", "woff2", "ttf", "mp4", "mp3", "wasm")
        val isBin = file.extension.lowercase() in binaryExts || file.length() > 1_500_000L
        val text = if (isBin) "" else file.readText()

        val newTab = EditorTab(
            relativePath = relativePath,
            fileName = file.name,
            content = text,
            savedContent = text,
            isBinary = isBin
        )
        _openTabs.value = _openTabs.value + newTab
        _activeTabPath.value = relativePath
    }

    fun selectTab(relativePath: String) {
        _activeTabPath.value = relativePath
    }

    fun closeTab(relativePath: String) {
        val current = _openTabs.value.toMutableList()
        val idx = current.indexOfFirst { it.relativePath == relativePath }
        if (idx < 0) return
        current.removeAt(idx)
        _openTabs.value = current
        if (_activeTabPath.value == relativePath) {
            _activeTabPath.value = current.getOrNull((idx - 1).coerceAtLeast(0))?.relativePath
        }
    }

    fun updateActiveTabContent(newText: String) {
        val activePath = _activeTabPath.value ?: return
        _openTabs.value = _openTabs.value.map { tab ->
            if (tab.relativePath == activePath) tab.copy(content = newText) else tab
        }
    }

    fun saveActiveTab() {
        val ws = _selectedWorkspace.value ?: return
        val activePath = _activeTabPath.value ?: return
        val tab = _openTabs.value.find { it.relativePath == activePath } ?: return
        if (tab.isBinary) return

        val file = File(ws.path, activePath)
        file.parentFile?.mkdirs()
        file.writeText(tab.content)
        _openTabs.value = _openTabs.value.map {
            if (it.relativePath == activePath) it.copy(savedContent = it.content) else it
        }
    }

    fun saveAllTabs() {
        val ws = _selectedWorkspace.value ?: return
        val root = File(ws.path)
        _openTabs.value = _openTabs.value.map { tab ->
            if (!tab.isBinary && tab.isDirty) {
                val target = File(root, tab.relativePath)
                target.parentFile?.mkdirs()
                target.writeText(tab.content)
                tab.copy(savedContent = tab.content)
            } else {
                tab
            }
        }
    }

    fun createNewFile(relativePath: String) {
        val ws = _selectedWorkspace.value ?: return
        viewModelScope.launch {
            try {
                importer.createFile(File(ws.path), relativePath)
                refreshFileTree()
                openFile(relativePath)
            } catch (e: Exception) {
                _bannerError.value = e.message ?: "Unable to create file."
            }
        }
    }

    fun createNewFolder(relativePath: String) {
        val ws = _selectedWorkspace.value ?: return
        viewModelScope.launch {
            try {
                importer.createFolder(File(ws.path), relativePath)
                refreshFileTree()
            } catch (e: Exception) {
                _bannerError.value = e.message ?: "Unable to create folder."
            }
        }
    }

    fun renameEntry(relativePath: String, newName: String) {
        val ws = _selectedWorkspace.value ?: return
        viewModelScope.launch {
            try {
                val newRel = importer.renameEntry(File(ws.path), relativePath, newName)
                _openTabs.value = _openTabs.value.map { tab ->
                    if (tab.relativePath == relativePath) {
                        tab.copy(relativePath = newRel, fileName = newName)
                    } else {
                        tab
                    }
                }
                if (_activeTabPath.value == relativePath) {
                    _activeTabPath.value = newRel
                }
                refreshFileTree()
            } catch (e: Exception) {
                _bannerError.value = e.message ?: "Unable to rename entry."
            }
        }
    }

    fun deleteEntry(relativePath: String) {
        val ws = _selectedWorkspace.value ?: return
        viewModelScope.launch {
            importer.deleteEntry(File(ws.path), relativePath)
            closeTab(relativePath)
            refreshFileTree()
        }
    }

    fun deleteProject(workspace: ProjectWorkspace) {
        viewModelScope.launch {
            if (serverState.value.activeProjectId == workspace.id) {
                stopServer()
            }
            importer.deleteWorkspace(File(workspace.path))
            if (_selectedWorkspace.value?.id == workspace.id) {
                _selectedWorkspace.value = null
                _fileTree.value = emptyList()
                _openTabs.value = emptyList()
                _activeTabPath.value = null
            }
            refreshWorkspaces()
        }
    }

    fun startServer(workspace: ProjectWorkspace) {
        ServerController.clearLogs()
        ServerForegroundService.startServer(
            context = context,
            projectId = workspace.id,
            projectName = workspace.name,
            projectPath = workspace.path,
            projectType = workspace.type,
            spaFallback = settings.value.spaFallbackEnabled
        )
    }

    fun runAndRebuild(workspace: ProjectWorkspace? = _selectedWorkspace.value) {
        val target = workspace ?: return
        saveAllTabs()
        ServerController.clearLogs()
        ServerForegroundService.rebuildServer(
            context = context,
            projectId = target.id,
            projectName = target.name,
            projectPath = target.path,
            projectType = target.type,
            spaFallback = settings.value.spaFallbackEnabled
        )
    }

    fun stopServer() {
        ServerForegroundService.stopServer(context)
    }

    fun executeTerminalCommand(command: String) {
        val ws = _selectedWorkspace.value ?: run {
            ServerController.appendLog("[terminal] Select a project first.")
            return
        }
        viewModelScope.launch {
            _isRunningCommand.value = true
            try {
                val port = serverState.value.port
                val code = nodeEngine.executeCustomCommand(File(ws.path), command, port) { line ->
                    ServerController.appendLog(line)
                }
                ServerController.appendLog("[exit code $code]")
                refreshFileTree()
            } catch (e: Exception) {
                ServerController.appendLog("[error] ${e.message}")
            } finally {
                _isRunningCommand.value = false
            }
        }
    }

    fun clearTerminalLogs() {
        ServerController.clearLogs()
    }

    private fun autoCheckForUpdates() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (now - settings.value.lastUpdateCheckMs < 6 * 3600 * 1000L) return@launch
            checkForUpdates(silent = true)
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            try {
                val info = updateManager.checkLatestRelease()
                settingsStore.setLastUpdateCheckMs(System.currentTimeMillis())
                if (info.isUpdateAvailable || !silent) {
                    _updateInfo.value = info
                }
            } catch (e: Exception) {
                if (!silent) {
                    _bannerError.value = "Update check failed: ${e.message}"
                }
            } finally {
                _isCheckingUpdate.value = false
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateInfo.value = null
    }

    fun startUpdateDownload(apkUrl: String) {
        viewModelScope.launch {
            updateManager.downloadApk(apkUrl)
            val path = updateManager.downloadState.value.downloadedApkPath
            if (path != null) {
                attemptInstallApk(path)
            }
        }
    }

    fun cancelUpdateDownload() {
        updateManager.cancelDownload()
    }

    fun attemptInstallApk(apkPath: String) {
        if (updateManager.canInstallPackages()) {
            _pendingApkInstallPath.value = null
            updateManager.installDownloadedApk(apkPath)
        } else {
            _pendingApkInstallPath.value = apkPath
        }
    }

    fun resumePendingApkInstall() {
        val pending = _pendingApkInstallPath.value ?: return
        if (updateManager.canInstallPackages()) {
            _pendingApkInstallPath.value = null
            updateManager.installDownloadedApk(pending)
        }
    }
}
