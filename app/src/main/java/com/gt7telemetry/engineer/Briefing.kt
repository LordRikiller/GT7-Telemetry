package com.gt7telemetry.engineer

import com.gt7telemetry.car.MeasuredSetup
import com.gt7telemetry.logger.RecordedLap
import com.gt7telemetry.setup.Gt7Setting
import com.gt7telemetry.setup.SetupSheet
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Builds what the race engineer reads.
 *
 *  - [systemPrompt]: the standing rules — GT7's vocabulary, how to word a
 *    change, what counts as evidence. Sent as the system prompt by the
 *    built-in engineer, alongside a response schema ([ReportSchema]).
 *  - [build]: the session data only — car, the setup sheet in GT7's names,
 *    what the stream measured, laps, a numbered corner list and a
 *    downsampled trace of the best clean lap.
 *  - [forChat]: both, as one plain-text message for pasting into any chat
 *    AI the driver already pays for.
 */
object Briefing {

    /** Cap the trace table so the briefing stays a few thousand tokens. */
    private const val MAX_TRACE_ROWS = 150

    /** Peaks no grip-limited lap reaches: a lap with these is a spin, crash or wall-ride. */
    private const val INCIDENT_LAT_G = 4.0
    private const val INCIDENT_BRAKE_G = 4.5

    /**
     * A lap the setup analysis should ignore: no valid time, the car came to a
     * stop, or a SUSTAINED load no grip-limited lap reaches (a spin or a real
     * crash). A single spike — a kerb strike or a brush with the wall at 60 Hz —
     * isn't enough: that flagged genuine fastest laps.
     */
    fun isIncident(lap: RecordedLap): Boolean {
        if (lap.lapTimeS <= 0) return true
        if (lap.sampleCount > 0 && lap.minSpeedKmh < STOPPED_KMH) return true
        var over = 0
        for (i in 0 until lap.sampleCount) {
            if (abs(lap.latG[i]) > INCIDENT_LAT_G || -lap.longG[i] > INCIDENT_BRAKE_G) over++
        }
        return over >= INCIDENT_SAMPLES
    }

    private const val STOPPED_KMH = 3.0
    /** ~0.1 s at the logger's 60 Hz. */
    private const val INCIDENT_SAMPLES = 6

    private val RULES = """
        You are the race engineer for a driver in Gran Turismo 7 (GT7, PlayStation). You get real
        telemetry from their session and their car's setup, and you tell them exactly which GT7
        settings to change.

        Vocabulary — use GT7's own names only, exactly as in the glossary below:
        - It is "Body Height Adjustment", not ride height. "Natural Frequency" (Hz), never spring
          rates or kgf/mm — GT7 has no spring-rate setting. "Damping Ratio (Compression)" and
          "Damping Ratio (Expansion)" in %, never bump/rebound clicks. "Negative Camber Angle" is
          entered as a positive number. "Final Gear", not final drive. LSD "Initial Torque",
          "Acceleration Sensitivity" and "Braking Sensitivity" are levels 5–60, not percentages.
        - GT7 sets front and rear only, never left and right separately. Do not recommend
          asymmetric (left/right) changes; a left/right temperature difference is the track's
          corner mix, not a setup fault.

        How to recommend:
        - Put a setting in "changes" only when its current value is listed in the briefing under
          "Current values". Copy that number into "current" and give ONE exact "recommended" value
          in GT7's unit and step (no ranges, no "~", no "about"). Move one or two steps at a time.
        - Everything else you would adjust — current value unknown — goes in "checks" with a
          direction and a concrete target. Never invent a current value.
        - Never recommend a setting listed as "Not adjustable".
        - At most 8 changes, ordered by how much they help; priority 1 = do it first.
        - Review the WHOLE setup, not just the obvious problem: "review" has one entry per setting
          group (Body Height, Anti-Roll Bar, Damping, Natural Frequency, Camber, Toe, LSD,
          Downforce, Gearing, Brake Balance). For each give CHANGE (and put it in "changes"),
          CHECK (and put it in "checks"), KEEP (right as it is) or NOT_ADJUSTABLE, with one
          sentence of evidence. Camber and toe deserve a real look: judge them from the per-corner
          balance (entry/mid/exit) and front/rear grip, not from tyre temperatures alone.
        - "why" must cite the data: numbers, and where on the lap by corner id and distance from
          the corner list (e.g. "C4 at 1.85 km: entry 212 km/h, apex 96 km/h, 0.8 s of coasting").
          Never refer to raw timestamps.
        - Don't promise lap-time gains in tenths; say what the driver will feel instead.

        Reading the data:
        - The telemetry "body height above road" is measured from a different reference point than
          Body Height Adjustment. Use it only for how much the car dives, squats or bottoms — never
          as the current Body Height Adjustment value.
        - Suspension travel is peak-to-peak over the session, kerbs included.
        - Handling balance per corner phase (entry / mid / exit) comes from how much steering the
          driver needed per g of cornering load compared with the lap's own average: US = needs
          more lock than usual (understeer), OS = less (oversteer), CS = counter-steer seen (rear
          stepping out). Use it for balance-related settings: camber, toe, anti-roll bars,
          natural frequency, dampers, LSD and aero balance. Entry problems point to braking
          stability, front grip and LSD Braking Sensitivity; exit problems to rear grip, traction
          and Acceleration Sensitivity.
        - GT7 sends one surface temperature per tyre (no inner/middle/outer), so camber can't be
          judged from a temperature spread — judge it from balance and from front/rear grip.
        - If the driver says how the car felt, treat it as primary evidence: address each complaint
          directly in the summary or a change, and use the telemetry to locate and confirm it.
          Where the data and the driver disagree, say so.
        - Laps flagged INCIDENT are spins, crashes or wall contact: ignore them for setup and use
          them only to say where the driver got caught out.
        - Tyre temperatures are surface temperatures from the stream; GT7 broadcasts neither tyre
          wear nor compound. The compound comes from the setup sheet (read off GT7's settings
          screen) or the driver's declaration — judge temperatures against that compound, and put
          any compound recommendation in "tyres" using GT7's names (Comfort/Sports/Racing:
          Hard/Medium/Soft, Intermediate, Heavy Wet, Dirt).

        Write plain sentences in every string: no markdown, no bullet characters, no headings.
        Use Australian English.
    """.trimIndent()

    fun systemPrompt(): String = buildString {
        appendLine(RULES)
        appendLine()
        appendLine("GT7 settings glossary (id = name as shown in GT7):")
        append(Gt7Setting.glossary())
    }

    /** Briefing + instructions as one message, for pasting into ChatGPT/Claude/Gemini. */
    fun forChat(data: String): String = buildString {
        appendLine(systemPrompt())
        appendLine()
        appendLine("Answer in this layout (headings are fine here):")
        appendLine("1. Summary — one or two sentences.")
        appendLine("2. Changes — one line each: Section › GT7 setting (Front/Rear): current → new value, then why and what I'll feel.")
        appendLine("3. Check these — settings whose current value you don't know, with direction and target.")
        appendLine("4. Driving — by corner id and distance.")
        appendLine()
        appendLine("----- SESSION DATA -----")
        appendLine()
        append(data)
    }

    fun build(
        laps: List<RecordedLap>,
        carName: String?,
        setupNotes: String,
        measured: MeasuredSetup? = null,
        sheet: SetupSheet? = null,
        trackName: String? = null,
        driverFeel: String = "",
    ): String = buildString {
        val clean = laps.filter { !isIncident(it) }
        val best = clean.minByOrNull { it.lapTimeS } ?: laps.lastOrNull()

        appendLine("# Session")
        appendLine("- Car: ${carName ?: "Unknown car"}")
        val sheetTyres = sheet?.tyres?.text
        val declared = laps.lastOrNull { it.tyres.isNotBlank() }?.tyres
        appendLine("- Tyres: " + when {
            sheetTyres != null -> "$sheetTyres (from the setup sheet)"
            declared != null -> "$declared (driver-declared)"
            else -> "not known — say which compound you'd use and why"
        })
        appendLine("- Track: ${trackName ?: "not identified (GT7 doesn't broadcast the track name)"}")
        best?.takeIf { it.trackLengthM > 100 }?.let { b ->
            appendLine("- Measured lap length: ${"%.2f".fmt(b.trackLengthM / 1000.0)} km")
            b.elevationRangeM?.takeIf { it > 0.5 }?.let {
                appendLine("- Elevation change over a lap: ${"%.0f".fmt(it)} m")
            }
        }
        appendLine("- Laps: ${laps.size} recorded, ${clean.size} clean, ${laps.size - clean.size} flagged INCIDENT")
        appendLine()

        if (driverFeel.isNotBlank()) {
            appendLine("# How the car felt — the driver's own words (primary evidence)")
            appendLine(driverFeel.trim())
            appendLine()
        }
        appendLine("# Setup sheet")
        if (sheet != null) {
            append(sheet.toBriefingText())
            if (setupNotes.isNotBlank()) appendLine("Driver's general notes: ${setupNotes.trim()}")
        } else {
            appendLine("No setup sheet saved for this car — no current values are known, so every")
            appendLine("setting recommendation must go in \"checks\". Parts fitted are unknown.")
            if (setupNotes.isNotBlank()) appendLine("Driver's description of the tune: ${setupNotes.trim()}")
        }
        appendLine()

        if (measured != null) {
            appendLine("# Read from the telemetry stream")
            val fitted = measured.gearRatios.withIndex().filter { it.value > 0.05 }
            if (fitted.isNotEmpty()) {
                appendLine("- Gear ratios (exact, broadcast by GT7): " +
                    fitted.joinToString(" · ") { (i, r) -> "${Gt7Setting.entries.first { it.gearIndex == i }.gt7Name} ${"%.3f".fmt(r)}" })
            }
            measured.finalDriveEst?.let {
                appendLine("- Final Gear, estimated from rpm vs wheel speed (not exact): ${"%.3f".fmt(it)}")
            }
            if (measured.revLimiterRpm > 0) appendLine("- Rev limiter: ${measured.revLimiterRpm} rpm")
            if (measured.calcMaxSpeedKmh > 0)
                appendLine("- GT7's calculated top speed for this gearing: ${measured.calcMaxSpeedKmh} km/h; " +
                    "fastest actually reached: ${"%.0f".fmt(measured.maxSpeedSeenKmh)} km/h")
            val redline = measured.speedAtRedlineKmh.withIndex().filter { it.value > 1 }
            if (redline.isNotEmpty())
                appendLine("- Speed at the rev limiter per gear (km/h): " +
                    redline.joinToString(" · ") { (i, v) -> "${i + 1}: ${"%.0f".fmt(v)}" })
            measured.rideHeightStaticMm?.let {
                append("- Body height above road (telemetry reference, NOT the Body Height Adjustment value): " +
                    "${"%.0f".fmt(it)} mm standing")
                measured.rideHeightMinMm?.let { mn -> append(", lowest ${"%.0f".fmt(mn)} mm at speed") }
                appendLine()
            }
            val t = measured.suspTravelMm
            if (t.any { it > 0.1 })
                appendLine("- Suspension travel used, peak-to-peak incl. kerbs (mm): FL ${"%.0f".fmt(t[0])} · " +
                    "FR ${"%.0f".fmt(t[1])} · RL ${"%.0f".fmt(t[2])} · RR ${"%.0f".fmt(t[3])}")
            if (measured.hasTurbo) appendLine("- Turbo fitted — peak boost seen ${"%.1f".fmt(measured.maxBoostPsi)} psi")
            if (measured.electric == true) appendLine("- Electric drivetrain")
            if (measured.fuelCapacityL > 0.5) appendLine("- Fuel tank: ${"%.0f".fmt(measured.fuelCapacityL)} L")
            val aids = listOfNotNull("Traction Control".takeIf { measured.tcsSeen }, "ASM".takeIf { measured.asmSeen })
            if (aids.isNotEmpty()) appendLine("- Driving assists seen intervening: ${aids.joinToString(", ")}")
            appendLine()
        }

        appendLine("# Laps")
        appendLine()
        appendLine("| Lap | Time | Flag | Max km/h | Min km/h | Full throttle | Braking | Coasting | Max lat G | Max brake G | Avg tyre °C F/R |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|")
        for (lap in laps) {
            val tf = lap.avgTyreTempF
            val tr = lap.avgTyreTempR
            appendLine(
                "| ${lap.lapNumber} | ${fmtLap(lap.lapTimeS)} " +
                    "| ${when { lap === best -> "BEST"; isIncident(lap) -> "INCIDENT"; else -> "" }} " +
                    "| ${"%.0f".fmt(lap.maxSpeedKmh)} | ${"%.0f".fmt(lap.minSpeedKmh)} " +
                    "| ${"%.0f%%".fmt(lap.fullThrottlePct)} | ${"%.0f%%".fmt(lap.brakingPct)} " +
                    "| ${"%.0f%%".fmt(lap.coastingPct)} " +
                    "| ${"%.2f".fmt(lap.maxLatG)} | ${"%.2f".fmt(lap.maxBrakingG)} " +
                    "| ${if (tf != null && tr != null) "%.0f / %.0f".fmt(tf, tr) else "—"} |"
            )
        }
        best?.takeIf { it.hasTyreTemps }?.let { b ->
            fun avg(a: FloatArray): Double = (0 until b.sampleCount).sumOf { a[it].toDouble() } / b.sampleCount
            appendLine()
            appendLine("Best-lap mean tyre surface temperature by corner (°C): " +
                "FL ${"%.0f".fmt(avg(b.tyreFL))} · FR ${"%.0f".fmt(avg(b.tyreFR))} · " +
                "RL ${"%.0f".fmt(avg(b.tyreRL))} · RR ${"%.0f".fmt(avg(b.tyreRR))}")
        }

        if (best != null && best.sampleCount > 10) {
            val dist = distances(best)
            val corners = corners(best, dist)
            if (corners.isNotEmpty()) {
                appendLine()
                appendLine("# Corners on the best lap (lap ${best.lapNumber}, ${fmtLap(best.lapTimeS)})")
                appendLine("Detected from the speed trace; refer to them by id.")
                appendLine()
                appendLine("Balance columns: US understeer, OS oversteer, CS counter-steer, ok neutral, — no data.")
                appendLine()
                appendLine("| Id | At km | Turn | Entry km/h | Min km/h | Exit km/h | Gear at min | Brake starts before min | Peak brake % | Peak lat G | Coasting s | Balance entry/mid/exit |")
                appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|")
                corners.forEach { c ->
                    appendLine("| ${c.id} | ${"%.2f".fmt(c.atKm)} | ${c.turn} | ${"%.0f".fmt(c.entryKmh)} " +
                        "| ${"%.0f".fmt(c.minKmh)} | ${"%.0f".fmt(c.exitKmh)} | ${c.gear} " +
                        "| ${c.brakeBeforeM?.let { "%.0f m".fmt(it) } ?: "no braking"} " +
                        "| ${"%.0f".fmt(c.peakBrakePct)} | ${"%.2f".fmt(c.peakLatG)} | ${"%.1f".fmt(c.coastS)} " +
                        "| ${c.entry} / ${c.mid} / ${c.exit} |")
                }
            }

            appendLine()
            appendLine("# Best lap trace (downsampled)")
            if (!best.hasSteering) appendLine("(No steering channel — the console sent the legacy packet this session.)")
            appendLine()
            appendLine("km,speed_kmh,throttle_pct,brake_pct,steer_deg,gear,rpm,lat_g,long_g")
            // Each row AGGREGATES its window of the 60 Hz log rather than
            // point-sampling one instant — a 0.2 s shift cut then reads as
            // slightly reduced mean throttle instead of a misleading 0.
            val step = max(1, best.sampleCount / MAX_TRACE_ROWS)
            var i = 0
            while (i < best.sampleCount) {
                val end = min(i + step, best.sampleCount)
                var thr = 0.0; var brk = 0.0; var rpmSum = 0.0; var steerSum = 0.0; var steerN = 0
                var latPeak = 0.0; var lonPeak = 0.0
                for (j in i until end) {
                    thr += best.throttlePct[j]
                    brk += best.brakePct[j]
                    rpmSum += best.rpm[j]
                    val s = best.steerDeg[j]
                    if (!s.isNaN()) { steerSum += s; steerN++ }
                    if (abs(best.latG[j].toDouble()) > abs(latPeak)) latPeak = best.latG[j].toDouble()
                    if (abs(best.longG[j].toDouble()) > abs(lonPeak)) lonPeak = best.longG[j].toDouble()
                }
                val n = (end - i).toDouble()
                appendLine(
                    "%.2f,%.0f,%.0f,%.0f,%s,%.0f,%.0f,%.2f,%.2f".fmt(
                        dist[i] / 1000.0, best.speedKmh[i].toDouble(),
                        thr / n, brk / n,
                        if (steerN == 0) "" else "%.0f".fmt(steerSum / steerN),
                        best.gear[i].toDouble(), rpmSum / n, latPeak, lonPeak,
                    )
                )
                i += step
            }
            appendLine()
            appendLine("Trace channels: km into the lap · pedals 0–100 % · steer = wheel angle in degrees")
            appendLine("(negative = left) · lat_g signed cornering load · long_g + accel / − braking.")
            appendLine("Pedals/steer/rpm are window means; lat_g/long_g are window peaks; speed and gear at row start.")
        }
    }

    // ---- Corner detection ------------------------------------------------------

    data class Corner(
        val id: String,
        val atKm: Double,
        val turn: String,
        val entryKmh: Double,
        val minKmh: Double,
        val exitKmh: Double,
        val gear: Int,
        /** Distance from where braking starts to the speed minimum; null = no braking. */
        val brakeBeforeM: Double?,
        val peakBrakePct: Double,
        val peakLatG: Double,
        val coastS: Double,
        /** Balance per phase: "US", "OS", "CS" (counter-steer), "ok" or "—" (no steering data). */
        val entry: String = "—",
        val mid: String = "—",
        val exit: String = "—",
    )

    /** Cumulative driven distance per sample, metres. */
    fun distances(lap: RecordedLap): DoubleArray {
        val d = DoubleArray(lap.sampleCount)
        for (i in 1 until lap.sampleCount) {
            val dx = (lap.posX[i] - lap.posX[i - 1]).toDouble()
            val dz = (lap.posZ[i] - lap.posZ[i - 1]).toDouble()
            val step = sqrt(dx * dx + dz * dz)
            // Never bridge a teleport (rewind, reset) as distance.
            d[i] = d[i - 1] + if (step < 50.0) step else 0.0
        }
        return d
    }

    /**
     * Corners = local speed minima (lowest point within ±1.5 s) preceded by
     * a real slowdown (≥ 12 km/h within the previous 8 s). Simple and robust
     * on GT7's clean 60 Hz speed channel; flat-out kinks don't qualify, and
     * that's fine — there's nothing to set up for a corner taken flat.
     */
    fun corners(lap: RecordedLap, dist: DoubleArray = distances(lap)): List<Corner> {
        val n = lap.sampleCount
        val t = lap.t
        val sp = lap.speedKmh
        fun idxAt(time: Float, from: Int, dir: Int): Int {
            var j = from
            while (j + dir in 0 until n && abs(t[j + dir] - t[from]) <= time) j += dir
            return j
        }
        val out = ArrayList<Corner>()
        val n0 = n
        val balanceRef = balanceReference(lap)
        var lastApex = -1
        var i = 0
        while (i < n) {
            val lo = idxAt(1.5f, i, -1)
            val hi = idxAt(1.5f, i, +1)
            var isMin = true
            for (j in lo..hi) if (sp[j] < sp[i] || (sp[j] == sp[i] && j < i)) { isMin = false; break }
            if (!isMin || (lastApex >= 0 && t[i] - t[lastApex] < 1.5f)) { i++; continue }

            val back = max(idxAt(8f, i, -1), if (lastApex >= 0) lastApex else 0)
            var entryIdx = i
            for (j in back..i) if (sp[j] > sp[entryIdx]) entryIdx = j
            val entry = sp[entryIdx].toDouble()
            if (entry - sp[i] < 12.0) { i++; continue }

            val fwd = idxAt(5f, i, +1)
            var exit = sp[i].toDouble()
            for (j in i..fwd) exit = max(exit, sp[j].toDouble())

            var brakeStart: Int? = null
            var peakBrake = 0.0
            for (j in entryIdx..i) {
                if (lap.brakePct[j] > 10f && brakeStart == null) brakeStart = j
                peakBrake = max(peakBrake, lap.brakePct[j].toDouble())
            }
            val around = idxAt(2f, i, -1)..idxAt(2f, i, +1)
            var peakLat = 0.0
            for (j in around) peakLat = max(peakLat, abs(lap.latG[j].toDouble()))
            var coast = 0.0
            for (j in entryIdx + 1..min(fwd, n - 1)) {
                if (lap.throttlePct[j] <= 5f && lap.brakePct[j] <= 5f) coast += (t[j] - t[j - 1]).toDouble()
            }
            var steerSum = 0.0; var steerN = 0
            for (j in idxAt(0.5f, i, -1)..idxAt(0.5f, i, +1)) {
                val s = lap.steerDeg[j]
                if (!s.isNaN()) { steerSum += s; steerN++ }
            }
            val steer = if (steerN > 0) steerSum / steerN else 0.0
            val speedClass = when {
                sp[i] < 90f -> "slow"
                sp[i] < 160f -> "medium"
                else -> "fast"
            }
            val turn = when {
                steerN == 0 -> speedClass
                steer < -3 -> "$speedClass left"
                steer > 3 -> "$speedClass right"
                else -> "$speedClass, straight-ish"
            }
            val ref = balanceRef
            fun phase(from: Int, to: Int): String {
                if (ref == null) return "—"
                var sum = 0.0; var n = 0; var counter = 0
                for (j in from.coerceIn(0, n0 - 1)..to.coerceIn(0, n0 - 1)) {
                    val st = lap.steerDeg[j]; val g = lap.latG[j]
                    if (st.isNaN() || abs(g) < 0.5f) continue
                    // Steering against the cornering direction = catching a slide.
                    if (abs(st) > 4f && kotlin.math.sign(st) * ref.sign != kotlin.math.sign(g)) counter++
                    else { sum += abs(st) / abs(g); n++ }
                }
                if (counter >= 3) return "CS"
                if (n < 3) return "—"
                val r = (sum / n) / ref.steerPerG
                return when { r > 1.18 -> "US"; r < 0.85 -> "OS"; else -> "ok" }
            }
            out += Corner(
                entry = phase(brakeStart ?: idxAt(1.5f, i, -1), idxAt(0.4f, i, -1)),
                mid = phase(idxAt(0.4f, i, -1), idxAt(0.4f, i, +1)),
                exit = phase(idxAt(0.4f, i, +1), idxAt(2f, i, +1)),
                id = "C${out.size + 1}",
                atKm = dist[i] / 1000.0,
                turn = turn,
                entryKmh = entry,
                minKmh = sp[i].toDouble(),
                exitKmh = exit,
                gear = lap.gear[i].toInt(),
                brakeBeforeM = brakeStart?.let { dist[i] - dist[it] },
                peakBrakePct = peakBrake,
                peakLatG = peakLat,
                coastS = coast,
            )
            lastApex = i
            i = hi + 1
        }
        return out
    }

    /** The lap's own steering-per-g baseline, and which sign links steering to lateral G. */
    class BalanceRef(val steerPerG: Double, val sign: Float)

    fun balanceReference(lap: RecordedLap): BalanceRef? {
        if (!lap.hasSteering) return null
        val ratios = ArrayList<Double>()
        var agree = 0; var disagree = 0
        for (j in 0 until lap.sampleCount) {
            val st = lap.steerDeg[j]; val g = lap.latG[j]
            if (st.isNaN() || abs(g) < 0.8f || abs(st) < 3f) continue
            ratios += (abs(st) / abs(g)).toDouble()
            if (kotlin.math.sign(st) == kotlin.math.sign(g)) agree++ else disagree++
        }
        if (ratios.size < 50) return null
        ratios.sort()
        return BalanceRef(ratios[ratios.size / 2], if (agree >= disagree) 1f else -1f)
    }

    fun fmtLap(s: Double): String = if (s <= 0) "—" else {
        val m = (s / 60).toInt()
        String.format(Locale.US, "%d:%06.3f", m, s - m * 60)
    }

    private fun String.fmt(vararg args: Any?): String = String.format(Locale.US, this, *args)
}
