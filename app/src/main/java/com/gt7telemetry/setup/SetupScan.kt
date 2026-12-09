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
    data class Reading(
        val setting: String,
        val axle: String = "NONE",
        val value: Double,
        /** The setting's name exactly as printed beside the value — proof it was on screen. */
        val label: String = "",
    )

    /** Shown on the screen but greyed out / fixed — this car can't change it. */
    @Serializable
    data class Locked(val setting: String, val axle: String = "NONE", val label: String = "")

    /** A setting's min/max on this car, only when the photo shows them. */
    @Serializable
    data class RangeSeen(val setting: String, val axle: String = "NONE", val min: Double, val max: Double)

    @Serializable
    data class Unreadable(val setting: String, val axle: String = "NONE", val reason: String = "")

    @Serializable
    data class Result(
        val readings: List<Reading> = emptyList(),
        val unreadable: List<Unreadable> = emptyList(),
        val locked: List<Locked> = emptyList(),
        val ranges: List<RangeSeen> = emptyList(),
        /** Tyre compounds from the Tyres section; "" when not in the photos. */
        val tyresFront: String = "",
        val tyresRear: String = "",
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
        val tyresRead: Int = 0,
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
        - For every reading, "label" is the setting's name exactly as printed next to the value on
          screen. A value without its label in the photo is not a reading.
        - Only report values you can actually read. If a setting is visible but blurred, cut off
          or hidden by glare, put it in "unreadable" with a short reason. Never guess, and never
          fill in a setting from a page that isn't in the photos.
        - A setting that is shown but greyed out, disabled or fixed (this car can't adjust it — e.g.
          Downforce on a road car without aero parts, or the LSD column of the undriven axle on a
          two-wheel-drive car) goes in "locked", never in "readings".
        - If a photo shows a setting's minimum and maximum (e.g. an open slider), add them to
          "ranges". Otherwise leave "ranges" empty — never estimate a range.
        - "Top Speed (Automatically Adjusts Gear Ratio)", the gear ratios and "Final Gear" come
          only from the Transmission page. Never take them from the car's spec figures, a
          performance read-out or a power/torque graph.
        - The Tyres section (top of the screen) shows the compound fitted front and rear, e.g.
          "Racing: Medium". Report each as one of: ${SetupSheet.TyreCompound.entries.joinToString(", ") { "${it.name} (${it.label})" }}.
          Leave tyresFront / tyresRear as "" if that section isn't in the photos.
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
        val tyreIds = listOf("") + SetupSheet.TyreCompound.entries.map { it.name }
        return obj(listOf("readings", "unreadable", "locked", "ranges", "tyresFront", "tyresRear", "notSettingsScreen")) {
            put("tyresFront", enumStr(tyreIds))
            put("tyresRear", enumStr(tyreIds))
            put("locked", buildJsonObject {
                put("type", "array")
                put("items", obj(listOf("setting", "axle", "label")) {
                    put("setting", enumStr(ids)); put("axle", enumStr(axles))
                    put("label", buildJsonObject { put("type", "string") })
                })
            })
            put("ranges", buildJsonObject {
                put("type", "array")
                put("items", obj(listOf("setting", "axle", "min", "max")) {
                    put("setting", enumStr(ids)); put("axle", enumStr(axles))
                    put("min", buildJsonObject { put("type", "number") })
                    put("max", buildJsonObject { put("type", "number") })
                })
            })
            put("readings", buildJsonObject {
                put("type", "array")
                put("items", obj(listOf("setting", "axle", "value", "label")) {
                    put("setting", enumStr(ids)); put("axle", enumStr(axles))
                    put("value", buildJsonObject { put("type", "number") })
                    put("label", buildJsonObject { put("type", "string") })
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

    /**
     * Merge readings into [sheet]: snap to GT7's steps, unlock the parts they
     * prove are fitted — and refuse readings that can't be real: a label that
     * doesn't name the setting (the model filled it in from elsewhere), an LSD
     * value for an axle this car doesn't drive, or a torque split on a car
     * that isn't AWD.
     */
    fun apply(sheet: SetupSheet, result: Result): Applied {
        var s = sheet
        val drivetrain = sheet.parts.drivetrain
        val changed = LinkedHashSet<Pair<Gt7Setting, Axle>>()
        val ignored = ArrayList<String>()
        for (r in result.readings) {
            val setting = Gt7Setting.byId(r.setting) ?: continue
            val axle = axleFor(setting, r.axle)
            val v = setting.normalise(r.value)
            when {
                !labelMatches(setting, r.label) ->
                    ignored += "${setting.label(axle)} — ignored, its label wasn't in the photos" +
                        (if (r.label.isNotBlank()) " (read \"${r.label}\")" else "")
                setting.section == Gt7Section.DIFFERENTIAL && setting != Gt7Setting.TORQUE_DISTRIBUTION &&
                    !drivetrain.drives(axle) ->
                    ignored += "${setting.label(axle)} — ignored, a ${drivetrain.label.lowercase()} car has no ${axle.label.lowercase()} LSD"
                setting == Gt7Setting.TORQUE_DISTRIBUTION && (drivetrain == SetupSheet.Drivetrain.RWD ||
                    drivetrain == SetupSheet.Drivetrain.FWD || v <= 0.0) ->
                    ignored += "${setting.gt7Name} — ignored, only all-wheel-drive cars have it"
                else -> {
                    s = s.withValue(setting, axle, v)
                    s = s.copy(availability = s.availability + (settingKey(setting, axle) to true))
                    changed += setting to axle
                }
            }
        }
        // Greyed-out settings: this car can't change them. Record that and clear any value.
        val lockedNow = ArrayList<Pair<Gt7Setting, Axle>>()
        for (l in result.locked) {
            val setting = Gt7Setting.byId(l.setting) ?: continue
            val axle = axleFor(setting, l.axle)
            if (setting to axle in changed) continue
            s = s.withoutValue(setting, axle)
            s = s.copy(availability = s.availability + (settingKey(setting, axle) to false))
            lockedNow += setting to axle
        }
        for (r in result.ranges) {
            val setting = Gt7Setting.byId(r.setting) ?: continue
            if (r.max <= r.min) continue
            val axle = axleFor(setting, r.axle)
            s = s.copy(ranges = s.ranges + (settingKey(setting, axle) to
                SetupSheet.Range(setting.normalise(r.min), setting.normalise(r.max))))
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
        val tf = SetupSheet.TyreCompound.byId(result.tyresFront)
        val tr = SetupSheet.TyreCompound.byId(result.tyresRear)
        var tyresRead = 0
        if (tf != null || tr != null) {
            s = s.copy(tyres = SetupSheet.Tyres(tf ?: s.tyres.front, tr ?: s.tyres.rear))
            tyresRead = listOfNotNull(tf, tr).size
        }
        val lockedNotes = if (lockedNow.isEmpty()) emptyList() else listOf(
            "Fixed on this car (greyed out in GT7): " + lockedNow.joinToString(", ") { (st, ax) -> st.label(ax) })
        return Applied(s, changed, unreadable, notes + ignored + lockedNotes,
            result.notSettingsScreen && changed.isEmpty() && lockedNow.isEmpty() && tyresRead == 0, tyresRead)
    }

    /** Words that must appear in the printed label for each setting. */
    private fun keywords(s: Gt7Setting): List<String> = when (s) {
        Gt7Setting.BODY_HEIGHT -> listOf("height")
        Gt7Setting.ANTI_ROLL_BAR -> listOf("roll")
        Gt7Setting.DAMPING_COMPRESSION -> listOf("compression")
        Gt7Setting.DAMPING_EXPANSION -> listOf("expansion")
        Gt7Setting.NATURAL_FREQUENCY -> listOf("frequency")
        Gt7Setting.NEGATIVE_CAMBER -> listOf("camber")
        Gt7Setting.TOE_ANGLE -> listOf("toe")
        Gt7Setting.LSD_INITIAL -> listOf("initial")
        Gt7Setting.LSD_ACCEL -> listOf("acceleration")
        Gt7Setting.LSD_BRAKING -> listOf("braking")
        Gt7Setting.TORQUE_DISTRIBUTION -> listOf("distribution")
        Gt7Setting.DOWNFORCE -> listOf("downforce")
        Gt7Setting.ECU_OUTPUT -> listOf("output")
        Gt7Setting.BALLAST -> listOf("ballast")
        Gt7Setting.BALLAST_POSITION -> listOf("position")
        Gt7Setting.POWER_RESTRICTOR -> listOf("restrictor")
        Gt7Setting.TOP_SPEED -> listOf("top speed")
        Gt7Setting.FINAL_GEAR -> listOf("final")
        Gt7Setting.BRAKE_BALANCE -> listOf("balance")
        Gt7Setting.TRACTION_CONTROL -> listOf("traction")
        else -> listOf(s.gt7Name.substringBefore(' ').lowercase()) // "1st", "2nd" …
    }

    internal fun labelMatches(s: Gt7Setting, label: String): Boolean {
        val l = label.lowercase()
        return keywords(s).all { it in l }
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
