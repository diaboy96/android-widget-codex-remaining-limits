package app.codexusage.usage

import java.util.Locale

/** Human-readable plan names for the plan identifiers known from the Codex backend schema. */
object PlanNames {
    private val known = mapOf(
        "free" to "ChatGPT Free",
        "go" to "ChatGPT Go",
        "plus" to "ChatGPT Plus",
        "pro" to "ChatGPT Pro",
        "prolite" to "ChatGPT Pro Lite",
        "promax" to "ChatGPT Pro Max",
        "team" to "ChatGPT Team",
        "business" to "ChatGPT Business",
        "self_serve_business_prolite" to "ChatGPT Business",
        "self_serve_business_usage_based" to "ChatGPT Business",
        "enterprise" to "ChatGPT Enterprise",
        "ent26" to "ChatGPT Enterprise",
        "enterprise_cbp_automation" to "ChatGPT Enterprise",
        "enterprise_cbp_usage_based" to "ChatGPT Enterprise",
        "edu" to "ChatGPT Edu",
        "education" to "ChatGPT Edu",
        "edu_plus" to "ChatGPT Edu Plus",
        "edu_pro" to "ChatGPT Edu Pro",
        "k12" to "ChatGPT for Teachers",
        "free_workspace" to "ChatGPT Free Workspace",
    )

    /** Returns a display name, or null for missing/`unknown` plans (the UI shows "Unknown plan"). */
    fun displayName(raw: String?): String? {
        val key = raw?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() && it != "unknown" && it != "guest" } ?: return null
        return known[key] ?: key.split('_', '-').joinToString(" ") { part ->
            part.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }
}
