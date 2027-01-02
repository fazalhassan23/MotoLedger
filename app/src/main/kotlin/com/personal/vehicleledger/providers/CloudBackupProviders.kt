package com.personal.vehicleledger.providers

import android.content.Context
import android.net.Uri
import com.personal.vehicleledger.data.SecureCredentialStore
import com.pvl.domain.DomainError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.Response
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
class CloudBackupManager internal constructor(
    private val creds: SecureCredentialStore,
    private val calls: Call.Factory,
    private val isOnline: () -> Boolean,
) {
    constructor(context: Context, creds: SecureCredentialStore) :
        this(creds, ProviderHttp.client, { ProviderHttp.isOnline(context) })

    private val refreshLock = Any()
    private val json = Json { ignoreUnknownKeys = true }

    fun capability(provider: String): ProviderCapability {
        if (provider == "NONE" || provider == "SAF") return ProviderCapability.READY
        val tokenKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN else SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN
        val clientKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_CLIENT_ID else SecureCredentialStore.KEY_DROPBOX_CLIENT_ID
        return when {
            creds.get(clientKey).isNullOrBlank() || creds.get(tokenKey).isNullOrBlank() -> ProviderCapability.NOT_CONFIGURED
            !isOnline() -> ProviderCapability.OFFLINE
            else -> ProviderCapability.READY
        }
    }

    fun generatePkceVerifierAndChallenge(): Pair<String, String> {
        val verifier = randomToken()
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        return verifier to challenge
    }

    private fun randomToken(): String {
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    /**
     * True once for the answer to the sign-in that was started last. Any web page or app can open the
     * redirect address, and this [state] is what such a link can't know.
     */
    fun isAnswerToSignIn(state: String?): Boolean {
        val expected = creds.get(SecureCredentialStore.KEY_OAUTH_STATE) ?: return false
        if (state != expected) return false
        creds.put(SecureCredentialStore.KEY_OAUTH_STATE, null)
        return true
    }

    /** Initiates an OAuth2 Authorization Code + PKCE browser flow using user-supplied Client ID. */
    fun startPkceAuthorization(provider: String, clientId: String): Uri {
        val cleanClient = clientId.trim()
        val clientKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_CLIENT_ID else SecureCredentialStore.KEY_DROPBOX_CLIENT_ID
        creds.put(clientKey, cleanClient)
        val (verifier, challenge) = generatePkceVerifierAndChallenge()
        val state = randomToken()
        creds.putAll(
            SecureCredentialStore.KEY_OAUTH_PKCE_VERIFIER to verifier,
            SecureCredentialStore.KEY_OAUTH_PKCE_PROVIDER to provider,
            SecureCredentialStore.KEY_OAUTH_STATE to state,
        )
        return if (provider == "DRIVE") {
            Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
                .appendQueryParameter("client_id", cleanClient)
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("scope", "https://www.googleapis.com/auth/drive.appdata")
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("state", state)
                .appendQueryParameter("access_type", "offline")
                .appendQueryParameter("prompt", "consent")
                .build()
        } else {
            Uri.parse("https://www.dropbox.com/oauth2/authorize").buildUpon()
                .appendQueryParameter("client_id", cleanClient)
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("state", state)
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
            if (!isOnline()) return@withContext ProviderResult.Err(DomainError.Offline)

            val endpoint = tokenEndpoint(provider)
            val body = FormBody.Builder()
                .add("code", code.trim())
                .add("client_id", clientId)
                .add("code_verifier", verifier)
                .add("grant_type", "authorization_code")
                .add("redirect_uri", REDIRECT_URI)
                .build()
            val req = Request.Builder().url(endpoint).post(body).build()
            try {
                calls.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext ProviderResult.Err(DomainError.ProviderError(resp.code, resp.message))
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val access = obj["access_token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@withContext ProviderResult.Err(DomainError.ProviderError(resp.code, "Missing access_token"))
                    val refresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    val keys = tokenKeys(provider)
                    creds.putAll(
                        keys.access to access,
                        keys.refresh to refresh,
                        SecureCredentialStore.KEY_OAUTH_PKCE_VERIFIER to null,
                    )
                    ProviderResult.Ok(provider)
                }
            } catch (e: Exception) {
                ProviderResult.Err(DomainError.ProviderError(null, e.message ?: "OAuth token exchange failed"))
            }
        }

    fun disconnect(provider: String) {
        if (provider != "DRIVE" && provider != "DROPBOX") return
        val keys = tokenKeys(provider)
        creds.putAll(keys.access to null, keys.refresh to null)
    }

    private data class TokenKeys(val client: String, val access: String, val refresh: String)

    private fun tokenKeys(provider: String): TokenKeys = if (provider == "DRIVE") {
        TokenKeys(SecureCredentialStore.KEY_DRIVE_CLIENT_ID, SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN,
            SecureCredentialStore.KEY_DRIVE_REFRESH_TOKEN)
    } else {
        TokenKeys(SecureCredentialStore.KEY_DROPBOX_CLIENT_ID, SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN,
            SecureCredentialStore.KEY_DROPBOX_REFRESH_TOKEN)
    }

    private fun refreshAccessToken(provider: String, rejectedAccess: String): String? = synchronized(refreshLock) {
        val keys = tokenKeys(provider)
        val (client, refresh) = synchronized(creds) {
            val current = creds.get(keys.access) ?: return null
            if (current != rejectedAccess) return current
            val client = creds.get(keys.client) ?: return null
            val refresh = creds.get(keys.refresh) ?: return null
            client to refresh
        }
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", client)
            .add("refresh_token", refresh)
            .build()
        val request = Request.Builder().url(tokenEndpoint(provider)).post(body).build()
        calls.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val payload = json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
            val access = payload["access_token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return null
            val rotated = payload["refresh_token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            synchronized(creds) {
                if (creds.get(keys.access) != rejectedAccess || creds.get(keys.refresh) != refresh ||
                    creds.get(keys.client) != client
                ) return null
                creds.putAll(keys.access to access, keys.refresh to (rotated ?: refresh))
            }
            access
        }
    }

    private fun tokenEndpoint(provider: String): String =
        if (provider == "DRIVE") "https://oauth2.googleapis.com/token" else "https://api.dropboxapi.com/oauth2/token"

    private fun <T> authorizedRequest(
        provider: String,
        request: Request,
        read: (Response) -> ProviderResult<T>,
    ): ProviderResult<T> {
        val token = creds.get(tokenKeys(provider).access)
            ?: return ProviderResult.Err(DomainError.NotConfigured("Cloud access token"))
        fun execute(access: String): Response = calls.newCall(
            request.newBuilder().header("Authorization", "Bearer $access").build()
        ).execute()

        return try {
            execute(token).use { response ->
                if (response.code != 401) return readResponse(response, read)
            }
            val renewed = refreshAccessToken(provider, token)
                ?: return ProviderResult.Err(DomainError.PermissionDenied)
            execute(renewed).use { readResponse(it, read) }
        } catch (_: Exception) {
            ProviderResult.Err(DomainError.ProviderError(null, "Cloud backup request failed"))
        }
    }

    private fun <T> readResponse(response: Response, read: (Response) -> ProviderResult<T>): ProviderResult<T> =
        when {
            response.code == 401 || response.code == 403 -> ProviderResult.Err(DomainError.PermissionDenied)
            !response.isSuccessful -> ProviderResult.Err(DomainError.ProviderError(response.code, response.message))
            else -> read(response)
        }

    companion object {
        const val REDIRECT_URI = "pvl://oauth2redirect"
        private const val MAX_DROPBOX_PAGES = 100
    }

    suspend fun uploadBackup(provider: String, filename: String, archiveBytes: ByteArray): ProviderResult<RemoteBackupMeta> =
        withContext(Dispatchers.IO) {
            if (!isOnline()) return@withContext ProviderResult.Err(DomainError.Offline)
            when (provider) {
                "DRIVE" -> uploadDrive(filename, archiveBytes)
                "DROPBOX" -> uploadDropbox(filename, archiveBytes)
                else -> ProviderResult.Err(DomainError.NotConfigured("Cloud provider"))
            }
        }

    suspend fun listBackups(provider: String): ProviderResult<List<RemoteBackupMeta>> =
        withContext(Dispatchers.IO) {
            if (!isOnline()) return@withContext ProviderResult.Err(DomainError.Offline)
            when (provider) {
                "DRIVE" -> listDrive()
                "DROPBOX" -> listDropbox()
                else -> ProviderResult.Err(DomainError.NotConfigured("Cloud provider"))
            }
        }

    suspend fun downloadBackup(provider: String, remoteId: String): ProviderResult<ByteArray> =
        withContext(Dispatchers.IO) {
            if (!isOnline()) return@withContext ProviderResult.Err(DomainError.Offline)
            val req = when (provider) {
                "DRIVE" -> Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/$remoteId?alt=media")
                    .get().build()
                "DROPBOX" -> Request.Builder()
                    .url("https://content.dropboxapi.com/2/files/download")
                    .header("Dropbox-API-Arg", """{"path":${JsonPrimitive(remoteId)}}""")
                    .post(ByteArray(0).toRequestBody(null)).build()
                else -> return@withContext ProviderResult.Err(DomainError.NotConfigured("Cloud provider"))
            }
            authorizedRequest(provider, req) { resp ->
                ProviderResult.Ok(resp.body?.bytes() ?: ByteArray(0))
            }
        }

    suspend fun deleteBackup(provider: String, remoteId: String): ProviderResult<Unit> =
        withContext(Dispatchers.IO) {
            if (!isOnline()) return@withContext ProviderResult.Err(DomainError.Offline)
            val req = when (provider) {
                "DRIVE" -> Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/$remoteId")
                    .delete().build()
                "DROPBOX" -> Request.Builder()
                    .url("https://api.dropboxapi.com/2/files/delete_v2")
                    .post("""{"path":${JsonPrimitive(remoteId)}}""".toRequestBody("application/json".toMediaType())).build()
                else -> return@withContext ProviderResult.Err(DomainError.NotConfigured("Cloud provider"))
            }
            authorizedRequest(provider, req) { ProviderResult.Ok(Unit) }
        }

    private fun uploadDrive(filename: String, bytes: ByteArray): ProviderResult<RemoteBackupMeta> {
        val metadata = """{"name":${JsonPrimitive(filename)},"parents":["appDataFolder"]}"""
        val body = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(bytes.toRequestBody("application/zip".toMediaType()))
            .build()
        val req = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
            .post(body)
            .build()
        return authorizedRequest("DRIVE", req) { resp ->
            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: filename
            ProviderResult.Ok(RemoteBackupMeta(id, filename, null, bytes.size.toLong()))
        }
    }

    private fun listDrive(): ProviderResult<List<RemoteBackupMeta>> {
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id,name,modifiedTime,size)")
            .get()
            .build()
        return authorizedRequest("DRIVE", req) { parseDriveListJson(it.body?.string().orEmpty()) }
    }

    fun parseDriveListJson(raw: String): ProviderResult<List<RemoteBackupMeta>> = try {
        val arr = json.parseToJsonElement(raw).jsonObject["files"]?.jsonArray.orEmpty()
        ProviderResult.Ok(
            arr.mapNotNull { el ->
                val o = el.jsonObject
                val id = o["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: id
                RemoteBackupMeta(id, name, o["modifiedTime"]?.jsonPrimitive?.contentOrNull, o["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull())
            }
        )
    } catch (_: Exception) {
        ProviderResult.Err(DomainError.ProviderError(null, "Drive list response is invalid"))
    }

    private fun uploadDropbox(filename: String, bytes: ByteArray): ProviderResult<RemoteBackupMeta> {
        val req = Request.Builder()
            .url("https://content.dropboxapi.com/2/files/upload")
            .header("Dropbox-API-Arg", """{"path":${JsonPrimitive("/$filename")},"mode":"overwrite"}""")
            .post(bytes.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        return authorizedRequest("DROPBOX", req) { resp ->
            val o = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val path = o["path_lower"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "/$filename"
            ProviderResult.Ok(RemoteBackupMeta(path, filename, o["server_modified"]?.jsonPrimitive?.contentOrNull, bytes.size.toLong()))
        }
    }

    private data class DropboxPage(val backups: List<RemoteBackupMeta>, val nextCursor: String?)

    private fun listDropbox(): ProviderResult<List<RemoteBackupMeta>> {
        val backups = mutableListOf<RemoteBackupMeta>()
        var cursor: String? = null
        repeat(MAX_DROPBOX_PAGES) {
            val current = cursor
            val suffix = if (current == null) "" else "/continue"
            val body = if (current == null) """{"path":""}""" else """{"cursor":${JsonPrimitive(current)}}"""
            val req = Request.Builder()
                .url("https://api.dropboxapi.com/2/files/list_folder$suffix")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            when (val result = authorizedRequest("DROPBOX", req, ::readDropboxPage)) {
                is ProviderResult.Err -> return result
                is ProviderResult.Ok -> {
                    backups.addAll(result.value.backups)
                    cursor = result.value.nextCursor ?: return ProviderResult.Ok(backups)
                }
            }
        }
        return ProviderResult.Err(DomainError.ProviderError(null, "Dropbox list exceeded the page limit"))
    }

    private fun readDropboxPage(response: Response): ProviderResult<DropboxPage> {
        val page = json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
        val cursor = if (page.getValue("has_more").jsonPrimitive.boolean) {
            page["cursor"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return ProviderResult.Err(DomainError.ProviderError(null, "Dropbox returned an empty cursor"))
        } else null
        val backups = page.getValue("entries").jsonArray.mapNotNull { entry ->
            val file = entry.jsonObject
            if (file[".tag"]?.jsonPrimitive?.contentOrNull != "file") return@mapNotNull null
            val path = file["path_lower"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            RemoteBackupMeta(
                path,
                file["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: path,
                file["server_modified"]?.jsonPrimitive?.contentOrNull,
                file["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
            )
        }
        return ProviderResult.Ok(DropboxPage(backups, cursor))
    }
}
