package app.codexusage.usage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

class UsageParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Forward-compatible parser for `GET /backend-api/wham/usage`.
 *
 * Tolerates unknown, missing, null and reordered fields, numbers encoded as strings, and any number
 * of additional limit buckets or extra `*_window` objects. Fails only if the payload is not a JSON
 * object or contains no recognizable usage information at all.
 */
object UsageParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    fun parse(body: String, fetchedAtEpochMs: Long): UsageSnapshot {
        val element = try {
            json.parseToJsonElement(body)
        } catch (e: Exception) {
            throw UsageParseException("Body is not JSON", e)
        }
        val root = element as? JsonObject ?: throw UsageParseException("Body is not a JSON object")

        val fetchedSec = fetchedAtEpochMs / 1000
        val main = root.obj("rate_limit")?.let { group("codex", null, it, fetchedSec) }
            ?: if (root.containsKey("rate_limit")) LimitGroup("codex", null, reported = false) else null
        val additional = (root["additional_rate_limits"] as? JsonArray).orEmpty().mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val id = o.str("metered_feature") ?: o.str("limit_name") ?: return@mapNotNull null
            val rl = o.obj("rate_limit")
            if (rl != null) group(id, o.str("limit_name"), rl, fetchedSec)
            else LimitGroup(id, o.str("limit_name"), reported = false)
        }
        val credits = root.obj("credits")?.let {
            Credits(it.bool("has_credits"), it.bool("unlimited"), it.str("balance") ?: it.num("balance")?.toString())
        }
        val spend = root.obj("spend_control")?.let { sc ->
            val individual = sc.obj("individual_limit")
            SpendControl(
                reached = sc.bool("reached"),
                remainingPercent = individual?.num("remaining_percent")?.takeIf { it in 0.0..100.0 },
                resetAtEpochSec = individual?.let { resetAt(it, fetchedSec) },
                unit = individual?.str("unit"),
            )
        }
        val snapshot = UsageSnapshot(
            fetchedAtEpochMs = fetchedAtEpochMs,
            planType = root.str("plan_type"),
            main = main,
            additional = additional,
            credits = credits,
            spendControl = spend,
            limitReachedType = root.obj("rate_limit_reached_type")?.str("type"),
            resetCreditsAvailable = root.obj("rate_limit_reset_credits")?.num("available_count")?.toInt()?.takeIf { it >= 0 },
        )
        if (snapshot.main == null && snapshot.additional.isEmpty() && snapshot.planType == null && snapshot.credits == null) {
            throw UsageParseException("No usage information in response")
        }
        return snapshot
    }

    private fun group(id: String, name: String?, rl: JsonObject, fetchedSec: Long): LimitGroup {
        // Known keys first, then any other "*_window" object the backend may add later.
        val keys = listOf("primary_window", "secondary_window") +
            rl.keys.filter { it.endsWith("_window") && it != "primary_window" && it != "secondary_window" }.sorted()
        val windows = keys.mapNotNull { key -> rl.obj(key)?.let { window(key, it, fetchedSec) } }
        return LimitGroup(id, name, reported = true, allowed = rl.bool("allowed"), limitReached = rl.bool("limit_reached"), windows = windows)
    }

    private fun window(source: String, o: JsonObject, fetchedSec: Long): UsageWindow = UsageWindow(
        source = source,
        usedPercent = o.num("used_percent")?.takeIf { !it.isNaN() && !it.isInfinite() }?.coerceIn(0.0, 100.0)
            ?: o.num("remaining_percent")?.takeIf { it in 0.0..100.0 }?.let { 100.0 - it },
        windowSeconds = o.num("limit_window_seconds")?.toLong()?.takeIf { it > 0 }
            ?: o.num("window_minutes")?.toLong()?.takeIf { it > 0 }?.times(60),
        resetAtEpochSec = resetAt(o, fetchedSec),
    )

    private fun resetAt(o: JsonObject, fetchedSec: Long): Long? {
        o.num("reset_at")?.toLong()?.takeIf { it > 0 }?.let { value ->
            // Accept milliseconds defensively; real responses use seconds.
            return if (value > 100_000_000_000L) value / 1000 else value
        }
        return o.num("reset_after_seconds")?.toLong()?.takeIf { it >= 0 }?.let { fetchedSec + it }
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.prim(key: String): JsonPrimitive? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }

    private fun JsonObject.str(key: String): String? = prim(key)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.bool(key: String): Boolean? = prim(key)?.booleanOrNull

    private fun JsonObject.num(key: String): Double? = prim(key)?.let { p ->
        p.doubleOrNull ?: p.longOrNull?.toDouble() ?: p.contentOrNull?.trim()?.toDoubleOrNull()
    }

    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}
