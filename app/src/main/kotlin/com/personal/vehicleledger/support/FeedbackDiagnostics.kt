package com.personal.vehicleledger.support

import android.content.Context
import android.os.Build
import com.personal.vehicleledger.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.net.URLEncoder
import java.time.Instant

enum class FeedbackKind(val label: String, val githubLabel: String) {
    BUG("Bug Report", "bug"),
    FEATURE("Feature Request", "enhancement"),
    QUESTION("Question / Feedback", "question"),
}

/**
 * Offline, user-initiated crash catcher.
 * Writes only the latest uncaught exception stacktrace + non-PII device metadata to internal storage.
 * Never transmits anything automatically.
 */
class CrashReportStore(private val context: Context) {
    private val crashFile: File get() = File(context.filesDir, "last_crash.txt")

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { writeCrash(thread.name, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    internal fun writeCrash(threadName: String, throwable: Throwable) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val text = buildString {
            appendLine("Timestamp: ${Instant.now()}")
            appendLine("App: MotoLedger v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Thread: $threadName")
            appendLine()
            append(sw.toString().take(4000))
        }
        crashFile.writeText(text, Charsets.UTF_8)
    }

    fun readLastCrash(): String? =
        if (crashFile.exists()) runCatching { crashFile.readText(Charsets.UTF_8).takeIf { it.isNotBlank() } }.getOrNull() else null

    fun clearLastCrash() {
        runCatching { if (crashFile.exists()) crashFile.delete() }
    }
}

object FeedbackDiagnostics {
    const val REPO_ISSUES_NEW_URL = "https://github.com/fazalhassan23/MotoLedger/issues/new"

    /** Builds a strictly non-PII diagnostic summary (no vehicles, VINs, amounts, or coordinates). */
    fun buildDiagnosticBlock(
        localeTag: String,
        themeMode: String,
        capabilitySummary: List<String>,
        crashLog: String? = null,
    ): String = buildString {
        appendLine("### Diagnostics (Non-PII)")
        appendLine("- App: MotoLedger v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("- Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("- Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("- Locale: $localeTag | Theme: $themeMode")
        if (capabilitySummary.isNotEmpty()) {
            appendLine("- Providers: ${capabilitySummary.joinToString(", ")}")
        }
        if (!crashLog.isNullOrBlank()) {
            appendLine()
            appendLine("### Last Crash Log")
            appendLine("```")
            appendLine(crashLog.trim().take(2500))
            appendLine("```")
        }
    }.trim()

    fun buildPlainReport(
        kind: FeedbackKind,
        summary: String,
        details: String,
        diagnostics: String?,
    ): String = buildString {
        appendLine("[${kind.label}] ${summary.trim().ifEmpty { "MotoLedger Feedback" }}")
        appendLine()
        appendLine(details.trim().ifEmpty { "(No description provided)" })
        if (!diagnostics.isNullOrBlank()) {
            appendLine()
            appendLine(diagnostics)
        }
    }.trim()

    fun buildGitHubIssueUrl(
        kind: FeedbackKind,
        summary: String,
        details: String,
        diagnostics: String?,
    ): String {
        val title = "[${kind.label}] ${summary.trim().ifEmpty { "MotoLedger Feedback" }}"
        val body = buildString {
            appendLine(details.trim().ifEmpty { "Please describe the issue or suggestion here." })
            if (!diagnostics.isNullOrBlank()) {
                appendLine()
                appendLine(diagnostics)
            }
        }.trim().take(3500)
        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
        return "$REPO_ISSUES_NEW_URL?title=${enc(title)}&body=${enc(body)}&labels=${enc(kind.githubLabel)}"
    }
}
