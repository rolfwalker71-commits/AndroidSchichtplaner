package ch.rolfwalker.shiftplanner.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import java.io.File

/*
 * Shared plans (port of SharedPlanStore.swift). On iOS plans travel through CloudKit sharing; on Android a plan is
 * exchanged as a file (`.shiftplan`, JSON with embedded images) via any messenger and imported by the receiver.
 * Re-sending replaces the plan with the same id. Read-only on the receiving side.
 */

/** A shift in a plan someone else shared. */
@Serializable
data class SharedShiftEntry(
    val date: String,
    val code: String,
    val name: String,
    val colorHex: String,
    val allDay: Boolean,
    /** "HH:mm" or null for all-day. */
    val startTime: String? = null,
    val endTime: String? = null,
    val timeRange: String = "",
    /** Net hours (after breaks). */
    val hours: Double? = null,
    /** Key of the shift image (shift type uuid), null if the type has no image. */
    val imageKey: String? = null,
)

/** A vacation block in the shared plan. */
@Serializable
data class SharedVacationEntry(
    val id: String,
    val title: String,
    val startDate: String,
    val endDate: String,
    /** "planned", "requested" or "approved". */
    val status: String,
) {
    val dayKeys: List<String>
        get() {
            val s = DayKey.date(startDate) ?: return emptyList()
            val e = DayKey.date(endDate) ?: return emptyList()
            if (s.isAfter(e)) return emptyList()
            return DayKey.range(s, e, 120).map(DayKey::key)
        }
}

/** A plan another person shared with me (read-only). */
@Serializable
data class SharedPlanSnapshot(
    /** Stable id of the sender's plan (same id on re-send → replaces). */
    val id: String,
    val title: String,
    /** Epoch millis of the export. */
    val updatedAt: Long,
    val shifts: List<SharedShiftEntry>,
    val vacations: List<SharedVacationEntry> = emptyList(),
) {
    /** Status per day for markers (approved before requested before planned). */
    val vacationStatusByDay: Map<String, String>
        get() {
            val rank = mapOf("planned" to 0, "requested" to 1, "approved" to 2)
            val out = HashMap<String, String>()
            for (v in vacations) for (k in v.dayKeys) {
                if ((rank[v.status] ?: 0) >= (rank[out[k]] ?: -1)) out[k] = v.status
            }
            return out
        }

    val shiftsByDate: Map<String, SharedShiftEntry> get() = shifts.associateBy { it.date }
}

/** Exchange file: snapshot plus images (base64 JPEG, key = imageKey). */
@Serializable
data class SharedPlanFile(
    val app: String = "Shiftplanner",
    val kind: String = "sharedPlan",
    val version: Int = 1,
    val plan: SharedPlanSnapshot,
    val images: Map<String, String> = emptyMap(),
)

/** Storage of received plans and their images (`files/SharedPlans.json`, `files/SharedPlanImages/<plan>/<key>.jpg`). */
object SharedPlanStore {
    private lateinit var base: File

    var plans by mutableStateOf<List<SharedPlanSnapshot>>(emptyList())
        private set

    fun init(context: Context) {
        if (::base.isInitialized) return
        base = context.filesDir
        plans = load()
    }

    private val plansFile get() = File(base, "SharedPlans.json")

    fun load(): List<SharedPlanSnapshot> =
        runCatching { AppJson.decodeFromString<List<SharedPlanSnapshot>>(plansFile.readText()) }.getOrDefault(emptyList())

    fun save(list: List<SharedPlanSnapshot>) {
        plans = list
        plansFile.writeText(AppJson.encodeToString(list))
    }

    fun plan(id: String?) = plans.firstOrNull { it.id == id }

    fun remove(id: String) {
        save(plans.filterNot { it.id == id })
        removeImages(id)
    }

    private fun safe(text: String) = text.map { if (it.isLetterOrDigit() || it == '-') it else '_' }.joinToString("")

    fun imageDir(planId: String, create: Boolean = false): File =
        File(File(base, "SharedPlanImages"), safe(planId)).also { if (create) it.mkdirs() }

    fun imageFile(planId: String, key: String, create: Boolean = false) = File(imageDir(planId, create), "${safe(key)}.jpg")

    fun bitmap(planId: String, key: String?): Bitmap? {
        key ?: return null
        val f = imageFile(planId, key)
        return if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    /** Deletes images no longer used (empty [keep]: all images of the plan). */
    fun removeImages(planId: String, keep: Set<String> = emptySet()) {
        val names = keep.map { "${safe(it)}.jpg" }.toSet()
        imageDir(planId).listFiles()?.forEach { if (it.name !in names) it.delete() }
    }
}

/**
 * Which plan Heute/Woche/Monat show: own plan or a shared one (Settings.displayedPlan = "auto" | "own" | plan id).
 * "auto": own plan, or the first shared plan as long as there is no own plan.
 */
object DisplayedPlan {
    /** The shared plan to show, or null for the own plan. */
    fun shared(): SharedPlanSnapshot? {
        val choice = Settings.displayedPlan
        return when (choice) {
            Settings.PlanChoice.own -> null
            Settings.PlanChoice.auto -> if (Store.data.shifts.isEmpty()) SharedPlanStore.plans.firstOrNull() else null
            else -> SharedPlanStore.plan(choice)
        }
    }
}
