package app.codexusage.codex

import app.codexusage.usage.Credits
import app.codexusage.usage.LimitGroup
import app.codexusage.usage.UsageParseException
import app.codexusage.usage.UsageSnapshot
import app.codexusage.usage.UsageWindow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Maps the App Server's `account/rateLimits/read` result to the app's [UsageSnapshot].
 * Tolerates missing, null and unknown fields; windows are classified later by duration only.
 */
object RateLimitsMapper {
    const val MAIN_LIMIT_ID = "codex"

    fun map(result: JsonElement, fetchedAtEpochMs: Long): UsageSnapshot {
        val root = result as? JsonObject ?: throw UsageParseException("rateLimits result is not an object")
        val byId = (root["rateLimitsByLimitId"] as? JsonObject).orEmpty()
            .mapNotNull { (id, v) -> (v as? JsonObject)?.let { id to it } }
        val mainObj = byId.firstOrNull { it.first == MAIN_LIMIT_ID }?.second ?: (root["rateLimits"] as? JsonObject)
        if (mainObj == null && byId.isEmpty()) throw UsageParseException("No rate limits in response")
        val main = mainObj?.let { group(MAIN_LIMIT_ID, it) }
        val additional = byId.filter { it.second !== mainObj && it.first != MAIN_LIMIT_ID }.map { (id, o) -> group(id, o) }
        val credits = (mainObj?.get("credits") as? JsonObject)?.let {
            Credits(it.bool("hasCredits"), it.bool("unlimited"), it.str("balance"))
        }
        val resetCredits = (root["rateLimitResetCredits"] as? JsonObject)?.num("availableCount")?.toInt()
        return UsageSnapshot(
            fetchedAtEpochMs = fetchedAtEpochMs,
            planType = mainObj?.str("planType") ?: byId.firstNotNullOfOrNull { it.second.str("planType") },
            main = main,
            additional = additional,
            credits = credits,
            limitReachedType = mainObj?.str("rateLimitReachedType"),
            resetCreditsAvailable = resetCredits?.takeIf { it >= 0 },
        )
    }

    private fun group(id: String, o: JsonObject): LimitGroup {
        val windows = listOf("primary", "secondary").mapNotNull { key ->
            (o[key] as? JsonObject)?.let { w ->
                UsageWindow(
                    source = key,
                    usedPercent = w.num("usedPercent")?.coerceIn(0.0, 100.0),
                    windowSeconds = w.num("windowDurationMins")?.toLong()?.takeIf { it > 0 }?.times(60),
                    resetAtEpochSec = w.num("resetsAt")?.toLong()?.takeIf { it > 0 }
                        ?.let { if (it > 100_000_000_000L) it / 1000 else it },
                )
            }
        }
        return LimitGroup(id = id, name = o.str("limitName"), reported = true, windows = windows)
    }

    private fun JsonObject?.orEmpty(): Map<String, JsonElement> = this ?: emptyMap()
    private fun JsonObject.prim(k: String) = this[k] as? JsonPrimitive
    private fun JsonObject.str(k: String) = prim(k)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.bool(k: String) = prim(k)?.booleanOrNull
    private fun JsonObject.num(k: String) = prim(k)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
}
