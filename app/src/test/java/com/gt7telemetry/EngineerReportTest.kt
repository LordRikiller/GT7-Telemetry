package com.gt7telemetry

import com.gt7telemetry.engineer.EngineerReport
import com.gt7telemetry.engineer.ReportSchema
import com.gt7telemetry.engineer.SetupChange
import com.gt7telemetry.engineer.sanitised
import com.gt7telemetry.setup.Axle
import com.gt7telemetry.setup.Gt7Setting
import com.gt7telemetry.setup.SetupScan
import com.gt7telemetry.setup.SetupSheet
import com.gt7telemetry.setup.isAdjustable
import com.gt7telemetry.setup.valueOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The engineer's answer is never trusted blindly — these pin the checks. */
class EngineerReportTest {

    private val sheet = SetupSheet(
        carOrdinal = 1,
        parts = SetupSheet.Parts(suspension = SetupSheet.SuspensionKind.FULLY_CUSTOM),
        suspension = SetupSheet.Suspension(rideHeightF = 100.0, rideHeightR = 105.0, compF = 32),
    )

    @Test
    fun `current value comes from the sheet, not the model`() {
        val r = EngineerReport(changes = listOf(
            SetupChange(priority = 1, setting = "BODY_HEIGHT", axle = "FRONT", current = 93.0, recommended = 97.4),
        )).sanitised(sheet, null)
        val c = r.changes.single()
        assertEquals(100.0, c.current, 0.0)    // model's 93 (telemetry body height) replaced
        assertEquals(97.0, c.recommended, 0.0) // snapped to GT7's 1 mm step
    }

    @Test
    fun `unknown current value is demoted to a check`() {
        val lsd = sheet.copy(parts = sheet.parts.copy(differential = SetupSheet.DiffKind.FULLY_CUSTOM))
        val r = EngineerReport(changes = listOf(
            SetupChange(priority = 1, setting = "LSD_ACCEL", axle = "REAR", current = 20.0, recommended = 28.0),
        )).sanitised(lsd, null)
        assertTrue(r.changes.isEmpty())
        val k = r.checks.single()
        assertEquals("LSD_ACCEL", k.setting)
        assertEquals("RAISE", k.direction)
        assertTrue(k.target.contains("28"))
    }

    @Test
    fun `bad ids dropped, axles fixed, no-ops removed, priorities renumbered`() {
        val r = EngineerReport(changes = listOf(
            SetupChange(priority = 5, setting = "SPRING_RATE", axle = "FRONT", current = 1.0, recommended = 2.0),
            SetupChange(priority = 3, setting = "DAMPING_COMPRESSION", axle = "NONE", current = 32.0, recommended = 35.0),
            SetupChange(priority = 2, setting = "BODY_HEIGHT", axle = "REAR", current = 105.0, recommended = 105.2),
        )).sanitised(sheet, null)
        assertEquals(1, r.changes.size)
        val c = r.changes.single()
        assertEquals("FRONT", c.axle)   // per-axle setting with NONE → FRONT
        assertEquals(1, c.priority)
    }

    @Test
    fun `out-of-range values are clamped`() {
        val s = sheet.copy(suspension = sheet.suspension.copy(arbF = 9))
        val r = EngineerReport(changes = listOf(
            SetupChange(priority = 1, setting = "ANTI_ROLL_BAR", axle = "FRONT", current = 9.0, recommended = 14.0),
        )).sanitised(s, null)
        assertEquals(10.0, r.changes.single().recommended, 0.0)
    }

    @Test
    fun `parse tolerates a code fence`() {
        val r = ReportSchema.parse("```json\n{\"summary\":\"ok\",\"changes\":[],\"checks\":[],\"driving\":[],\"caveats\":[]}\n```")
        assertEquals("ok", r.summary)
    }

    @Test
    fun `schema is strict for Anthropic only`() {
        assertTrue(ReportSchema.schema(true).toString().contains("additionalProperties"))
        assertFalse(ReportSchema.schema(false).toString().contains("additionalProperties"))
    }

    @Test
    fun `scan merges readings, unlocks parts and reports unreadable values`() {
        val result = SetupScan.Result(
            readings = listOf(
                SetupScan.Reading("BODY_HEIGHT", "FRONT", 98.0, "Body Height Adjustment"),
                SetupScan.Reading("NATURAL_FREQUENCY", "REAR", 2.604, "Natural Frequency"),
                SetupScan.Reading("FINAL_GEAR", "FRONT", 4.1612, "Final Gear"),
                SetupScan.Reading("NOT_A_SETTING", "NONE", 1.0, "?"),
            ),
            unreadable = listOf(SetupScan.Unreadable("TOE_ANGLE", "REAR", "glare")),
        )
        val a = SetupScan.apply(SetupSheet(carOrdinal = 2), result)
        assertEquals(98.0, a.sheet.valueOf(Gt7Setting.BODY_HEIGHT, Axle.FRONT)!!, 0.0)
        assertEquals(2.60, a.sheet.valueOf(Gt7Setting.NATURAL_FREQUENCY, Axle.REAR)!!, 1e-9)
        assertEquals(4.161, a.sheet.valueOf(Gt7Setting.FINAL_GEAR, Axle.NONE)!!, 1e-9) // single-value → NONE
        assertEquals(SetupSheet.SuspensionKind.FULLY_CUSTOM, a.sheet.parts.suspension)
        assertEquals(SetupSheet.TransmissionKind.FULLY_CUSTOM, a.sheet.parts.transmission)
        assertEquals(3, a.changed.size)
        assertEquals(listOf("Toe Angle · Rear — glare"), a.unreadableNotes)
        assertFalse(a.notSettingsScreen)
    }

    @Test
    fun `scan refuses values whose label wasn't on screen`() {
        val a = SetupScan.apply(SetupSheet(carOrdinal = 3), SetupScan.Result(readings = listOf(
            SetupScan.Reading("TOP_SPEED", "NONE", 300.0, "Max Speed"),
            SetupScan.Reading("GEAR_1", "NONE", 3.1, ""),
        )))
        assertTrue(a.changed.isEmpty())
        assertEquals(SetupSheet.TransmissionKind.STOCK, a.sheet.parts.transmission)
        assertEquals(2, a.unreadableNotes.size)
    }

    @Test
    fun `rear-drive car takes no front LSD or torque split`() {
        val rwd = SetupSheet(carOrdinal = 4, parts = SetupSheet.Parts(drivetrain = SetupSheet.Drivetrain.RWD))
        val a = SetupScan.apply(rwd, SetupScan.Result(readings = listOf(
            SetupScan.Reading("LSD_INITIAL", "FRONT", 5.0, "Initial Torque"),
            SetupScan.Reading("LSD_INITIAL", "REAR", 8.0, "Initial Torque"),
            SetupScan.Reading("TORQUE_DISTRIBUTION", "NONE", 0.0, "Front/Rear Torque Distribution"),
        )))
        assertEquals(setOf(Gt7Setting.LSD_INITIAL to Axle.REAR), a.changed)
        assertEquals(null, a.sheet.valueOf(Gt7Setting.LSD_INITIAL, Axle.FRONT))
        assertFalse(a.sheet.isAdjustable(Gt7Setting.LSD_INITIAL, Axle.FRONT))
        assertFalse(a.sheet.isAdjustable(Gt7Setting.TORQUE_DISTRIBUTION))
    }

    @Test
    fun `greyed-out downforce is recorded as fixed and never recommended`() {
        val a = SetupScan.apply(SetupSheet(carOrdinal = 5), SetupScan.Result(
            readings = listOf(SetupScan.Reading("BODY_HEIGHT", "FRONT", 100.0, "Body Height Adjustment")),
            locked = listOf(SetupScan.Locked("DOWNFORCE", "FRONT", "Downforce"), SetupScan.Locked("DOWNFORCE", "REAR", "Downforce")),
        ))
        assertFalse(a.sheet.isAdjustable(Gt7Setting.DOWNFORCE))
        assertTrue(a.unreadableNotes.any { it.startsWith("Fixed on this car") })
        // Even if a part toggle says otherwise, the game's word wins.
        val toggled = a.sheet.copy(parts = a.sheet.parts.copy(frontAero = true, rearWing = true))
        assertFalse(toggled.isAdjustable(Gt7Setting.DOWNFORCE))
        val r = EngineerReport(checks = listOf(com.gt7telemetry.engineer.SetupCheck("DOWNFORCE", "REAR", "RAISE")))
            .sanitised(toggled, null)
        assertTrue(r.checks.isEmpty())
    }

    @Test
    fun `recommendation is clamped to this car's own range`() {
        val a = SetupScan.apply(SetupSheet(carOrdinal = 6), SetupScan.Result(
            readings = listOf(SetupScan.Reading("BODY_HEIGHT", "FRONT", 100.0, "Body Height Adjustment")),
            ranges = listOf(SetupScan.RangeSeen("BODY_HEIGHT", "FRONT", 85.0, 125.0)),
        ))
        val r = EngineerReport(changes = listOf(
            SetupChange(priority = 1, setting = "BODY_HEIGHT", axle = "FRONT", current = 100.0, recommended = 70.0),
        )).sanitised(a.sheet, null)
        assertEquals(85.0, r.changes.single().recommended, 0.0)
    }

    @Test
    fun `drivetrain is classified only when one pattern dominates`() {
        val p = com.gt7telemetry.car.SetupProbe
        assertEquals(SetupSheet.Drivetrain.RWD, p.classifyDrivetrain(200, 2, 120))
        assertEquals(SetupSheet.Drivetrain.FWD, p.classifyDrivetrain(200, 110, 3))
        assertEquals(SetupSheet.Drivetrain.AWD, p.classifyDrivetrain(200, 90, 120))
        assertEquals(SetupSheet.Drivetrain.UNKNOWN, p.classifyDrivetrain(30, 0, 30))
        assertEquals(SetupSheet.Drivetrain.UNKNOWN, p.classifyDrivetrain(200, 20, 30))
    }

    @Test
    fun `scan reads tyre compounds front and rear`() {
        val a = SetupScan.apply(SetupSheet(carOrdinal = 7), SetupScan.Result(tyresFront = "RACING_MEDIUM", tyresRear = "RS"))
        assertEquals(SetupSheet.TyreCompound.RACING_MEDIUM, a.sheet.tyres.front)
        assertEquals(SetupSheet.TyreCompound.RACING_SOFT, a.sheet.tyres.rear)
        assertEquals(2, a.tyresRead)
        assertFalse(a.notSettingsScreen)
        assertTrue(a.sheet.toBriefingText().contains("Racing: Medium"))
    }

    @Test
    fun `review covers every group and marks fixed ones`() {
        val schema = ReportSchema.schema(true).toString()
        com.gt7telemetry.engineer.ReviewGroup.entries.forEach { assertTrue(it.key, schema.contains("\"${it.key}\"")) }
        val fixedAero = sheet.copy(availability = mapOf("DOWNFORCE:FRONT" to false, "DOWNFORCE:REAR" to false))
        val r = EngineerReport(review = mapOf(
            "camber" to com.gt7telemetry.engineer.ReviewItem("KEEP", "balanced"),
            "downforce" to com.gt7telemetry.engineer.ReviewItem("CHANGE", "more rear"),
        )).sanitised(fixedAero, null)
        assertEquals("KEEP", r.review["camber"]!!.verdict)
        assertEquals("NOT_ADJUSTABLE", r.review["downforce"]!!.verdict)
        assertEquals(com.gt7telemetry.engineer.ReviewGroup.entries.size, r.review.size)
    }

    private fun lap(n: Int = 600, speed: (Int) -> Float = { 120f }, latG: (Int) -> Float = { 1f }, longG: (Int) -> Float = { 0f }) =
        com.gt7telemetry.logger.RecordedLap(
            lapNumber = 1, carOrdinal = 1, lapTimeS = 100.0, sampleCount = n,
            t = FloatArray(n) { it / 60f }, speedKmh = FloatArray(n) { speed(it) }, throttlePct = FloatArray(n),
            brakePct = FloatArray(n), steerDeg = FloatArray(n), rpm = FloatArray(n), gear = FloatArray(n) { 3f },
            posX = FloatArray(n) { it.toFloat() }, posZ = FloatArray(n), latG = FloatArray(n) { latG(it) },
            longG = FloatArray(n) { longG(it) }, clutchPct = FloatArray(n),
        )

    @Test
    fun `a kerb spike is not an incident, a spin or a stop is`() {
        val B = com.gt7telemetry.engineer.Briefing
        assertFalse(B.isIncident(lap()))
        assertFalse(B.isIncident(lap(latG = { if (it == 300) 6.4f else 1f })))          // one-sample kerb spike
        assertFalse(B.isIncident(lap(longG = { if (it in 200..202) -6f else 0f })))    // wall brush, 3 samples
        assertTrue(B.isIncident(lap(latG = { if (it in 300..330) 5f else 1f })))        // spinning: sustained
        assertTrue(B.isIncident(lap(speed = { if (it == 400) 0f else 120f })))         // stopped on track
    }
}
