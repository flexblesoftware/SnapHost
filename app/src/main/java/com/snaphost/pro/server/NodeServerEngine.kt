package com.snaphost.pro.server

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

class NodeServerEngine(private val context: Context) {

    @Volatile
    private var activeProcess: Process? = null
    private var streamJob: Job? = null

    data class StartCommand(
        val scriptName: String,
        val isVite: Boolean,
        val args: List<String>
    )

    fun resolveNodeBinary(): File {
        val nativeLibNode = File(context.applicationInfo.nativeLibraryDir, "libnode.so")
        if (nativeLibNode.exists() && nativeLibNode.canExecute()) {
            return nativeLibNode
        }
        val devFallback = File("/data/data/com.termux/files/usr/bin/node")
        if (devFallback.exists() && devFallback.canExecute()) {
            return devFallback
        }
        throw IllegalStateException(
            "ARM64 Node.js runtime (libnode.so) was not found in nativeLibraryDir (${context.applicationInfo.nativeLibraryDir}). Build via GitHub Actions CI or package libnode.so in app/src/main/jniLibs/arm64-v8a/."
        )
    }

    private fun ensureNpmCliExtracted(): File {
        val npmRoot = File(context.filesDir, "runtime/npm")
        val npmCli = File(npmRoot, "package/bin/npm-cli.js")
        if (npmCli.isFile) {
            return npmCli
        }
        val flatNpmCli = File(npmRoot, "bin/npm-cli.js")
        if (flatNpmCli.isFile) {
            return flatNpmCli
        }

        val hasBundledTgz = try {
            context.assets.list("")?.contains("npm.tgz") == true
        } catch (_: Exception) {
            false
        }

        if (hasBundledTgz) {
            npmRoot.mkdirs()
            context.assets.open("npm.tgz").use { assetStream ->
                GZIPInputStream(BufferedInputStream(assetStream)).use { gzipIn ->
                    extractTarStream(gzipIn, npmRoot)
                }
            }
            if (npmCli.isFile) return npmCli
            if (flatNpmCli.isFile) return flatNpmCli
        }

        val devNpm = File("/data/data/com.termux/files/usr/lib/node_modules/npm/bin/npm-cli.js")
        if (devNpm.isFile) return devNpm

        throw IllegalStateException(
            "npm CLI bundle was not found in assets/npm.tgz. Run CI build to embed npm."
        )
    }

    private fun extractTarStream(input: GZIPInputStream, destDir: File) {
        val header = ByteArray(512)
        val destCanonical = destDir.canonicalPath + File.separator
        while (true) {
            val read = readFully(input, header)
            if (read < 512 || header.all { it == 0.toByte() }) break

            val rawName = String(header, 0, 100, StandardCharsets.UTF_8).trimEnd('\u0000')
            val prefix = String(header, 345, 155, StandardCharsets.UTF_8).trimEnd('\u0000')
            val fullName = if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            val sizeOctal = String(header, 124, 12, StandardCharsets.UTF_8)
                .trim { it <= ' ' || it == '\u0000' }
            val size = if (sizeOctal.isEmpty()) 0L else sizeOctal.toLong(8)
            val typeFlag = header[156].toInt().toChar()

            val target = File(destDir, fullName)
            val safe = target.canonicalPath.startsWith(destCanonical)
            if (safe && fullName.isNotBlank()) {
                if (typeFlag == '5') {
                    target.mkdirs()
                } else if (typeFlag == '0' || typeFlag == '\u0000') {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { out ->
                        var remaining = size
                        val buf = ByteArray(8192)
                        while (remaining > 0) {
                            val toRead = minOf(remaining, buf.size.toLong()).toInt()
                            val n = input.read(buf, 0, toRead)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                } else {
                    skipFully(input, size)
                }
            } else {
                skipFully(input, size)
            }

            val padding = ((512 - (size % 512)) % 512)
            if (padding > 0) {
                skipFully(input, padding)
            }
        }
    }

    private fun readFully(input: GZIPInputStream, buf: ByteArray): Int {
        var offset = 0
        while (offset < buf.size) {
            val n = input.read(buf, offset, buf.size - offset)
            if (n <= 0) return offset
            offset += n
        }
        return offset
    }

    private fun skipFully(input: GZIPInputStream, count: Long) {
        var remaining = count
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val n = input.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
            if (n <= 0) break
            remaining -= n
        }
    }

    private fun buildNodeEnv(port: Int): Map<String, String> {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val npmCache = File(context.cacheDir, "npm-cache").apply { mkdirs() }
        val tmpDir = File(context.cacheDir, "node-tmp").apply { mkdirs() }
        return mapOf(
            "HOME" to context.filesDir.absolutePath,
            "TMPDIR" to tmpDir.absolutePath,
            "LD_LIBRARY_PATH" to "$nativeDir:/data/data/com.termux/files/usr/lib",
            "npm_config_cache" to npmCache.absolutePath,
            "npm_config_audit" to "false",
            "npm_config_fund" to "false",
            "CI" to "false",
            "BROWSER" to "none",
            "HOST" to "127.0.0.1",
            "PORT" to port.toString(),
            "FORCE_COLOR" to "0"
        )
    }

    fun shouldRunNpmInstall(projectDir: File): Boolean {
        val nodeModules = File(projectDir, "node_modules")
        val hashFile = File(projectDir, ".snaphost-pkg-hash")
        val pkgFile = File(projectDir, "package.json")
        if (!pkgFile.isFile) return false
        if (!nodeModules.isDirectory) return true
        val currentHash = sha256(pkgFile.readBytes())
        val savedHash = if (hashFile.isFile) hashFile.readText().trim() else ""
        return currentHash != savedHash
    }

    private fun markNpmInstallSucceeded(projectDir: File) {
        val pkgFile = File(projectDir, "package.json")
        if (pkgFile.isFile) {
            File(projectDir, ".snaphost-pkg-hash").writeText(sha256(pkgFile.readBytes()))
        }
    }

    private fun sha256(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    suspend fun runNpmInstall(
        projectDir: File,
        port: Int,
        onLog: (String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val nodeBin = resolveNodeBinary()
        val npmCli = ensureNpmCliExtracted()
        onLog("[npm] Running npm install --no-audit --no-fund --loglevel=error")

        val pb = ProcessBuilder(
            nodeBin.absolutePath,
            npmCli.absolutePath,
            "install",
            "--no-audit",
            "--no-fund",
            "--loglevel=error"
        )
        pb.directory(projectDir)
        pb.redirectErrorStream(true)
        pb.environment().putAll(buildNodeEnv(port))

        val proc = pb.start()
        activeProcess = proc
        proc.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { onLog(it) }
        }
        val code = proc.waitFor()
        if (activeProcess == proc) activeProcess = null
        if (code == 0) {
            markNpmInstallSucceeded(projectDir)
            onLog("[npm] Dependencies installed successfully.")
        }
        code
    }

    fun detectStartCommand(projectDir: File, port: Int): StartCommand {
        val pkgFile = File(projectDir, "package.json")
        val json = JSONObject(pkgFile.readText())
        val scripts = json.optJSONObject("scripts")
            ?: throw IllegalStateException("No scripts object found in package.json.")

        val deps = json.optJSONObject("dependencies")
        val devDeps = json.optJSONObject("devDependencies")
        val hasViteDep = deps?.has("vite") == true || devDeps?.has("vite") == true

        val priority = listOf("dev", "start", "preview")
        for (name in priority) {
            val cmd = scripts.optString(name, "").trim()
            if (cmd.isNotEmpty()) {
                val isVite = Regex("\\bvite\\b", RegexOption.IGNORE_CASE).containsMatchIn(cmd) || hasViteDep
                val args = if (isVite) {
                    listOf("run", name, "--", "--host", "127.0.0.1", "--port", port.toString())
                } else {
                    listOf("run", name)
                }
                return StartCommand(name, isVite, args)
            }
        }
        throw IllegalStateException("No dev, start, or preview script found in package.json.")
    }

    fun startDevServer(
        scope: CoroutineScope,
        projectDir: File,
        port: Int,
        onLog: (String) -> Unit,
        onExit: (Int) -> Unit
    ) {
        val nodeBin = resolveNodeBinary()
        val npmCli = ensureNpmCliExtracted()
        val detected = detectStartCommand(projectDir, port)

        val fullCmd = listOf(nodeBin.absolutePath, npmCli.absolutePath) + detected.args
        onLog("[node] Starting server: npm ${detected.args.joinToString(" ")}")

        val pb = ProcessBuilder(fullCmd)
        pb.directory(projectDir)
        pb.redirectErrorStream(true)
        pb.environment().putAll(buildNodeEnv(port))

        val proc = pb.start()
        activeProcess = proc

        streamJob = scope.launch(Dispatchers.IO) {
            try {
                proc.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (isActive) onLog(line)
                    }
                }
            } catch (_: Exception) {
                // Stream closed on termination
            }
            val code = proc.waitFor()
            if (activeProcess == proc) activeProcess = null
            onExit(code)
        }
    }

    suspend fun executeCustomCommand(
        projectDir: File,
        rawCommand: String,
        port: Int,
        onLog: (String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val tokens = rawCommand.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return@withContext 0

        val nodeBin = resolveNodeBinary()
        val npmCli = ensureNpmCliExtracted()

        val cmdList = when (tokens.first()) {
            "npm" -> listOf(nodeBin.absolutePath, npmCli.absolutePath) + tokens.drop(1)
            "node" -> listOf(nodeBin.absolutePath) + tokens.drop(1)
            "npx" -> {
                val npxCli = File(npmCli.parentFile, "npx-cli.js")
                if (npxCli.isFile) {
                    listOf(nodeBin.absolutePath, npxCli.absolutePath) + tokens.drop(1)
                } else {
                    listOf(nodeBin.absolutePath, npmCli.absolutePath, "exec", "--") + tokens.drop(1)
                }
            }
            else -> tokens
        }

        onLog("$ $rawCommand")
        val pb = ProcessBuilder(cmdList)
        pb.directory(projectDir)
        pb.redirectErrorStream(true)
        pb.environment().putAll(buildNodeEnv(port))

        val proc = pb.start()
        proc.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { onLog(it) }
        }
        val code = proc.waitFor()
        if (tokens.contains("install") && code == 0) {
            markNpmInstallSucceeded(projectDir)
        }
        code
    }

    fun stop() {
        streamJob?.cancel()
        streamJob = null
        val proc = activeProcess
        activeProcess = null
        if (proc != null) {
            try {
                proc.destroy()
                if (proc.isAlive) {
                    proc.destroyForcibly()
                }
            } catch (_: Exception) {
                // Ignore termination error
            }
        }
    }
}
