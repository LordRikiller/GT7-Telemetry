package com.gt7telemetry.engineer

import com.gt7telemetry.car.MeasuredSetup
import com.gt7telemetry.setup.Axle
import com.gt7telemetry.setup.Gt7Setting
import com.gt7telemetry.setup.SetupSheet
import com.gt7telemetry.setup.clampFor
import com.gt7telemetry.setup.isAdjustable
import com.gt7telemetry.setup.valueOf
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs

/**
 * The race engineer's answer as data, not prose. The model is held to this
 * shape by the provider's structured-output mode, so the app renders real
 * cards ("Body Height Adjustment · Front  100 → 90 mm") instead of a wall
 * of raw markdown, and every setting is one of [Gt7Setting]'s ids.
 */
@Serializable
data class EngineerReport(
    /** One or two sentences: the car's main problem in this session. */
    val summary: String = "",
    /** Changes to settings whose current value is known. Priority 1 first. */
    val changes: List<SetupChange> = emptyList(),
    /** Settings worth adjusting whose current value the app doesn't know. */
    val checks: List<SetupCheck> = emptyList(),
    val driving: List<DrivingNote> = emptyList(),
    /** Settings reviewed and deliberately left as they are (older reports). */
    val kept: List<KeptSetting> = emptyList(),
    /** One verdict per setting group — required by the schema, so nothing is skipped. */
    val review: Map<String, ReviewItem> = emptyMap(),
    /** Compound advice in plain words ("" = keep the current tyres). */
    val tyres: String = "",
    /** Short notes on the data's limits (e.g. "only 2 clean laps"). */
    val caveats: List<String> = emptyList(),
)

@Serializable
data class SetupChange(
    val priority: Int = 99,
    val setting: String,
    val axle: String = "NONE",
    val current: Double,
    val recommended: Double,
    /** What the telemetry shows, with numbers and where on the lap. */
    val why: String = "",
    /** What the driver should feel after the change. */
    val effect: String = "",
) {
    val gt7: Gt7Setting? get() = Gt7Setting.byId(setting)
    val axleEnum: Axle get() = runCatching { Axle.valueOf(axle.uppercase()) }.getOrDefault(Axle.NONE)
}

@Serializable
data class SetupCheck(
    val setting: String,
    val axle: String = "NONE",
    /** RAISE, LOWER or VERIFY. */
    val direction: String = "VERIFY",
    /** Concrete target, e.g. "about 2 steps softer than now" or "95 mm if it's higher than that". */
    val target: String = "",
    val why: String = "",
) {
    val gt7: Gt7Setting? get() = Gt7Setting.byId(setting)
    val axleEnum: Axle get() = runCatching { Axle.valueOf(axle.uppercase()) }.getOrDefault(Axle.NONE)
}

@Serializable
data class ReviewItem(
    /** CHANGE, KEEP, CHECK or NOT_ADJUSTABLE. */
    val verdict: String = "KEEP",
    val note: String = "",
)

/** The setting groups every report must give a verdict on, in GT7's order. */
enum class ReviewGroup(val key: String, val title: String, val settings: List<Gt7Setting>) {
    BODY_HEIGHT("bodyHeight", "Body Height Adjustment", listOf(Gt7Setting.BODY_HEIGHT)),
    ANTI_ROLL_BAR("antiRollBar", "Anti-Roll Bar", listOf(Gt7Setting.ANTI_ROLL_BAR)),
    DAMPING("damping", "Damping Ratio", listOf(Gt7Setting.DAMPING_COMPRESSION, Gt7Setting.DAMPING_EXPANSION)),
    NATURAL_FREQUENCY("naturalFrequency", "Natural Frequency", listOf(Gt7Setting.NATURAL_FREQUENCY)),
    CAMBER("camber", "Negative Camber Angle", listOf(Gt7Setting.NEGATIVE_CAMBER)),
    TOE("toe", "Toe Angle", listOf(Gt7Setting.TOE_ANGLE)),
    LSD("lsd", "Differential (LSD)", listOf(Gt7Setting.LSD_INITIAL, Gt7Setting.LSD_ACCEL, Gt7Setting.LSD_BRAKING)),
    DOWNFORCE("downforce", "Downforce", listOf(Gt7Setting.DOWNFORCE)),
    GEARING("gearing", "Gearing", listOf(Gt7Setting.TOP_SPEED, Gt7Setting.FINAL_GEAR, Gt7Setting.GEAR_1)),
    BRAKE_BALANCE("brakeBalance", "Brake Balance", listOf(Gt7Setting.BRAKE_BALANCE)),
}

@Serializable
data class KeptSetting(
    val setting: String,
    val axle: String = "NONE",
    val reason: String = "",
) {
    val gt7: Gt7Setting? get() = Gt7Setting.byId(setting)
    val axleEnum: Axle get() = runCatching { Axle.valueOf(axle.uppercase()) }.getOrDefault(Axle.NONE)
}

@Serializable
data class DrivingNote(
    /** Located by corner number and distance, e.g. "C4 · 1.85 km — slow right". */
    val where: String = "",
    val issue: String = "",
    val fix: String = "",
)

/** A report as stored and shown: the model's answer plus what it was about. */
@Serializable
data class SavedReport(
    val report: EngineerReport,
    val carOrdinal: Int,
    val carName: String,
    val trackName: String? = null,
    val sessionLabel: String = "",
    /** What the driver said about the feel when they pressed Analyse. */
    val driverFeel: String = "",
    val model: String = "",
    val createdAtMs: Long = 0,
    /** Indexes into report.changes the driver has applied to the setup sheet. */
    val applied: Set<Int> = emptySet(),
)

object ReportSchema {

    /**
     * JSON Schema for the report. [strict] adds the `additionalProperties:
     * false` that Anthropic's structured outputs require; Gemini's schema
     * dialect rejects that keyword, so it is omitted there.
     */
    fun schema(strict: Boolean): JsonObject {
        val settingIds = Gt7Setting.entries.map { it.name }
        fun obj(required: List<String>, props: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject {
            put("type", "object")
            putJsonObject("properties", props)
            putJsonArray("required") { required.forEach { add(it) } }
            if (strict) put("additionalProperties", false)
        }
        fun str(desc: String) = buildJsonObject { put("type", "string"); put("description", desc) }
        fun enumStr(values: List<String>, desc: String) = buildJsonObject {
            put("type", "string"); put("description", desc)
            putJsonArray("enum") { values.forEach { add(it) } }
        }
        fun num(desc: String) = buildJsonObject { put("type", "number"); put("description", desc) }
        fun arr(items: JsonObject) = buildJsonObject { put("type", "array"); put("items", items) }

        val change = obj(listOf("priority", "setting", "axle", "current", "recommended", "why", "effect")) {
            put("priority", buildJsonObject { put("type", "integer"); put("description", "1 = do this first") })
            put("setting", enumStr(settingIds, "Setting id from the glossary"))
            put("axle", enumStr(listOf("FRONT", "REAR", "NONE"), "FRONT/REAR for per-axle settings, NONE otherwise"))
            put("current", num("The current value exactly as given in the briefing"))
            put("recommended", num("One exact value in GT7's units and step — never a range"))
            put("why", str("The evidence in the data: numbers and where on the lap (corner number and km)"))
            put("effect", str("What the driver should feel after the change"))
        }
        val check = obj(listOf("setting", "axle", "direction", "target", "why")) {
            put("setting", enumStr(settingIds, "Setting id from the glossary"))
            put("axle", enumStr(listOf("FRONT", "REAR", "NONE"), "FRONT/REAR for per-axle settings, NONE otherwise"))
            put("direction", enumStr(listOf("RAISE", "LOWER", "VERIFY"), "Which way to move it"))
            put("target", str("A concrete target or step count, e.g. '2 steps stiffer' or '95 mm if it is higher than that'"))
            put("why", str("The evidence in the data"))
        }
        val note = obj(listOf("where", "issue", "fix")) {
            put("where", str("Corner id and distance from the briefing, e.g. 'C4 · 1.85 km — slow right'"))
            put("issue", str("What the data shows the driver doing"))
            put("fix", str("What to do differently"))
        }
        val kept = obj(listOf("setting", "axle", "reason")) {
            put("setting", enumStr(settingIds, "Setting id from the glossary"))
            put("axle", enumStr(listOf("FRONT", "REAR", "NONE"), "FRONT/REAR for per-axle settings, NONE otherwise"))
            put("reason", str("Why it is right as it is, citing the data"))
        }
        val item = obj(listOf("verdict", "note")) {
            put("verdict", enumStr(listOf("CHANGE", "KEEP", "CHECK", "NOT_ADJUSTABLE"),
                "CHANGE = in changes; KEEP = right as it is; CHECK = in checks; NOT_ADJUSTABLE = car can't change it"))
            put("note", str("One sentence with the evidence from the data"))
        }
        val review = obj(ReviewGroup.entries.map { it.key }) {
            ReviewGroup.entries.forEach { put(it.key, item) }
        }
        return obj(listOf("summary", "review", "changes", "checks", "tyres", "driving", "caveats")) {
            put("review", review)
            put("tyres", str("Tyre compound advice using GT7's compound names (e.g. 'Racing: Medium'), with the evidence; empty string if the current tyres are right"))
            put("summary", str("One or two plain sentences: the main problem this session"))
            put("changes", arr(change))
            put("checks", arr(check))
            put("driving", arr(note))
            put("caveats", arr(str("A limit of the data worth knowing")))
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Parse the model's JSON, tolerating a stray code fence around it. */
    fun parse(text: String): EngineerReport {
        val body = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        return json.decodeFromString(EngineerReport.serializer(), body)
    }
}

/**
 * Make the model's answer safe to act on. Never trust its numbers blindly:
 *
 *  - unknown setting ids are dropped, axles are forced to match the setting;
 *  - recommended values are snapped to GT7's step and clamped to its range;
 *  - "current" is replaced by the value the APP knows (setup sheet first,
 *    then what telemetry broadcasts) — if the app doesn't know it, the
 *    change is demoted to a check, because "100 → 90 mm" from a guessed 100
 *    is exactly the kind of advice that sends a driver the wrong way;
 *  - no-op changes are removed and the rest are ordered by priority.
 */
fun EngineerReport.sanitised(sheet: SetupSheet?, measured: MeasuredSetup?): EngineerReport {
    val keptChanges = ArrayList<SetupChange>()
    val demoted = ArrayList<SetupCheck>()
    for (c in changes) {
        val s = c.gt7 ?: continue
        val axle = fixAxle(s, c.axleEnum)
        // Never advise a setting the car doesn't have (part not fitted, undriven LSD axle).
        if (sheet != null && !sheet.isAdjustable(s, axle)) continue
        // Clamp to this car's own range when a scan saw it, else GT7's widest limits.
        val recommended = sheet?.clampFor(s, axle, c.recommended) ?: s.normalise(c.recommended)
        val known = knownCurrent(s, axle, sheet, measured)
        if (known == null) {
            demoted += SetupCheck(
                setting = s.name, axle = axle.name,
                direction = if (c.recommended > c.current) "RAISE" else "LOWER",
                target = "${s.formatWithUnit(recommended)} — check your current value first",
                why = c.why,
            )
            continue
        }
        if (abs(recommended - known) < 1e-9) continue
        keptChanges += c.copy(setting = s.name, axle = axle.name, current = known, recommended = recommended)
    }
    val keptChecks = checks.mapNotNull { k ->
        val s = k.gt7 ?: return@mapNotNull null
        if (sheet != null && !sheet.isAdjustable(s, fixAxle(s, k.axleEnum))) return@mapNotNull null
        k.copy(setting = s.name, axle = fixAxle(s, k.axleEnum).name,
            direction = k.direction.uppercase().takeIf { it in setOf("RAISE", "LOWER", "VERIFY") } ?: "VERIFY")
    }
    val keptReviewed = kept.mapNotNull { k ->
        val s = k.gt7 ?: return@mapNotNull null
        val ax = fixAxle(s, k.axleEnum)
        if (sheet != null && !sheet.isAdjustable(s, ax)) return@mapNotNull null
        k.copy(setting = s.name, axle = ax.name)
    }
    // A group this car can't adjust is NOT_ADJUSTABLE whatever the model said.
    val fixedReview = ReviewGroup.entries.associate { g ->
        val given = review[g.key] ?: ReviewItem(verdict = "KEEP", note = "")
        val adjustable = sheet == null || g.settings.any { s -> s.axles.any { sheet.isAdjustable(s, it) } }
        g.key to if (!adjustable) given.copy(verdict = "NOT_ADJUSTABLE") else given
    }
    return copy(
        kept = keptReviewed,
        review = fixedReview,
        changes = keptChanges.sortedBy { it.priority }.mapIndexed { i, c -> c.copy(priority = i + 1) },
        checks = keptChecks + demoted,
    )
}

private fun fixAxle(s: Gt7Setting, a: Axle): Axle = when {
    !s.perAxle -> Axle.NONE
    a == Axle.NONE -> Axle.FRONT
    else -> a
}

/** The current value of a setting as far as the app knows it: sheet, then broadcast telemetry. */
fun knownCurrent(s: Gt7Setting, axle: Axle, sheet: SetupSheet?, measured: MeasuredSetup?): Double? {
    sheet?.valueOf(s, axle)?.let { return it }
    if (measured == null) return null
    s.gearIndex?.let { g -> return measured.gearRatios.getOrNull(g)?.takeIf { it > 0.05 }?.let { s.normalise(it) } }
    return null
}
