package com.junaid.ai.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Module 17, 24 & 28: Android Keystore-backed Secure Vault.
 * - Never overwrites, resets, or deletes an existing user API key unless explicitly requested.
 * - Blocks passwords, OTPs, PINs, and banking secrets from entering conversational memory or Gemini prompts.
 */
class SecureVault(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "junaid_secure_vault",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun getGeminiApiKey(): String {
        return prefs.getString(KEY_GEMINI_API, "")?.trim().orEmpty()
    }

    /**
     * Preserves any existing API key unless the user explicitly provides a new non-blank key.
     */
    fun saveGeminiApiKeyIfProvided(newKey: String): Boolean {
        val trimmed = newKey.trim()
        if (trimmed.isEmpty()) return false
        prefs.edit().putString(KEY_GEMINI_API, trimmed).apply()
        return true
    }

    fun getSelectedModel(): String {
        return prefs.getString(KEY_GEMINI_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL
    }

    fun setSelectedModel(model: String) {
        val cleaned = model.trim()
        if (cleaned.isNotEmpty()) {
            prefs.edit().putString(KEY_GEMINI_MODEL, cleaned).apply()
        }
    }

    fun getConnectionMode(): String {
        return prefs.getString(KEY_CONN_MODE, "direct") ?: "direct"
    }

    fun setConnectionMode(mode: String) {
        prefs.edit().putString(KEY_CONN_MODE, if (mode == "backend") "backend" else "direct").apply()
    }

    fun getBackendUrl(): String {
        return prefs.getString(KEY_BACKEND_URL, "")?.trim().orEmpty()
    }

    fun setBackendUrl(url: String) {
        prefs.edit().putString(KEY_BACKEND_URL, url.trim().trimEnd('/')).apply()
    }

    fun getResponseSpeed(): String {
        return prefs.getString(KEY_RESPONSE_SPEED, "fast") ?: "fast"
    }

    fun setResponseSpeed(speed: String) {
        prefs.edit().putString(KEY_RESPONSE_SPEED, speed).apply()
    }

    fun saveAutofillEntry(domainOrPackage: String, username: String, password: String) {
        prefs.edit()
            .putString("af_user_$domainOrPackage", username)
            .putString("af_pass_$domainOrPackage", password)
            .apply()
    }

    fun getAutofillEntry(domainOrPackage: String): Pair<String, String>? {
        val user = prefs.getString("af_user_$domainOrPackage", null) ?: return null
        val pass = prefs.getString("af_pass_$domainOrPackage", null) ?: return null
        return user to pass
    }

    companion object {
        private const val KEY_GEMINI_API = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_CONN_MODE = "connection_mode"
        private const val KEY_BACKEND_URL = "backend_url"
        private const val KEY_RESPONSE_SPEED = "response_speed"
        const val DEFAULT_MODEL = "gemini-2.5-flash"

        private val SENSITIVE_REGEX = Regex(
            pattern = "(password|passcode|otp|one[- ]time|pin\\b|cvv|card number|bank account|mpin)",
            option = RegexOption.IGNORE_CASE
        )

        fun containsSensitiveCredential(text: String): Boolean {
            return SENSITIVE_REGEX.containsMatchIn(text)
        }
    }
}
