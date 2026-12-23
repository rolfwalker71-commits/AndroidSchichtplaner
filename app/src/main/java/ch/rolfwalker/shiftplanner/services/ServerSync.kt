package ch.rolfwalker.shiftplanner.services

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.Settings as SystemSettings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ch.rolfwalker.shiftplanner.BuildConfig
import ch.rolfwalker.shiftplanner.ShiftplannerApp
import ch.rolfwalker.shiftplanner.core.PlanData
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.data.Backup
import ch.rolfwalker.shiftplanner.data.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Keeps shift types, their pictures and the shifts (one per day) in sync with the Schichtklar server
 * (`../../Web/shiftplanner`), so several devices share one plan. The server is the source: every sync sends the local
 * changes and then takes over the server's plan (rules in [PlanMerge]). The app stays fully usable offline.
 *
 * A changed plan goes through [Store], so [SyncCoordinator] updates calendar, reminders, alarms and widgets as after
 * every local change. Wishes, swaps, time entries, vacations and settings stay on the device.
 */
object ServerSync {
    private const val TAG = "ServerSync"
    const val DEFAULT_URL = "https://schichten.rolfwalker.ch"

    sealed interface Status {
        data object Idle : Status
        data object Running : Status
        data class Failed(val message: String) : Status
    }

    /** How the first sync treats what is already on this device. */
    enum class FirstSync { LOAD, MERGE }

    private lateinit var prefs: SharedPreferences
    private lateinit var baseFile: File
    private lateinit var backupFile: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()

    var status by mutableStateOf<Status>(Status.Idle)
        private set
    var connected by mutableStateOf(false)
        private set
    var account by mutableStateOf("")
        private set
    var lastSync by mutableStateOf(0L)
        private set
    /** Entries the server still has to write into its own calendar. */
    var calendarPending by mutableStateOf(0)
        private set

    val url: String get() = prefs.getString("url", DEFAULT_URL) ?: DEFAULT_URL
    private lateinit var tokenStore: ServerToken
    private var token: String? = null
    /** Always matches [Store.data] of the last sync; the file is written a little later, after the plan. Main thread. */
    private var base: SyncBase? = null

    /** The plan as it was before connecting (JSON backup), if there was one. */
    val backup: File? get() = backupFile.takeIf { it.exists() }

    fun init(context: Context) {
        prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE)
        baseFile = File(context.filesDir, "server-sync.json")
        backupFile = File(context.filesDir, "Shiftplanner-vor-Server.json")
        tokenStore = ServerToken(prefs)
        token = tokenStore.load()
        base = readBase()
        connected = token != null
        account = prefs.getString("account", "") ?: ""
        lastSync = prefs.getLong("lastSync", 0)
    }

    private fun api() = ServerApi(url, token)

    private fun readBase(): SyncBase? =
        runCatching { ServerJson.decodeFromString(SyncBase.serializer(), baseFile.readText()) }.getOrNull()

    private fun writeBase(b: SyncBase) {
        val tmp = File(baseFile.parentFile, "server-sync.json.tmp")
        tmp.writeText(ServerJson.encodeToString(SyncBase.serializer(), b))
        tmp.renameTo(baseFile)
    }

    /** "schichten.example.ch/" → "https://schichten.example.ch"; null if unusable. Plain http only in debug builds. */
    fun normalizeUrl(input: String): String? {
        val text = input.trim().trimEnd('/')
        if (text.isEmpty()) return null
        val full = if ("://" in text) text else "https://$text"
        val u = runCatching { java.net.URI(full) }.getOrNull() ?: return null
        if (u.host.isNullOrEmpty() || u.userInfo != null || u.query != null || u.fragment != null) return null
        return full.takeIf { u.scheme == "https" || (BuildConfig.DEBUG && u.scheme == "http") }
    }

    /** Connects with the code from the web app and runs the first sync. Returns an error text or null. */
    suspend fun connect(context: Context, serverUrl: String, code: String, first: FirstSync): String? {
        val address = normalizeUrl(serverUrl) ?: return tr("Die Server-Adresse ist ungültig.", "The server address is invalid.")
        val error = mutex.withLock {
            status = Status.Running
            try {
                // Not cancelled half-way: the code is used up once the server has accepted it.
                token = withContext(NonCancellable + Dispatchers.IO) {
                    // The plan is replaced: keep a copy that can be imported again.
                    if (Store.data.shifts.isNotEmpty()) backupFile.writeText(Backup.encode(Backup.make(includeImages = true)))
                    val (newToken, name) = ServerApi(address, null).pair(code, deviceName(context))
                    baseFile.delete()
                    prefs.edit().putString("url", address).putString("account", name).putString("first", first.name).commit()
                    tokenStore.save(newToken)
                    newToken
                }
                base = null
                connected = true
                account = prefs.getString("account", "") ?: ""
                status = Status.Idle
                null
            } catch (e: CancellationException) {
                status = Status.Idle
                throw e
            } catch (e: Exception) {
                status = Status.Idle
                message(e)
            }
        }
        if (error == null) {
            schedule(context)
            sync()
        }
        return error
    }

    /** Stops syncing; the plan stays on the device and on the server. */
    fun disconnect(context: Context) {
        val old = if (token != null) api() else null
        forget()
        WorkManager.getInstance(context).run { cancelUniqueWork(WORK_PERIODIC); cancelUniqueWork(WORK_PENDING) }
        status = Status.Idle
        if (old != null) scope.launch(Dispatchers.IO) { runCatching { old.disconnect() } }
    }

    private fun forget() {
        tokenStore.clear()
        token = null
        base = null
        prefs.edit().remove("account").remove("lastSync").remove("first").commit()
        baseFile.delete()
        connected = false
        account = ""
        lastSync = 0
        calendarPending = 0
    }

    private fun deviceName(context: Context): String =
        runCatching { SystemSettings.Global.getString(context.contentResolver, SystemSettings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    /** Called after every change of the store: sends it now, or later when there is no connection. */
    fun onLocalChange(context: Context) {
        if (!connected) return
        scope.launch {
            val local = Store.data
            val b = base ?: return@launch
            if (PlanMerge.changes(local, b).isEmpty && local.shiftTypes.none { PlanMerge.imageChanged(it, b) }) return@launch
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_PENDING, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ServerSyncWorker>().setConstraints(online).setInitialDelay(1, TimeUnit.MINUTES)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build(),
            )
            sync()
        }
    }

    /** One full sync. Returns false if it should be tried again later. */
    suspend fun sync(): Boolean = mutex.withLock {
        if (!connected) return@withLock true
        status = Status.Running
        val usedToken = token
        try {
            // Not cancelled half-way when the screen closes: base and plan have to match.
            val problem = withContext(NonCancellable) { run() }
            status = if (problem == null) Status.Idle else Status.Failed(problem)
            problem == null
        } catch (e: Exception) {
            Log.w(TAG, "sync", e)
            if (token != usedToken) { // disconnected meanwhile
                status = Status.Idle
                true
            } else if (e is ServerException && e.status == 401) {
                forget()
                status = Status.Failed(tr("Dieses Gerät wurde auf dem Server entfernt. Bitte neu verbinden.", "This device was removed on the server. Please connect again."))
                true
            } else {
                status = Status.Failed(message(e))
                false
            }
        }
    }

    private fun message(e: Exception): String = when (e) {
        is ServerException -> e.message ?: ""
        is IOException -> tr("Der Server ist nicht erreichbar.", "The server cannot be reached.")
        else -> e.message ?: e.toString()
    }

    /** Runs on the main thread, network and files on IO. Returns a problem that did not stop the sync (a picture). */
    private suspend fun run(): String? {
        val usedToken = token
        val api = api()
        val snapshot: PlanData = Store.data
        val first = prefs.getString("first", null)?.let { FirstSync.valueOf(it) }
        // A lost data file is no deletion: load everything again, pictures included.
        val oldBase = base?.takeIf { !PlanMerge.lost(snapshot, it) }

        class Result(val server: ServerPlan, val renames: Map<String, String>, val images: Map<String, ImageBase>, val loaded: Map<String, ByteArray?>, val problem: String?)

        val r = withContext(Dispatchers.IO) {
            // Without a base (first sync, or the file was lost) nothing counts as deleted.
            val changes = when {
                oldBase != null -> PlanMerge.changes(snapshot, oldBase)
                first == FirstSync.MERGE -> PlanMerge.additions(snapshot, api.load())
                else -> PlanChanges()
            }
            var server = if (changes.isEmpty) api.load() else api.send(changes)
            val renames = server.aliases
            val local = snapshot.shiftTypes.associateBy { t -> t.uuid.uppercase().let { renames[it] ?: it } }
            val mayUpload = oldBase != null || first == FirstSync.MERGE
            var problem: String? = null

            // Pictures changed here go to the server first.
            val uploaded = HashSet<String>()
            for (w in server.types) {
                val t = local[w.uuid] ?: continue
                val b = oldBase?.images?.get(w.uuid)
                val changed = if (b != null) b.local != t.imageVersion else t.hasImage && server.images[w.uuid]?.imageVersion == null
                if (!mayUpload || !changed) continue
                try {
                    if (t.hasImage) {
                        val png = ShiftImages.bytes(t.uuid)?.let(::toPng) ?: continue
                        server = api.putImage(w.uuid, png)
                    } else {
                        server = api.deleteImage(w.uuid)
                    }
                    uploaded += w.uuid
                } catch (e: ServerException) {
                    if (e.status == 401) throw e
                    problem = tr("Bild von %s: %s", "Image of %s: %s", w.code, e.message)
                }
            }

            // Then load the pictures that are new on the server (null = removed there).
            val images = HashMap<String, ImageBase>()
            val loaded = HashMap<String, ByteArray?>()
            for (w in server.types) {
                val remote = server.images[w.uuid]
                val t = local[w.uuid]
                val b = oldBase?.images?.get(w.uuid)?.takeIf { t != null }
                val localVersion = t?.imageVersion ?: 0
                val waiting = mayUpload && b != null && b.local != localVersion && w.uuid !in uploaded
                if (waiting) { images[w.uuid] = b; continue } // the upload failed: try again next time
                if (w.uuid in uploaded || (b != null && b.server == remote?.imageVersion) || (b == null && remote?.imageVersion == null && localVersion == 0L)) {
                    images[w.uuid] = ImageBase(remote?.imageVersion, localVersion)
                    continue
                }
                if (remote?.imageVersion == null) {
                    if (b == null && mayUpload) continue // upload of a new picture failed: stays "changed"
                    loaded[w.uuid] = null
                    images[w.uuid] = ImageBase(null, 0)
                    continue
                }
                try {
                    loaded[w.uuid] = toJpeg(api.image(remote.imageUrl!!))
                    images[w.uuid] = ImageBase(remote.imageVersion, localVersion)
                } catch (e: Exception) {
                    if (e is ServerException && e.status == 401) throw e
                    images[w.uuid] = ImageBase(-1, localVersion) // never equal: loaded again next time
                    problem = tr("Bild von %s konnte nicht geladen werden.", "The image of %s could not be loaded.", w.code)
                }
            }
            Result(server, renames, images, loaded, problem)
        }

        if (token != usedToken) return null // disconnected meanwhile: keep the device as it is

        // Back on the main thread: no change can slip in between reading and writing the store.
        val current = Store.data
        val merged = PlanMerge.merge(snapshot, current, r.server, r.renames)
        val images = r.images.toMutableMap()
        val before = snapshot.shiftTypes.associateBy { it.uuid.uppercase().let { u -> r.renames[u] ?: u } }
        val now = current.shiftTypes.associateBy { it.uuid.uppercase().let { u -> r.renames[u] ?: u } }

        for (t in merged.shiftTypes) now[t.uuid]?.takeIf { it.uuid != t.uuid && it.hasImage }?.let { old ->
            ShiftImages.bytes(old.uuid)?.let { ShiftImages.write(t.uuid, it) }
        }
        val types = merged.shiftTypes.map { t ->
            if (t.uuid !in r.loaded || (now[t.uuid]?.imageVersion ?: 0) != (before[t.uuid]?.imageVersion ?: 0)) return@map t
            val jpeg = r.loaded[t.uuid]
            val version = if (jpeg == null) 0 else System.currentTimeMillis()
            if (jpeg == null) ShiftImages.delete(t.uuid) else ShiftImages.write(t.uuid, jpeg)
            images[t.uuid] = images.getValue(t.uuid).copy(local = version)
            t.copy(imageVersion = version)
        }
        val keep = types.map { it.uuid }.toSet()
        current.shiftTypes.filter { it.uuid !in keep }.forEach { ShiftImages.delete(it.uuid) }

        val result = merged.copy(shiftTypes = types)
        val newBase = SyncBase(r.server.types.associateBy { it.uuid }, r.server.days, images)
        // The plan is on disk before the base: after a crash in between the same changes are simply sent again.
        base = newBase
        Store.applyServer(result) { writeBase(newBase) }

        account = r.server.account
        calendarPending = r.server.calendarPending
        lastSync = System.currentTimeMillis()
        prefs.edit().putLong("lastSync", lastSync).putString("account", account).remove("first").apply()
        return r.problem
    }

    private fun toPng(jpeg: ByteArray): ByteArray? = convert(jpeg, Bitmap.CompressFormat.PNG)
    private fun toJpeg(png: ByteArray): ByteArray = convert(png, Bitmap.CompressFormat.JPEG) ?: throw IOException("image")

    private fun convert(bytes: ByteArray, format: Bitmap.CompressFormat): ByteArray? {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return ByteArrayOutputStream().also { bmp.compress(format, 92, it) }.toByteArray()
    }

    // ---- Background ---------------------------------------------------------------------------------------------

    private const val WORK_PERIODIC = "serverSync"
    private const val WORK_PENDING = "serverSyncPending"
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Fetches changes from other devices every 30 minutes, so alarms, reminders and widgets are right without opening the app. */
    fun schedule(context: Context) {
        if (!connected) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ServerSyncWorker>(30, TimeUnit.MINUTES).setConstraints(online).build(),
        )
    }
}

class ServerSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.Main) {
        ShiftplannerApp.ensureInit(applicationContext)
        val ok = ServerSync.sync()
        // The process may end right after this: do the calendar and the rest now instead of waiting for the debounce.
        SyncCoordinator.run(applicationContext)
        withContext(Dispatchers.IO) { CalendarSync.await() }
        if (ok) Result.success() else Result.retry()
    }
}
