package com.gt7telemetry

import com.gt7telemetry.engineer.EngineerReport
import com.gt7telemetry.engineer.ReportSchema
import com.gt7telemetry.engineer.SetupChange
import com.gt7telemetry.engineer.sanitised
import com.gt7telemetry.setup.Axle
import com.gt7telemetry.setup.Gt7Setting
import com.gt7telemetry.setup.SetupScan
import com.gt7telemetry.setup.SetupSheet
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
        val r = EngineerReport(changes = listOf(
            SetupChange(priority = 1, setting = "LSD_ACCEL", axle = "REAR", current = 20.0, recommended = 28.0),
        )).sanitised(sheet, null)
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
                SetupScan.Reading("BODY_HEIGHT", "FRONT", 98.0),
                SetupScan.Reading("NATURAL_FREQUENCY", "REAR", 2.604),
                SetupScan.Reading("FINAL_GEAR", "FRONT", 4.1612),
                SetupScan.Reading("NOT_A_SETTING", "NONE", 1.0),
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
}
