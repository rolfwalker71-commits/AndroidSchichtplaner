package ch.rolfwalker.shiftplanner.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import ch.rolfwalker.shiftplanner.core.AppJson
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.SharedPlanFile
import ch.rolfwalker.shiftplanner.core.SharedPlanSnapshot
import ch.rolfwalker.shiftplanner.core.SharedPlanStore
import ch.rolfwalker.shiftplanner.core.SharedShiftEntry
import ch.rolfwalker.shiftplanner.core.SharedVacationEntry
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.newId
import ch.rolfwalker.shiftplanner.services.SyncCoordinator
import ch.rolfwalker.shiftplanner.ui.DeepLinks
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Plan sharing Android ↔ Android as a file (replaces CloudKit sharing of PlanShareService.swift):
 * the sender exports a `.shiftplan` file (JSON [SharedPlanFile] with embedded images) and sends it with any messenger;
 * the receiver opens it and the plan is stored in [SharedPlanStore] (same plan id replaces the older state).
 * A backup JSON opened the same way offers a restore.
 */
object PlanShare {
    private const val KEY_PLAN_ID = "sharedPlanFileId"
    private const val KEY_LAST_EXPORT = "sharedPlanLastExport"

    /** What arrived from outside and still has to be confirmed or acknowledged in [IncomingActivity]. */
    sealed interface Incoming {
        data class PlanReceived(val plan: SharedPlanSnapshot, val replaced: Boolean) : Incoming
        data class BackupReceived(val text: String, val name: String?) : Incoming
        data class Failed(val message: String) : Incoming
    }

    var incoming by mutableStateOf<Incoming?>(null)

    fun install(context: Context) {
        DeepLinks.handler = { ctx, intent -> handleIntent(ctx, intent) }
    }

    /** Stable id of my plan (re-sending replaces the plan at the receiver). */
    val planId: String
        get() = Settings.string(KEY_PLAN_ID) ?: newId().also { Settings.set(KEY_PLAN_ID, it) }

    /** Time of the last export (epoch millis) or null. */
    val lastExport: Long? get() = Settings.string(KEY_LAST_EXPORT)?.toLongOrNull()

    // ---- Sender ----------------------------------------------------------------------------------------------------

    /** Title shown at the receiver: the name for the share, else the person of the image settings, else "Shiftplanner". */
    val title: String
        get() = Settings.shareDisplayName.trim().ifEmpty { Settings.string(Settings.Key.imagePerson, "")?.trim().orEmpty() }.ifEmpty { "Shiftplanner" }

    /** Snapshot like the iOS upload: shifts from 31 days ago to 120 days ahead, vacation blocks not yet over (without note). */
    fun snapshot(): SharedPlanFile {
        val today = DayKey.todayDate
        val from = DayKey.key(today.minusDays(31))
        val to = DayKey.key(today.plusDays(120))
        val window = Store.current.filter { it.date >= from && it.date <= to }
        val shifts = window.map { s ->
            val t = s.type
            SharedShiftEntry(
                date = s.date, code = t.code, name = t.name, colorHex = t.colorHex, allDay = t.allDay,
                startTime = if (t.allDay) null else t.startTime, endTime = if (t.allDay) null else t.endTime,
                timeRange = if (t.allDay) L("ganztags") else t.timeRange,
                hours = t.netHours, imageKey = if (t.hasImage) t.uuid else null,
            )
        }
        val vacations = Store.data.vacations.filter { it.endDate >= from && it.startDate.isNotEmpty() }.sortedBy { it.startDate }
            .map { SharedVacationEntry(id = "vac-${it.uuid}", title = it.title, startDate = it.startDate, endDate = it.endDate, status = it.status) }
        val images = LinkedHashMap<String, String>()
        for (t in window.map { it.type }.distinctBy { it.uuid }.sortedBy { it.uuid }) {
            if (!t.hasImage) continue
            val jpeg = shareJPEG(ShiftImages.bytes(t.uuid)) ?: continue
            images[t.uuid] = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        }
        return SharedPlanFile(
            plan = SharedPlanSnapshot(id = planId, title = title, updatedAt = System.currentTimeMillis(), shifts = shifts, vacations = vacations),
            images = images,
        )
    }

    /** Writes `<Titel>.shiftplan` to the cache and returns it. */
    fun writeFile(context: Context): File {
        val file = snapshot()
        val f = File(FileShare.dir(context, "shareplan").apply { listFiles()?.forEach { it.delete() } }, FileShare.safeName(file.plan.title) + ".shiftplan")
        f.writeText(AppJson.encodeToString(SharedPlanFile.serializer(), file))
        Settings.set(KEY_LAST_EXPORT, System.currentTimeMillis().toString())
        return f
    }

    /** Shift images as JPEG with at most 512 px edge length (originals can be several MB). */
    private fun shareJPEG(data: ByteArray?): ByteArray? {
        data ?: return null
        val bmp = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return null
        val side = maxOf(bmp.width, bmp.height)
        val scaled = if (side > 512) {
            val s = 512f / side
            Bitmap.createScaledBitmap(bmp, Math.round(bmp.width * s), Math.round(bmp.height * s), true)
        } else bmp
        return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }

    // ---- Receiver --------------------------------------------------------------------------------------------------

    /** VIEW/SEND intents from MainActivity (DeepLinks.handler). */
    fun handleIntent(context: Context, intent: Intent) {
        val uri: Uri = intent.data ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: return
        val bytes = FileShare.read(context, uri)
        handleBytes(context, bytes, FileShare.displayName(context, uri))
        if (incoming != null) {
            val open = Intent(context, IncomingActivity::class.java)
            if (context !is android.app.Activity) open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(open)
        }
    }

    /** Recognizes a shared plan or a backup; plans are imported immediately, backups wait for confirmation. */
    fun handleBytes(context: Context, bytes: ByteArray?, name: String?) {
        val text = bytes?.toString(Charsets.UTF_8)?.removePrefix("﻿")
        if (text == null) { incoming = Incoming.Failed(tr("Die Datei konnte nicht gelesen werden.", "The file could not be read.")); return }
        val kind = runCatching { AppJson.parseToJsonElement(text).jsonObject["kind"]?.jsonPrimitive?.content }.getOrNull()
        incoming = when {
            kind == "sharedPlan" -> runCatching { importPlan(context, text) }.getOrElse {
                Incoming.Failed(tr("Die Datei ist kein gültiger geteilter Plan.", "The file is not a valid shared plan."))
            }
            Backup.looksLikeBackup(text) -> Incoming.BackupReceived(text, name)
            else -> Incoming.Failed(tr("Die Datei ist weder ein geteilter Plan noch ein Shiftplanner-Backup.", "The file is neither a shared plan nor a Shiftplanner backup."))
        }
    }

    /** Stores the plan (same id replaces) and its images. */
    fun importPlan(context: Context, text: String): Incoming.PlanReceived {
        val file = AppJson.decodeFromString(SharedPlanFile.serializer(), text)
        require(file.app == "Shiftplanner" && file.kind == "sharedPlan")
        val plan = file.plan.copy(shifts = file.plan.shifts.sortedBy { it.date }, vacations = file.plan.vacations.sortedBy { it.startDate })
        val keys = HashSet<String>()
        for ((key, b64) in file.images) {
            val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: continue
            if (bytes.isEmpty()) continue
            runCatching { SharedPlanStore.imageFile(plan.id, key, create = true).writeBytes(bytes) }.onSuccess { keys += key }
        }
        SharedPlanStore.removeImages(plan.id, keys)
        val existing = SharedPlanStore.plans
        val replaced = existing.any { it.id == plan.id }
        SharedPlanStore.save(if (replaced) existing.map { if (it.id == plan.id) plan else it } else existing + plan)
        SyncCoordinator.run(context)
        return Incoming.PlanReceived(plan, replaced)
    }

    fun remove(context: Context, id: String) {
        SharedPlanStore.remove(id)
        if (Settings.displayedPlan == id) Settings.set(Settings.Key.displayedPlan, Settings.PlanChoice.auto)
        SyncCoordinator.run(context)
    }
}
