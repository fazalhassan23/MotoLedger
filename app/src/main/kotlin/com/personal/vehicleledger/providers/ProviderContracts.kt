package com.personal.vehicleledger.providers

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.pvl.domain.DomainError
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

enum class ProviderCapability(val label: String) {
    READY("Ready"),
    NOT_CONFIGURED("Not configured"),
    OPT_IN_DISABLED("Disabled (opt-in required)"),
    OFFLINE("Offline"),
    UNSUPPORTED("Unsupported by provider"),
}

sealed interface ProviderResult<out T> {
    data class Ok<T>(val value: T) : ProviderResult<T>
    data class Err(val error: DomainError) : ProviderResult<Nothing>
}

data class CapabilityEntry(
    val feature: String,
    val provider: String,
    val status: ProviderCapability,
    val detail: String,
)

object ProviderHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun mapCapability(context: Context, optedIn: Boolean): ProviderCapability = when {
        !optedIn -> ProviderCapability.OPT_IN_DISABLED
        !isOnline(context) -> ProviderCapability.OFFLINE
        else -> ProviderCapability.READY
    }

    /** Executes an idempotent request with bounded exponential backoff + jitter and Retry-After respect. */
    suspend fun executeIdempotent(
        request: Request,
        httpClient: OkHttpClient = client,
        maxRetries: Int = 2,
    ): ProviderResult<String> {
        for (attempt in 0..maxRetries) {
            var retryWaitMs: Long? = null
            var terminal: ProviderResult<String>? = null
            try {
                httpClient.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        terminal = ProviderResult.Ok(resp.body?.string().orEmpty())
                    } else {
                        val code = resp.code
                        if (code == 401 || code == 403) {
                            terminal = ProviderResult.Err(DomainError.PermissionDenied)
                        } else if (code == 429 || code in 500..599) {
                            val retryAfter = resp.header("Retry-After")?.toLongOrNull()
                            if (attempt >= maxRetries) {
                                terminal = if (code == 429) ProviderResult.Err(DomainError.RateLimited(retryAfter))
                                else ProviderResult.Err(DomainError.ProviderError(code, resp.message))
                            } else {
                                retryWaitMs = (retryAfter?.times(1000L) ?: (500L shl attempt)) + Random.nextLong(50, 250)
                            }
                        } else {
                            terminal = ProviderResult.Err(DomainError.ProviderError(code, resp.message))
                        }
                    }
                }
            } catch (e: IOException) {
                if (attempt >= maxRetries) {
                    return ProviderResult.Err(DomainError.ProviderError(null, e.message ?: "Network error"))
                }
                retryWaitMs = (400L shl attempt) + Random.nextLong(50, 200)
            }
            if (terminal != null) return terminal!!
            if (retryWaitMs != null) delay(retryWaitMs!!.coerceAtMost(10_000L))
        }
        return ProviderResult.Err(DomainError.Internal("Unreachable retry loop"))
    }

    fun responseBodyOrError(resp: Response): ProviderResult<String> =
        if (resp.isSuccessful) ProviderResult.Ok(resp.body?.string().orEmpty())
        else if (resp.code == 401 || resp.code == 403) ProviderResult.Err(DomainError.PermissionDenied)
        else if (resp.code == 429) ProviderResult.Err(DomainError.RateLimited(resp.header("Retry-After")?.toLongOrNull()))
        else ProviderResult.Err(DomainError.ProviderError(resp.code, resp.message))
}
