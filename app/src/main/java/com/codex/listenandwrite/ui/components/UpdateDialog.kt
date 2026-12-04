package com.codex.listenandwrite.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codex.listenandwrite.ui.theme.BodyText
import com.codex.listenandwrite.ui.theme.CardBackground
import com.codex.listenandwrite.ui.theme.ErrorRed
import com.codex.listenandwrite.ui.theme.LightBlueBg
import com.codex.listenandwrite.ui.theme.PrimaryBlue
import com.codex.listenandwrite.ui.theme.SecondaryText
import com.codex.listenandwrite.ui.theme.SuccessGreen
import com.codex.listenandwrite.ui.theme.TitleText
import com.codex.listenandwrite.update.UpdateInfo
import com.codex.listenandwrite.update.UpdateManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun UpdateDialog(
    updateInfo: UpdateInfo,
    updateManager: UpdateManager,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isDownloading by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember { mutableLongStateOf(updateInfo.apkSizeBytes) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    val progress = if (totalBytes > 0L) {
        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    fun startDownload() {
        errorText = null
        isDownloading = true
        downloadedBytes = 0L
        downloadJob?.cancel()
        downloadJob = scope.launch {
            val result = updateManager.downloadApk(updateInfo) { downloaded, total ->
                downloadedBytes = downloaded
                if (total > 0L) totalBytes = total
            }
            isDownloading = false
            result.onSuccess { file ->
                downloadedApk = file
                val launched = updateManager.installApk(file)
                if (!launched) {
                    Toast.makeText(
                        context,
                        "请先在系统设置中允许安装未知应用，返回后点击「立即安装」",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }.onFailure { err ->
                errorText = err.localizedMessage ?: "下载失败，请稍后重试"
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isDownloading) onDismiss()
        },
        containerColor = CardBackground,
        shape = RoundedCornerShape(18.dp),
        title = {
            Column {
                Text(
                    text = "发现新版本 v${updateInfo.versionName}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TitleText
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "当前版本 v${updateManager.getCurrentVersionName()}",
                    fontSize = 12.sp,
                    color = SecondaryText
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = updateInfo.releaseNotes,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = BodyText
                    )
                }

                if (isDownloading) {
                    Spacer(modifier = Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = PrimaryBlue,
                        trackColor = LightBlueBg
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val downloadedMb = downloadedBytes / (1024f * 1024f)
                    val totalMb = totalBytes / (1024f * 1024f)
                    val pct = (progress * 100).toInt()
                    Text(
                        text = if (totalBytes > 0L) {
                            "正在下载 $pct% (${String.format("%.1f", downloadedMb)} / ${String.format("%.1f", totalMb)} MB)"
                        } else {
                            "正在下载 (${String.format("%.1f", downloadedMb)} MB)..."
                        },
                        fontSize = 12.sp,
                        color = PrimaryBlue
                    )
                } else if (downloadedApk != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "安装包已下载完成，点击「立即安装」即可更新。",
                        fontSize = 12.sp,
                        color = SuccessGreen
                    )
                }

                errorText?.let { err ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = err,
                        fontSize = 12.sp,
                        color = ErrorRed
                    )
                }
            }
        },
        confirmButton = {
            when {
                isDownloading -> {
                    OutlinedButton(
                        onClick = {
                            downloadJob?.cancel()
                            isDownloading = false
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("取消下载", color = SecondaryText)
                    }
                }
                downloadedApk != null -> {
                    Button(
                        onClick = {
                            downloadedApk?.let { file ->
                                val launched = updateManager.installApk(file)
                                if (!launched) {
                                    Toast.makeText(
                                        context,
                                        "请先允许安装未知来源应用后再返回点击安装",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("立即安装", color = Color.White)
                    }
                }
                else -> {
                    Button(
                        onClick = { startDownload() },
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (errorText != null) "重试下载" else "立即更新", color = Color.White)
                    }
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (errorText != null) {
                        TextButton(
                            onClick = {
                                updateManager.openReleaseInBrowser(updateInfo.htmlUrl)
                            }
                        ) {
                            Text("浏览器下载", color = PrimaryBlue)
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("暂不更新", color = SecondaryText)
                    }
                }
            }
        }
    )
}
