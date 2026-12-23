package ch.rolfwalker.shiftplanner.services

import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.data.tr
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Unlike AppJson it writes nulls: `typeUuid: null` means "day cleared". */
internal val ServerJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** A shift type as the server stores it (without the picture). */
@Serializable
data class WireType(
    val uuid: String,
    val code: String,
    val name: String,
    val startTime: String? = null,
    val endTime: String? = null,
    val breakMinutes: Int = 0,
    val allDay: Boolean = false,
    val color: String = "#E8A87C",
    val description: String = "",
    val showCodeInImage: Boolean = false,
    val sortOrder: Int = 0,
) {
    fun applyTo(t: ShiftType) = t.copy(
        uuid = uuid, code = code, name = name, startTime = startTime, endTime = endTime, breakMinutes = breakMinutes, allDay = allDay,
        colorHex = color, sceneDescription = description, showCodeInImage = showCodeInImage, sortOrder = sortOrder,
    )

    companion object {
        fun of(t: ShiftType) = WireType(
            t.uuid.uppercase(), t.code, t.name, t.startTime, t.endTime, t.breakMinutes, t.allDay, t.colorHex, t.sceneDescription,
            t.showCodeInImage, t.sortOrder,
        )
    }
}

@Serializable
data class WireDay(val date: String, val typeUuid: String?)

@Serializable
data class PlanChanges(
    val types: List<WireType> = emptyList(),
    val deletedTypes: List<String> = emptyList(),
    val days: List<WireDay> = emptyList(),
) {
    val isEmpty: Boolean get() = types.isEmpty() && deletedTypes.isEmpty() && days.isEmpty()
}

@Serializable
data class ServerImage(val uuid: String, val imageVersion: Long? = null, val imageUrl: String? = null)

/** The whole plan on the server. [types] and [images] are both read from the "types" array. */
class ServerPlan(
    val account: String,
    /** Calendar entries the server still has to write into its own target calendar. */
    val calendarPending: Int,
    val aliases: Map<String, String>,
    val types: List<WireType>,
    val images: Map<String, ServerImage>,
    val days: Map<String, String>,
)

@Serializable
private data class PlanHead(val account: String = "", val calendarPending: Int = 0, val aliases: Map<String, String> = emptyMap(), val days: List<WireDay> = emptyList())

class ServerException(val status: Int, message: String) : Exception(message)

/** HTTP client for the Schichtklar server (`/api/sync`, `/api/devices`). All calls block: use a background thread. */
internal class ServerApi(private val base: String, private val token: String?) {
    companion object {
        private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        private val JSON = "application/json".toMediaType()
        private val PNG = "image/png".toMediaType()
    }

    private fun call(path: String, method: String, body: RequestBody? = null): ByteArray {
        val req = Request.Builder().url(base + path).method(method, body).header("User-Agent", "androidshiftplanner")
        if (token != null) req.header("Authorization", "Bearer $token")
        client.newCall(req.build()).execute().use { r ->
            val bytes = r.body.bytes()
            if (r.isSuccessful) return bytes
            val detail = runCatching {
                ServerJson.parseToJsonElement(bytes.decodeToString()).jsonObject["error"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            // 404 without our JSON: an older server version, or not our server at all.
            val text = detail ?: if (r.code == 404) tr("Dieser Server unterstützt den Abgleich noch nicht.", "This server does not support syncing yet.")
            else tr("Der Server antwortet mit Fehler %d.", "The server responded with error %d.", r.code)
            throw ServerException(r.code, text)
        }
    }

    private fun plan(bytes: ByteArray): ServerPlan = try {
        val root = ServerJson.parseToJsonElement(bytes.decodeToString()).jsonObject
        val head = ServerJson.decodeFromJsonElement(PlanHead.serializer(), root)
        val types = root.getValue("types")
        ServerPlan(
            head.account, head.calendarPending, head.aliases,
            ServerJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(WireType.serializer()), types),
            ServerJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(ServerImage.serializer()), types).associateBy { it.uuid },
            head.days.mapNotNull { d -> d.typeUuid?.let { d.date to it } }.toMap(),
        )
    } catch (e: Exception) {
        // E.g. the start page of the web app: never treat this as an empty plan.
        throw ServerException(0, tr("Die Antwort des Servers ist ungültig. Stimmt die Adresse?", "The server's response is invalid. Is the address correct?"))
    }

    fun load(): ServerPlan = plan(call("/api/sync", "GET"))
    fun send(changes: PlanChanges): ServerPlan =
        plan(call("/api/sync", "POST", ServerJson.encodeToString(PlanChanges.serializer(), changes).toRequestBody(JSON)))
    fun putImage(uuid: String, png: ByteArray): ServerPlan = plan(call("/api/sync/types/$uuid/image", "PUT", png.toRequestBody(PNG)))
    fun deleteImage(uuid: String): ServerPlan = plan(call("/api/sync/types/$uuid/image", "DELETE"))
    fun image(path: String): ByteArray {
        require(path.startsWith("/") && !path.startsWith("//"))
        return call(path, "GET")
    }

    /** Exchanges the code shown in the web app for a device token. Returns token and account name. */
    fun pair(code: String, name: String): Pair<String, String> {
        val body = buildJsonObject { put("code", code); put("name", name) }.toString().toRequestBody(JSON)
        val o = runCatching { ServerJson.parseToJsonElement(call("/api/devices/pair", "POST", body).decodeToString()).jsonObject }
            .getOrElse { throw it as? ServerException ?: if (it is java.io.IOException) it else ServerException(0, tr("Die Antwort des Servers ist ungültig.", "The server's response is invalid.")) }
        val token = o["token"]?.jsonPrimitive?.contentOrNull ?: throw ServerException(0, tr("Die Antwort des Servers ist ungültig.", "The server's response is invalid."))
        return token to (o["account"]?.jsonPrimitive?.contentOrNull ?: "")
    }

    fun disconnect() { call("/api/devices/self", "DELETE") }
}
