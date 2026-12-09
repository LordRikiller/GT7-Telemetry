package com.gt7telemetry.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gt7telemetry.engineer.Briefing
import com.gt7telemetry.engineer.SavedReport
import com.gt7telemetry.engineer.SetupChange
import com.gt7telemetry.engineer.SetupCheck
import com.gt7telemetry.logger.LapRecorder
import com.gt7telemetry.setup.Gt7Section
import com.gt7telemetry.setup.Gt7Setting
import com.gt7telemetry.setup.isAdjustable
import com.gt7telemetry.setup.valueOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The AI race engineer. Two views:
 *
 *  - START: the session, how much of the setup sheet is known (with Scan and
 *    Edit), one big Analyse button, and the last report.
 *  - REPORT: the engineer's answer as cards — "Body Height Adjustment · Front
 *    100 → 104 mm" — each with why / what you'll feel and Apply-to-sheet,
 *    then settings to check in GT7, then driving notes by corner.
 *
 * The API key and model live in Settings › AI engineer.
 */
@Composable
fun EngineerScreen(
    viewModel: DashboardViewModel,
    onBack: () -> Unit,
    onOpenLogger: () -> Unit,
    onOpenSheet: (carOrdinal: Int?) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val report by viewModel.lastReport.collectAsStateWithLifecycle()
    var showReport by remember { mutableStateOf(false) }
    val r = report
    if (showReport && r != null) {
        ReportView(viewModel, r, onBack = { showReport = false }, onOpenSheet = onOpenSheet)
    } else {
        StartView(viewModel, onBack, onOpenLogger, onOpenSheet, onOpenSettings, onShowReport = { showReport = true })
    }
}

// ---------------------------------------------------------------------------
// START
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartView(
    viewModel: DashboardViewModel,
    onBack: () -> Unit,
    onOpenLogger: () -> Unit,
    onOpenSheet: (Int?) -> Unit,
    onOpenSettings: () -> Unit,
    onShowReport: () -> Unit,
) {
    val liveLaps by LapRecorder.laps.collectAsStateWithLifecycle()
    val source by viewModel.engineerSource.collectAsStateWithLifecycle()
    val laps = source?.laps ?: liveLaps
    val provider by viewModel.engineerProvider.collectAsStateWithLifecycle()
    val apiKey by viewModel.engineerApiKey.collectAsStateWithLifecycle()
    val model by viewModel.engineerModel.collectAsStateWithLifecycle()
    val state by viewModel.engineerState.collectAsStateWithLifecycle()
    val sheets by viewModel.setupSheets.collectAsStateWithLifecycle()
    val report by viewModel.lastReport.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val clean = laps.filter { !Briefing.isIncident(it) }
    val best = clean.minByOrNull { it.lapTimeS }
    val ordinal = laps.lastOrNull()?.carOrdinal
    val carName = com.gt7telemetry.car.CarCatalog.lookup(ordinal)?.name
        ?: ordinal?.takeIf { it != 0 }?.let { "Car #$it" }
    val track = remember(laps) { laps.lastOrNull()?.let { com.gt7telemetry.track.TrackStore.identify(it) } }
    val sheet = ordinal?.let { sheets[it] }
    val working = state is DashboardViewModel.EngineerState.Working
    val sessionLabel = source?.label ?: "Live session"

    Column(Modifier.fillMaxSize().background(Palette.Asphalt).systemBarsPadding().padding(12.dp)) {
        TopBar("RACE ENGINEER", "‹ DASH", onBack, "LAPS ›", onOpenLogger)
        Spacer(Modifier.height(10.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {

            // ---- Session --------------------------------------------------
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label(if (source != null) "STORED SESSION" else "LIVE SESSION")
                    if (laps.isEmpty()) {
                        Text("No laps yet — drive a few and the logger records them automatically.",
                            color = Palette.InkDim, fontSize = 14.sp)
                    } else {
                        Text(carName ?: "Unknown car", color = Palette.Paint, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(listOfNotNull(
                            track ?: "Track not named",
                            sheet?.tyres?.text,
                            best?.trackLengthM?.takeIf { it > 100 }?.let { String.format(Locale.US, "%.2f km", it / 1000) },
                        ).joinToString(" · "), color = Palette.InkDim, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatTile("Laps", "${laps.size}", Palette.Paint, Modifier.weight(1f))
                            StatTile("Clean", "${clean.size}", Palette.Good, Modifier.weight(1f))
                            StatTile("Best", best?.let { Fmt.lap(it.lapTimeS) } ?: "—", Palette.Paint, Modifier.weight(1f))
                        }
                        val incidents = laps.size - clean.size
                        if (incidents > 0) Text(
                            "$incidents lap${if (incidents == 1) "" else "s"} flagged as incidents (spins, crashes or invalid) — left out of the setup analysis.",
                            color = Palette.InkDim, fontSize = 12.sp)
                        if (source != null) Pill("USE LIVE SESSION INSTEAD") { viewModel.useLiveSession() }
                    }
                }
            }

            // ---- Setup sheet status ---------------------------------------
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Label("SETUP SHEET")
                    if (sheet == null || !sheet.hasAnyValues) {
                        Text("No setup sheet for this car yet. Without it the engineer can only say which way to move a setting, not the exact value.",
                            color = Palette.Ink, fontSize = 13.sp, lineHeight = 19.sp)
                    } else {
                        val adjustable = Gt7Setting.entries.filter { sheet.isAdjustable(it) && it.gearIndex == null }
                        val total = adjustable.sumOf { it.axles.size }
                        val known = adjustable.sumOf { s -> s.axles.count { sheet.valueOf(s, it) != null } }
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("$known / $total", color = Palette.Paint, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text("current values known", color = Palette.Ink, fontSize = 13.sp, modifier = Modifier.padding(bottom = 5.dp))
                        }
                        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Palette.Carbon2)) {
                            Box(Modifier.fillMaxWidth(if (total == 0) 0f else known.toFloat() / total).height(6.dp).background(Palette.Amber))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Gt7Section.entries.forEach { sec ->
                                val inSec = adjustable.filter { it.section == sec }
                                if (inSec.isEmpty()) return@forEach
                                val missing = inSec.sumOf { s -> s.axles.count { sheet.valueOf(s, it) == null } }
                                SectionChip(if (missing == 0) "✓ ${sec.title}" else "$missing missing · ${sec.title}", missing == 0)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WideButton("Scan GT7 screens", Modifier.weight(1f)) { onOpenSheet(ordinal) }
                        WideButton("Edit sheet", Modifier.weight(1f)) { onOpenSheet(ordinal) }
                    }
                }
            }

            // ---- How did it feel? ----------------------------------------
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Label("HOW DID IT FEEL?")
                    val feel by viewModel.driverFeel.collectAsStateWithLifecycle()
                    var draft by remember(feel) { mutableStateOf(feel) }
                    androidx.compose.material3.OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it; viewModel.setDriverFeel(it) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
                        placeholder = { Text("e.g. pushes wide mid-corner in the slow lefts, rear steps out on the exit of the hairpin, nervous under braking into turn 1",
                            fontSize = 13.sp, color = Palette.InkMute) },
                    )
                    Text("Your words go to the engineer as the main evidence; the telemetry is used to find and confirm each point.",
                        color = Palette.InkMute, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }

            // ---- Analyse --------------------------------------------------
            val needsKey = apiKey.isBlank()
            Box(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (clean.isNotEmpty() && !working) Palette.Amber else Palette.Carbon2)
                    .clickable(enabled = clean.isNotEmpty() && !working) {
                        // All laps go in: incidents are flagged in the briefing, so the
                        // engineer ignores them for setup but can still say where you spun.
                        if (needsKey) onOpenSettings() else viewModel.askEngineer(laps, sessionLabel, onShowReport)
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (working) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Palette.Amber, strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Your engineer is reading the telemetry…", color = Palette.Ink, fontSize = 15.sp)
                } else Text(
                    when {
                        clean.isEmpty() -> "Drive a clean lap to analyse"
                        needsKey -> "Add an API key to analyse"
                        else -> "Analyse ${clean.size} clean lap${if (clean.size == 1) "" else "s"}"
                    },
                    color = if (clean.isNotEmpty()) Palette.AmberInk else Palette.InkMute,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold,
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${provider.label.substringBefore(" (")} · ${model.ifBlank { provider.defaultModel }} · one request",
                    color = Palette.InkDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text("Share briefing", color = Palette.Amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = laps.isNotEmpty()) {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "GT7 race engineer briefing")
                            putExtra(Intent.EXTRA_TEXT, viewModel.buildShareableBriefing(laps))
                        }
                        context.startActivity(Intent.createChooser(send, "Send briefing to…"))
                    }.padding(horizontal = 6.dp, vertical = 8.dp))
            }

            (state as? DashboardViewModel.EngineerState.Error)?.let { e ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Couldn't get an analysis", color = Palette.Bad, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(e.message, color = Palette.InkDim, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        Pill("DISMISS") { viewModel.resetEngineer() }
                    }
                }
            }

            // ---- Last report ---------------------------------------------
            report?.let { rep ->
                Card(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onShowReport)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Label("LAST REPORT · ${rep.carName.uppercase()} · ${whenText(rep.createdAtMs)}")
                        if (rep.report.summary.isNotBlank())
                            Text(rep.report.summary, color = Palette.Paint, fontSize = 14.sp, lineHeight = 20.sp)
                        Text(countsText(rep) + " ›", color = Palette.Amber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// REPORT
// ---------------------------------------------------------------------------

@Composable
private fun ReportView(
    viewModel: DashboardViewModel,
    saved: SavedReport,
    onBack: () -> Unit,
    onOpenSheet: (Int?) -> Unit,
) {
    val context = LocalContext.current
    val rep = saved.report
    Column(Modifier.fillMaxSize().background(Palette.Asphalt).systemBarsPadding().padding(12.dp)) {
        TopBar("REPORT", "‹ ENGINEER", onBack, "SHARE", {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "GT7 setup changes — ${saved.carName}")
                putExtra(Intent.EXTRA_TEXT, reportAsText(saved))
            }
            context.startActivity(Intent.createChooser(send, "Share report…"))
        })
        Spacer(Modifier.height(10.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label(listOfNotNull(saved.carName, saved.trackName, saved.sessionLabel.takeIf { it.isNotBlank() },
                        whenText(saved.createdAtMs)).joinToString(" · ").uppercase())
                    Text(rep.summary.ifBlank { "No summary." }, color = Palette.Paint, fontSize = 16.sp, lineHeight = 23.sp)
                    if (saved.driverFeel.isNotBlank()) Text("You said: “${saved.driverFeel.trim()}”",
                        color = Palette.InkDim, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }

            if (rep.review.isNotEmpty()) {
                SectionHeading("SETUP REVIEW")
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                        com.gt7telemetry.engineer.ReviewGroup.entries.forEachIndexed { i, g ->
                            val item = rep.review[g.key] ?: return@forEachIndexed
                            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Line))
                            Row(Modifier.padding(vertical = 9.dp)) {
                                val (label, color) = when (item.verdict) {
                                    "CHANGE" -> "CHANGE" to Palette.Amber
                                    "CHECK" -> "CHECK" to Palette.Blue
                                    "NOT_ADJUSTABLE" -> "FIXED" to Palette.InkMute
                                    else -> "KEEP" to Palette.Good
                                }
                                Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(62.dp).padding(top = 2.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(g.title, color = Palette.Paint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    if (item.note.isNotBlank()) Text(item.note, color = Palette.Ink, fontSize = 13.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (rep.changes.isEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        if (rep.checks.isNotEmpty()) "No exact changes yet — the engineer needs your current values first. Scan or fill in the setup sheet, then analyse again."
                        else "No setup changes recommended for this session.",
                        color = Palette.Ink, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(14.dp))
                }
            }
            rep.changes.forEachIndexed { i, c ->
                if (i == 0) SectionHeading("DO THIS FIRST", Palette.Amber)
                if (i == 1) SectionHeading("THEN")
                ChangeCard(c, first = i == 0, applied = i in saved.applied) { viewModel.applyChange(i) }
            }

            if (rep.kept.isNotEmpty()) {
                SectionHeading("CHECKED AND KEPT")
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                        rep.kept.forEachIndexed { i, k ->
                            val st = k.gt7 ?: return@forEachIndexed
                            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Line))
                            Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(st.label(k.axleEnum), color = Palette.Paint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                if (k.reason.isNotBlank()) Text(k.reason, color = Palette.Ink, fontSize = 13.sp, lineHeight = 18.sp)
                            }
                        }
                    }
                }
            }

            if (rep.tyres.isNotBlank()) {
                SectionHeading("TYRES")
                Card(Modifier.fillMaxWidth()) {
                    Text(rep.tyres, color = Palette.Paint, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(14.dp))
                }
            }

            if (rep.checks.isNotEmpty()) {
                SectionHeading("CHECK THESE IN GT7 · CURRENT VALUE UNKNOWN")
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                        rep.checks.forEachIndexed { i, k ->
                            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Line))
                            CheckRow(k)
                        }
                    }
                }
                Pill("SCAN OR FILL IN THE SETUP SHEET ›", accent = true) { onOpenSheet(saved.carOrdinal) }
            }

            if (rep.driving.isNotEmpty()) {
                SectionHeading("YOUR DRIVING")
                rep.driving.forEach { d ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (d.where.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                                val id = d.where.substringBefore(' ').takeIf { it.matches(Regex("C\\d+")) }
                                if (id != null) {
                                    Text(id, color = Palette.AmberInk, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Amber)
                                            .padding(horizontal = 7.dp, vertical = 1.dp))
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(if (id != null) d.where.removePrefix(id).trim(' ', '·', '-', '—') else d.where,
                                    color = Palette.InkDim, fontSize = 13.sp)
                            }
                            Text(d.issue, color = Palette.Paint, fontSize = 14.sp, lineHeight = 20.sp)
                            if (d.fix.isNotBlank()) Text(d.fix, color = Palette.Ink, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                    }
                }
            }

            if (rep.caveats.isNotEmpty()) Text(rep.caveats.joinToString(" "),
                color = Palette.InkMute, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 2.dp))
            Text("Model: ${saved.model}", color = Palette.InkMute, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 2.dp))
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun ChangeCard(c: SetupChange, first: Boolean, applied: Boolean, onApply: () -> Unit) {
    val s = c.gt7 ?: return
    val axle = c.axleEnum
    Card(Modifier.fillMaxWidth().then(
        if (first) Modifier.border(1.5.dp, Palette.Amber, RoundedCornerShape(12.dp)) else Modifier)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s.section.title, color = Palette.InkDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(s.label(axle), color = Palette.Paint, fontSize = if (first) 17.sp else 16.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.formatWithUnit(c.current), color = Palette.InkDim, fontSize = if (first) 28.sp else 24.sp, fontWeight = FontWeight.SemiBold)
                Text("  →  ", color = Palette.Amber, fontSize = 20.sp)
                Text(s.formatWithUnit(c.recommended), color = Palette.Paint, fontSize = if (first) 32.sp else 27.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(s.formatDelta(c.current, c.recommended), color = Palette.Amber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Amber.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 4.dp))
            }
            if (c.why.isNotBlank()) LabelledText("Why", c.why)
            if (c.effect.isNotBlank()) LabelledText("You'll feel", c.effect)
            if (applied) {
                Text("✓ Applied to setup sheet", color = Palette.Good, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 8.dp))
            } else {
                Box(
                    Modifier.then(if (first) Modifier.fillMaxWidth() else Modifier).heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (first) Palette.Amber else Palette.Carbon2)
                        .clickable(onClick = onApply).padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (first) "Apply to setup sheet" else "Apply",
                        color = if (first) Palette.AmberInk else Palette.Paint, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun CheckRow(k: SetupCheck) {
    val s = k.gt7 ?: return
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text(k.direction, color = Palette.Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.width(60.dp).padding(top = 2.dp))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(s.label(k.axleEnum), color = Palette.Paint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (k.target.isNotBlank()) Text(k.target, color = Palette.Ink, fontSize = 13.sp, lineHeight = 18.sp)
            if (k.why.isNotBlank()) Text(k.why, color = Palette.InkDim, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

// ---------------------------------------------------------------------------
// Small pieces
// ---------------------------------------------------------------------------

@Composable
private fun TopBar(title: String, backLabel: String, onBack: () -> Unit, rightLabel: String?, onRight: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Pill(backLabel, onClick = onBack)
        Spacer(Modifier.width(10.dp))
        Text(title, color = Palette.Paint, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
            modifier = Modifier.weight(1f))
        if (rightLabel != null) Pill(rightLabel, onClick = onRight)
    }
}

@Composable
private fun StatTile(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(Palette.Carbon2).padding(horizontal = 10.dp, vertical = 8.dp)) {
        Text(label, color = Palette.InkDim, fontSize = 11.sp)
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun SectionChip(text: String, done: Boolean) {
    Text(text, color = if (done) Palette.Good else Palette.Amber, fontSize = 12.sp,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background((if (done) Palette.Good else Palette.Amber).copy(alpha = 0.12f))
            .padding(horizontal = 9.dp, vertical = 5.dp))
}

@Composable
private fun WideButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(Palette.Carbon2).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(text, color = Palette.Paint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SectionHeading(text: String, color: Color = Palette.InkMute) {
    Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(top = 4.dp, start = 2.dp))
}

@Composable
private fun LabelledText(label: String, text: String) {
    Text(buildAnnotatedString {
        withStyle(SpanStyle(color = Palette.Paint, fontWeight = FontWeight.Bold)) { append("$label · ") }
        append(text)
    }, color = Palette.Ink, fontSize = 13.sp, lineHeight = 19.sp)
}

private fun whenText(ms: Long): String =
    if (ms <= 0) "" else SimpleDateFormat("d MMM · h:mm a", Locale.getDefault()).format(Date(ms))

private fun countsText(s: SavedReport): String = listOfNotNull(
    s.report.changes.size.takeIf { it > 0 }?.let { "$it change${if (it == 1) "" else "s"}" },
    s.report.checks.size.takeIf { it > 0 }?.let { "$it to check" },
    s.report.driving.size.takeIf { it > 0 }?.let { "$it driving note${if (it == 1) "" else "s"}" },
).joinToString(" · ").ifBlank { "Open report" }

/** Plain text for the share sheet — readable in any messenger, no markdown. */
private fun reportAsText(s: SavedReport): String = buildString {
    val r = s.report
    appendLine("GT7 setup changes — ${s.carName}${s.trackName?.let { " at $it" } ?: ""}")
    if (r.summary.isNotBlank()) { appendLine(); appendLine(r.summary) }
    if (r.changes.isNotEmpty()) {
        appendLine(); appendLine("CHANGES")
        r.changes.forEachIndexed { i, c ->
            val st = c.gt7 ?: return@forEachIndexed
            appendLine("${i + 1}. ${st.section.title} › ${st.label(c.axleEnum)}: " +
                "${st.formatWithUnit(c.current)} → ${st.formatWithUnit(c.recommended)} (${st.formatDelta(c.current, c.recommended)})")
            if (c.why.isNotBlank()) appendLine("   Why: ${c.why}")
            if (c.effect.isNotBlank()) appendLine("   You'll feel: ${c.effect}")
        }
    }
    if (r.review.isNotEmpty()) {
        appendLine(); appendLine("SETUP REVIEW")
        com.gt7telemetry.engineer.ReviewGroup.entries.forEach { g ->
            val it = r.review[g.key] ?: return@forEach
            appendLine("- ${g.title}: ${it.verdict.lowercase().replace('_', ' ')} — ${it.note}")
        }
    }
    if (r.kept.isNotEmpty()) {
        appendLine(); appendLine("CHECKED AND KEPT")
        r.kept.forEach { k -> val st = k.gt7 ?: return@forEach; appendLine("- ${st.label(k.axleEnum)}: ${k.reason}") }
    }
    if (r.tyres.isNotBlank()) { appendLine(); appendLine("TYRES"); appendLine(r.tyres) }
    if (r.checks.isNotEmpty()) {
        appendLine(); appendLine("CHECK IN GT7")
        r.checks.forEach { k ->
            val st = k.gt7 ?: return@forEach
            appendLine("- ${k.direction.lowercase().replaceFirstChar { it.uppercase() }} ${st.label(k.axleEnum)}: ${k.target}")
        }
    }
    if (r.driving.isNotEmpty()) {
        appendLine(); appendLine("DRIVING")
        r.driving.forEach { d -> appendLine("- ${d.where}: ${d.issue} ${d.fix}".trim()) }
    }
}
