package io.github.nanomuse.server

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores Python app-server pairing credentials encrypted with a per-install
 * Android Keystore AES-GCM key. Unlike EncryptedPrefsFactory, this class has
 * no plaintext fallback: if Keystore access fails, reads/writes fail closed.
 */
class AppServerCredentialStore(
    context: Context,
    private val preferencesName: String = DEFAULT_PREFERENCES_NAME,
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) {
    data class Credentials(val baseUrl: String, val token: String)

    private val preferences = context.applicationContext.getSharedPreferences(
        preferencesName,
        Context.MODE_PRIVATE,
    )

    @Synchronized
    fun save(credentials: Credentials) {
        require(credentials.baseUrl.isNotBlank()) { "Server URL is required" }
        require(credentials.token.isNotBlank()) { "Server token is required" }

        val payload = JSONObject()
            .put("base_url", credentials.baseUrl)
            .put("token", credentials.token)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(payload)
        val encodedIv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val encodedCiphertext = Base64.encodeToString(ciphertext, Base64.NO_WRAP)

        val committed = preferences.edit()
            .putInt(KEY_VERSION, CURRENT_VERSION)
            .putString(KEY_IV, encodedIv)
            .putString(KEY_CIPHERTEXT, encodedCiphertext)
            .commit()
        check(committed) { "Unable to persist encrypted server credentials" }
    }

    @Synchronized
    fun load(): Credentials? {
        val version = preferences.getInt(KEY_VERSION, 0)
        val iv = preferences.getString(KEY_IV, null)
        val ciphertext = preferences.getString(KEY_CIPHERTEXT, null)

        if (version == 0 && iv == null && ciphertext == null) return null
        check(version == CURRENT_VERSION && !iv.isNullOrBlank() && !ciphertext.isNullOrBlank()) {
            "Stored server credentials are incomplete or unsupported"
        }

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateKey(),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, Base64.decode(iv, Base64.NO_WRAP)),
        )
        val plaintext = cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP))
        val json = JSONObject(String(plaintext, Charsets.UTF_8))
        val baseUrl = json.optString("base_url").takeIf { it.isNotBlank() }
            ?: error("Stored server URL is invalid")
        val token = json.optString("token").takeIf { it.isNotBlank() }
            ?: error("Stored server token is invalid")
        return Credentials(baseUrl, token)
    }

    @Synchronized
    fun clear() {
        check(
            preferences.edit()
                .remove(KEY_VERSION)
                .remove(KEY_IV)
                .remove(KEY_CIPHERTEXT)
                .commit(),
        ) { "Unable to clear server credentials" }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val DEFAULT_PREFERENCES_NAME = "personal_agent_app_server_credentials"
        private const val DEFAULT_KEY_ALIAS = "personal_agent_app_server_credentials_v1"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val CURRENT_VERSION = 1
        private const val KEY_VERSION = "version"
        private const val KEY_IV = "iv"
        private const val KEY_CIPHERTEXT = "ciphertext"
    }
}
