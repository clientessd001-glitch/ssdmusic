package com.app.musica

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val versionCode: Int,
    val tagName: String,
    val apkUrl: String
)

object UpdateManager {
    private const val GITHUB_REPO = "clientessd001-glitch/ssdmusic"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private suspend fun showToast(context: Context, message: String) {
        withContext(Dispatchers.Main) {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    suspend fun checkForUpdate(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/$GITHUB_REPO/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "SSDMusic-Android")
                .build()

            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val json = JSONObject(res.body?.string() ?: return@withContext null)
                val tag = json.optString("tag_name", "").trim()
                val remoteCode = tag.removePrefix("v").removePrefix("V").toIntOrNull() ?: return@withContext null

                if (remoteCode <= BuildConfig.VERSION_CODE) return@withContext null

                val assets = json.optJSONArray("assets") ?: return@withContext null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val url = asset.optString("browser_download_url", "")
                    if (url.endsWith(".apk", ignoreCase = true)) {
                        return@withContext UpdateInfo(remoteCode, tag, url)
                    }
                }
            }
        } catch (_: Exception) { }
        null
    }

    suspend fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        "Ative \"Instalar apps desconhecidos\" para o SSD Music e toque em Atualizar novamente.",
                        Toast.LENGTH_LONG
                    ).show()
                    val permIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(permIntent)
                }
                return@withContext false
            }

            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val tempFile = File(dir, "app-update.apk.tmp")
            val apkFile = File(dir, "app-update.apk")
            if (tempFile.exists()) tempFile.delete()
            if (apkFile.exists()) apkFile.delete()

            val request = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", "SSDMusic-Android")
                .build()

            var expectedLength = -1L
            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    showToast(context, "Falha ao baixar atualização (HTTP ${res.code}).")
                    return@withContext false
                }
                val body = res.body ?: run {
                    showToast(context, "Arquivo de atualização indisponível.")
                    return@withContext false
                }
                expectedLength = body.contentLength()
                var downloaded = 0L
                var lastReported = -2

                if (expectedLength <= 0L) {
                    withContext(Dispatchers.Main) { onProgress(-1) }
                    lastReported = -1
                } else {
                    withContext(Dispatchers.Main) { onProgress(0) }
                    lastReported = 0
                }

                val buffer = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    tempFile.outputStream().use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            if (expectedLength > 0L) {
                                val pct = ((downloaded * 100L) / expectedLength).toInt().coerceIn(0, 100)
                                if (pct != lastReported) {
                                    lastReported = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (!tempFile.exists() || tempFile.length() == 0L || (expectedLength > 0L && tempFile.length() < expectedLength)) {
                tempFile.delete()
                showToast(context, "Download incompleto. Tente atualizar novamente.")
                return@withContext false
            }

            if (!tempFile.renameTo(apkFile)) {
                tempFile.copyTo(apkFile, overwrite = true)
                tempFile.delete()
            }

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            withContext(Dispatchers.Main) {
                onProgress(100)
                context.startActivity(intent)
            }
            true
        } catch (e: Exception) {
            showToast(context, "Erro ao atualizar: ${e.localizedMessage ?: "verifique sua conexão"}")
            false
        }
    }
}
