package com.gt7telemetry.setup

import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * The single source of truth for GT7's settings-sheet vocabulary.
 *
 * Every place that names a setting — the sheet editor, the briefing, the AI
 * engineer's prompt and response schema, the report cards and the screenshot
 * scanner — goes through this table, so the app can only ever speak GT7's
 * own words ("Body Height Adjustment", "Damping Ratio (Expansion)", "Final
 * Gear", "Negative Camber Angle"…) in GT7's own units and step sizes.
 *
 * [min]/[max] are the widest values GT7 allows across cars, used only as
 * a sanity clamp on AI output; the legal range for a given car is narrower
 * and lives inside the game.
 */
enum class Gt7Section(val title: String) {
    SUSPENSION("Suspension"),
    DIFFERENTIAL("Differential Gear"),
    AERODYNAMICS("Aerodynamics"),
    ECU("ECU"),
    PERFORMANCE("Performance Adjustment"),
    TRANSMISSION("Transmission"),
    BRAKES("Brakes"),
    ASSISTS("Driving Assists"),
}

/** Front/rear for per-axle settings; NONE for single-value ones. GT7 never sets left and right separately. */
enum class Axle(val label: String) { FRONT("Front"), REAR("Rear"), NONE("") }

enum class Gt7Setting(
    val section: Gt7Section,
    val gt7Name: String,
    val perAxle: Boolean,
    val unit: String,
    val decimals: Int,
    val min: Double,
    val max: Double,
    /** One-line explanation that goes into the AI prompt glossary. */
    val note: String = "",
) {
    BODY_HEIGHT(Gt7Section.SUSPENSION, "Body Height Adjustment", true, "mm", 0, 0.0, 300.0,
        "the ride-height setting, in mm, per axle"),
    ANTI_ROLL_BAR(Gt7Section.SUSPENSION, "Anti-Roll Bar", true, "", 0, 1.0, 10.0,
        "level 1–10, higher = stiffer"),
    DAMPING_COMPRESSION(Gt7Section.SUSPENSION, "Damping Ratio (Compression)", true, "%", 0, 0.0, 100.0,
        "bump damping, %"),
    DAMPING_EXPANSION(Gt7Section.SUSPENSION, "Damping Ratio (Expansion)", true, "%", 0, 0.0, 100.0,
        "rebound damping, % (GT7 calls it Expansion)"),
    NATURAL_FREQUENCY(Gt7Section.SUSPENSION, "Natural Frequency", true, "Hz", 2, 0.5, 6.0,
        "spring stiffness — GT7 has no spring-rate setting, only Natural Frequency in Hz"),
    NEGATIVE_CAMBER(Gt7Section.SUSPENSION, "Negative Camber Angle", true, "°", 1, 0.0, 6.0,
        "entered as a positive number; higher = more negative camber"),
    TOE_ANGLE(Gt7Section.SUSPENSION, "Toe Angle", true, "°", 2, -1.0, 1.0,
        "negative = toe-out, positive = toe-in"),

    LSD_INITIAL(Gt7Section.DIFFERENTIAL, "Initial Torque", true, "", 0, 5.0, 60.0,
        "LSD preload, 5–60"),
    LSD_ACCEL(Gt7Section.DIFFERENTIAL, "Acceleration Sensitivity", true, "", 0, 5.0, 60.0,
        "LSD lock on throttle, 5–60 (a level, not a %)"),
    LSD_BRAKING(Gt7Section.DIFFERENTIAL, "Braking Sensitivity", true, "", 0, 5.0, 60.0,
        "LSD lock off throttle/braking, 5–60 (a level, not a %)"),
    TORQUE_DISTRIBUTION(Gt7Section.DIFFERENTIAL, "Front/Rear Torque Distribution", false, "", 0, 0.0, 50.0,
        "AWD only; value is the FRONT share, e.g. 30 means 30:70"),

    DOWNFORCE(Gt7Section.AERODYNAMICS, "Downforce", true, "", 0, 0.0, 2000.0,
        "aero level per axle"),

    ECU_OUTPUT(Gt7Section.ECU, "ECU Output Adjustment", false, "%", 0, 50.0, 100.0),

    BALLAST(Gt7Section.PERFORMANCE, "Ballast", false, "kg", 0, 0.0, 200.0),
    BALLAST_POSITION(Gt7Section.PERFORMANCE, "Ballast Positioning", false, "", 0, -50.0, 50.0,
        "−50 = front … +50 = rear"),
    POWER_RESTRICTOR(Gt7Section.PERFORMANCE, "Power Restrictor", false, "%", 0, 50.0, 100.0),

    TOP_SPEED(Gt7Section.TRANSMISSION, "Top Speed (Automatically Adjusts Gear Ratio)", false, "km/h", 0, 100.0, 500.0,
        "moving it re-spreads every gear"),
    GEAR_1(Gt7Section.TRANSMISSION, "1st Gear", false, "", 3, 0.3, 6.0),
    GEAR_2(Gt7Section.TRANSMISSION, "2nd Gear", false, "", 3, 0.3, 6.0),
    GEAR_3(Gt7Section.TRANSMISSION, "3rd Gear", false, "", 3, 0.3, 6.0),
    GEAR_4(Gt7Section.TRANSMISSION, "4th Gear", false, "", 3, 0.3, 6.0),
    GEAR_5(Gt7Section.TRANSMISSION, "5th Gear", false, "", 3, 0.3, 6.0),
    GEAR_6(Gt7Section.TRANSMISSION, "6th Gear", false, "", 3, 0.3, 6.0),
    GEAR_7(Gt7Section.TRANSMISSION, "7th Gear", false, "", 3, 0.3, 6.0),
    GEAR_8(Gt7Section.TRANSMISSION, "8th Gear", false, "", 3, 0.3, 6.0),
    FINAL_GEAR(Gt7Section.TRANSMISSION, "Final Gear", false, "", 3, 1.0, 10.0,
        "higher number = shorter gearing"),

    BRAKE_BALANCE(Gt7Section.BRAKES, "Brake Balance", false, "", 0, -5.0, 5.0,
        "−5 = more front … +5 = more rear"),

    TRACTION_CONTROL(Gt7Section.ASSISTS, "Traction Control", false, "", 0, 0.0, 5.0,
        "0 = off … 5 = maximum intervention"),
    ;

    val gearIndex: Int? get() = if (name.startsWith("GEAR_")) name.removePrefix("GEAR_").toInt() - 1 else null

    /** The axles this setting is set on: F and R for per-axle settings, otherwise one value. */
    val axles: List<Axle> get() = if (perAxle) listOf(Axle.FRONT, Axle.REAR) else listOf(Axle.NONE)

    /** "Body Height Adjustment · Front" / "Final Gear". */
    fun label(axle: Axle): String = if (perAxle && axle != Axle.NONE) "$gt7Name · ${axle.label}" else gt7Name

    /** Snap to GT7's step for this setting and clamp to the sanity range. */
    fun normalise(v: Double): Double {
        val f = 10.0.pow(decimals)
        return ((v * f).roundToLong() / f).coerceIn(min, max)
    }

    /** "100", "2.35", "30:70". */
    fun formatValue(v: Double): String = when (this) {
        TORQUE_DISTRIBUTION -> "${v.roundToLong()}:${100 - v.roundToLong()}"
        else -> String.format(Locale.US, "%.${decimals}f", v)
    }

    /** "100 mm", "2.35 Hz", "3.0°", "Lv 5". */
    fun formatWithUnit(v: Double): String = when {
        this == ANTI_ROLL_BAR -> "Lv ${formatValue(v)}"
        unit.isEmpty() -> formatValue(v)
        unit == "°" || unit == "%" -> formatValue(v) + unit
        else -> "${formatValue(v)} $unit"
    }

    /** Signed difference in this setting's units, e.g. "−10 mm", "+0.20 Hz". */
    fun formatDelta(from: Double, to: Double): String {
        val d = to - from
        if (abs(d) < 10.0.pow(-decimals) / 2) return "no change"
        val sign = if (d > 0) "+" else "−"
        val mag = String.format(Locale.US, "%.${decimals}f", abs(d))
        return when {
            this == TORQUE_DISTRIBUTION -> "$sign$mag front"
            unit.isEmpty() -> "$sign$mag"
            unit == "°" || unit == "%" -> "$sign$mag$unit"
            else -> "$sign$mag $unit"
        }
    }

    companion object {
        fun byId(id: String): Gt7Setting? = entries.firstOrNull { it.name.equals(id.trim(), ignoreCase = true) }

        /** Glossary for the AI prompt: id, GT7 name, unit, step and meaning. */
        fun glossary(): String = buildString {
            Gt7Section.entries.forEach { sec ->
                appendLine("${sec.title}:")
                entries.filter { it.section == sec }.forEach { s ->
                    append("  - ${s.name} = \"${s.gt7Name}\"")
                    append(if (s.perAxle) " (front and rear separately)" else " (single value)")
                    if (s.unit.isNotEmpty()) append(", unit ${s.unit}")
                    append(", step ${if (s.decimals == 0) "1" else "0." + "0".repeat(s.decimals - 1) + "1"}")
                    if (s.note.isNotEmpty()) append(" — ${s.note}")
                    appendLine()
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Reading and writing a SetupSheet through the catalogue
// ---------------------------------------------------------------------------

fun SetupSheet.valueOf(s: Gt7Setting, axle: Axle): Double? {
    val front = axle != Axle.REAR
    return when (s) {
        Gt7Setting.BODY_HEIGHT -> if (front) suspension.rideHeightF else suspension.rideHeightR
        Gt7Setting.ANTI_ROLL_BAR -> (if (front) suspension.arbF else suspension.arbR)?.toDouble()
        Gt7Setting.DAMPING_COMPRESSION -> (if (front) suspension.compF else suspension.compR)?.toDouble()
        Gt7Setting.DAMPING_EXPANSION -> (if (front) suspension.extF else suspension.extR)?.toDouble()
        Gt7Setting.NATURAL_FREQUENCY -> if (front) suspension.freqF else suspension.freqR
        Gt7Setting.NEGATIVE_CAMBER -> if (front) suspension.camberF else suspension.camberR
        Gt7Setting.TOE_ANGLE -> if (front) suspension.toeF else suspension.toeR
        Gt7Setting.LSD_INITIAL -> (if (front) differential.initialF else differential.initialR)?.toDouble()
        Gt7Setting.LSD_ACCEL -> (if (front) differential.accelF else differential.accelR)?.toDouble()
        Gt7Setting.LSD_BRAKING -> (if (front) differential.brakeF else differential.brakeR)?.toDouble()
        Gt7Setting.TORQUE_DISTRIBUTION -> differential.frontRearSplit
            ?.substringBefore(':')?.trim()?.toDoubleOrNull()
        Gt7Setting.DOWNFORCE -> (if (front) aero.front else aero.rear)?.toDouble()
        Gt7Setting.ECU_OUTPUT -> power.ecuOutputPct?.toDouble()
        Gt7Setting.BALLAST -> power.ballastKg?.toDouble()
        Gt7Setting.BALLAST_POSITION -> power.ballastPosition?.toDouble()
        Gt7Setting.POWER_RESTRICTOR -> power.powerRestrictorPct?.toDouble()
        Gt7Setting.TOP_SPEED -> transmission.topSpeedKmh?.toDouble()
        Gt7Setting.FINAL_GEAR -> transmission.finalDrive
        Gt7Setting.BRAKE_BALANCE -> brakes.balance?.toDouble()
        Gt7Setting.TRACTION_CONTROL -> assists.tractionControl?.toDouble()
        else -> s.gearIndex?.let { transmission.gears.getOrNull(it) }
    }
}

/**
 * Returns a copy with [s] set to [v] (null clears it). Also marks the part
 * that unlocks the setting as fitted — a value read off GT7's own settings
 * screen proves the part is there.
 */
fun SetupSheet.withValue(s: Gt7Setting, axle: Axle, v: Double?): SetupSheet {
    val front = axle != Axle.REAR
    val i = v?.let { kotlin.math.round(it).toInt() }
    val p = parts
    return when (s) {
        Gt7Setting.BODY_HEIGHT -> copy(
            suspension = if (front) suspension.copy(rideHeightF = v) else suspension.copy(rideHeightR = v),
            parts = if (p.suspension == SetupSheet.SuspensionKind.STOCK || p.suspension == SetupSheet.SuspensionKind.SPORTS)
                p.copy(suspension = SetupSheet.SuspensionKind.HEIGHT_ADJUSTABLE) else p,
        )
        Gt7Setting.ANTI_ROLL_BAR, Gt7Setting.DAMPING_COMPRESSION, Gt7Setting.DAMPING_EXPANSION,
        Gt7Setting.NATURAL_FREQUENCY, Gt7Setting.NEGATIVE_CAMBER, Gt7Setting.TOE_ANGLE -> {
            val sus = suspension
            val next = when (s) {
                Gt7Setting.ANTI_ROLL_BAR -> if (front) sus.copy(arbF = i) else sus.copy(arbR = i)
                Gt7Setting.DAMPING_COMPRESSION -> if (front) sus.copy(compF = i) else sus.copy(compR = i)
                Gt7Setting.DAMPING_EXPANSION -> if (front) sus.copy(extF = i) else sus.copy(extR = i)
                Gt7Setting.NATURAL_FREQUENCY -> if (front) sus.copy(freqF = v) else sus.copy(freqR = v)
                Gt7Setting.NEGATIVE_CAMBER -> if (front) sus.copy(camberF = v) else sus.copy(camberR = v)
                else -> if (front) sus.copy(toeF = v) else sus.copy(toeR = v)
            }
            copy(suspension = next, parts = p.copy(suspension = SetupSheet.SuspensionKind.FULLY_CUSTOM))
        }
        Gt7Setting.LSD_INITIAL, Gt7Setting.LSD_ACCEL, Gt7Setting.LSD_BRAKING -> {
            val d = differential
            val next = when (s) {
                Gt7Setting.LSD_INITIAL -> if (front) d.copy(initialF = i) else d.copy(initialR = i)
                Gt7Setting.LSD_ACCEL -> if (front) d.copy(accelF = i) else d.copy(accelR = i)
                else -> if (front) d.copy(brakeF = i) else d.copy(brakeR = i)
            }
            copy(differential = next,
                parts = if (p.differential == SetupSheet.DiffKind.STOCK) p.copy(differential = SetupSheet.DiffKind.FULLY_CUSTOM) else p)
        }
        Gt7Setting.TORQUE_DISTRIBUTION -> copy(differential = differential.copy(
            frontRearSplit = i?.let { "$it:${100 - it}" }))
        Gt7Setting.DOWNFORCE -> copy(
            aero = if (front) aero.copy(front = i) else aero.copy(rear = i),
            parts = if (front) p.copy(frontAero = true) else p.copy(rearWing = true),
        )
        Gt7Setting.ECU_OUTPUT -> copy(power = power.copy(ecuOutputPct = i), parts = p.copy(ecuTuned = true))
        Gt7Setting.POWER_RESTRICTOR -> copy(power = power.copy(powerRestrictorPct = i), parts = p.copy(ecuTuned = true))
        Gt7Setting.BALLAST -> copy(power = power.copy(ballastKg = i), parts = p.copy(ballastFitted = true))
        Gt7Setting.BALLAST_POSITION -> copy(power = power.copy(ballastPosition = i), parts = p.copy(ballastFitted = true))
        Gt7Setting.BRAKE_BALANCE -> copy(brakes = brakes.copy(balance = i), parts = p.copy(brakeBalanceController = true))
        Gt7Setting.TRACTION_CONTROL -> copy(assists = assists.copy(tractionControl = i))
        Gt7Setting.TOP_SPEED, Gt7Setting.FINAL_GEAR -> {
            val t = if (s == Gt7Setting.TOP_SPEED) transmission.copy(topSpeedKmh = i) else transmission.copy(finalDrive = v)
            copy(transmission = t, parts = customTransmission(p))
        }
        else -> {
            val g = s.gearIndex ?: return this
            val gears = transmission.gears.toMutableList()
            while (gears.size < 8) gears.add(null)
            gears[g] = v
            copy(transmission = transmission.copy(gears = gears), parts = customTransmission(p))
        }
    }
}

/** Clears a value without touching parts (withValue(null) would mark the part fitted). */
fun SetupSheet.withoutValue(s: Gt7Setting, axle: Axle): SetupSheet {
    if (valueOf(s, axle) == null) return this
    return withValue(s, axle, null).copy(parts = parts)
}

private fun customTransmission(p: SetupSheet.Parts) =
    if (p.transmission == SetupSheet.TransmissionKind.STOCK || p.transmission == SetupSheet.TransmissionKind.SPORTS)
        p.copy(transmission = SetupSheet.TransmissionKind.FULLY_CUSTOM) else p

/** Key for per-car facts about one setting on one axle ("DOWNFORCE:FRONT"). */
fun settingKey(s: Gt7Setting, axle: Axle): String = "${s.name}:${axle.name}"

/**
 * What GT7's own settings screen said about this setting on this car:
 * true = adjustable, false = shown but greyed out / fixed, null = never seen
 * (the page wasn't photographed). The game is the only source that knows
 * which parts a particular car can take, so this beats every heuristic.
 */
fun SetupSheet.gameSays(s: Gt7Setting, axle: Axle): Boolean? = availability[settingKey(s, axle)]

/** The setting's legal range on THIS car, when a photo showed it. */
fun SetupSheet.rangeFor(s: Gt7Setting, axle: Axle): SetupSheet.Range? = ranges[settingKey(s, axle)]

/** Snap to GT7's step, then clamp to this car's range if known (else GT7's widest limits). */
fun SetupSheet.clampFor(s: Gt7Setting, axle: Axle, v: Double): Double {
    val snapped = s.normalise(v)
    val r = rangeFor(s, axle) ?: return snapped
    return snapped.coerceIn(r.min, r.max)
}

/**
 * The tuning-shop rule of thumb, used only where the game hasn't told us:
 * which settings the declared parts unlock. Values left behind after a part
 * is downgraded stay hidden.
 */
private fun SetupSheet.partsAllow(s: Gt7Setting): Boolean {
    val p = parts
    return when (s.section) {
        Gt7Section.SUSPENSION -> when (s) {
            Gt7Setting.BODY_HEIGHT -> p.suspension == SetupSheet.SuspensionKind.HEIGHT_ADJUSTABLE ||
                p.suspension == SetupSheet.SuspensionKind.FULLY_CUSTOM
            else -> p.suspension == SetupSheet.SuspensionKind.FULLY_CUSTOM
        }
        // AWD torque split has no part of its own — it exists when the car is AWD.
        Gt7Section.DIFFERENTIAL -> if (s == Gt7Setting.TORQUE_DISTRIBUTION) when (p.drivetrain) {
                SetupSheet.Drivetrain.AWD -> true
                SetupSheet.Drivetrain.UNKNOWN -> valueOf(s, Axle.NONE) != null
                else -> false
            } else p.differential != SetupSheet.DiffKind.STOCK
        Gt7Section.AERODYNAMICS -> p.frontAero || p.rearWing
        Gt7Section.ECU -> p.ecuTuned
        Gt7Section.PERFORMANCE -> if (s == Gt7Setting.POWER_RESTRICTOR) p.ecuTuned else p.ballastFitted
        Gt7Section.TRANSMISSION -> p.transmission == SetupSheet.TransmissionKind.FULLY_CUSTOM ||
            p.transmission == SetupSheet.TransmissionKind.FULLY_CUSTOM_RACING
        Gt7Section.BRAKES -> p.brakeBalanceController
        Gt7Section.ASSISTS -> true
    }
}

/**
 * Whether [s] can be changed on [axle] of this car. GT7's own settings
 * screen (via a scan) decides when it has been seen; otherwise the fitted
 * parts decide, and a two-wheel-drive car only has its driven axle's LSD.
 */
fun SetupSheet.isAdjustable(s: Gt7Setting, axle: Axle): Boolean {
    gameSays(s, axle)?.let { return it }
    if (!partsAllow(s)) return false
    if (s == Gt7Setting.DOWNFORCE) return if (axle == Axle.FRONT) parts.frontAero else parts.rearWing
    return s.section != Gt7Section.DIFFERENTIAL || s == Gt7Setting.TORQUE_DISTRIBUTION ||
        parts.drivetrain.drives(axle)
}

/** Adjustable on at least one axle. */
fun SetupSheet.isAdjustable(s: Gt7Setting): Boolean = s.axles.any { isAdjustable(s, it) }

/** Number of individual values (counting front and rear separately) filled in. */
val SetupSheet.knownValueCount: Int
    get() = Gt7Setting.entries.sumOf { s -> s.axles.count { valueOf(s, it) != null } }
