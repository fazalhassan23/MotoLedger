package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.SecureCredentialStore
import com.personal.vehicleledger.providers.CloudBackupManager
import com.personal.vehicleledger.providers.ProviderResult
import com.pvl.domain.DomainError
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CloudBackupTest {
    private val creds = SecureCredentialStore(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun expiredTokensRefreshAndRetryEachOperation() = runBlocking {
        for (provider in listOf("DRIVE", "DROPBOX")) {
            val prefix = provider.lowercase()
            val access = "${prefix}_access_token"
            val refresh = "${prefix}_refresh_token"
            for (operation in listOf("upload", "list", "download")) {
                creds.putAll("${prefix}_client_id" to "client", access to "expired", refresh to "original")
                var refreshCalls = 0
                var backupCalls = 0
                val manager = manager { request ->
                    if (request.url.encodedPath.endsWith("/token")) {
                        refreshCalls++
                        val form = request.body as FormBody
                        assertEquals(mapOf("grant_type" to "refresh_token", "client_id" to "client", "refresh_token" to "original"),
                            (0 until form.size).associate { form.name(it) to form.value(it) })
                        val body = if (provider == "DROPBOX") {
                            """{"access_token":"fresh","refresh_token":"rotated"}"""
                        } else {
                            """{"access_token":"fresh"}"""
                        }
                        response(request, 200, body)
                    } else {
                        backupCalls++
                        if (backupCalls == 1) {
                            assertEquals("Bearer expired", request.header("Authorization"))
                            response(request, 401)
                        } else {
                            assertEquals("Bearer fresh", request.header("Authorization"))
                            val body = when (operation) {
                                "upload" -> """{"id":"backup","path_lower":"/backup"}"""
                                "list" -> """{"files":[],"entries":[],"has_more":false}"""
                                else -> "archive"
                            }
                            response(request, 200, body)
                        }
                    }
                }
                val result = when (operation) {
                    "upload" -> manager.uploadBackup(provider, "backup", byteArrayOf(1))
                    "list" -> manager.listBackups(provider)
                    else -> manager.downloadBackup(provider, "backup")
                }
                assertTrue("$provider $operation returned $result", result is ProviderResult.Ok)
                assertEquals(1, refreshCalls)
                assertEquals(2, backupCalls)
                assertEquals("fresh", creds.get(access))
                assertEquals(if (provider == "DROPBOX") "rotated" else "original", creds.get(refresh))
            }
        }
    }

    @Test
    fun onlyTheAnswerToTheLastSignInIsAccepted() {
        for (provider in listOf("DRIVE", "DROPBOX")) {
            val manager = manager { error("No request expected") }
            val earlier = manager.startPkceAuthorization(provider, "client").getQueryParameter("state")
            val state = manager.startPkceAuthorization(provider, "client").getQueryParameter("state")
            assertFalse(manager.isAnswerToSignIn(null))
            assertFalse(manager.isAnswerToSignIn(earlier))
            assertTrue(manager.isAnswerToSignIn(state))
            assertFalse("an answer counts once", manager.isAnswerToSignIn(state))
        }
    }

    @Test
    fun rejectedRefreshReturnsPermissionErrorWithoutRetryingBackup() = runBlocking {
        creds.putAll("drive_client_id" to "client", "drive_access_token" to "expired", "drive_refresh_token" to "revoked")
        val paths = mutableListOf<String>()
        val manager = manager { request ->
            paths += request.url.encodedPath
            response(request, if (request.url.encodedPath == "/token") 400 else 401)
        }
        assertEquals(ProviderResult.Err(DomainError.PermissionDenied), manager.listBackups("DRIVE"))
        assertEquals(listOf("/drive/v3/files", "/token"), paths)
        assertEquals("revoked", creds.get("drive_refresh_token"))
    }

    @Test
    fun dropboxFollowsCursorAndReturnsFilesFromBothPages() = runBlocking {
        creds.put("dropbox_access_token", "access")
        val manager = manager { request ->
            when (request.url.encodedPath) {
                "/2/files/list_folder" -> response(request, 200, """
                    {"entries":[{".tag":"file","path_lower":"/first"},{".tag":"folder","path_lower":"/folder"}],
                    "has_more":true,"cursor":"next"}
                """.trimIndent())
                "/2/files/list_folder/continue" -> {
                    val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                    assertEquals("""{"cursor":"next"}""", body)
                    response(request, 200, """{"entries":[{".tag":"file","path_lower":"/second"}],"has_more":false}""")
                }
                else -> error("Unexpected request ${request.url.encodedPath}")
            }
        }
        val result = manager.listBackups("DROPBOX")
        assertTrue(result is ProviderResult.Ok)
        assertEquals(listOf("/first", "/second"), (result as ProviderResult.Ok).value.map { it.id })
    }

    @Test
    fun dropboxLaterPageFailureReturnsErrorInsteadOfPartialList() = runBlocking {
        creds.clearAll()
        creds.put("dropbox_access_token", "access")
        val failingPageTwo = manager { request ->
            when (request.url.encodedPath) {
                "/2/files/list_folder" -> response(request, 200, """
                    {"entries":[{".tag":"file","path_lower":"/first"}],"has_more":true,"cursor":"next"}
                """.trimIndent())
                "/2/files/list_folder/continue" -> response(request, 500, """{"error":"server_error"}""")
                else -> error("Unexpected request ${request.url.encodedPath}")
            }
        }
        val err = failingPageTwo.listBackups("DROPBOX")
        assertEquals(ProviderResult.Err(DomainError.ProviderError(500, "Fixture")), err)

        val emptyCursor = manager { request ->
            response(request, 200, """{"entries":[{".tag":"file","path_lower":"/first"}],"has_more":true,"cursor":""}""")
        }
        assertTrue(emptyCursor.listBackups("DROPBOX") is ProviderResult.Err)
    }

    @Test
    fun missingRefreshTokenAndJsonNullRefreshAreHandledSafely() = runBlocking {
        creds.clearAll()
        creds.putAll("drive_client_id" to "client", "drive_access_token" to "expired")
        var tokenCalled = false
        val noRefreshManager = manager { request ->
            if (request.url.encodedPath.endsWith("/token")) tokenCalled = true
            response(request, 401)
        }
        assertEquals(ProviderResult.Err(DomainError.PermissionDenied), noRefreshManager.listBackups("DRIVE"))
        assertEquals(false, tokenCalled)

        creds.clearAll()
        creds.putAll(
            SecureCredentialStore.KEY_DRIVE_CLIENT_ID to "client",
            SecureCredentialStore.KEY_OAUTH_PKCE_VERIFIER to "verifier",
            SecureCredentialStore.KEY_OAUTH_PKCE_PROVIDER to "DRIVE",
        )
        val exchangeManager = manager { request ->
            response(request, 200, """{"access_token":"fresh-access","refresh_token":null}""")
        }
        assertEquals(ProviderResult.Ok("DRIVE"), exchangeManager.exchangeAuthorizationCode("auth-code"))
        assertEquals("fresh-access", creds.get(SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN))
        assertNull(creds.get(SecureCredentialStore.KEY_DRIVE_REFRESH_TOKEN))
    }

    private fun manager(respond: (Request) -> Response): CloudBackupManager {
        val client = OkHttpClient.Builder().addInterceptor { respond(it.request()) }.build()
        return CloudBackupManager(creds, client) { true }
    }

    private fun response(request: Request, status: Int, body: String = ""): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status)
            .message("Fixture").body(body.toResponseBody()).build()
}
