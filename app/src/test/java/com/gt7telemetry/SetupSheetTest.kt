package com.gt7telemetry

import com.gt7telemetry.setup.SetupSheet
import com.gt7telemetry.setup.isAdjustable
import com.gt7telemetry.setup.valueOf
import com.gt7telemetry.setup.withValue
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Serialization round-trip + the parts→settings gating in the briefing text. */
class SetupSheetTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val sheet = SetupSheet(
        carOrdinal = 3241,
        carName = "BMW M3 GT '11",
        parts = SetupSheet.Parts(
            suspension = SetupSheet.SuspensionKind.FULLY_CUSTOM,
            transmission = SetupSheet.TransmissionKind.FULLY_CUSTOM_RACING,
            differential = SetupSheet.DiffKind.FULLY_CUSTOM,
            rearWing = true,
            brakeBalanceController = true,
        ),
        suspension = SetupSheet.Suspension(
            rideHeightF = 90.0, rideHeightR = 95.0, arbF = 5, arbR = 6,
            compF = 60, compR = 60, extF = 70, extR = 70,
            camberF = 3.0, camberR = 2.0, toeF = 0.0, toeR = 0.15,
        ),
        transmission = SetupSheet.Transmission(
            finalDrive = 3.621, topSpeedKmh = 280,
            gears = listOf(2.824, 2.099, 1.679, 1.407, 1.235, 1.135, null, null),
        ),
        differential = SetupSheet.Differential(accelR = 30, brakeR = 15, initialR = 10),
        aero = SetupSheet.Aero(rear = 500),
        brakes = SetupSheet.Brakes(balance = -1),
        notes = "understeers mid-corner",
    )

    @Test
    fun `json round-trip preserves the sheet`() {
        val back = json.decodeFromString<SetupSheet>(json.encodeToString(SetupSheet.serializer(), sheet))
        assertEquals(sheet, back)
        assertTrue(back.hasAnyValues)
        assertFalse(SetupSheet(carOrdinal = 1).hasAnyValues)
    }

    @Test
    fun `briefing text uses GT7 names and gates locked settings`() {
        val text = sheet.toBriefingText()
        assertTrue(text.contains("BODY_HEIGHT \"Body Height Adjustment\": Front 90 mm · Rear 95 mm"))
        assertTrue(text.contains("\"Anti-Roll Bar\": Front Lv 5 · Rear Lv 6"))
        assertTrue(text.contains("\"Negative Camber Angle\": Front 3.0° · Rear 2.0°"))
        assertTrue(text.contains("\"Final Gear\": 3.621"))
        assertTrue(text.contains("\"1st Gear\": 2.824"))
        assertTrue(text.contains("\"Acceleration Sensitivity\": Rear 30"))
        assertTrue(text.contains("\"Downforce\": Rear 500"))
        assertTrue(text.contains("\"Brake Balance\": -1"))
        assertTrue(text.contains("understeers"))
        // Front LSD values are unset → listed as adjustable-but-unknown.
        assertTrue(text.contains("NOT known:") && text.contains("LSD_ACCEL"))

        // Stock suspension: none of the suspension values may leak through.
        val stock = sheet.copy(parts = sheet.parts.copy(suspension = SetupSheet.SuspensionKind.STOCK))
        assertFalse(stock.toBriefingText().contains("Front 90 mm"))

        // Stock transmission gates gearing even when values are present.
        val stockTrans = sheet.copy(parts = sheet.parts.copy(transmission = SetupSheet.TransmissionKind.STOCK))
        assertFalse(stockTrans.toBriefingText().contains("3.621"))
    }

    @Test
    fun `catalogue reads and writes every setting and unlocks its part`() {
        var s = SetupSheet(carOrdinal = 1)
        for (setting in com.gt7telemetry.setup.Gt7Setting.entries) {
            for (axle in setting.axles) {
                val v = setting.normalise((setting.min + setting.max) / 2)
                s = s.withValue(setting, axle, v)
                assertEquals("${setting.name} $axle", v, s.valueOf(setting, axle)!!, 1e-9)
                assertTrue("${setting.name} should be adjustable after writing", s.isAdjustable(setting))
            }
        }
        assertEquals("25:75", com.gt7telemetry.setup.Gt7Setting.TORQUE_DISTRIBUTION.formatValue(25.0))
        assertEquals("−10 mm", com.gt7telemetry.setup.Gt7Setting.BODY_HEIGHT.formatDelta(100.0, 90.0))
        assertEquals("+0.20 Hz", com.gt7telemetry.setup.Gt7Setting.NATURAL_FREQUENCY.formatDelta(2.0, 2.2))
    }
}
