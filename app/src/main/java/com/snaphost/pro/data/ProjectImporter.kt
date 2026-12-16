package com.snaphost.pro.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.snaphost.pro.model.FileNode
import com.snaphost.pro.model.ImportProgress
import com.snaphost.pro.model.ProjectType
import com.snaphost.pro.model.ProjectWorkspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class ProjectImporter(private val context: Context) {

    companion object {
        private val IGNORED_DIRS = setOf(
            "node_modules", ".git", "dist", "build", ".next", ".cache", "__MACOSX"
        )
        private val IGNORED_FILES = setOf(
            ".DS_Store", "Thumbs.db", "package-lock.json", "yarn.lock", "pnpm-lock.yaml", "bun.lockb"
        )
        private val TREE_IGNORED_DIRS = setOf("node_modules", ".git")
    }

    val workspacesRoot: File
        get() = File(context.filesDir, "workspaces").apply { mkdirs() }

    suspend fun scanWorkspaces(): List<ProjectWorkspace> = withContext(Dispatchers.IO) {
        val dirs = workspacesRoot.listFiles { f -> f.isDirectory } ?: return@withContext emptyList()
        dirs.mapNotNull { dir ->
            val type = detectProjectType(dir) ?: return@mapNotNull null
            val displayName = resolveProjectDisplayName(dir, type)
            val fileCount = countProjectFiles(dir)
            ProjectWorkspace(
                id = dir.name,
                name = displayName,
                path = dir.absolutePath,
                type = type,
                lastModifiedMs = dir.lastModified(),
                fileCount = fileCount,
                hasNodeModules = File(dir, "node_modules").isDirectory
            )
        }.sortedByDescending { it.lastModifiedMs }
    }

    fun detectProjectType(projectDir: File): ProjectType? {
        if (File(projectDir, "package.json").isFile) {
            return ProjectType.REACT_NODE
        }
        if (File(projectDir, "index.html").isFile) {
            return ProjectType.STATIC_HTML
        }
        val hasHtml = projectDir.walkTopDown()
            .maxDepth(2)
            .any { it.isFile && (it.extension.equals("html", true) || it.extension.equals("htm", true)) }
        return if (hasHtml) ProjectType.STATIC_HTML else null
    }

    private fun resolveProjectDisplayName(projectDir: File, type: ProjectType): String {
        if (type == ProjectType.REACT_NODE) {
            val pkgFile = File(projectDir, "package.json")
            if (pkgFile.isFile) {
                try {
                    val json = JSONObject(pkgFile.readText())
                    val pkgName = json.optString("name").trim()
                    if (pkgName.isNotEmpty()) return pkgName
                } catch (_: Exception) {
                    // Fallback to directory name
                }
            }
        }
        return projectDir.name.substringBeforeLast("_").ifBlank { projectDir.name }
    }

    private fun countProjectFiles(projectDir: File): Int {
        var count = 0
        fun walk(dir: File) {
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    if (child.name !in TREE_IGNORED_DIRS) walk(child)
                } else if (child.isFile) {
                    count++
                }
            }
        }
        walk(projectDir)
        return count
    }

    suspend fun importFromFolderUri(
        treeUri: Uri,
        onProgress: (ImportProgress) -> Unit
    ): ProjectWorkspace = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalArgumentException("Unable to access selected folder.")
        val rawFolderName = rootDoc.name ?: "imported-project"

        onProgress(ImportProgress("Scanning folder...", rawFolderName, 0, 0, 0))

        val filesToCopy = mutableListOf<Pair<String, DocumentFile>>()
        collectDocumentFiles(rootDoc, "", filesToCopy)

        if (filesToCopy.isEmpty()) {
            throw IllegalStateException("Selected folder contains no valid project files.")
        }

        val paths = filesToCopy.map { it.first }
        val rootPrefix = findRootPrefix(paths)
        val filtered = filesToCopy.mapNotNull { (relPath, doc) ->
            if (rootPrefix.isNotEmpty() && !relPath.startsWith(rootPrefix)) return@mapNotNull null
            val stripped = if (rootPrefix.isNotEmpty()) relPath.removePrefix(rootPrefix) else relPath
            if (stripped.isBlank()) null else stripped to doc
        }

        validateRootMarkers(filtered.map { it.first })

        val workspaceId = sanitizeWorkspaceId(rawFolderName)
        val targetDir = File(workspacesRoot, workspaceId)
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()

        val total = filtered.size
        filtered.forEachIndexed { index, (relPath, doc) ->
            val outFile = safeResolveTargetFile(targetDir, relPath)
            outFile.parentFile?.mkdirs()
            context.contentResolver.openInputStream(doc.uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            val done = index + 1
            onProgress(
                ImportProgress(
                    phase = "Importing folder...",
                    currentFile = relPath,
                    processedFiles = done,
                    totalFiles = total,
                    percent = ((done * 100f) / total).toInt().coerceIn(0, 100)
                )
            )
        }

        val type = detectProjectType(targetDir)
            ?: throw IllegalStateException("Missing package.json or index.html at project root.")

        ProjectWorkspace(
            id = targetDir.name,
            name = resolveProjectDisplayName(targetDir, type),
            path = targetDir.absolutePath,
            type = type,
            lastModifiedMs = System.currentTimeMillis(),
            fileCount = total,
            hasNodeModules = false
        )
    }

    private fun collectDocumentFiles(
        dir: DocumentFile,
        prefix: String,
        out: MutableList<Pair<String, DocumentFile>>
    ) {
        val children = dir.listFiles()
        for (child in children) {
            val name = child.name ?: continue
            if (child.isDirectory) {
                if (name in IGNORED_DIRS) continue
                val nextPrefix = if (prefix.isEmpty()) name else "$prefix/$name"
                collectDocumentFiles(child, nextPrefix, out)
            } else if (child.isFile) {
                if (name in IGNORED_FILES) continue
                val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
                out.add(relPath to child)
            }
        }
    }

    suspend fun importFromZipUri(
        zipUri: Uri,
        onProgress: (ImportProgress) -> Unit
    ): ProjectWorkspace = withContext(Dispatchers.IO) {
        val zipName = resolveDisplayFileName(zipUri).removeSuffix(".zip").ifBlank { "zip-project" }
        onProgress(ImportProgress("Reading ZIP archive...", zipName, 0, 0, 0))

        val entries = mutableListOf<Pair<String, ByteArray>>()
        context.contentResolver.openInputStream(zipUri)?.use { rawIn ->
            ZipInputStream(BufferedInputStream(rawIn)).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val cleaned = normalizePath(entry.name)
                        val segments = cleaned.split('/').filter { it.isNotEmpty() }
                        if (segments.isNotEmpty() && !hasIgnoredPathSegment(segments)) {
                            val baos = ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            var read: Int
                            while (zis.read(buf).also { read = it } != -1) {
                                baos.write(buf, 0, read)
                            }
                            entries.add(cleaned to baos.toByteArray())
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: throw IllegalStateException("Unable to open selected ZIP archive.")

        if (entries.isEmpty()) {
            throw IllegalStateException("ZIP archive contains no valid source files.")
        }

        val rootPrefix = findRootPrefix(entries.map { it.first })
        val flattened = entries.mapNotNull { (relPath, bytes) ->
            if (rootPrefix.isNotEmpty() && !relPath.startsWith(rootPrefix)) return@mapNotNull null
            val stripped = if (rootPrefix.isNotEmpty()) relPath.removePrefix(rootPrefix) else relPath
            if (stripped.isBlank()) null else stripped to bytes
        }

        validateRootMarkers(flattened.map { it.first })

        val workspaceId = sanitizeWorkspaceId(zipName)
        val targetDir = File(workspacesRoot, workspaceId)
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()

        val total = flattened.size
        flattened.forEachIndexed { index, (relPath, bytes) ->
            val outFile = safeResolveTargetFile(targetDir, relPath)
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { it.write(bytes) }
            val done = index + 1
            onProgress(
                ImportProgress(
                    phase = "Extracting archive...",
                    currentFile = relPath,
                    processedFiles = done,
                    totalFiles = total,
                    percent = ((done * 100f) / total).toInt().coerceIn(0, 100)
                )
            )
        }

        val type = detectProjectType(targetDir)
            ?: throw IllegalStateException("Missing package.json or index.html at project root.")

        ProjectWorkspace(
            id = targetDir.name,
            name = resolveProjectDisplayName(targetDir, type),
            path = targetDir.absolutePath,
            type = type,
            lastModifiedMs = System.currentTimeMillis(),
            fileCount = total,
            hasNodeModules = false
        )
    }

    private fun normalizePath(raw: String): String {
        return raw.replace('\\', '/').trimStart('/').removePrefix("./")
    }

    private fun hasIgnoredPathSegment(segments: List<String>): Boolean {
        for (i in 0 until segments.size - 1) {
            if (segments[i] in IGNORED_DIRS) return true
        }
        val file = segments.last()
        return file in IGNORED_DIRS || file in IGNORED_FILES
    }

    private fun findRootPrefix(paths: List<String>): String {
        val pkgCandidate = paths
            .filter { it == "package.json" || it.endsWith("/package.json") }
            .minByOrNull { it.count { ch -> ch == '/' } }
        if (pkgCandidate != null) {
            val idx = pkgCandidate.lastIndexOf('/')
            return if (idx >= 0) pkgCandidate.substring(0, idx + 1) else ""
        }
        val htmlCandidate = paths
            .filter { it == "index.html" || it.endsWith("/index.html") }
            .minByOrNull { it.count { ch -> ch == '/' } }
        if (htmlCandidate != null) {
            val idx = htmlCandidate.lastIndexOf('/')
            return if (idx >= 0) htmlCandidate.substring(0, idx + 1) else ""
        }
        return ""
    }

    private fun validateRootMarkers(paths: List<String>) {
        val hasPackage = "package.json" in paths
        val hasHtml = paths.any { it.endsWith(".html", ignoreCase = true) || it.endsWith(".htm", ignoreCase = true) }
        if (!hasPackage && !hasHtml) {
            throw IllegalStateException(
                "Invalid project: neither package.json nor an HTML entry file (index.html) was found."
            )
        }
    }

    private fun safeResolveTargetFile(rootDir: File, relativePath: String): File {
        val rootCanonical = rootDir.canonicalPath + File.separator
        val candidate = File(rootDir, relativePath)
        val candidateCanonical = candidate.canonicalPath
        if (!candidateCanonical.startsWith(rootCanonical)) {
            throw SecurityException("Blocked unsafe path traversal entry: $relativePath")
        }
        return candidate
    }

    private fun resolveDisplayFileName(uri: Uri): String {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIdx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(nameIdx) ?: "project.zip"
            }
        }
        return uri.lastPathSegment ?: "project.zip"
    }

    private fun sanitizeWorkspaceId(rawName: String): String {
        val clean = rawName.lowercase()
            .replace(Regex("[^a-z0-9-_]"), "-")
            .trim('-')
            .ifBlank { "project" }
        var candidate = clean
        var suffix = 2
        while (File(workspacesRoot, candidate).exists()) {
            candidate = "$clean-$suffix"
            suffix++
        }
        return candidate
    }

    suspend fun buildFileTree(projectDir: File): List<FileNode> = withContext(Dispatchers.IO) {
        fun readDir(dir: File, prefix: String): List<FileNode> {
            val children = dir.listFiles() ?: return emptyList()
            return children.mapNotNull { entry ->
                val rel = if (prefix.isEmpty()) entry.name else "$prefix/${entry.name}"
                if (entry.isDirectory) {
                    if (entry.name in TREE_IGNORED_DIRS) return@mapNotNull null
                    FileNode(
                        name = entry.name,
                        relativePath = rel,
                        isDirectory = true,
                        children = readDir(entry, rel)
                    )
                } else {
                    FileNode(
                        name = entry.name,
                        relativePath = rel,
                        isDirectory = false,
                        sizeBytes = entry.length()
                    )
                }
            }.sortedWith(compareBy<FileNode> { !it.isDirectory }.thenBy { it.name.lowercase() })
        }
        readDir(projectDir, "")
    }

    suspend fun createFile(projectDir: File, relativePath: String): File = withContext(Dispatchers.IO) {
        val target = safeResolveTargetFile(projectDir, relativePath)
        if (target.exists()) throw IllegalStateException("File already exists: $relativePath")
        target.parentFile?.mkdirs()
        target.createNewFile()
        target
    }

    suspend fun createFolder(projectDir: File, relativePath: String): File = withContext(Dispatchers.IO) {
        val target = safeResolveTargetFile(projectDir, relativePath)
        if (target.exists()) throw IllegalStateException("Folder already exists: $relativePath")
        target.mkdirs()
        target
    }

    suspend fun renameEntry(projectDir: File, relativePath: String, newName: String): String =
        withContext(Dispatchers.IO) {
            val source = safeResolveTargetFile(projectDir, relativePath)
            if (!source.exists()) throw IllegalStateException("Entry not found: $relativePath")
            val parentRel = relativePath.substringBeforeLast('/', "")
            val newRel = if (parentRel.isEmpty()) newName else "$parentRel/$newName"
            val dest = safeResolveTargetFile(projectDir, newRel)
            if (dest.exists()) throw IllegalStateException("Target already exists: $newRel")
            if (!source.renameTo(dest)) throw IllegalStateException("Unable to rename $relativePath")
            newRel
        }

    suspend fun deleteEntry(projectDir: File, relativePath: String) = withContext(Dispatchers.IO) {
        val target = safeResolveTargetFile(projectDir, relativePath)
        if (target.exists()) {
            target.deleteRecursively()
        }
    }

    suspend fun deleteWorkspace(projectDir: File) = withContext(Dispatchers.IO) {
        if (projectDir.exists()) {
            projectDir.deleteRecursively()
        }
    }

    fun computePackageJsonHash(projectDir: File): String? {
        val pkgFile = File(projectDir, "package.json")
        if (!pkgFile.isFile) return null
        val digest = MessageDigest.getInstance("SHA-256").digest(pkgFile.readBytes())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
