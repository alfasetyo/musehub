package com.museaimanager.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val notes: String
)

object AppUpdater {

    private const val PREFS = "muse_updater_prefs"
    private const val KEY_MANIFEST_URL = "update_manifest_url"
    private const val KEY_LAST_NOTIFIED_CODE = "last_notified_version_code"
    private const val LEGACY_API_URL = "https://api.github.com/repos/alfasetyo/musehub/releases/latest"
    const val DEFAULT_MANIFEST_URL = "https://raw.githubusercontent.com/alfasetyo/musehub/main/version.json"
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun getManifestUrl(context: Context): String {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MANIFEST_URL, "")
            .orEmpty()
        return if (saved.isBlank() || saved == LEGACY_API_URL) {
            DEFAULT_MANIFEST_URL
        } else {
            saved
        }
    }

    fun setManifestUrl(context: Context, url: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MANIFEST_URL, url.trim())
            .apply()
    }

    fun getLastNotifiedVersionCode(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_LAST_NOTIFIED_CODE, 0)

    fun setLastNotifiedVersionCode(context: Context, versionCode: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LAST_NOTIFIED_CODE, versionCode)
            .apply()
    }

    fun getCurrentVersionName(context: Context): String {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    fun getCurrentVersionCode(context: Context): Int {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                info.versionCode
            }
        } catch (_: Exception) {
            1
        }
    }

    fun checkForUpdate(
        context: Context,
        manifestUrl: String,
        onResult: (UpdateInfo?, String?) -> Unit
    ) {
        if (manifestUrl.isBlank()) {
            mainHandler.post { onResult(null, "URL update belum diatur.") }
            return
        }

        executor.execute {
            val (info, err) = checkForUpdateSync(context, manifestUrl)
            mainHandler.post { onResult(info, err) }
        }
    }

    fun checkForUpdateSync(context: Context, manifestUrl: String): Pair<UpdateInfo?, String?> {
        if (manifestUrl.isBlank()) return null to "URL update belum diatur."
        val currentCode = getCurrentVersionCode(context)
        val currentName = getCurrentVersionName(context)

        return try {
            val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "JrengMuseHub-Updater")
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                return null to "Gagal cek update (HTTP $code)"
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)

            val info = if (json.has("apkUrl")) {
                UpdateInfo(
                    versionName = json.optString("versionName", "1.0.0"),
                    versionCode = json.optInt("versionCode", currentCode),
                    apkUrl = json.optString("apkUrl", ""),
                    notes = json.optString("notes", "")
                )
            } else if (json.has("tag_name") && json.has("assets")) {
                val tag = json.optString("tag_name", "").removePrefix("v").trim()
                val assets = json.optJSONArray("assets")
                var apkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "")
                            break
                        }
                    }
                }
                UpdateInfo(
                    versionName = tag.ifBlank { currentName },
                    versionCode = parseSemverToCode(tag, currentCode),
                    apkUrl = apkUrl,
                    notes = json.optString("body", "")
                )
            } else {
                return null to "Format JSON update tidak dikenali."
            }

            val hasNewer = info.apkUrl.isNotBlank() &&
                (info.versionCode > currentCode || isNewerSemver(info.versionName, currentName))

            if (hasNewer) info to null else null to null
        } catch (e: Exception) {
            null to (e.message ?: "Gagal memeriksa update")
        }
    }

    fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        onComplete: (String?) -> Unit
    ) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                val updateDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updateDir, "jreng-musehub-update.apk")

                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "JrengMuseHub-Updater")
                }

                if (conn.responseCode !in 200..299) {
                    mainHandler.post { onComplete("Gagal download APK (HTTP ${conn.responseCode})") }
                    return@execute
                }

                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output ->
                        input.copyTo(output)
                    }
                }

                val uri: Uri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.fileprovider",
                    apkFile
                )

                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                mainHandler.post {
                    appContext.startActivity(installIntent)
                    onComplete(null)
                }
            } catch (e: Exception) {
                mainHandler.post { onComplete(e.message ?: "Gagal mengunduh update") }
            }
        }
    }

    private fun parseSemverToCode(version: String, fallback: Int): Int {
        val parts = version.split(".").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        return if (parts.size >= 3) {
            parts[0] * 10000 + parts[1] * 100 + parts[2]
        } else if (parts.size == 2) {
            parts[0] * 10000 + parts[1] * 100
        } else if (parts.size == 1) {
            parts[0]
        } else {
            fallback
        }
    }

    private fun isNewerSemver(remote: String, current: String): Boolean {
        val r = remote.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val c = current.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(r.size, c.size)
        for (i in 0 until maxLen) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }
}
