package com.mustwake.alarm.cloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.mustwake.alarm.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore

data class MustWakeAccount(
    val userId: String,
    val email: String?,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtSeconds: Long
)

data class AuthActionResult(val message: String, val signedIn: Boolean = false)

object SupabaseAuthRepository {
    private const val REDIRECT_URI = "mustwake://auth/callback"
    private val _session = MutableStateFlow<MustWakeAccount?>(null)
    val session: StateFlow<MustWakeAccount?> = _session

    val isConfigured: Boolean
        get() = BuildConfig.SUPABASE_URL.isNotBlank() &&
            BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()

    fun restoreCachedSession(context: Context) {
        _session.value = runCatching {
            val json = SecureSessionStore.read(context, "session") ?: return@runCatching null
            parseStoredSession(JSONObject(json))
        }.getOrNull()
    }

    suspend fun signUp(context: Context, email: String, password: String): AuthActionResult =
        withContext(Dispatchers.IO) {
            try {
                requireConfigured()
                validateCredentials(email, password)
                val response = request(
                    method = "POST",
                    path = "/auth/v1/signup",
                    body = JSONObject().put("email", email.trim()).put("password", password)
                )
                if (saveSessionIfPresent(context, response)) {
                    AuthActionResult("Account created and signed in.", true)
                } else {
                    AuthActionResult("Account created. Check your email to confirm it, then sign in.")
                }
            } catch (error: Exception) {
                AuthActionResult(error.message ?: "Could not create account.")
            }
        }

    suspend fun signIn(context: Context, email: String, password: String): AuthActionResult =
        withContext(Dispatchers.IO) {
            try {
                requireConfigured()
                validateCredentials(email, password)
                val response = request(
                    method = "POST",
                    path = "/auth/v1/token?grant_type=password",
                    body = JSONObject().put("email", email.trim()).put("password", password)
                )
                saveSession(context, response)
                AuthActionResult("Signed in.", true)
            } catch (error: Exception) {
                AuthActionResult(error.message ?: "Could not sign in.")
            }
        }


    suspend fun signInWithGoogleIdToken(
        context: Context,
        idToken: String,
        nonce: String
    ): AuthActionResult = withContext(Dispatchers.IO) {
        try {
            requireConfigured()
            check(BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()) {
                "Google sign-in is not configured in this build. Add the GOOGLE_WEB_CLIENT_ID GitHub Actions secret."
            }
            require(idToken.isNotBlank()) { "Google did not return an ID token. Please try again." }
            val response = request(
                method = "POST",
                path = "/auth/v1/token?grant_type=id_token",
                body = JSONObject()
                    .put("provider", "google")
                    .put("id_token", idToken)
                    .put("nonce", nonce)
            )
            saveSession(context, response)
            AuthActionResult("Signed in with Google.", true)
        } catch (error: Exception) {
            AuthActionResult(error.message ?: "Google sign-in failed.")
        }
    }

    fun startGoogleSignIn(context: Context) {
        requireConfigured()
        val verifierBytes = ByteArray(48).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        SecureSessionStore.write(context, "pkce_verifier", verifier)
        val authorizeUri = Uri.parse(BuildConfig.SUPABASE_URL.trimEnd('/') + "/auth/v1/authorize")
            .buildUpon()
            .appendQueryParameter("provider", "google")
            .appendQueryParameter("redirect_to", REDIRECT_URI)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "s256")
            .build()
        context.startActivity(Intent(Intent.ACTION_VIEW, authorizeUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    suspend fun handleOAuthRedirect(context: Context, uri: Uri): AuthActionResult =
        withContext(Dispatchers.IO) {
            try {
                val providerError = uri.getQueryParameter("error_description")
                    ?: uri.getQueryParameter("error")
                if (!providerError.isNullOrBlank()) {
                    return@withContext AuthActionResult(providerError)
                }
                val code = uri.getQueryParameter("code")
                    ?: return@withContext AuthActionResult("Google sign-in did not return an authorization code.")
                val verifier = SecureSessionStore.read(context, "pkce_verifier")
                    ?: return@withContext AuthActionResult("Sign-in session expired. Please try Google sign-in again.")
                val response = request(
                    method = "POST",
                    path = "/auth/v1/token?grant_type=pkce",
                    body = JSONObject().put("auth_code", code).put("code_verifier", verifier)
                )
                saveSession(context, response)
                SecureSessionStore.remove(context, "pkce_verifier")
                AuthActionResult("Signed in with Google.", true)
            } catch (error: Exception) {
                AuthActionResult(error.message ?: "Google sign-in failed.")
            }
        }

    suspend fun refreshIfNeeded(context: Context): MustWakeAccount? = withContext(Dispatchers.IO) {
        val cached = runCatching {
            SecureSessionStore.read(context, "session")?.let { parseStoredSession(JSONObject(it)) }
        }.getOrNull() ?: _session.value ?: return@withContext null

        if (cached.expiresAtSeconds > System.currentTimeMillis() / 1000L + 90L) {
            _session.value = cached
            return@withContext cached
        }
        try {
            val response = request(
                method = "POST",
                path = "/auth/v1/token?grant_type=refresh_token",
                body = JSONObject().put("refresh_token", cached.refreshToken)
            )
            saveSession(context, response)
            _session.value
        } catch (_: Exception) {
            // Keep the encrypted cached session during temporary offline periods.
            // The alarm engine remains usable; cloud requests will retry when online.
            _session.value = cached
            cached
        }
    }

    suspend fun signOut(context: Context) = withContext(Dispatchers.IO) {
        val account = _session.value
        if (account != null) {
            runCatching {
                request("POST", "/auth/v1/logout", JSONObject(), account.accessToken)
            }
        }
        clearSession(context)
    }

    suspend fun upsert(
        context: Context,
        table: String,
        conflictColumn: String,
        rows: JSONArray
    ): Boolean = withContext(Dispatchers.IO) {
        if (rows.length() == 0) return@withContext true
        val account = refreshIfNeeded(context) ?: return@withContext false
        request(
            method = "POST",
            path = "/rest/v1/$table?on_conflict=" + urlEncode(conflictColumn),
            body = rows,
            accessToken = account.accessToken,
            prefer = "resolution=merge-duplicates,return=minimal"
        )
        true
    }

    suspend fun fetchRows(context: Context, table: String, query: String): JSONArray =
        withContext(Dispatchers.IO) {
            val account = refreshIfNeeded(context) ?: throw IllegalStateException("Sign in to view cloud history.")
            val response = request(
                method = "GET",
                path = "/rest/v1/$table?$query",
                accessToken = account.accessToken
            )
            response as? JSONArray ?: JSONArray()
        }

    /**
     * Clears only this signed-in user's cloud wake-up analytics.
     * The local cutoff prevents older on-device occurrences from being uploaded again.
     */
    suspend fun resetWakeAnalytics(context: Context): String? = withContext(Dispatchers.IO) {
        val account = refreshIfNeeded(context)
            ?: return@withContext "Sign in again before resetting cloud analytics."
        val prefs = context.getSharedPreferences("mustwake_cloud_sync", Context.MODE_PRIVATE)
        val resetAt = System.currentTimeMillis()
        val previousResetAt = prefs.getLong("analytics_reset_at", 0L)
        // Set the cutoff first so a sync starting during deletion cannot re-upload old rows.
        prefs.edit().putLong("analytics_reset_at", resetAt).apply()
        try {
            request(
                method = "DELETE",
                path = "/rest/v1/wake_sessions?user_id=eq." + urlEncode(account.userId),
                accessToken = account.accessToken,
                prefer = "return=minimal"
            )
            null
        } catch (error: Exception) {
            // Preserve the previous cutoff if the server rejected the reset.
            prefs.edit().putLong("analytics_reset_at", previousResetAt).apply()
            error.message ?: "Could not reset cloud wake-up analytics."
        }
    }

    private fun saveSessionIfPresent(context: Context, response: Any): Boolean {
        if (response !is JSONObject || response.optString("access_token").isBlank()) return false
        saveSession(context, response)
        return true
    }

    private fun saveSession(context: Context, response: Any) {
        val jsonResponse = response as? JSONObject
            ?: throw IllegalStateException("Supabase returned an invalid session response.")
        val user = jsonResponse.optJSONObject("user")
            ?: throw IllegalStateException("Supabase did not return a user account.")
        val access = jsonResponse.optString("access_token")
        val refresh = jsonResponse.optString("refresh_token")
        if (access.isBlank() || refresh.isBlank()) {
            throw IllegalStateException("Supabase did not return a valid session.")
        }
        val expiresAt = jsonResponse.optLong(
            "expires_at",
            System.currentTimeMillis() / 1000L + jsonResponse.optLong("expires_in", 3600L)
        )
        val session = MustWakeAccount(
            userId = user.getString("id"),
            email = user.optString("email").takeIf { it.isNotBlank() },
            accessToken = access,
            refreshToken = refresh,
            expiresAtSeconds = expiresAt
        )
        val json = JSONObject()
            .put("user_id", session.userId)
            .put("email", session.email)
            .put("access_token", session.accessToken)
            .put("refresh_token", session.refreshToken)
            .put("expires_at", session.expiresAtSeconds)
        SecureSessionStore.write(context, "session", json.toString())
        _session.value = session
    }

    private fun parseStoredSession(json: JSONObject) = MustWakeAccount(
        userId = json.getString("user_id"),
        email = json.optString("email").takeIf { it.isNotBlank() },
        accessToken = json.getString("access_token"),
        refreshToken = json.getString("refresh_token"),
        expiresAtSeconds = json.optLong("expires_at")
    )

    private fun clearSession(context: Context) {
        SecureSessionStore.remove(context, "session")
        SecureSessionStore.remove(context, "pkce_verifier")
        _session.value = null
    }

    private fun validateCredentials(email: String, password: String) {
        require(email.contains("@") && email.length <= 254) { "Enter a valid email address." }
        require(password.length >= 8) { "Password must be at least 8 characters." }
    }

    private fun requireConfigured() {
        check(isConfigured) { "Supabase is not configured in this build. Build through the configured GitHub Actions workflow." }
    }

    private fun request(
        method: String,
        path: String,
        body: Any? = null,
        accessToken: String? = null,
        prefer: String? = null
    ): Any {
        requireConfigured()
        val connection = URL(BuildConfig.SUPABASE_URL.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json")
            accessToken?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            prefer?.let { connection.setRequestProperty("Prefer", it) }
            if (body != null) {
                connection.doOutput = true
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.outputStream.use { it.write(bytes) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching {
                    val json = JSONObject(text)
                    json.optString("msg").ifBlank {
                        json.optString("message").ifBlank {
                            json.optString("error_description").ifBlank { "Supabase request failed ($code)." }
                        }
                    }
                }.getOrDefault("Supabase request failed ($code).")
                throw IllegalStateException(message.take(240))
            }
            if (text.isBlank()) return JSONObject()
            return if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun urlEncode(value: String) = URLEncoder.encode(value, "UTF-8")
}

private object SecureSessionStore {
    private const val PREFS = "mustwake_secure_cloud"
    private const val KEY_ALIAS = "mustwake_cloud_tokens_v1"

    fun write(context: Context, name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + encrypted
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(name, Base64.encodeToString(combined, Base64.NO_WRAP))
            .apply()
    }

    fun read(context: Context, name: String): String? {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(name, null) ?: return null
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > 12) { "Stored authentication data is invalid." }
        val iv = combined.copyOfRange(0, 12)
        val encrypted = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    fun remove(context: Context, name: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(name).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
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
}
