package com.snaphost.pro.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.snaphost.pro.BuildConfig
import com.snaphost.pro.R
import com.snaphost.pro.data.UserSettings
import com.snaphost.pro.model.DownloadState
import com.snaphost.pro.model.UpdateInfo
import com.snaphost.pro.ui.theme.SnapHostColors

@Composable
fun SettingsScreen(
    settings: UserSettings,
    isCheckingUpdate: Boolean,
    onToggleTheme: () -> Unit,
    onToggleSpaFallback: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Appearance Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Appearance & Editor",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Dark Obsidian Theme", fontWeight = FontWeight.Medium)
                        Text(
                            text = "Switches both studio UI and Sora Code Editor scheme",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.isDarkTheme,
                        onCheckedChange = { onToggleTheme() }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Static Server SPA Fallback", fontWeight = FontWeight.Medium)
                        Text(
                            text = "Route unknown paths without extension to index.html",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.spaFallbackEnabled,
                        onCheckedChange = onToggleSpaFallback
                    )
                }
            }
        }

        // Updates & Build Telemetry Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Application & OTA Updates",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    text = "Version ${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE})",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp
                )
                Text(
                    text = "Repository: ${BuildConfig.GITHUB_REPO}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = onCheckForUpdates,
                    enabled = !isCheckingUpdate,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_update),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (isCheckingUpdate) "Checking GitHub Releases..." else "Check for Updates")
                }
            }
        }
    }
}

@Composable
fun UpdateDialog(
    updateInfo: UpdateInfo,
    downloadState: DownloadState,
    needsUnknownSourcesPermission: Boolean,
    onDownloadAndInstall: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val sizeMb = if (updateInfo.apkSizeBytes > 0) {
        String.format("%.1f MB", updateInfo.apkSizeBytes / (1024f * 1024f))
    } else {
        "Unknown size"
    }

    AlertDialog(
        onDismissRequest = { if (!downloadState.isDownloading) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = if (updateInfo.isUpdateAvailable) "Update Available" else "Up to Date",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Current: v${updateInfo.currentVersion}  ->  Latest: ${updateInfo.latestVersion} ($sizeMb)",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = if (updateInfo.isUpdateAvailable) SnapHostColors.Emerald
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = updateInfo.releaseNotes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (downloadState.isDownloading) {
                    LinearProgressIndicator(
                        progress = { downloadState.percent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    val dlMb = downloadState.downloadedBytes / (1024f * 1024f)
                    val totMb = downloadState.totalBytes / (1024f * 1024f)
                    Text(
                        text = String.format("%.1f MB / %.1f MB (%d%%)", dlMb, totMb, downloadState.percent),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }

                if (downloadState.error != null) {
                    Text(
                        text = downloadState.error,
                        color = SnapHostColors.Rose,
                        fontSize = 12.sp
                    )
                }

                if (needsUnknownSourcesPermission) {
                    Text(
                        text = "Allow 'Install unknown apps' for SnapHost to complete the update.",
                        color = SnapHostColors.Amber,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            when {
                needsUnknownSourcesPermission -> {
                    Button(onClick = onOpenUnknownSourcesSettings) {
                        Text("Allow Permission")
                    }
                }
                downloadState.isDownloading -> {
                    OutlinedButton(onClick = onCancelDownload) {
                        Text("Cancel")
                    }
                }
                updateInfo.isUpdateAvailable -> {
                    Button(
                        onClick = { onDownloadAndInstall(updateInfo.apkDownloadUrl) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("Download & Install")
                    }
                }
                else -> {
                    Button(onClick = onDismiss) { Text("Close") }
                }
            }
        },
        dismissButton = {
            if (updateInfo.isUpdateAvailable && !downloadState.isDownloading) {
                TextButton(onClick = onDismiss) { Text("Later") }
            }
        }
    )
}
