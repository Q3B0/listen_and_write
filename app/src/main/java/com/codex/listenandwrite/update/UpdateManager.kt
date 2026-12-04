package com.codex.listenandwrite.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.codex.listenandwrite.BuildConfig
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

data class UpdateInfo(
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val htmlUrl: String,
    val apkSizeBytes: Long
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: UpdateInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

private data class GitHubReleaseResponse(
    @SerializedName("tag_name") val tagName: String?,
    @SerializedName("name") val name: String?,
    @SerializedName("body") val body: String?,
    @SerializedName("html_url") val htmlUrl: String?,
    @SerializedName("assets") val assets: List<GitHubAsset>?
)

private data class GitHubAsset(
    @SerializedName("name") val name: String?,
    @SerializedName("browser_download_url") val browserDownloadUrl: String?,
    @SerializedName("size") val size: Long?
)

class UpdateManager(
    private val context: Context,
    private val repoOwner: String = GITHUB_OWNER,
    private val repoName: String = GITHUB_REPO
) {
    companion object {
        const val GITHUB_OWNER = "Q3B0"
        const val GITHUB_REPO = "listen_and_write"

        /**
         * Compare semantic version strings such as "v1.0.2" and "1.0.1".
         * Returns true if [remoteVersion] is strictly newer than [localVersion].
         */
        fun isNewerVersion(remoteVersion: String, localVersion: String): Boolean {
            val remoteParts = parseVersionParts(remoteVersion)
            val localParts = parseVersionParts(localVersion)
            val maxLen = maxOf(remoteParts.size, localParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val l = localParts.getOrElse(i) { 0 }
                if (r != l) return r > l
            }
            return false
        }

        fun normalizeVersion(raw: String): String {
            return raw.trim().removePrefix("v").removePrefix("V")
        }

        private fun parseVersionParts(version: String): List<Int> {
            val clean = normalizeVersion(version).substringBefore("-")
            return clean.split(".").map { part ->
                part.filter { it.isDigit() }.toIntOrNull() ?: 0
            }
        }
    }

    private val gson = Gson()

    fun getCurrentVersionName(): String = BuildConfig.VERSION_NAME

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val currentVersion = getCurrentVersionName()
        var conn: HttpURLConnection? = null
        try {
            val apiUrl = URL("https://api.github.com/repos/$repoOwner/$repoName/releases/latest")
            conn = (apiUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "ListenAndWrite-Android/$currentVersion")
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext UpdateCheckResult.UpToDate(currentVersion)
            }
            if (code != HttpURLConnection.HTTP_OK) {
                return@withContext UpdateCheckResult.Error("检查更新失败 (HTTP $code)")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val release = gson.fromJson(body, GitHubReleaseResponse::class.java)
                ?: return@withContext UpdateCheckResult.Error("解析更新信息失败")

            val remoteTag = release.tagName?.takeIf { it.isNotBlank() }
                ?: return@withContext UpdateCheckResult.UpToDate(currentVersion)

            val remoteVersion = normalizeVersion(remoteTag)
            if (!isNewerVersion(remoteVersion, currentVersion)) {
                return@withContext UpdateCheckResult.UpToDate(currentVersion)
            }

            val apkAsset = release.assets
                ?.firstOrNull { it.name?.endsWith(".apk", ignoreCase = true) == true }
                ?: return@withContext UpdateCheckResult.Error("新版本尚未上传 APK 安装包")

            val downloadUrl = apkAsset.browserDownloadUrl
                ?: return@withContext UpdateCheckResult.Error("未找到 APK 下载地址")

            UpdateCheckResult.UpdateAvailable(
                UpdateInfo(
                    versionName = remoteVersion,
                    title = release.name?.takeIf { it.isNotBlank() } ?: "新版本 v$remoteVersion",
                    releaseNotes = release.body?.trim().orEmpty().ifBlank { "修复已知问题，优化使用体验。" },
                    downloadUrl = downloadUrl,
                    htmlUrl = release.htmlUrl ?: "https://github.com/$repoOwner/$repoName/releases/latest",
                    apkSizeBytes = apkAsset.size ?: 0L
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UpdateCheckResult.Error("网络请求失败：${e.localizedMessage ?: "请检查网络连接"}")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun downloadApk(
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean up older cached APKs
            updatesDir.listFiles()?.forEach { oldFile ->
                if (oldFile.isFile) oldFile.delete()
            }

            val targetFile = File(updatesDir, "listen-and-write-v${info.versionName}.apk")
            val tempFile = File(updatesDir, "listen-and-write-v${info.versionName}.apk.tmp")

            conn = openWithRedirects(info.downloadUrl)
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                return@withContext Result.failure(IllegalStateException("下载失败 (HTTP $code)"))
            }

            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes
            var downloaded = 0L

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var lastNotifyTime = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastNotifyTime >= 100L || (totalBytes > 0 && downloaded >= totalBytes)) {
                            lastNotifyTime = now
                            withContext(Dispatchers.Main) {
                                onProgress(downloaded, totalBytes)
                            }
                        }
                    }
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            Result.success(targetFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun openWithRedirects(urlString: String, maxRedirects: Int = 5): HttpURLConnection {
        var currentUrl = urlString
        repeat(maxRedirects) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "ListenAndWrite-Android/${getCurrentVersionName()}")
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("下载重定向地址无效")
                }
                currentUrl = location
            } else {
                return conn
            }
        }
        throw IllegalStateException("下载重定向次数过多")
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /**
     * Launch the Android system package installer for the downloaded [apkFile].
     * Returns true if the install intent was launched, or false if unknown-sources permission is needed first.
     */
    fun installApk(apkFile: File): Boolean {
        if (!canInstallPackages()) {
            openInstallPermissionSettings()
            return false
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        return true
    }

    fun openReleaseInBrowser(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }
}
