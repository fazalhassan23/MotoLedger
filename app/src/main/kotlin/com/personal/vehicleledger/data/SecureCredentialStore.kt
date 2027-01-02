package com.personal.vehicleledger.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware/AndroidKeyStore-backed credential store for optional provider API keys and OAuth tokens.
 * Never serialized into backups or preferences. Falls back to memory-only map if AndroidKeyStore is
 * unavailable in a unit-test JVM sandbox.
 */
class SecureCredentialStore(context: Context) {
    @Serializable
    private data class Envelope(val ivB64: String, val ctB64: String)

    private val file = File(context.filesDir, "pvl_creds.enc.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val alias = "pvl_credential_master_key_v1"
    private val fallbackMemory = LinkedHashMap<String, String>()

    /** What the file holds, once read. Screens ask often, and each read needs the Android Keystore. */
    private var decrypted: Map<String, String>? = null

    fun put(key: String, value: String?) = putAll(key to value)

    @Synchronized
    fun putAll(vararg entries: Pair<String, String?>) {
        val map = loadMap().toMutableMap()
        for ((key, value) in entries) {
            if (value.isNullOrBlank()) map.remove(key) else map[key] = value
        }
        saveMap(map)
    }

    @Synchronized
    fun get(key: String): String? = loadMap()[key]

    @Synchronized
    fun clearAll() {
        fallbackMemory.clear()
        decrypted = null
        if (file.exists()) file.delete()
    }

    private fun loadMap(): Map<String, String> {
        if (!file.exists()) return fallbackMemory.toMap()
        decrypted?.let { return it }
        return runCatching {
            val env = json.decodeFromString<Envelope>(file.readText(Charsets.UTF_8))
            val secret = getOrCreateKey() ?: return fallbackMemory.toMap()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, Base64.decode(env.ivB64, Base64.NO_WRAP)))
            val plain = cipher.doFinal(Base64.decode(env.ctB64, Base64.NO_WRAP)).toString(Charsets.UTF_8)
            json.decodeFromString<Map<String, String>>(plain).also { decrypted = it }
        }.getOrElse { fallbackMemory.toMap() }
    }

    private fun saveMap(map: Map<String, String>) {
        fallbackMemory.clear()
        fallbackMemory.putAll(map)
        decrypted = null
        runCatching {
            val secret = getOrCreateKey() ?: return
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secret)
            val ct = cipher.doFinal(json.encodeToString(map).toByteArray(Charsets.UTF_8))
            val env = Envelope(
                ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
                ctB64 = Base64.encodeToString(ct, Base64.NO_WRAP),
            )
            file.writeText(json.encodeToString(env), Charsets.UTF_8)
        }
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey) ?: run {
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            kg.init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            kg.generateKey()
        }
    }.getOrNull()

    companion object {
        const val KEY_ORS_API_KEY = "ors_api_key"
        const val KEY_PRICE_FEED_TOKEN = "price_feed_token"
        const val KEY_DRIVE_CLIENT_ID = "drive_client_id"
        const val KEY_DRIVE_ACCESS_TOKEN = "drive_access_token"
        const val KEY_DRIVE_REFRESH_TOKEN = "drive_refresh_token"
        const val KEY_DROPBOX_CLIENT_ID = "dropbox_client_id"
        const val KEY_DROPBOX_ACCESS_TOKEN = "dropbox_access_token"
        const val KEY_DROPBOX_REFRESH_TOKEN = "dropbox_refresh_token"
        const val KEY_OAUTH_PKCE_VERIFIER = "oauth_pkce_verifier"
        const val KEY_OAUTH_STATE = "oauth_state"
        const val KEY_OAUTH_PKCE_PROVIDER = "oauth_pkce_provider"
    }
}
