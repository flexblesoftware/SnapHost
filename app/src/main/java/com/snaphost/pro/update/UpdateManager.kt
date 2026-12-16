package com.snaphost.pro.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import com.snaphost.pro.BuildConfig
import com.snaphost.pro.model.DownloadState
import com.snaphost.pro.model.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class UpdateManager(private val context: Context) {

    private val client = OkHttpClient.Builder().build()

    @Volatile
    private var activeCall: Call? = null

    private val _downloadState = MutableStateFlow(DownloadState())
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    suspend fun checkLatestRelease(): UpdateInfo = withContext(Dispatchers.IO) {
        val repo = BuildConfig.GITHUB_REPO
        val request = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "SnapHost-Android/${BuildConfig.VERSION_NAME}")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("GitHub API returned HTTP ${response.code}")
            }
            val bodyStr = response.body?.string() ?: throw IllegalStateException("Empty response body.")
            val json = JSONObject(bodyStr)
            val tagName = json.optString("tag_name", "").trim()
            val releaseNotes = json.optString("body", "").ifBlank { "No release notes provided." }
            val assets = json.optJSONArray("assets")

            var downloadUrl = ""
            var assetSize = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith("-release-signed.apk") || name.endsWith(".apk")) {
                        downloadUrl = asset.optString("browser_download_url", "")
                        assetSize = asset.optLong("size", 0L)
                        if (name.endsWith("-release-signed.apk")) break
                    }
                }
            }

            if (downloadUrl.isEmpty()) {
                throw IllegalStateException("No signed APK asset was found in release $tagName.")
            }

            val latestClean = tagName.removePrefix("v").removePrefix("V")
            val currentClean = BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V")
            val isNewer = compareVersions(latestClean, currentClean) > 0

            UpdateInfo(
                currentVersion = BuildConfig.VERSION_NAME,
                latestVersion = tagName.ifBlank { latestClean },
                releaseNotes = releaseNotes,
                apkDownloadUrl = downloadUrl,
                apkSizeBytes = assetSize,
                isUpdateAvailable = isNewer
            )
        }
    }

    suspend fun downloadApk(downloadUrl: String) = withContext(Dispatchers.IO) {
        _downloadState.value = DownloadState(isDownloading = true)
        val downloadDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        downloadDir.mkdirs()
        val outFile = File(downloadDir, "SnapHost-update.apk")
        if (outFile.exists()) outFile.delete()

        try {
            val request = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", "SnapHost-Android/${BuildConfig.VERSION_NAME}")
                .build()
            val call = client.newCall(request)
            activeCall = call

            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed with HTTP ${response.code}")
                }
                val body = response.body ?: throw IllegalStateException("Empty download stream.")
                val total = body.contentLength()
                var downloaded = 0L

                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            val pct = if (total > 0) ((downloaded * 100f) / total).toInt().coerceIn(0, 100) else 0
                            _downloadState.value = DownloadState(
                                isDownloading = true,
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                percent = pct
                            )
                        }
                    }
                }
            }

            _downloadState.value = DownloadState(
                isDownloading = false,
                downloadedBytes = outFile.length(),
                totalBytes = outFile.length(),
                percent = 100,
                downloadedApkPath = outFile.absolutePath
            )
        } catch (e: Exception) {
            if (outFile.exists()) outFile.delete()
            _downloadState.value = DownloadState(
                isDownloading = false,
                error = e.message ?: "Download canceled or failed."
            )
        } finally {
            activeCall = null
        }
    }

    fun cancelDownload() {
        activeCall?.cancel()
        activeCall = null
        _downloadState.value = DownloadState(isDownloading = false)
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildManageUnknownSourcesIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun installDownloadedApk(apkPath: String) {
        val apkFile = File(apkPath)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }

    private fun compareVersions(a: String, b: String): Int {
        val partsA = a.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
        val partsB = b.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
        val max = maxOf(partsA.size, partsB.size)
        for (i in 0 until max) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
