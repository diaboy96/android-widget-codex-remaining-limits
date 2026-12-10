package app.codexusage.core

/**
 * Removes credential-like material from free-form text before it is logged or shown.
 * Covers bearer tokens, JWTs, OAuth fields and long opaque secrets.
 */
object Redaction {
    private val patterns = listOf(
        Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+") to "$1[REDACTED]",
        Regex("eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]*") to "[REDACTED_JWT]",
        Regex("(?i)(\"?(?:access_token|refresh_token|id_token|code_verifier|code_challenge|authorization_code|device_auth_id|user_code)\"?\\s*[:=]\\s*\"?)[^\"&,\\s}]+") to "$1[REDACTED]",
        Regex("\\b(?:rt|sk|sess)[-_][A-Za-z0-9_-]{12,}\\b") to "[REDACTED_SECRET]",
    )

    fun redact(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        var out: String = input
        for ((regex, replacement) in patterns) out = regex.replace(out, replacement)
        return out
    }
}
