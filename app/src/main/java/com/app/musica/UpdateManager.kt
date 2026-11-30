package com.app.musica

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File

data class UpdateInfo(
    val versionCode: Int,
    val tagName: String,
    val apkUrl: String
)

object UpdateManager {
    // TROQUE AQUI PELO SEU USUÁRIO E REPOSITÓRIO
    private const val GITHUB_REPO = "clientessd001-glitch/ssdmusic"
    private val client = OkHttpClient()

    suspend fun checkForUpdate(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/$GITHUB_REPO/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .build()

            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val json = JSONObject(res.body?.string() ?: return@withContext null)
                val tag = json.optString("tag_name", "")
                val remoteCode = tag.removePrefix("v").toIntOrNull() ?: return@withContext null

                if (remoteCode <= BuildConfig.VERSION_CODE) return@withContext null

                val assets = json.optJSONArray("assets") ?: return@withContext null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val url = asset.optString("browser_download_url", "")
                    if (url.endsWith(".apk")) {
                        return@withContext UpdateInfo(remoteCode, tag, url)
                    }
                }
            }
        } catch (_: Exception) { }
        null
    }

    suspend fun downloadAndInstall(context: Context, apkUrl: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(dir, "app-update.apk")

            val request = Request.Builder().url(apkUrl).build()
            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return@withContext false
                res.body?.byteStream()?.use { input ->
                    apkFile.outputStream().use { output -> input.copyTo(output) }
                }
            }

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
