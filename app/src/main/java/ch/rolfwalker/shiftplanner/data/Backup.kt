package ch.rolfwalker.shiftplanner.data

import android.content.Context
import android.util.Base64
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.DayWish
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Shift
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.ShiftSwap
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.TimeEntry
import ch.rolfwalker.shiftplanner.core.VacationPlan
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/*
 * Backup (JSON) and CSV export of the shifts; restoring merges (port of BackupService.swift).
 * The JSON is the iOS `BackupFile` (same field names, JSONEncoder with .prettyPrinted + .sortedKeys + .iso8601),
 * so a backup from the iPhone restores on Android and vice versa.
 */

@Serializable
data class BackupFile(
    val app: String = "Shiftplanner",
    val version: Int = 1,
    /** ISO 8601 without fractional seconds in UTC ("2026-12-01T17:30:00Z"), as Swift's `.iso8601` strategy writes it. */
    val exportedAt: String = isoNow(),
    val shiftTypes: List<TypeEntry> = emptyList(),
    val shifts: List<ShiftEntry> = emptyList(),
    val wishes: List<WishEntry>? = null,
    val swaps: List<SwapEntry>? = null,
    val timeEntries: List<TimeEntryItem>? = null,
    val vacations: List<VacationItem>? = null,
) {
    @Serializable
    data class TypeEntry(
        val uuid: String,
        val code: String = "",
        val name: String = "",
        val startTime: String? = null,
        val endTime: String? = null,
        val breakMinutes: Int = 0,
        val allDay: Boolean = false,
        val colorHex: String = "#888888",
        val sceneDescription: String = "",
        val showCodeInImage: Boolean = false,
        val sortOrder: Int = 0,
        val imageBase64: String? = null,
    )

    @Serializable
    data class ShiftEntry(val date: String, @SerialName("typeUUID") val typeUUID: String)

    @Serializable
    data class WishEntry(val date: String, val kind: String = DayWish.OFF, val note: String = "")

    @Serializable
    data class SwapEntry(val date: String, val partner: String = "", val gaveCode: String = "", val tookCode: String = "", val note: String = "")

    @Serializable
    data class TimeEntryItem(
        val date: String,
        val startMinutes: Int,
        val endMinutes: Int,
        val breakMinutes: Int = 0,
        val note: String = "",
        val confirmedAsPlanned: Boolean = false,
        val adjustMinutes: Int? = null,
    )

    @Serializable
    data class VacationItem(val title: String = "", val startDate: String, val endDate: String, val status: String = VacationPlan.PLANNED, val note: String = "")

    companion object {
        fun isoNow(): String = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC).format(Instant.now())
    }
}

class BackupException(message: String) : Exception(message)

object Backup {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true; isLenient = true }

    fun make(includeImages: Boolean): BackupFile {
        val d = Store.data
        val typesById = d.shiftTypes.associateBy { it.uuid }
        return BackupFile(
            shiftTypes = Store.types.map { t ->
                BackupFile.TypeEntry(
                    uuid = t.uuid, code = t.code, name = t.name, startTime = t.startTime, endTime = t.endTime, breakMinutes = t.breakMinutes,
                    allDay = t.allDay, colorHex = t.colorHex, sceneDescription = t.sceneDescription, showCodeInImage = t.showCodeInImage,
                    sortOrder = t.sortOrder,
                    imageBase64 = if (includeImages && t.hasImage) ShiftImages.bytes(t.uuid)?.let { Base64.encodeToString(it, Base64.NO_WRAP) } else null,
                )
            },
            shifts = d.shifts.filter { it.typeUuid in typesById }.map { BackupFile.ShiftEntry(it.date, it.typeUuid) }.sortedBy { it.date },
            wishes = d.wishes.map { BackupFile.WishEntry(it.date, it.kind, it.note) }.sortedBy { it.date },
            swaps = d.swaps.map { BackupFile.SwapEntry(it.date, it.partner, it.gaveCode, it.tookCode, it.note) }.sortedBy { it.date },
            timeEntries = d.timeEntries.map {
                BackupFile.TimeEntryItem(it.date, it.startMinutes, it.endMinutes, it.breakMinutes, it.note, it.confirmedAsPlanned, it.adjustMinutes)
            }.sortedBy { it.date },
            vacations = d.vacations.map { BackupFile.VacationItem(it.title, it.startDate, it.endDate, it.status, it.note) }.sortedBy { it.startDate },
        )
    }

    /** JSON text exactly like Swift's JSONEncoder (pretty printed, sorted keys, "key" : value, escaped slashes). */
    fun encode(backup: BackupFile): String = AppleJson.print(json.encodeToJsonElement(BackupFile.serializer(), backup))

    /** "Shiftplanner-Backup-yyyy-MM-dd.json" in the cache, ready to share. */
    fun write(context: Context, includeImages: Boolean): File {
        val f = File(FileShare.dir(context), "Shiftplanner-Backup-${DayKey.today}.json")
        f.writeText(encode(make(includeImages)))
        return f
    }

    /** CSV with semicolons (for Excel in Switzerland), date in the selected format. */
    fun writeCSV(context: Context): File {
        val lines = mutableListOf("Datum;Code;Name;Start;Ende;Pause (Min);Netto (Std)")
        val types = Store.data.shiftTypes.associateBy { it.uuid }
        for (s in Store.data.shifts.sortedBy { it.date }) {
            val t = types[s.typeUuid] ?: continue
            val d = DayKey.date(s.date) ?: continue
            lines += listOf(
                Fmt.date(d), t.code, t.name,
                if (t.allDay) "" else Fmt.clock(t.startTime ?: ""), if (t.allDay) "" else Fmt.clock(t.endTime ?: ""),
                t.breakMinutes.toString(), DayKey.hoursString(t.netHours),
            ).joinToString(";") { csvField(it) }
        }
        val f = File(FileShare.dir(context), "Shiftplanner-Schichten-${DayKey.today}.csv")
        f.writeText("﻿" + lines.joinToString("\n") + "\n")
        return f
    }

    private fun csvField(s: String) =
        if (s.contains(";") || s.contains("\"") || s.contains("\n")) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** True if the bytes look like a Shiftplanner backup (used for files opened from other apps). */
    fun looksLikeBackup(text: String): Boolean = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        o["app"]?.jsonPrimitive?.content == "Shiftplanner" && o.containsKey("shiftTypes") && o.containsKey("shifts")
    }.getOrDefault(false)

    fun decode(text: String): BackupFile {
        val b = runCatching { json.decodeFromString(BackupFile.serializer(), text) }.getOrNull()
        if (b == null || b.app != "Shiftplanner") throw BackupException(L("Die Datei ist kein gültiges Shiftplanner-Backup."))
        return b
    }

    /**
     * Merges a backup: shift types are matched by uuid (else code), shifts per day are overwritten; wishes per day replaced,
     * swaps and vacation blocks added unless identical, time entries per day replaced. Returns (new types, shifts).
     * Must run on the main thread (Store).
     */
    fun restore(text: String): Pair<Int, Int> {
        val backup = decode(text)
        val d = Store.data
        val types = d.shiftTypes.toMutableList()
        val byOld = HashMap<String, String>()   // backup type uuid → target uuid
        var created = 0
        for (e in backup.shiftTypes) {
            var i = types.indexOfFirst { it.uuid.equals(e.uuid, ignoreCase = true) }
            if (i < 0) i = types.indexOfFirst { it.code.equals(e.code, ignoreCase = true) }
            if (i < 0) {
                types += ShiftType(
                    uuid = e.uuid, code = e.code, name = e.name, startTime = e.startTime, endTime = e.endTime, breakMinutes = e.breakMinutes,
                    allDay = e.allDay, colorHex = e.colorHex, sceneDescription = e.sceneDescription, showCodeInImage = e.showCodeInImage,
                    sortOrder = e.sortOrder,
                )
                i = types.lastIndex
                created++
            }
            val target = types[i]
            if (!target.hasImage && !e.imageBase64.isNullOrEmpty()) {
                val bytes = runCatching { Base64.decode(e.imageBase64, Base64.DEFAULT) }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    ShiftImages.write(target.uuid, bytes)
                    types[i] = target.copy(imageVersion = System.currentTimeMillis())
                }
            }
            byOld[e.uuid.uppercase()] = types[i].uuid
        }

        val shifts = d.shifts.associateBy { it.date }.toMutableMap()
        var count = 0
        for (s in backup.shifts) {
            val target = byOld[s.typeUUID.uppercase()] ?: continue
            shifts[s.date] = Shift(date = s.date, typeUuid = target)
            count++
        }

        val wishes = d.wishes.toMutableList()
        for (w in backup.wishes.orEmpty()) {
            wishes.removeAll { it.date == w.date }
            wishes += DayWish(date = w.date, kind = w.kind, note = w.note)
        }

        val swaps = d.swaps.toMutableList()
        for (e in backup.swaps.orEmpty()) {
            if (swaps.none { it.date == e.date && it.partner == e.partner && it.gaveCode == e.gaveCode && it.tookCode == e.tookCode }) {
                swaps += ShiftSwap(date = e.date, partner = e.partner, gaveCode = e.gaveCode, tookCode = e.tookCode, note = e.note)
            }
        }

        val entries = d.timeEntries.associateBy { it.date }.toMutableMap()
        for (t in backup.timeEntries.orEmpty()) {
            entries[t.date] = TimeEntry(
                date = t.date, startMinutes = t.startMinutes, endMinutes = t.endMinutes, breakMinutes = t.breakMinutes, note = t.note,
                confirmedAsPlanned = t.confirmedAsPlanned, adjustMinutes = t.adjustMinutes ?: 0,
            )
        }

        val vacations = d.vacations.toMutableList()
        for (v in backup.vacations.orEmpty()) {
            if (vacations.none { it.startDate == v.startDate && it.endDate == v.endDate && it.title == v.title }) {
                vacations += VacationPlan(title = v.title, startDate = v.startDate, endDate = v.endDate, status = v.status, note = v.note)
            }
        }

        Store.replaceAll(d.copy(
            shiftTypes = types, shifts = shifts.values.toList(), wishes = wishes, swaps = swaps,
            timeEntries = entries.values.toList(), vacations = vacations,
        ))
        return created to count
    }
}

/** Serializes JSON the way Foundation's JSONEncoder does with [.prettyPrinted, .sortedKeys]. */
internal object AppleJson {
    fun print(e: JsonElement): String = StringBuilder().also { write(it, e, 0) }.toString()

    private fun write(sb: StringBuilder, e: JsonElement, level: Int) {
        when (e) {
            is JsonObject -> {
                val entries = e.entries.filter { it.value !is JsonNull }.sortedBy { it.key }
                if (entries.isEmpty()) { sb.append("{\n\n").append(pad(level)).append("}"); return }
                sb.append("{\n")
                entries.forEachIndexed { i, (k, v) ->
                    sb.append(pad(level + 1)); string(sb, k); sb.append(" : "); write(sb, v, level + 1)
                    if (i < entries.lastIndex) sb.append(",")
                    sb.append("\n")
                }
                sb.append(pad(level)).append("}")
            }
            is JsonArray -> {
                if (e.isEmpty()) { sb.append("[\n\n").append(pad(level)).append("]"); return }
                sb.append("[\n")
                e.forEachIndexed { i, v ->
                    sb.append(pad(level + 1)); write(sb, v, level + 1)
                    if (i < e.lastIndex) sb.append(",")
                    sb.append("\n")
                }
                sb.append(pad(level)).append("]")
            }
            is JsonNull -> sb.append("null")
            is JsonPrimitive -> if (e.isString) string(sb, e.content) else sb.append(e.content)
        }
    }

    private fun pad(level: Int) = "  ".repeat(level)

    private fun string(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '/' -> sb.append("\\/")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
        }
        sb.append('"')
    }
}
