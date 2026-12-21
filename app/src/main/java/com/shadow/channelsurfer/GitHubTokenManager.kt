package com.shadow.channelsurfer

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps GitHub App user tokens encrypted with an Android Keystore AES key.
 *
 * GitHub access tokens are short-lived. Before returning one, this class checks
 * its expiry and exchanges the rotating refresh token when needed. Always save
 * the complete response from GitHub: refresh tokens rotate on every refresh.
 *
 * Call getAccessToken() on Dispatchers.IO, never on the main thread.
 */
class GitHubTokenManager(context: Context, private val clientId: String) {
    private val prefs = context.applicationContext.getSharedPreferences("github_auth", Context.MODE_PRIVATE)

    /** True when an encrypted GitHub sign-in bundle is saved on this device. */
    @Synchronized
    fun hasSavedToken(): Boolean {
        val saved = readEncrypted() ?: return false
        return saved.optString("access_token").isNotBlank() && saved.optString("refresh_token").isNotBlank()
    }

    @Synchronized
    fun getAccessToken(): String? {
        val saved = readEncrypted() ?: return null
        val now = System.currentTimeMillis() / 1000L
        val access = saved.optString("access_token")
        val accessExpiry = saved.optLong("access_expires_at", 0L)

        if (access.isNotBlank() && accessExpiry > now + 120L) return access

        val refresh = saved.optString("refresh_token")
        val refreshExpiry = saved.optLong("refresh_expires_at", 0L)
        if (refresh.isBlank() || refreshExpiry <= now || clientId.isBlank() || clientId == "SET_GITHUB_APP_CLIENT_ID") {
            if (refreshExpiry in 1L..now) clear()
            return null
        }

        val form = "client_id=" + enc(clientId) +
            "&grant_type=refresh_token&refresh_token=" + enc(refresh)
        val response = postForm(TOKEN_URL, form)
        if (response.code !in 200..299) {
            // A revoked/invalid refresh token needs a fresh device authorization.
            if (response.body.optString("error") == "invalid_grant") clear()
            return null
        }

        val next = response.body
        if (next.optString("access_token").isBlank() || next.optString("refresh_token").isBlank()) return null
        saveTokenResponse(next)
        return next.optString("access_token")
    }

    /** Persist the complete successful OAuth/device-flow token response. */
    @Synchronized
    fun saveTokenResponse(tokenResponse: JSONObject) {
        val now = System.currentTimeMillis() / 1000L
        val accessLifetime = tokenResponse.optLong("expires_in", 0L)
        val refreshLifetime = tokenResponse.optLong("refresh_token_expires_in", 0L)
        if (tokenResponse.optString("access_token").isBlank() ||
            tokenResponse.optString("refresh_token").isBlank() ||
            accessLifetime <= 0L || refreshLifetime <= 0L
        ) return

        val stored = JSONObject(tokenResponse.toString())
            .put("access_expires_at", now + accessLifetime)
            .put("refresh_expires_at", now + refreshLifetime)
        writeEncrypted(stored)
    }

    @Synchronized
    fun clear() {
        prefs.edit().remove(ENCRYPTED_VALUE).apply()
    }

    private fun postForm(endpoint: String, form: String): HttpResult {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("User-Agent", "ChannelSurfer-Android")
        }
        return try {
            connection.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
            }.orEmpty()
            HttpResult(code, runCatching { JSONObject(body) }.getOrElse { JSONObject() })
        } finally {
            connection.disconnect()
        }
    }

    private fun readEncrypted(): JSONObject? {
        val packed = prefs.getString(ENCRYPTED_VALUE, null) ?: return null
        return try {
            val bytes = Base64.decode(packed, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, 12)
            val ciphertext = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            JSONObject(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
        } catch (_: Exception) {
            // If Android Keystore data is unavailable/corrupt, fail closed.
            clear()
            null
        }
    }

    private fun writeEncrypted(value: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(value.toString().toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        prefs.edit().putString(ENCRYPTED_VALUE, Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private data class HttpResult(val code: Int, val body: JSONObject)

    companion object {
        private const val TOKEN_URL = "https://github.com/login/oauth/access_token"
        private const val KEY_ALIAS = "channel_surfer_github_token_key"
        private const val ENCRYPTED_VALUE = "encrypted_token_bundle"
    }
}
