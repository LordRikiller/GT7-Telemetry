package com.gt7telemetry.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gt7telemetry.TelemetryRepository
import com.gt7telemetry.car.CarCatalog
import com.gt7telemetry.car.SetupProbe
import com.gt7telemetry.setup.Axle
import com.gt7telemetry.setup.Gt7Section
import com.gt7telemetry.setup.Gt7Setting
import com.gt7telemetry.setup.SetupScan
import com.gt7telemetry.setup.gameSays
import com.gt7telemetry.setup.isAdjustable
import com.gt7telemetry.setup.rangeFor
import com.gt7telemetry.setup.settingKey
import com.gt7telemetry.setup.valueOf
import com.gt7telemetry.setup.withValue
import com.gt7telemetry.setup.SetupSheet
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

/**
 * The GT7 settings-sheet replica. Pick the car, declare the parts fitted,
 * and only the settings those parts unlock appear — the same gating rules
 * as the game's tuning shop. Saved per car; the sheet is pulled up
 * automatically when that car is driven and attached to every AI briefing.
 */
@Composable
fun SheetEditorScreen(
    viewModel: DashboardViewModel,
    onBack: () -> Unit,
) {
    val frame by TelemetryRepository.frame.collectAsStateWithLifecycle()
    val sheets by viewModel.setupSheets.collectAsStateWithLifecycle()
    val catalogRevision by viewModel.catalogRevision.collectAsStateWithLifecycle()

    // The car being edited: explicit pick > live car > first saved sheet.
    var carOrdinal by remember {
        mutableStateOf(viewModel.editorCarOrdinal ?: frame?.carOrdinal?.takeIf { it != 0 }
            ?: viewModel.setupSheets.value.keys.firstOrNull())
    }
    // Bump to reset every text field (car switch, prefill).
    var epoch by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf(loadDraft(carOrdinal, sheets, catalogRevision)) }
    var showPicker by remember { mutableStateOf(false) }
    var savedFlash by remember { mutableStateOf(false) }
    var lastScan by remember { mutableStateOf<SetupScan.Applied?>(null) }

    fun switchCar(ordinal: Int) {
        carOrdinal = ordinal
        viewModel.editorCarOrdinal = ordinal
        draft = loadDraft(ordinal, sheets, catalogRevision)
        lastScan = null
        epoch++
    }

    Column(Modifier.fillMaxSize().background(Palette.Asphalt).systemBarsPadding().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Pill("‹ BACK", onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Text("SETUP SHEET", color = Palette.Paint, fontSize = 14.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Pill(if (savedFlash) "SAVED ✓" else "SAVE", accent = true) {
                draft?.let { viewModel.saveSetupSheet(it); savedFlash = true }
            }
        }
        Spacer(Modifier.height(10.dp))

        val d = draft
        // Fill the drivetrain from telemetry once it's been measured for this car.
        val probeNow = SetupProbe.setup.collectAsStateWithLifecycle().value
        LaunchedEffect(probeNow?.drivetrain, probeNow?.gearRatios, d?.carOrdinal) {
            var cur = draft ?: return@LaunchedEffect
            val probe = probeNow?.takeIf { it.carOrdinal == cur.carOrdinal } ?: return@LaunchedEffect
            var changed = false
            if (cur.parts.drivetrain == SetupSheet.Drivetrain.UNKNOWN && probe.drivetrain != SetupSheet.Drivetrain.UNKNOWN) {
                cur = cur.copy(parts = cur.parts.copy(drivetrain = probe.drivetrain)); changed = true
            }
            // GT7 broadcasts the fitted gear ratios exactly — no photo needed. (The Final
            // Gear is only estimated from rpm vs wheel speed, so it still comes from a scan.)
            val fitted = probe.gearRatios.map { r -> r.takeIf { it > 0.05 }?.let { Math.round(it * 1000.0) / 1000.0 } }
            if (fitted.any { it != null } && cur.isAdjustable(Gt7Setting.GEAR_1)) {
                val gears = List(8) { fitted.getOrNull(it) }
                if (gears != cur.transmission.gears) {
                    cur = cur.copy(transmission = cur.transmission.copy(gears = gears)); changed = true
                }
            }
            if (changed) { draft = cur; savedFlash = false; epoch++ }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {

            // ---- Car ------------------------------------------------------
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Label("CAR")
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            d?.carName?.ifBlank { null }
                                ?: carOrdinal?.let { "Car #$it" } ?: "No car selected",
                            color = Palette.Paint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Pill("CHANGE CAR") { showPicker = true }
                    }
                    val liveOrdinal = frame?.carOrdinal?.takeIf { it != 0 }
                    if (liveOrdinal != null && liveOrdinal != carOrdinal) {
                        Spacer(Modifier.height(6.dp))
                        Pill("USE CURRENT CAR (${CarCatalog.lookup(liveOrdinal)?.name ?: "#$liveOrdinal"})") {
                            switchCar(liveOrdinal)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            if (d == null) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Pick a car to start its setup sheet — drive it once, or use CHANGE CAR to search the catalog.",
                            color = Palette.InkDim, fontSize = 13.sp)
                    }
                }
            } else {
                fun update(next: SetupSheet) { draft = next; savedFlash = false }

                // ---- Scan GT7's settings screen ----------------------------
                ScanCard(
                    viewModel = viewModel,
                    lastScan = lastScan,
                    draft = d,
                    onScanned = { applied ->
                        update(applied.sheet)
                        lastScan = applied
                        epoch++
                    },
                )

                // Sections and rows follow GT7's own Car Settings order. Every row is
                // driven by the Gt7Setting catalogue, so a setting this car's GT7
                // settings screen showed as fixed (via a scan) simply doesn't appear.
                fun row(st: Gt7Setting) = @Composable { GameRow(st, d, epoch, ::update) }

                // ---- Tyres (top of GT7's settings screen) -------------------
                SheetCard("TYRES") {
                    TyrePicker("Front", d.tyres.front) { c ->
                        // Picking the front also sets the rear while they match — the usual case.
                        val rear = if (d.tyres.rear == null || d.tyres.rear == d.tyres.front) c else d.tyres.rear
                        update(d.copy(tyres = SetupSheet.Tyres(c, rear)))
                    }
                    Spacer(Modifier.height(8.dp))
                    TyrePicker("Rear", d.tyres.rear) { c -> update(d.copy(tyres = d.tyres.copy(rear = c))) }
                }

                // ---- Suspension --------------------------------------------
                SheetCard("SUSPENSION") {
                    KindChips(SetupSheet.SuspensionKind.entries.map { it.label },
                        d.parts.suspension.ordinal) { i ->
                        update(d.copy(parts = d.parts.copy(suspension = SetupSheet.SuspensionKind.entries[i])))
                    }
                    FixedNote(d, Gt7Section.SUSPENSION, ::update)
                    listOf(Gt7Setting.BODY_HEIGHT, Gt7Setting.ANTI_ROLL_BAR, Gt7Setting.DAMPING_COMPRESSION,
                        Gt7Setting.DAMPING_EXPANSION, Gt7Setting.NATURAL_FREQUENCY, Gt7Setting.NEGATIVE_CAMBER,
                        Gt7Setting.TOE_ANGLE).forEach { row(it)() }
                }

                // ---- Differential ------------------------------------------
                SheetCard("DIFFERENTIAL GEAR") {
                    val dt = d.parts.drivetrain
                    Text(
                        if (dt == SetupSheet.Drivetrain.UNKNOWN) "Drivetrain: not detected yet — drive a few laps and it's measured from wheel slip, or pick it:"
                        else "Drivetrain: ${dt.label}",
                        color = Palette.InkDim, fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    KindChips(listOf("RWD", "FWD", "AWD"),
                        when (dt) { SetupSheet.Drivetrain.RWD -> 0; SetupSheet.Drivetrain.FWD -> 1; SetupSheet.Drivetrain.AWD -> 2; else -> -1 }) { i ->
                        update(d.copy(parts = d.parts.copy(drivetrain = listOf(
                            SetupSheet.Drivetrain.RWD, SetupSheet.Drivetrain.FWD, SetupSheet.Drivetrain.AWD)[i])))
                    }
                    KindChips(SetupSheet.DiffKind.entries.map { it.label },
                        d.parts.differential.ordinal) { i ->
                        update(d.copy(parts = d.parts.copy(differential = SetupSheet.DiffKind.entries[i])))
                    }
                    FixedNote(d, Gt7Section.DIFFERENTIAL, ::update)
                    // A two-wheel-drive car only has the driven axle's LSD (GT7 greys the other out).
                    listOf(Gt7Setting.LSD_INITIAL, Gt7Setting.LSD_ACCEL, Gt7Setting.LSD_BRAKING,
                        Gt7Setting.TORQUE_DISTRIBUTION).forEach { row(it)() }
                }

                // ---- Aero --------------------------------------------------
                SheetCard("AERODYNAMICS") {
                    // In a photo GT7 draws fixed downforce exactly like adjustable downforce,
                    // so the driver answers this once per car.
                    val dfSays = listOf(Axle.FRONT, Axle.REAR).map { d.gameSays(Gt7Setting.DOWNFORCE, it) }
                    Text("Can this car adjust Downforce in GT7?", color = Palette.Ink, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    KindChips(listOf("Yes", "No — fixed"),
                        when { dfSays.all { it == false } -> 1; dfSays.any { it == true } -> 0; else -> -1 }) { i ->
                        val adjustable = i == 0
                        update(d.copy(
                            availability = d.availability + listOf(Axle.FRONT, Axle.REAR).associate { settingKey(Gt7Setting.DOWNFORCE, it) to adjustable },
                            parts = d.parts.copy(frontAero = adjustable, rearWing = adjustable),
                        ))
                    }
                    val aeroFixed = Axle.entries.filter { it != Axle.NONE }.all { d.gameSays(Gt7Setting.DOWNFORCE, it) == false }
                    if (!aeroFixed) {
                        ToggleRow("Front downforce adjustable", d.parts.frontAero) {
                            update(d.copy(parts = d.parts.copy(frontAero = it)))
                        }
                        ToggleRow("Rear wing fitted", d.parts.rearWing) {
                            update(d.copy(parts = d.parts.copy(rearWing = it)))
                        }
                    }
                    FixedNote(d, Gt7Section.AERODYNAMICS, ::update)
                    row(Gt7Setting.DOWNFORCE)()
                }

                // ---- ECU · Performance Adjustment -------------------------
                SheetCard("ECU · PERFORMANCE ADJUSTMENT") {
                    KindChips(SetupSheet.ForcedInduction.entries.map { it.label },
                        d.parts.forcedInduction.ordinal) { i ->
                        update(d.copy(parts = d.parts.copy(forcedInduction = SetupSheet.ForcedInduction.entries[i])))
                    }
                    ToggleRow("ECU / power restrictor fitted", d.parts.ecuTuned) {
                        update(d.copy(parts = d.parts.copy(ecuTuned = it)))
                    }
                    ToggleRow("Ballast fitted", d.parts.ballastFitted) {
                        update(d.copy(parts = d.parts.copy(ballastFitted = it)))
                    }
                    FixedNote(d, Gt7Section.ECU, ::update); FixedNote(d, Gt7Section.PERFORMANCE, ::update)
                    listOf(Gt7Setting.ECU_OUTPUT, Gt7Setting.BALLAST, Gt7Setting.BALLAST_POSITION,
                        Gt7Setting.POWER_RESTRICTOR).forEach { row(it)() }
                }

                // ---- Transmission ------------------------------------------
                SheetCard("TRANSMISSION") {
                    KindChips(SetupSheet.TransmissionKind.entries.map { it.label },
                        d.parts.transmission.ordinal) { i ->
                        update(d.copy(parts = d.parts.copy(transmission = SetupSheet.TransmissionKind.entries[i])))
                    }
                    FixedNote(d, Gt7Section.TRANSMISSION, ::update)
                    if (d.isAdjustable(Gt7Setting.GEAR_1)) {
                        Text("Gear ratios fill in by themselves from telemetry once you've driven this car — no photo needed. " +
                            "The Final Gear needs a photo of the Transmission page.",
                            color = Palette.InkDim, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(vertical = 4.dp))
                    }
                    row(Gt7Setting.TOP_SPEED)()
                    // Gears two per row, then the Final Gear — GT7's order.
                    val gears = Gt7Setting.entries.filter { it.gearIndex != null }
                    gears.chunked(2).forEach { (a, b) -> GearPair(a, b, d, epoch, ::update) }
                    row(Gt7Setting.FINAL_GEAR)()
                }

                // ---- Brakes ------------------------------------------------
                SheetCard("BRAKES") {
                    ToggleRow("Brake balance controller fitted", d.parts.brakeBalanceController) {
                        update(d.copy(parts = d.parts.copy(brakeBalanceController = it)))
                    }
                    FixedNote(d, Gt7Section.BRAKES, ::update)
                    row(Gt7Setting.BRAKE_BALANCE)()
                }

                // ---- Driving assists ---------------------------------------
                SheetCard("DRIVING ASSISTS") {
                    Text("Set in GT7's driving options (quick menu), not on the settings sheet, so the scan can't read it. " +
                        "New cars start with the level you used last.",
                        color = Palette.InkDim, fontSize = 12.sp, lineHeight = 17.sp)
                    row(Gt7Setting.TRACTION_CONTROL)()
                }

                // ---- Notes -------------------------------------------------
                SheetCard("NOTES") {
                    TextRow("Anything else the engineer should know", epoch, d.notes) {
                        update(d.copy(notes = it))
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    if (showPicker) CarPickerDialog(
        catalogRevision = catalogRevision,
        onDismiss = { showPicker = false },
        onPick = { ordinal -> showPicker = false; switchCar(ordinal) },
    )
}

/** GT7's compounds as a compact grid: Comfort / Sports / Racing × Hard Medium Soft, then the specials. */
@Composable
private fun TyrePicker(axle: String, selected: SetupSheet.TyreCompound?, onPick: (SetupSheet.TyreCompound) -> Unit) {
    Text(axle, color = Palette.InkDim, fontSize = 11.sp)
    Spacer(Modifier.height(3.dp))
    val rows = listOf(
        "Comfort" to listOf(SetupSheet.TyreCompound.COMFORT_HARD, SetupSheet.TyreCompound.COMFORT_MEDIUM, SetupSheet.TyreCompound.COMFORT_SOFT),
        "Sports" to listOf(SetupSheet.TyreCompound.SPORTS_HARD, SetupSheet.TyreCompound.SPORTS_MEDIUM, SetupSheet.TyreCompound.SPORTS_SOFT),
        "Racing" to listOf(SetupSheet.TyreCompound.RACING_HARD, SetupSheet.TyreCompound.RACING_MEDIUM, SetupSheet.TyreCompound.RACING_SOFT),
        "Other" to listOf(SetupSheet.TyreCompound.INTERMEDIATE, SetupSheet.TyreCompound.HEAVY_WET, SetupSheet.TyreCompound.DIRT),
    )
    rows.forEach { (group, compounds) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(group, color = Palette.InkMute, fontSize = 11.sp, modifier = Modifier.width(64.dp))
            compounds.forEach { c ->
                val isSel = c == selected
                Row(
                    Modifier.weight(1f).padding(horizontal = 2.dp)
                        .background(if (isSel) Palette.Amber.copy(alpha = 0.18f) else Palette.Carbon2, RoundedCornerShape(6.dp))
                        .clickable { onPick(c) }.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(if (group == "Other") c.label else c.label.substringAfter(": "),
                        color = if (isSel) Palette.Amber else Palette.Ink, fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** Short field label for a single-value setting. */
private fun shortLabel(s: Gt7Setting): String = when (s) {
    Gt7Setting.TOP_SPEED -> "KM/H"
    Gt7Setting.FINAL_GEAR -> "FINAL GEAR"
    Gt7Setting.TORQUE_DISTRIBUTION -> "FRONT %"
    Gt7Setting.TRACTION_CONTROL -> "TC"
    else -> s.unit.ifEmpty { "VALUE" }.uppercase()
}

/** Writes a value without flipping part chips (the row is only shown when the part allows it). */
private fun SetupSheet.typed(s: Gt7Setting, axle: Axle, v: Double?): SetupSheet =
    withValue(s, axle, v).copy(parts = parts)

/**
 * One GT7 setting as a row: its GT7 name and unit, this car's range when a
 * scan saw it, and a field per axle the car can actually adjust.
 */
@Composable
private fun GameRow(s: Gt7Setting, d: SetupSheet, epoch: Int, update: (SetupSheet) -> Unit) {
    val axles = s.axles.filter { d.isAdjustable(s, it) }
    if (axles.isEmpty()) return
    val unit = when (s) {
        Gt7Setting.ANTI_ROLL_BAR -> "Lv"
        Gt7Setting.TORQUE_DISTRIBUTION -> "front %, e.g. 30 = 30:70"
        else -> s.unit
    }
    val range = axles.firstNotNullOfOrNull { d.rangeFor(s, it) }
    val label = s.gt7Name + (if (unit.isNotEmpty()) " ($unit)" else "") +
        (range?.let { " · range ${s.formatValue(it.min)}–${s.formatValue(it.max)}" } ?: "")
    fun fieldLabel(a: Axle) = when (a) { Axle.FRONT -> "F"; Axle.REAR -> "R"; Axle.NONE -> shortLabel(s) }
    val first = axles[0]
    val second = axles.getOrNull(1)
    // A photo can't show that a value is locked when GT7 draws it like any other
    // (e.g. Downforce on a car without aero parts) — let the driver say so once.
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.weight(1f))
        Text("Fixed on this car?", color = Palette.InkMute, fontSize = 11.sp,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                update(d.copy(availability = d.availability + axles.associate { settingKey(s, it) to false }))
            }.padding(horizontal = 6.dp, vertical = 4.dp))
    }
    // Small fixed scales (Traction Control 0–5, Anti-Roll Bar 1–10, Brake Balance −5…+5)
    // are picked, not typed — only the levels GT7 offers can be chosen.
    if (s in DISCRETE) {
        Text(label, color = Palette.InkDim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        axles.forEach { ax ->
            val r = d.rangeFor(s, ax)
            val lo = (r?.min ?: s.min).toInt(); val hi = (r?.max ?: s.max).toInt()
            StepChips(if (ax == Axle.NONE) null else fieldLabel(ax), (lo..hi).toList(),
                d.valueOf(s, ax)?.toInt(), format = { v -> if (s == Gt7Setting.TRACTION_CONTROL && v == 0) "Off" else v.toString() }) { v ->
                update(d.typed(s, ax, v?.toDouble()))
            }
        }
        return
    }
    val lo = { ax: Axle -> d.rangeFor(s, ax)?.min ?: s.min }
    val hi = { ax: Axle -> d.rangeFor(s, ax)?.max ?: s.max }
    FRRow(label, epoch, d.valueOf(s, first), second?.let { d.valueOf(s, it) },
        labels = fieldLabel(first) to (second?.let { fieldLabel(it) } ?: ""),
        validA = { it in lo(first)..hi(first) },
        validB = { v -> second == null || v in lo(second)..hi(second) }) { a, b ->
        var n = d.typed(s, first, a)
        if (second != null) n = n.typed(s, second, b)
        update(n)
    }
}

private val DISCRETE = setOf(Gt7Setting.TRACTION_CONTROL, Gt7Setting.ANTI_ROLL_BAR, Gt7Setting.BRAKE_BALANCE)

/** A row of level chips; tapping the selected one clears it. */
@Composable
private fun StepChips(axleLabel: String?, values: List<Int>, selected: Int?, format: (Int) -> String, onPick: (Int?) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (axleLabel != null) Text(axleLabel, color = Palette.InkMute, fontSize = 11.sp, modifier = Modifier.width(18.dp))
        values.forEach { v ->
            val isSel = v == selected
            Box(
                Modifier.weight(1f).padding(horizontal = 1.5.dp).heightIn(min = 36.dp)
                    .background(if (isSel) Palette.Amber.copy(alpha = 0.22f) else Palette.Carbon2, RoundedCornerShape(6.dp))
                    .clickable { onPick(if (isSel) null else v) },
                contentAlignment = Alignment.Center,
            ) {
                Text(format(v), color = if (isSel) Palette.Amber else Palette.Ink, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** Two gears side by side (each only if this car has it adjustable). */
@Composable
private fun GearPair(a: Gt7Setting, b: Gt7Setting, d: SetupSheet, epoch: Int, update: (SetupSheet) -> Unit) {
    val showA = d.isAdjustable(a); val showB = d.isAdjustable(b)
    if (!showA && !showB) return
    if (!showB) { GameRow(a, d, epoch, update); return }
    FRRow("${a.gt7Name} / ${b.gt7Name}", epoch, d.valueOf(a, Axle.NONE), d.valueOf(b, Axle.NONE),
        labels = a.gt7Name.substringBefore(' ') to b.gt7Name.substringBefore(' ')) { x, y ->
        update(d.typed(a, Axle.NONE, x).typed(b, Axle.NONE, y))
    }
}

/** "Fixed on this car" — settings GT7 showed greyed out, so they're hidden. */
@Composable
private fun FixedNote(d: SetupSheet, section: Gt7Section, update: ((SetupSheet) -> Unit)? = null) {
    val fixed = Gt7Setting.entries.filter { it.section == section }
        .flatMap { s -> s.axles.filter { d.gameSays(s, it) == false }.map { a ->
            s.label(a) + (d.valueOf(s, a)?.let { v -> " ${s.formatWithUnit(v)}" } ?: "")
        } }
    if (fixed.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Fixed on this car: ${fixed.joinToString(", ")}",
            color = Palette.InkDim, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
        if (update != null) Text("UNDO", color = Palette.Amber, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                val keys = Gt7Setting.entries.filter { it.section == section }
                    .flatMap { st -> st.axles.map { settingKey(st, it) } }.toSet()
                update(d.copy(availability = d.availability.filterKeys { it !in keys }))
            }.padding(horizontal = 8.dp, vertical = 6.dp))
    }
}

private fun ordinal(n: Int): String = n.toString() + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

/**
 * Photograph (or pick screenshots of) GT7's Car Settings pages; one vision
 * request reads every value into the draft. Photos queue up first so all
 * pages go in one request; nothing is saved until the driver taps SAVE.
 */
@Composable
private fun ScanCard(
    viewModel: DashboardViewModel,
    lastScan: SetupScan.Applied?,
    draft: SetupSheet,
    onScanned: (SetupScan.Applied) -> Unit,
) {
    val context = LocalContext.current
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf(listOf<Uri>()) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(8)) { uris ->
        pending = (pending + uris).distinct().take(8)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = cameraUri
        if (ok && u != null) pending = (pending + u).take(8)
    }
    fun newCameraUri(): Uri {
        val dir = File(context.cacheDir, "scans").apply { mkdirs() }
        val f = File(dir, "gt7-settings-${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.updates", f)
    }

    SheetCard("SCAN GT7'S SETTINGS SCREEN") {
        Text("Photograph each page of the Car Settings screen (or pick PS5 screenshots). " +
            "Every value is read in one request, then you check it and tap SAVE.",
            color = Palette.InkDim, fontSize = 12.sp, lineHeight = 17.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("TAKE PHOTO") { newCameraUri().also { cameraUri = it; camera.launch(it) } }
            Pill("FROM GALLERY") {
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            if (pending.isNotEmpty()) Pill("CLEAR") { pending = emptyList() }
        }
        when (val s = scanState) {
            is DashboardViewModel.ScanState.Working -> {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Palette.Amber, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Reading ${s.photos} photo${if (s.photos == 1) "" else "s"}…", color = Palette.Ink, fontSize = 13.sp)
                }
            }
            is DashboardViewModel.ScanState.Error -> {
                Spacer(Modifier.height(10.dp))
                Text(s.message, color = Palette.Bad, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Pill("OK") { viewModel.dismissScanError() }
            }
            DashboardViewModel.ScanState.Idle -> if (pending.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Pill("READ ${pending.size} PHOTO${if (pending.size == 1) "" else "S"}", accent = true) {
                    val uris = pending
                    viewModel.scanSetup(uris, draft) { applied -> pending = emptyList(); onScanned(applied) }
                }
            }
        }
        lastScan?.let { a ->
            Spacer(Modifier.height(10.dp))
            val tyreText = if (a.tyresRead > 0) " and the tyres" else ""
            Text("Read ${a.changed.size} value${if (a.changed.size == 1) "" else "s"}$tyreText — check them below, then SAVE.",
                color = Palette.Good, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            a.unreadableNotes.forEach {
                val plain = it.startsWith("Fixed on this car") || it.contains("— ignored")
                Text(if (plain) it else "Couldn't read: $it",
                    color = if (it.startsWith("Fixed on this car")) Palette.InkDim else Palette.Amber,
                    fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }
}

private fun loadDraft(
    ordinal: Int?,
    sheets: Map<Int, SetupSheet>,
    @Suppress("UNUSED_PARAMETER") catalogRevision: Int,
): SetupSheet? {
    if (ordinal == null) return null
    sheets[ordinal]?.let { return it }
    val name = CarCatalog.lookup(ordinal)?.name ?: ""
    // Traction Control is a driving option, not a car setting, and drivers keep it
    // the same across cars — start a new sheet with the level used most recently.
    val lastTc = sheets.values.filter { it.assists.tractionControl != null }
        .maxByOrNull { it.updatedAtMs }?.assists?.tractionControl
    return SetupSheet(carOrdinal = ordinal, carName = name,
        assists = SetupSheet.Assists(tractionControl = lastTc))
}

// ---------------------------------------------------------------------------
// Building blocks
// ---------------------------------------------------------------------------

@Composable
private fun SheetCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Label(title)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun KindChips(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    labels.chunked(2).forEachIndexed { rowIdx, row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            row.forEachIndexed { colIdx, label ->
                val i = rowIdx * 2 + colIdx
                val isSel = i == selected
                Row(
                    Modifier.weight(1f).padding(horizontal = 2.dp)
                        .background(if (isSel) Palette.Amber.copy(alpha = 0.18f) else Palette.Carbon2,
                            RoundedCornerShape(6.dp))
                        .clickable { onPick(i) }
                        .padding(vertical = 7.dp, horizontal = 6.dp),
                ) {
                    Text(label, color = if (isSel) Palette.Amber else Palette.Ink,
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    Spacer(Modifier.height(4.dp))
}

/** Front/rear numeric pair. One-way binding: the fields own their text. */
@Composable
private fun FRRow(
    label: String,
    epoch: Int,
    front: Double?,
    rear: Double?,
    labels: Pair<String, String> = "F" to "R",
    validA: (Double) -> Boolean = { true },
    validB: (Double) -> Boolean = { true },
    onChange: (Double?, Double?) -> Unit,
) {
    var fVal by remember(epoch) { mutableStateOf(front) }
    var rVal by remember(epoch) { mutableStateOf(rear) }
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, color = Palette.InkDim, fontSize = 11.sp)
        Spacer(Modifier.height(3.dp))
        Row {
            NumField(labels.first, epoch, front, Modifier.weight(1f), validA) { fVal = it; onChange(fVal, rVal) }
            Spacer(Modifier.width(8.dp))
            if (labels.second.isNotEmpty())
                NumField(labels.second, epoch, rear, Modifier.weight(1f), validB) { rVal = it; onChange(fVal, rVal) }
            else Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun FRRowInt(
    label: String,
    epoch: Int,
    front: Int?,
    rear: Int?,
    labels: Pair<String, String> = "F" to "R",
    onChange: (Int?, Int?) -> Unit,
) = FRRow(label, epoch, front?.toDouble(), rear?.toDouble(), labels) { f, r ->
    onChange(f?.toInt(), r?.toInt())
}

@Composable
private fun NumField(
    label: String,
    epoch: Int,
    initial: Double?,
    modifier: Modifier,
    valid: (Double) -> Boolean = { true },
    onValue: (Double?) -> Unit,
) {
    var text by remember(epoch) {
        mutableStateOf(initial?.let {
            if (it % 1.0 == 0.0) it.toLong().toString() else String.format(Locale.US, "%s", it)
        } ?: "")
    }
    val parsed = text.trim().toDoubleOrNull()
    // Out-of-range values are shown in red and never stored — only values GT7 allows.
    val bad = parsed != null && !valid(parsed)
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            val v = t.trim().toDoubleOrNull()
            onValue(if (v != null && valid(v)) v else null)
        },
        modifier = modifier,
        singleLine = true,
        isError = bad,
        label = { Text(if (bad) "$label · out of range" else label, fontSize = 10.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun TextRow(label: String, epoch: Int, initial: String, onValue: (String) -> Unit) {
    var text by remember(epoch) { mutableStateOf(initial) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onValue(it) },
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        label = { Text(label, fontSize = 10.sp) },
    )
}

@Composable
private fun ToggleRow(label: String, value: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .background(Palette.Carbon2, RoundedCornerShape(6.dp))
            .clickable { onToggle(!value) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Palette.Ink, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(if (value) "FITTED" else "—",
            color = if (value) Palette.Amber else Palette.InkMute,
            fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CarPickerDialog(
    catalogRevision: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val results = remember(query, catalogRevision) {
        if (query.length >= 2) CarCatalog.search(query) else emptyList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Choose a car") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search the ${if (catalogRevision > 0) "catalog" else "catalog (loading…)"}") },
                    placeholder = { Text("e.g. GT3 RS, Supra, 787B") },
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.height(280.dp)) {
                    items(results, key = { it.first }) { (ordinal, info) ->
                        Text(
                            info.name,
                            fontSize = 14.sp,
                            modifier = Modifier.fillMaxWidth()
                                .clickable { onPick(ordinal) }
                                .padding(vertical = 9.dp, horizontal = 4.dp),
                        )
                    }
                }
            }
        },
    )
}
