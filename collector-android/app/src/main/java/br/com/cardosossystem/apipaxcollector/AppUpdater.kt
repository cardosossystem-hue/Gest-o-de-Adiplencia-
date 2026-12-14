package br.com.cardosossystem.apipaxcollector

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

data class ApipaxUpdate(val version: String, val url: String, val notes: String)

object AppUpdater {
    private val client = OkHttpClient()
    private val executor = Executors.newSingleThreadExecutor()
    private const val RELEASE_API = "https://api.github.com/repos/cardosossystem-hue/Gestao-de-Adimplencia/releases/latest"

    fun check(context: Context, callback: (ApipaxUpdate?, String?) -> Unit) {
        executor.execute {
            try {
                val request = Request.Builder().url(RELEASE_API)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "APIPAX-Cobrador-Android").get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("Não foi possível consultar as atualizações.")
                    val release = JSONObject(response.body?.string() ?: "{}")
                    val tag = release.optString("tag_name")
                    val version = tag.substringAfterLast("v").removePrefix("v")
                    val assetList = release.optJSONArray("assets") ?: throw IllegalStateException("Versão sem arquivo APK.")
                    var apkUrl: String? = null
                    for (i in 0 until assetList.length()) {
                        val asset = assetList.getJSONObject(i)
                        if (asset.optString("name") == "APIPAX-Cobrador.apk") apkUrl = asset.optString("browser_download_url")
                    }
                    val current = if (Build.VERSION.SDK_INT >= 28) {
                        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toString()
                    } else "0"
                    val installedName = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"
                    val newer = compareVersions(version, installedName) > 0
                    val update = if (newer && !apkUrl.isNullOrBlank()) ApipaxUpdate(version, apkUrl!!, release.optString("body")) else null
                    android.os.Handler(context.mainLooper).post { callback(update, null) }
                }
            } catch (e: Exception) {
                android.os.Handler(context.mainLooper).post { callback(null, e.message ?: "Falha ao verificar atualização.") }
            }
        }
    }

    fun downloadAndInstall(context: Context, update: ApipaxUpdate, callback: (String?) -> Unit) {
        executor.execute {
            try {
                val request = Request.Builder().url(update.url).header("User-Agent", "APIPAX-Cobrador-Android").get().build()
                val targetDir = File(context.cacheDir, "updates").apply { mkdirs() }
                val apk = File(targetDir, "APIPAX-Cobrador.apk")
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("Falha ao baixar a atualização.")
                    val body = response.body ?: throw IllegalStateException("Arquivo de atualização vazio.")
                    body.byteStream().use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
                }
                android.os.Handler(context.mainLooper).post {
                    try {
                        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
                            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                            settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(settings)
                            callback("Autorize a instalação de atualizações do APIPAX e toque em Atualizar novamente.")
                            return@post
                        }
                        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
                        val install = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                            data = uri
                            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(install)
                        callback(null)
                    } catch (e: Exception) {
                        callback(e.message ?: "Não foi possível abrir o instalador do Android.")
                    }
                }
            } catch (e: Exception) {
                android.os.Handler(context.mainLooper).post { callback(e.message ?: "Falha ao baixar atualização.") }
            }
        }
    }

    private fun compareVersions(a: String, b: String): Int {
        val left = a.split(".").map { it.toIntOrNull() ?: 0 }
        val right = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(left.size, right.size)) {
            val x = left.getOrElse(i) { 0 }
            val y = right.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }
}
