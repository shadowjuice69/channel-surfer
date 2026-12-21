package com.shadow.channelsurfer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** GitHub App device authorization and private-release updater. Network methods run on Dispatchers.IO. */
class GitHubUpdater(private val context: Context, private val clientId: String) {
    private val tokens = GitHubTokenManager(context, clientId)

    fun hasSavedSignIn(): Boolean = tokens.hasSavedToken()

    data class DeviceCode(val deviceCode: String, val userCode: String, val verificationUri: String, val interval: Long, val expiresIn: Long)
    data class ReleaseAsset(val id: Long, val name: String, val size: Long, val versionCode: Int)

    fun beginDeviceAuthorization(): DeviceCode {
        requireConfigured()
        val response = request("https://github.com/login/device/code", "POST",
            "client_id=" + enc(clientId) + "&scope=" + enc("offline_access"))
        if (response.code !in 200..299) error("GitHub sign-in could not start (" + response.code + ").")
        val body = JSONObject(response.body)
        return DeviceCode(body.getString("device_code"), body.getString("user_code"),
            body.getString("verification_uri"), body.optLong("interval", 5L), body.optLong("expires_in", 900L))
    }

    suspend fun finishDeviceAuthorization(device: DeviceCode): String {
        val started = System.currentTimeMillis()
        var interval = device.interval.coerceAtLeast(5L)
        while ((System.currentTimeMillis() - started) / 1000L < device.expiresIn) {
            delay(interval * 1000L)
            val form = "client_id=" + enc(clientId) + "&device_code=" + enc(device.deviceCode) +
                "&grant_type=" + enc("urn:ietf:params:oauth:grant-type:device_code")
            val response = request("https://github.com/login/oauth/access_token", "POST", form)
            val body = runCatching { JSONObject(response.body) }.getOrElse { JSONObject() }
            val access = body.optString("access_token")
            if (response.code in 200..299 && access.isNotBlank()) {
                tokens.saveTokenResponse(body)
                return access
            }
            when (body.optString("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5L
                "expired_token" -> error("The sign-in code expired. Start sign-in again.")
                "access_denied" -> error("GitHub sign-in was denied.")
                else -> if (response.code !in 200..299) error("GitHub sign-in failed (" + response.code + ").")
            }
        }
        error("The sign-in code expired. Start sign-in again.")
    }

    fun getLatestApk(): Pair<String, ReleaseAsset> {
        val token = tokens.getAccessToken() ?: error("Sign in to GitHub first.")
        val response = request("https://api.github.com/repos/$OWNER/$REPO/releases/latest", "GET", token = token)
        if (response.code == 401) {
            tokens.clear()
            error("GitHub authorization expired. Sign in again.")
        }
        if (response.code !in 200..299) error("Could not check updates (" + response.code + ").")
        val release = JSONObject(response.body)
        val assets = release.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name")
            if (name.endsWith(".apk", ignoreCase = true)) {
                val version = Regex("ChannelSurfer-v(\\d+)\\.apk", RegexOption.IGNORE_CASE)
                    .find(name)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: release.optString("tag_name").removePrefix("v").toIntOrNull() ?: 0
                return Pair(release.optString("html_url"), ReleaseAsset(asset.getLong("id"), name, asset.optLong("size"), version))
            }
        }
        error("The latest private release does not contain an APK.")
    }

    fun downloadAndInstall(asset: ReleaseAsset): String {
        val token = tokens.getAccessToken() ?: error("Sign in to GitHub first.")
        if (asset.versionCode <= BuildConfig.VERSION_CODE) return "You're already using the latest version."
        val url = "https://api.github.com/repos/$OWNER/$REPO/releases/assets/" + asset.id
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer " + token)
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "ChannelSurfer-Android")
        }
        val apk = File(context.cacheDir, "ChannelSurfer-update.apk")
        var downloadConnection: HttpURLConnection? = null
        try {
            val code = connection.responseCode
            val source = if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308
            ) {
                val location = connection.getHeaderField("Location")
                    ?: error("GitHub did not provide the APK download location.")
                connection.disconnect()
                val redirectedUrl = URL(location)
                if (redirectedUrl.protocol != "https") error("GitHub returned an insecure APK download location.")
                (redirectedUrl.openConnection() as HttpURLConnection).also {
                    downloadConnection = it
                    it.connectTimeout = 20000
                    it.readTimeout = 120000
                    it.setRequestProperty("User-Agent", "ChannelSurfer-Android")
                }
            } else {
                if (code !in 200..299) error("APK download failed (" + code + ").")
                connection
            }
            val finalCode = if (source === connection) code else source.responseCode
            if (finalCode !in 200..299) error("APK download failed (" + finalCode + ").")
            source.inputStream.use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
        } finally {
            downloadConnection?.disconnect()
            connection.disconnect()
        }
        if (!apk.exists() || apk.length() < 1024L) error("The downloaded APK is incomplete.")
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settings)
            return "Allow installs for Channel Surfer in Settings, then tap Install update again."
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(install)
        return "Opening Android's installer..."
    }

    private fun requireConfigured() {
        if (clientId.isBlank() || clientId == "SET_APP_CLIENT_ID") error("The GitHub App Client ID has not been configured yet.")
    }

    private fun request(url: String, method: String, form: String? = null, token: String? = null): HttpResult {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ChannelSurfer-Android")
            if (token != null) setRequestProperty("Authorization", "Bearer " + token)
            if (form != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
        }
        return try {
            if (form != null) connection.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            HttpResult(code, body)
        } finally {
            connection.disconnect()
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
    private data class HttpResult(val code: Int, val body: String)

    companion object {
        private const val OWNER = "shadowjuice69"
        private const val REPO = "channel-surfer"
    }
}
