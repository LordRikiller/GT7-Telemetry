package com.gt7telemetry.setup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Reading GT7's Car Settings screen from photos or screenshots.
 *
 * GT7 never broadcasts the settings sheet, so this is how the app learns the
 * EXACT current values: the driver photographs the settings pages (or sends
 * PS5 screenshots to the phone), one vision request reads every value, and
 * the values land on the car's setup sheet for the driver to check and save.
 */
object SetupScan {

    @Serializable
    data class Reading(val setting: String, val axle: String = "NONE", val value: Double)

    @Serializable
    data class Unreadable(val setting: String, val axle: String = "NONE", val reason: String = "")

    @Serializable
    data class Result(
        val readings: List<Reading> = emptyList(),
        val unreadable: List<Unreadable> = emptyList(),
        /** True when the photos don't look like GT7's settings screen at all. */
        val notSettingsScreen: Boolean = false,
    )

    /** What the scan changed, for the review banner. */
    data class Applied(
        val sheet: SetupSheet,
        val changed: Set<Pair<Gt7Setting, Axle>>,
        val unreadable: List<Pair<Gt7Setting, Axle>>,
        val unreadableNotes: List<String>,
        val notSettingsScreen: Boolean,
    )

    val SYSTEM: String = """
        You read photos and screenshots of Gran Turismo 7's "Car Settings" screen (the tuning
        sheet) and transcribe every setting value you can see, exactly as displayed.

        Rules:
        - Use the setting ids from the glossary. Settings shown in two columns are front (left
          column) and rear (right column): report each with axle FRONT or REAR. Single-value
          settings use axle NONE.
        - Copy the number as shown. "Negative Camber Angle" is shown as a positive number: report
          it positive. For "Toe Angle", report toe-out as negative and toe-in as positive (GT7
          shows the direction with an icon next to the value).
        - "Front/Rear Torque Distribution" is shown like 30:70 — report the FRONT number (30).
        - Gears: "1st", "2nd" … map to GEAR_1, GEAR_2 …; "Final Gear" is FINAL_GEAR.
        - Only report values you can actually read. If a setting is visible but blurred, cut off
          or hidden by glare, put it in "unreadable" with a short reason. Never guess.
        - The same page photographed twice: report it once.
        - If the photos are not GT7's settings screen, return no readings and set
          notSettingsScreen to true.
    """.trimIndent() + "\n\nGlossary:\n" + Gt7Setting.glossary()

    const val USER = "Read every GT7 setting value in these photos."

    fun schema(strict: Boolean): JsonObject {
        val ids = Gt7Setting.entries.map { it.name }
        fun obj(required: List<String>, props: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject {
            put("type", "object")
            putJsonObject("properties", props)
            putJsonArray("required") { required.forEach { add(it) } }
            if (strict) put("additionalProperties", false)
        }
        fun enumStr(values: List<String>) = buildJsonObject {
            put("type", "string"); putJsonArray("enum") { values.forEach { add(it) } }
        }
        val axles = listOf("FRONT", "REAR", "NONE")
        return obj(listOf("readings", "unreadable", "notSettingsScreen")) {
            put("readings", buildJsonObject {
                put("type", "array")
                put("items", obj(listOf("setting", "axle", "value")) {
                    put("setting", enumStr(ids)); put("axle", enumStr(axles))
                    put("value", buildJsonObject { put("type", "number") })
                })
            })
            put("unreadable", buildJsonObject {
                put("type", "array")
                put("items", obj(listOf("setting", "axle", "reason")) {
                    put("setting", enumStr(ids)); put("axle", enumStr(axles))
                    put("reason", buildJsonObject { put("type", "string") })
                })
            })
            put("notSettingsScreen", buildJsonObject { put("type", "boolean") })
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): Result =
        json.decodeFromString(Result.serializer(),
            text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())

    /** Merge readings into [sheet]: snap to GT7's steps, unlock the parts they prove are fitted. */
    fun apply(sheet: SetupSheet, result: Result): Applied {
        var s = sheet
        val changed = LinkedHashSet<Pair<Gt7Setting, Axle>>()
        for (r in result.readings) {
            val setting = Gt7Setting.byId(r.setting) ?: continue
            val axle = axleFor(setting, r.axle)
            val v = setting.normalise(r.value)
            s = s.withValue(setting, axle, v)
            changed += setting to axle
        }
        val unreadable = result.unreadable.mapNotNull { u ->
            val setting = Gt7Setting.byId(u.setting) ?: return@mapNotNull null
            (setting to axleFor(setting, u.axle)).takeIf { it !in changed }
        }
        val notes = result.unreadable.mapNotNull { u ->
            val setting = Gt7Setting.byId(u.setting) ?: return@mapNotNull null
            val axle = axleFor(setting, u.axle)
            if (setting to axle in changed) null
            else setting.label(axle) + (if (u.reason.isNotBlank()) " — ${u.reason}" else "")
        }
        return Applied(s, changed, unreadable, notes, result.notSettingsScreen && changed.isEmpty())
    }

    private fun axleFor(s: Gt7Setting, a: String): Axle {
        val axle = runCatching { Axle.valueOf(a.uppercase()) }.getOrDefault(Axle.NONE)
        return when {
            !s.perAxle -> Axle.NONE
            axle == Axle.NONE -> Axle.FRONT
            else -> axle
        }
    }
}
