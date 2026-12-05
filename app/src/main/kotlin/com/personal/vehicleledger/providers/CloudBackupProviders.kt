package com.personal.vehicleledger.providers

import android.content.Context
import com.personal.vehicleledger.data.SecureCredentialStore
import com.pvl.domain.DomainError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
