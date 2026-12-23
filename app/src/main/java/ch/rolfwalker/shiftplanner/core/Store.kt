package ch.rolfwalker.shiftplanner.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

/**
 * The app's data (replaces the SwiftData ModelContainer). Held in Compose state so every screen updates,
 * persisted as `files/data.json`. Widgets, receivers and workers run in the same process and read the same object.
 *
 * Every change calls [onChange] (debounced), which runs SyncCoordinator: notifications, alarms, calendar,
 * live notification, widgets – the same as `SyncCoordinator.run` on iOS.
 *
 * All mutations must happen on the main thread.
 */
object Store {
    private lateinit var file: File
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    var data by mutableStateOf(PlanData())
        private set

    /** Set by the app: called ~600 ms after the last change (like the `.task(id: syncID)` in RootView). */
    var onChange: (() -> Unit)? = null
    private val fire = Runnable { onChange?.invoke() }

    fun init(context: Context) {
        if (::file.isInitialized) return
        file = File(context.filesDir, "data.json")
        data = runCatching { AppJson.decodeFromString(PlanData.serializer(), file.readText()) }.getOrElse { PlanData() }
    }

    /** Re-read from disk (e.g. in a widget process after the app changed data). */
    fun reload() {
        data = runCatching { AppJson.decodeFromString(PlanData.serializer(), file.readText()) }.getOrElse { data }
    }

    private fun persist(new: PlanData, notify: Boolean = true, then: (() -> Unit)? = null) {
        data = new
        val text = AppJson.encodeToString(PlanData.serializer(), new)
        io.execute {
            val tmp = File(file.parentFile, "data.json.tmp")
            tmp.writeText(text)
            tmp.renameTo(file)
            then?.invoke()
        }
        if (notify) changed()
    }

    /** Schedules the side effects (debounced). */
    fun changed() {
        main.removeCallbacks(fire)
        main.postDelayed(fire, 600)
    }

    // ---- Derived views ------------------------------------------------------------------------------------------

    /** Shift types sorted like on iOS (sortOrder). */
    val types: List<ShiftType> get() = data.shiftTypes.sortedWith(compareBy({ it.sortOrder }, { it.createdAt }))
    fun type(uuid: String?): ShiftType? = uuid?.let { id -> data.shiftTypes.firstOrNull { it.uuid == id } }

    /** date → shift (one per day). */
    val shiftsByDate: Map<String, Shift> get() = data.shifts.associateBy { it.date }

    /** date → shift type of that day. */
    val typesByDate: Map<String, ShiftType>
        get() {
            val t = data.shiftTypes.associateBy { it.uuid }
            return buildMap { for (s in data.shifts) t[s.typeUuid]?.let { put(s.date, it) } }
        }

    /** The valid shifts (one per day, with type), sorted by date. Basis for notifications, alarms, calendar, widgets. */
    val current: List<PlannedShift>
        get() {
            val t = data.shiftTypes.associateBy { it.uuid }
            return data.shifts.mapNotNull { s -> t[s.typeUuid]?.let { PlannedShift(s, it) } }.sortedBy { it.date }
        }

    fun shift(key: String): PlannedShift? {
        val s = data.shifts.firstOrNull { it.date == key } ?: return null
        return type(s.typeUuid)?.let { PlannedShift(s, it) }
    }

    val timeEntriesByDate: Map<String, TimeEntry> get() = data.timeEntries.associateBy { it.date }
    fun timeEntry(key: String) = data.timeEntries.firstOrNull { it.date == key }
    val vacationsSorted: List<VacationPlan> get() = data.vacations.sortedBy { it.startDate }

    // ---- Shifts (ShiftStore) ------------------------------------------------------------------------------------

    /** Replaces the shift of the day (one entry per day). */
    fun assign(type: ShiftType, on: String) = assign(type.uuid, listOf(on))

    fun assign(typeUuid: String, days: Collection<String>) {
        val set = days.toSet()
        val keep = data.shifts.filterNot { it.date in set }
        persist(data.copy(shifts = keep + set.map { Shift(date = it, typeUuid = typeUuid) }))
    }

    fun clear(on: String) = clear(listOf(on))

    fun clear(days: Collection<String>) {
        val set = days.toSet()
        if (data.shifts.none { it.date in set }) return
        persist(data.copy(shifts = data.shifts.filterNot { it.date in set }))
    }

    /** Replaces many days at once (import, plan assistant). `null` clears the day. */
    fun applyPlan(assignments: Map<String, String?>) {
        val keep = data.shifts.filterNot { it.date in assignments.keys }
        val add = assignments.mapNotNull { (d, t) -> t?.let { Shift(date = d, typeUuid = it) } }
        persist(data.copy(shifts = keep + add))
    }

    /** Stores the calendar event id without triggering a new sync round. */
    fun setCalendarEventIds(ids: Map<String, Long?>) {
        if (ids.isEmpty()) return
        persist(data.copy(shifts = data.shifts.map { s -> if (s.date in ids) s.copy(calendarEventId = ids[s.date]) else s }), notify = false)
    }

    // ---- Shift types --------------------------------------------------------------------------------------------

    fun upsertType(type: ShiftType) {
        val list = data.shiftTypes.toMutableList()
        val i = list.indexOfFirst { it.uuid == type.uuid }
        if (i >= 0) list[i] = type else list += type.copy(sortOrder = (list.maxOfOrNull { it.sortOrder } ?: -1) + 1)
        persist(data.copy(shiftTypes = list))
    }

    /** Deletes the type and its shifts (cascade, like on iOS). */
    fun deleteType(uuid: String) {
        ShiftImages.delete(uuid)
        persist(data.copy(shiftTypes = data.shiftTypes.filterNot { it.uuid == uuid }, shifts = data.shifts.filterNot { it.typeUuid == uuid }))
    }

    fun reorderTypes(orderedUuids: List<String>) {
        val pos = orderedUuids.withIndex().associate { it.value to it.index }
        persist(data.copy(shiftTypes = data.shiftTypes.map { it.copy(sortOrder = pos[it.uuid] ?: it.sortOrder) }))
    }

    /** Saves a new image for the type (JPEG bytes) or removes it (null). */
    fun setImage(uuid: String, jpeg: ByteArray?) {
        val t = type(uuid) ?: return
        if (jpeg == null) ShiftImages.delete(uuid) else ShiftImages.write(uuid, jpeg)
        upsertType(t.copy(imageVersion = if (jpeg == null) 0 else System.currentTimeMillis()))
    }

    fun seedIfNeeded() {
        if (data.shiftTypes.isNotEmpty() || Settings.bool("didSeedShiftTypes")) return
        persist(data.copy(shiftTypes = ShiftTemplate.defaults()))
        Settings.set("didSeedShiftTypes", true)
    }

    /** Debug: fills the next weeks with a sample plan (iOS: -seedDemo). */
    fun seedDemo() {
        if (data.shiftTypes.isEmpty()) persist(data.copy(shiftTypes = ShiftTemplate.defaults()))
        val byCode = types.associateBy { it.code }
        val wanted = listOf("F2", "F2", "S2", "S2", "Frei", "Frei", "T", "T", "Frei", "Frei", "F2", "F2", "F2", "Ferien").filter { it in byCode }
        val pattern = wanted.ifEmpty { types.map { it.code } }
        if (pattern.isEmpty()) return
        val start = DayKey.monthStart(DayKey.todayDate)
        applyPlan((0 until 42).associate { i -> DayKey.key(start.plusDays(i.toLong())) to byCode[pattern[i % pattern.size]]?.uuid })
    }

    // ---- Wishes, swaps, time entries, vacations -----------------------------------------------------------------

    fun upsertWish(w: DayWish) = persist(data.copy(wishes = data.wishes.filterNot { it.uuid == w.uuid || it.date == w.date } + w))
    fun deleteWish(uuid: String) = persist(data.copy(wishes = data.wishes.filterNot { it.uuid == uuid }))

    fun upsertSwap(s: ShiftSwap) = persist(data.copy(swaps = data.swaps.filterNot { it.uuid == s.uuid } + s))
    fun deleteSwap(uuid: String) = persist(data.copy(swaps = data.swaps.filterNot { it.uuid == uuid }))

    /** Replaces the entry of the day (one per day). */
    fun saveTimeEntry(times: PlannedTimes, note: String, confirmedAsPlanned: Boolean, adjustMinutes: Int = 0, on: String) {
        val e = TimeEntry(date = on, startMinutes = times.start, endMinutes = times.end, breakMinutes = times.breakMinutes,
            note = note, confirmedAsPlanned = confirmedAsPlanned, adjustMinutes = adjustMinutes)
        persist(data.copy(timeEntries = data.timeEntries.filterNot { it.date == on } + e))
    }

    fun clearTimeEntry(on: String) = persist(data.copy(timeEntries = data.timeEntries.filterNot { it.date == on }))

    /** Confirms a day with the planned times (e.g. from the notification after the shift). */
    fun confirmPlanned(on: String) {
        val planned = PlannedTimes.of(shift(on)?.type) ?: return
        saveTimeEntry(planned, "", true, 0, on)
    }

    fun upsertVacation(v: VacationPlan) = persist(data.copy(vacations = data.vacations.filterNot { it.uuid == v.uuid } + v))
    fun deleteVacation(uuid: String) = persist(data.copy(vacations = data.vacations.filterNot { it.uuid == uuid }))

    /** Takes over the plan from the server; [then] runs on the I/O thread once it is on disk. */
    fun applyServer(new: PlanData, then: () -> Unit) = persist(new, notify = new != data, then = then)

    /** Replace everything (backup restore). */
    fun replaceAll(new: PlanData) = persist(new)
}

/** Shift images as files `files/ShiftImages/<uuid>.jpg` (port of ShiftImageFiles.swift + ShiftImageCache). */
object ShiftImages {
    private lateinit var dir: File
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun init(context: Context) {
        dir = File(context.filesDir, "ShiftImages").apply { mkdirs() }
    }

    fun file(uuid: String) = File(dir, "$uuid.jpg")
    fun bytes(uuid: String): ByteArray? = file(uuid).takeIf { it.exists() }?.readBytes()

    fun write(uuid: String, jpeg: ByteArray) {
        file(uuid).writeBytes(jpeg)
        cache.evictAll()
    }

    fun delete(uuid: String) {
        file(uuid).delete()
        cache.evictAll()
    }

    /** Decoded image of the type (cached), or null if it has none. */
    fun bitmap(type: ShiftType): Bitmap? {
        if (!type.hasImage) return null
        val k = "${type.uuid}-${type.imageVersion}"
        cache.get(k)?.let { return it }
        val f = file(type.uuid)
        if (!f.exists()) return null
        return BitmapFactory.decodeFile(f.path)?.also { cache.put(k, it) }
    }
}

/** Set shift alarms (port of AlarmStore.swift). Written by the alarm service, read by app and widgets. */
object AlarmStore {
    fun load(): List<ScheduledAlarm> = runCatching {
        AppJson.decodeFromString<List<ScheduledAlarm>>(Settings.string("scheduledAlarms") ?: "[]")
    }.getOrDefault(emptyList())

    fun save(items: List<ScheduledAlarm>) = Settings.set("scheduledAlarms", AppJson.encodeToString(items))
    fun clear() = Settings.set("scheduledAlarms", null)

    /** The alarm of a day that hasn't rung yet. */
    fun alarm(dayKey: String, now: Long = System.currentTimeMillis()) = load().firstOrNull { it.dayKey == dayKey && it.fire > now }
}
