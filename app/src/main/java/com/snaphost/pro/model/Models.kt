package com.snaphost.pro.model

enum class ProjectType(val label: String) {
    REACT_NODE("React / Vite"),
    STATIC_HTML("HTML / CSS / JS")
}

enum class ServerStatus(val label: String) {
    STOPPED("Stopped"),
    STARTING("Starting"),
    INSTALLING("Installing"),
    RUNNING("Live"),
    ERROR("Error")
}

data class ProjectWorkspace(
    val id: String,
    val name: String,
    val path: String,
    val type: ProjectType,
    val lastModifiedMs: Long,
    val fileCount: Int,
    val hasNodeModules: Boolean
)

data class ServerState(
    val status: ServerStatus = ServerStatus.STOPPED,
    val activeProjectId: String? = null,
    val activeProjectName: String? = null,
    val projectType: ProjectType? = null,
    val port: Int = 3000,
    val url: String? = null,
    val statusDetail: String = "Server idle",
    val errorMessage: String? = null
)

data class EditorTab(
    val relativePath: String,
    val fileName: String,
    val content: String,
    val savedContent: String,
    val isBinary: Boolean = false
) {
    val isDirty: Boolean get() = !isBinary && content != savedContent
}

data class FileNode(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val children: List<FileNode> = emptyList()
)

data class ImportProgress(
    val phase: String,
    val currentFile: String,
    val processedFiles: Int,
    val totalFiles: Int,
    val percent: Int
)

data class UpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val isUpdateAvailable: Boolean
)

data class DownloadState(
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val percent: Int = 0,
    val downloadedApkPath: String? = null,
    val error: String? = null
)
