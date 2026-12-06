package com.example.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class GitHubReleaseInfo(
  val tagName: String,
  val releaseTitle: String,
  val changelogBody: String,
  val apkAssetName: String,
  val apkDownloadUrl: String,
  val apkSizeBytes: Long,
  val releasePageUrl: String,
)

sealed class UpdateCheckResult {
  data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckResult()
  data class UpToDate(val currentVersion: String) : UpdateCheckResult()
  data class Error(val message: String) : UpdateCheckResult()
}

sealed class ApkDownloadProgress {
  data class Downloading(val bytesRead: Long, val totalBytes: Long) : ApkDownloadProgress() {
    val fraction: Float
      get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
  }

  data class Completed(val apkFile: File) : ApkDownloadProgress()
  data class Failed(val message: String) : ApkDownloadProgress()
}

class GitHubUpdateManager(
  private val context: Context,
  private val httpClient: OkHttpClient = defaultClient(),
) {

  companion object {
    fun defaultClient(): OkHttpClient =
      OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Compares semantic versions such as "v1.2.0" and "1.0.4".
     * Returns > 0 if [remoteTag] is newer than [localVersion].
     */
    fun compareSemVer(remoteTag: String, localVersion: String): Int {
      val remoteParts = normalizeVersionParts(remoteTag)
      val localParts = normalizeVersionParts(localVersion)
      val maxLen = maxOf(remoteParts.size, localParts.size)
      for (i in 0 until maxLen) {
        val r = remoteParts.getOrElse(i) { 0 }
        val l = localParts.getOrElse(i) { 0 }
        if (r != l) return r.compareTo(l)
      }
      return 0
    }

    private fun normalizeVersionParts(raw: String): List<Int> {
      val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
      return cleaned.split('.').mapNotNull { segment ->
        segment.takeWhile { it.isDigit() }.toIntOrNull()
      }
    }
  }

  suspend fun checkForUpdates(repoSlug: String): UpdateCheckResult =
    withContext(Dispatchers.IO) {
      val trimmedRepo = repoSlug.trim().trim('/')
      if (!trimmedRepo.contains('/')) {
        return@withContext UpdateCheckResult.Error("Invalid repository format. Use owner/repo.")
      }

      val apiUrl = "https://api.github.com/repos/$trimmedRepo/releases/latest"
      val request =
        Request.Builder()
          .url(apiUrl)
          .header("Accept", "application/vnd.github+json")
          .header("User-Agent", "DocSwift-Android/${BuildConfig.VERSION_NAME}")
          .build()

      runCatching {
        httpClient.newCall(request).execute().use { response ->
          if (response.code == 404) {
            return@use UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
          }
          if (!response.isSuccessful) {
            return@use UpdateCheckResult.Error("GitHub API returned HTTP ${response.code}")
          }
          val bodyString = response.body?.string().orEmpty()
          val json = JSONObject(bodyString)
          val tagName = json.optString("tag_name", "")
          if (tagName.isBlank()) {
            return@use UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
          }

          if (compareSemVer(tagName, BuildConfig.VERSION_NAME) <= 0) {
            return@use UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
          }

          val assets = json.optJSONArray("assets")
          var apkName = ""
          var apkUrl = ""
          var apkSize = 0L

          if (assets != null) {
            for (i in 0 until assets.length()) {
              val asset = assets.getJSONObject(i)
              val name = asset.optString("name", "")
              if (name.endsWith(".apk", ignoreCase = true)) {
                apkName = name
                apkUrl = asset.optString("browser_download_url", "")
                apkSize = asset.optLong("size", 0L)
                break
              }
            }
          }

          if (apkUrl.isBlank()) {
            return@use UpdateCheckResult.Error(
              "Release $tagName found, but no .apk asset is attached."
            )
          }

          UpdateCheckResult.UpdateAvailable(
            GitHubReleaseInfo(
              tagName = tagName,
              releaseTitle = json.optString("name", tagName).ifBlank { tagName },
              changelogBody = json.optString("body", "Bug fixes and performance improvements."),
              apkAssetName = apkName,
              apkDownloadUrl = apkUrl,
              apkSizeBytes = apkSize,
              releasePageUrl = json.optString("html_url", ""),
            )
          )
        }
      }.getOrElse { err ->
        UpdateCheckResult.Error(err.localizedMessage ?: "Unable to reach GitHub Releases.")
      }
    }

  fun downloadApk(release: GitHubReleaseInfo): Flow<ApkDownloadProgress> =
    flow {
      emit(ApkDownloadProgress.Downloading(0L, release.apkSizeBytes))

      val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
      updatesDir.listFiles()?.forEach { file ->
        if (file.name.endsWith(".apk")) file.delete()
      }

      val safeName = release.apkAssetName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
      val targetFile = File(updatesDir, safeName.ifBlank { "docswift-update.apk" })

      val request =
        Request.Builder()
          .url(release.apkDownloadUrl)
          .header("Accept", "application/octet-stream")
          .header("User-Agent", "DocSwift-Android/${BuildConfig.VERSION_NAME}")
          .build()

      try {
        httpClient.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            emit(ApkDownloadProgress.Failed("Download failed (HTTP ${response.code})"))
            return@flow
          }
          val body = response.body ?: run {
            emit(ApkDownloadProgress.Failed("Empty APK response body"))
            return@flow
          }
          val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
          emit(ApkDownloadProgress.Downloading(0L, totalBytes))
          var bytesReadTotal = 0L
          var lastEmittedBytes = 0L

          body.byteStream().use { input ->
            FileOutputStream(targetFile).use { output ->
              val buffer = ByteArray(16 * 1024)
              var read = input.read(buffer)
              while (read != -1) {
                output.write(buffer, 0, read)
                bytesReadTotal += read
                if (bytesReadTotal - lastEmittedBytes >= 24 * 1024 || bytesReadTotal == totalBytes) {
                  lastEmittedBytes = bytesReadTotal
                  emit(ApkDownloadProgress.Downloading(bytesReadTotal, totalBytes))
                }
                read = input.read(buffer)
              }
              output.flush()
            }
          }
          emit(ApkDownloadProgress.Completed(targetFile))
        }
      } catch (e: Exception) {
        targetFile.delete()
        emit(ApkDownloadProgress.Failed(e.localizedMessage ?: "APK download failed"))
      }
    }.flowOn(Dispatchers.IO)

  fun canInstallPackages(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.packageManager.canRequestPackageInstalls()
    } else {
      true
    }

  fun buildUnknownSourcesSettingsIntent(): Intent =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${BuildConfig.APPLICATION_ID}"),
      ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    } else {
      Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

  fun buildInstallApkIntent(apkFile: File): Intent {
    val contentUri =
      FileProvider.getUriForFile(
        context,
        "${BuildConfig.APPLICATION_ID}.fileprovider",
        apkFile,
      )
    return Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(contentUri, "application/vnd.android.package-archive")
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }
}
