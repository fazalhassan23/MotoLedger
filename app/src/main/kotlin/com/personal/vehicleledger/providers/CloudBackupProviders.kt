package com.personal.vehicleledger.providers

import android.content.Context
import android.net.Uri
import com.personal.vehicleledger.data.SecureCredentialStore
import com.pvl.domain.DomainError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

data class RemoteBackupMeta(
    val id: String,
    val name: String,
    val modifiedTime: String?,
    val sizeBytes: Long?,
)

/**
 * FR-24 direct cloud backup adapters for Google Drive (`appDataFolder`) and Dropbox.
 * Zero client secrets are embedded in the APK; the owner supplies their OAuth2 client ID and
 * authorizes via PKCE, or uses Android SAF document providers with zero config.
 */
class CloudBackupManager(
    private val context: Context,
    private val creds: SecureCredentialStore,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun capability(provider: String): ProviderCapability {
        if (provider == "NONE" || provider == "SAF") return ProviderCapability.READY
        val tokenKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN else SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN
        val clientKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_CLIENT_ID else SecureCredentialStore.KEY_DROPBOX_CLIENT_ID
        return when {
            creds.get(clientKey).isNullOrBlank() || creds.get(tokenKey).isNullOrBlank() -> ProviderCapability.NOT_CONFIGURED
            !ProviderHttp.isOnline(context) -> ProviderCapability.OFFLINE
            else -> ProviderCapability.READY
        }
    }

    fun generatePkceVerifierAndChallenge(): Pair<String, String> {
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        return verifier to challenge
    }

    /** Initiates an OAuth2 Authorization Code + PKCE browser flow using user-supplied Client ID. */
    fun startPkceAuthorization(provider: String, clientId: String): Uri {
        val cleanClient = clientId.trim()
        val clientKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_CLIENT_ID else SecureCredentialStore.KEY_DROPBOX_CLIENT_ID
        creds.put(clientKey, cleanClient)
        val (verifier, challenge) = generatePkceVerifierAndChallenge()
        creds.put(SecureCredentialStore.KEY_OAUTH_PKCE_VERIFIER, verifier)
        creds.put(SecureCredentialStore.KEY_OAUTH_PKCE_PROVIDER, provider)
        return if (provider == "DRIVE") {
            Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
                .appendQueryParameter("client_id", cleanClient)
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("scope", "https://www.googleapis.com/auth/drive.appdata")
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("access_type", "offline")
                .appendQueryParameter("prompt", "consent")
                .build()
        } else {
            Uri.parse("https://www.dropbox.com/oauth2/authorize").buildUpon()
                .appendQueryParameter("client_id", cleanClient)
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("token_access_type", "offline")
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "S256")
                .build()
        }
    }

    /** Exchanges a PKCE authorization [code] for an access token and stores it in Android Keystore. */
    suspend fun exchangeAuthorizationCode(code: String, explicitProvider: String? = null): ProviderResult<String> =
        withContext(Dispatchers.IO) {
            val provider = explicitProvider ?: creds.get(SecureCredentialStore.KEY_OAUTH_PKCE_PROVIDER)
                ?: return@withContext ProviderResult.Err(DomainError.NotConfigured("OAuth provider"))
            val verifier = creds.get(SecureCredentialStore.KEY_OAUTH_PKCE_VERIFIER)
                ?: return@withContext ProviderResult.Err(DomainError.NotConfigured("PKCE verifier"))
            val clientKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_CLIENT_ID else SecureCredentialStore.KEY_DROPBOX_CLIENT_ID
            val clientId = creds.get(clientKey)
                ?: return@withContext ProviderResult.Err(DomainError.NotConfigured("$provider Client ID"))
            if (!ProviderHttp.isOnline(context)) return@withContext ProviderResult.Err(DomainError.Offline)

            val endpoint = if (provider == "DRIVE") "https://oauth2.googleapis.com/token" else "https://api.dropboxapi.com/oauth2/token"
            val body = FormBody.Builder()
                .add("code", code.trim())
                .add("client_id", clientId)
                .add("code_verifier", verifier)
                .add("grant_type", "authorization_code")
                .add("redirect_uri", REDIRECT_URI)
                .build()
            val req = Request.Builder().url(endpoint).post(body).build()
            try {
                ProviderHttp.client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext ProviderResult.Err(DomainError.ProviderError(resp.code, resp.message))
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val access = obj["access_token"]?.jsonPrimitive?.content
                        ?: return@withContext ProviderResult.Err(DomainError.ProviderError(resp.code, "Missing access_token"))
                    val refresh = obj["refresh_token"]?.jsonPrimitive?.content
                    if (provider == "DRIVE") {
                        creds.put(SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN, access)
                        if (refresh != null) creds.put(SecureCredentialStore.KEY_DRIVE_REFRESH_TOKEN, refresh)
                    } else {
                        creds.put(SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN, access)
                        if (refresh != null) creds.put(SecureCredentialStore.KEY_DROPBOX_REFRESH_TOKEN, refresh)
                    }
                    creds.put(SecureCredentialStore.KEY_OAUTH_PKCE_VERIFIER, null)
                    ProviderResult.Ok(provider)
                }
            } catch (e: Exception) {
                ProviderResult.Err(DomainError.ProviderError(null, e.message ?: "OAuth token exchange failed"))
            }
        }

    fun disconnect(provider: String) {
        if (provider == "DRIVE") {
            creds.put(SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN, null)
            creds.put(SecureCredentialStore.KEY_DRIVE_REFRESH_TOKEN, null)
        } else if (provider == "DROPBOX") {
            creds.put(SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN, null)
            creds.put(SecureCredentialStore.KEY_DROPBOX_REFRESH_TOKEN, null)
        }
    }

    companion object {
        const val REDIRECT_URI = "pvl://oauth2redirect"
    }

    suspend fun uploadBackup(provider: String, filename: String, archiveBytes: ByteArray): ProviderResult<RemoteBackupMeta> =
        withContext(Dispatchers.IO) {
            if (!ProviderHttp.isOnline(context)) return@withContext ProviderResult.Err(DomainError.Offline)
            when (provider) {
                "DRIVE" -> uploadDrive(filename, archiveBytes)
                "DROPBOX" -> uploadDropbox(filename, archiveBytes)
                else -> ProviderResult.Err(DomainError.NotConfigured("Cloud provider"))
            }
        }

    suspend fun listBackups(provider: String): ProviderResult<List<RemoteBackupMeta>> =
        withContext(Dispatchers.IO) {
            if (!ProviderHttp.isOnline(context)) return@withContext ProviderResult.Err(DomainError.Offline)
            when (provider) {
                "DRIVE" -> listDrive()
                "DROPBOX" -> listDropbox()
                else -> ProviderResult.Err(DomainError.NotConfigured("Cloud provider"))
            }
        }

    suspend fun downloadBackup(provider: String, remoteId: String): ProviderResult<ByteArray> =
        withContext(Dispatchers.IO) {
            if (!ProviderHttp.isOnline(context)) return@withContext ProviderResult.Err(DomainError.Offline)
            val token = when (provider) {
                "DRIVE" -> creds.get(SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN)
                "DROPBOX" -> creds.get(SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN)
                else -> null
            } ?: return@withContext ProviderResult.Err(DomainError.NotConfigured("Cloud access token"))

            val req = when (provider) {
                "DRIVE" -> Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/$remoteId?alt=media")
                    .header("Authorization", "Bearer $token")
                    .get().build()
                else -> Request.Builder()
                    .url("https://content.dropboxapi.com/2/files/download")
                    .header("Authorization", "Bearer $token")
                    .header("Dropbox-API-Arg", "{\"path\":\"$remoteId\"}")
                    .post(ByteArray(0).toRequestBody(null)).build()
            }
            try {
                ProviderHttp.client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) return@withContext ProviderResult.Err(DomainError.PermissionDenied)
                    if (!resp.isSuccessful) return@withContext ProviderResult.Err(DomainError.ProviderError(resp.code, resp.message))
                    ProviderResult.Ok(resp.body?.bytes() ?: ByteArray(0))
                }
            } catch (e: Exception) {
                ProviderResult.Err(DomainError.ProviderError(null, e.message ?: "Download failed"))
            }
        }

    private fun uploadDrive(filename: String, bytes: ByteArray): ProviderResult<RemoteBackupMeta> {
        val token = creds.get(SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN)
            ?: return ProviderResult.Err(DomainError.NotConfigured("Google Drive token"))
        val metadata = """{"name":"$filename","parents":["appDataFolder"]}"""
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addPart(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(bytes.toRequestBody("application/zip".toMediaType()))
            .build()
        val req = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        return try {
            ProviderHttp.client.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) return ProviderResult.Err(DomainError.PermissionDenied)
                if (!resp.isSuccessful) return ProviderResult.Err(DomainError.ProviderError(resp.code, resp.message))
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                ProviderResult.Ok(RemoteBackupMeta(obj["id"]?.jsonPrimitive?.content ?: filename, filename, null, bytes.size.toLong()))
            }
        } catch (e: Exception) {
            ProviderResult.Err(DomainError.ProviderError(null, e.message ?: "Drive upload failed"))
        }
    }

    private fun listDrive(): ProviderResult<List<RemoteBackupMeta>> {
        val token = creds.get(SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN)
            ?: return ProviderResult.Err(DomainError.NotConfigured("Google Drive token"))
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id,name,modifiedTime,size)")
            .header("Authorization", "Bearer $token")
            .get().build()
        return try {
            ProviderHttp.client.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) return ProviderResult.Err(DomainError.PermissionDenied)
                if (!resp.isSuccessful) return ProviderResult.Err(DomainError.ProviderError(resp.code, resp.message))
                parseDriveListJson(resp.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            ProviderResult.Err(DomainError.ProviderError(null, e.message ?: "Drive list failed"))
        }
    }

    fun parseDriveListJson(raw: String): ProviderResult<List<RemoteBackupMeta>> = try {
        val arr = json.parseToJsonElement(raw).jsonObject["files"]?.jsonArray ?: return ProviderResult.Ok(emptyList())
        ProviderResult.Ok(
            arr.mapNotNull { el ->
                val o = el.jsonObject
                val id = o["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val name = o["name"]?.jsonPrimitive?.content ?: id
                RemoteBackupMeta(id, name, o["modifiedTime"]?.jsonPrimitive?.content, o["size"]?.jsonPrimitive?.content?.toLongOrNull())
            }
        )
    } catch (e: Exception) {
        ProviderResult.Err(DomainError.ProviderError(null, e.message ?: "Drive parse failed"))
    }

    private fun uploadDropbox(filename: String, bytes: ByteArray): ProviderResult<RemoteBackupMeta> {
        val token = creds.get(SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN)
            ?: return ProviderResult.Err(DomainError.NotConfigured("Dropbox token"))
        val req = Request.Builder()
            .url("https://content.dropboxapi.com/2/files/upload")
            .header("Authorization", "Bearer $token")
            .header("Dropbox-API-Arg", "{\"path\":\"/$filename\",\"mode\":\"overwrite\"}")
            .header("Content-Type", "application/octet-stream")
            .post(bytes.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        return try {
            ProviderHttp.client.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) return ProviderResult.Err(DomainError.PermissionDenied)
                if (!resp.isSuccessful) return ProviderResult.Err(DomainError.ProviderError(resp.code, resp.message))
                val o = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                ProviderResult.Ok(RemoteBackupMeta(o["path_lower"]?.jsonPrimitive?.content ?: "/$filename", filename, o["server_modified"]?.jsonPrimitive?.content, bytes.size.toLong()))
            }
        } catch (e: Exception) {
            ProviderResult.Err(DomainError.ProviderError(null, e.message ?: "Dropbox upload failed"))
        }
    }

    private fun listDropbox(): ProviderResult<List<RemoteBackupMeta>> {
        val token = creds.get(SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN)
            ?: return ProviderResult.Err(DomainError.NotConfigured("Dropbox token"))
        val req = Request.Builder()
            .url("https://api.dropboxapi.com/2/files/list_folder")
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .post("""{"path":""}""".toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            ProviderHttp.client.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) return ProviderResult.Err(DomainError.PermissionDenied)
                if (!resp.isSuccessful) return ProviderResult.Err(DomainError.ProviderError(resp.code, resp.message))
                val entries = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["entries"]?.jsonArray
                    ?: return ProviderResult.Ok(emptyList())
                ProviderResult.Ok(
                    entries.mapNotNull { el ->
                        val o = el.jsonObject
                        val path = o["path_lower"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val name = o["name"]?.jsonPrimitive?.content ?: path
                        RemoteBackupMeta(path, name, o["server_modified"]?.jsonPrimitive?.content, o["size"]?.jsonPrimitive?.content?.toLongOrNull())
                    }
                )
            }
        } catch (e: Exception) {
            ProviderResult.Err(DomainError.ProviderError(null, e.message ?: "Dropbox list failed"))
        }
    }
}
