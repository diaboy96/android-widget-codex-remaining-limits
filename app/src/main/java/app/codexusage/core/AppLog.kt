package app.codexusage.core

import android.util.Log

/** Logging wrapper that always redacts messages. No network bodies are ever passed here. */
object AppLog {
    private const val TAG = "CodexUsage"

    fun d(message: String) {
        bestEffort { Log.d(TAG, Redaction.redact(message)) }
    }

    fun w(message: String, error: Throwable? = null) {
        val suffix = error?.let { " (${it.javaClass.simpleName}: ${Redaction.redact(it.message)})" }.orEmpty()
        bestEffort { Log.w(TAG, Redaction.redact(message) + suffix) }
    }
}
