package com.pvl.domain

sealed interface DomainError {
    data class Validation(val field: String, val code: String, val detail: String? = null) : DomainError
    data class Conflict(val existing: String, val candidate: String) : DomainError
    data object PermissionDenied : DomainError
    data class NotConfigured(val what: String) : DomainError
    data class UnsupportedCapability(val what: String) : DomainError
    data object Offline : DomainError
    data object Stale : DomainError
    data class RateLimited(val retryAfterSeconds: Long?) : DomainError
    data class ProviderError(val code: Int?, val message: String) : DomainError
    data class CorruptArchive(val reason: String) : DomainError
    data object InsufficientSpace : DomainError
    data object Cancelled : DomainError
    data class Internal(val message: String) : DomainError
}

sealed interface DomainResult<out T> {
    data class Ok<T>(val value: T) : DomainResult<T>
    data class Err(val error: DomainError) : DomainResult<Nothing>

    fun getOrNull(): T? = (this as? Ok)?.value
}

/** One plain sentence that can be shown to the person using the app. */
fun DomainError.describe(): String = when (this) {
    is DomainError.Validation -> detail ?: describeCode(field, code)
    is DomainError.Conflict -> "Conflict between $existing and $candidate"
    DomainError.PermissionDenied -> "Permission denied"
    is DomainError.NotConfigured -> "$what is not configured"
    is DomainError.UnsupportedCapability -> "$what is not supported by this provider"
    DomainError.Offline -> "No network connection"
    DomainError.Stale -> "Data is stale"
    is DomainError.RateLimited -> "Rate limited" + (retryAfterSeconds?.let { ", retry after ${it}s" } ?: "")
    is DomainError.ProviderError -> "Provider error${code?.let { " $it" } ?: ""}: $message"
    is DomainError.CorruptArchive -> "Archive rejected: $reason"
    DomainError.InsufficientSpace -> "Not enough free storage"
    DomainError.Cancelled -> "Cancelled"
    is DomainError.Internal -> message
}

private fun describeCode(field: String, code: String): String {
    val name = field.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().replaceFirstChar { it.uppercase() }
    return when (code) {
        "REQUIRED" -> "$name is required"
        "NEGATIVE" -> "$name cannot be negative"
        "MUST_BE_POSITIVE" -> "$name must be more than zero"
        "NOT_FOUND" -> "$name was not found"
        "UNKNOWN" -> "$name is not known"
        "OUT_OF_RANGE" -> "$name is out of range"
        "NEED_TWO_POINTS" -> "Choose a start and a destination"
        else -> "$name is not valid"
    }
}
