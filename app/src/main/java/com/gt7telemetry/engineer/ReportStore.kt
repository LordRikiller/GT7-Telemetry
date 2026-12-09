package com.gt7telemetry.engineer

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Keeps the most recent engineer report on disk, so leaving the screen or
 * restarting the app never throws away an analysis the driver paid for —
 * and the "applied" ticks survive while they work through the changes.
 */
object ReportStore {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var file: File? = null
    /** Copies in the app's external files dir (readable over USB/adb) — for reviewing reports. */
    private var exportDir: File? = null

    private val _last = MutableStateFlow<SavedReport?>(null)
    val last: StateFlow<SavedReport?> = _last.asStateFlow()

    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "engineer/last_report.json")
        file = f
        exportDir = context.getExternalFilesDir("engineer")
        _last.value = runCatching {
            if (f.exists()) json.decodeFromString(SavedReport.serializer(), f.readText()) else null
        }.getOrNull()
        _last.value?.let { export("last_report.json", json.encodeToString(SavedReport.serializer(), it)) }
    }

    /** Write a plain copy where a developer can read it without root (Android/data/<pkg>/files/engineer). */
    fun export(name: String, text: String) {
        val dir = exportDir ?: return
        runCatching { dir.mkdirs(); File(dir, name).writeText(text) }
    }

    fun save(report: SavedReport) {
        _last.value = report
        val f = file ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(json.encodeToString(SavedReport.serializer(), report))
            tmp.renameTo(f) || run { f.delete(); tmp.renameTo(f) }
        }
        export("last_report.json", json.encodeToString(SavedReport.serializer(), report))
    }

    fun clear() {
        _last.value = null
        file?.delete()
    }
}
