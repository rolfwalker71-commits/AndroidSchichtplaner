package ch.rolfwalker.shiftplanner.ai

import ch.rolfwalker.shiftplanner.core.AppJson
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.ShiftType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate
import java.util.UUID

/** One proposed assignment: a shift type for a range of days. */
data class PlanProposal(val type: ShiftType, val from: LocalDate, val to: LocalDate, val id: String = UUID.randomUUID().toString()) {
    /** All days from..to (max. 62). */
    val days: List<LocalDate> get() = DayKey.range(from, to, 62)
}

/**
 * Turns free text ("F2 von Montag bis Freitag, Sonntag N") into shifts. Port of PlanAssistant.swift.
 *
 * iOS uses Apple Foundation Models on the device. That does not exist on Android, so the same instructions are sent to the
 * OpenAI Chat Completions API with a strict JSON schema response ({entries: [{code, from, to}]}), using the user's key
 * from the image settings. Validation of the result is the same as on iOS.
 */
object PlanAssistant {
    /** Small, cheap text models; the second is tried when the first is not available for the account. */
    private val models = listOf("gpt-4.1-mini", "gpt-4o-mini")

    val isAvailable: Boolean get() = OpenAIKey.hasKey

    suspend fun parse(text: String, types: List<ShiftType>): List<PlanProposal> = withContext(Dispatchers.IO) {
        val key = OpenAIKey.load()
        if (key.isNullOrEmpty()) throw OpenAIException.noKey()
        val today = DayKey.todayDate
        val instructions = "You convert a shift planning request into assignments. Valid shift codes: ${types.joinToString(", ") { it.code }}. " +
            "Weeks start on Monday. Today is ${DayKey.key(today)} (${Fmt.pattern("EEEE", today)}). " +
            "Resolve relative dates like \"next Monday\" from today. Only use the listed codes. Use dates in yyyy-MM-dd."

        var lastError: OpenAIException? = null
        for (model in models) {
            val response = OpenAIHttp.execute(request(model, instructions, text, key))
            if (response.status in 200..299) return@withContext validate(content(response.body), types)
            lastError = OpenAIException(OpenAIHttp.errorMessage(response.status, response.body))
            if (response.status != 403 && response.status != 404) break
        }
        throw lastError ?: OpenAIException.noImage()
    }

    private fun request(model: String, instructions: String, text: String, key: String): Request {
        val body = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "system"); put("content", instructions) })
                add(buildJsonObject { put("role", "user"); put("content", text) })
            }
            putJsonObject("response_format") {
                put("type", "json_schema")
                putJsonObject("json_schema") {
                    put("name", "PlanProposalList")
                    put("strict", true)
                    putJsonObject("schema") {
                        put("type", "object")
                        put("description", "All shift assignments found in the text")
                        put("additionalProperties", false)
                        putJsonArray("required") { add("entries") }
                        putJsonObject("properties") {
                            putJsonObject("entries") {
                                put("type", "array")
                                putJsonObject("items") {
                                    put("type", "object")
                                    put("description", "A shift assignment for a range of days")
                                    put("additionalProperties", false)
                                    putJsonArray("required") { add("code"); add("from"); add("to") }
                                    putJsonObject("properties") {
                                        putJsonObject("code") { put("type", "string"); put("description", "The shift code exactly as given in the list of codes") }
                                        putJsonObject("from") { put("type", "string"); put("description", "First day as yyyy-MM-dd") }
                                        putJsonObject("to") { put("type", "string"); put("description", "Last day as yyyy-MM-dd (same as from for a single day)") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return Request.Builder().url("${OpenAIHttp.BASE}/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
    }

    /** The JSON text of the first choice. */
    private fun content(body: ByteArray): String = runCatching {
        val json = AppJson.parseToJsonElement(String(body)).jsonObject
        val message = ((json["choices"] as JsonArray).first().jsonObject["message"] as JsonObject)
        (message["content"] as? JsonPrimitive)?.contentOrNull ?: ""
    }.getOrDefault("")

    private fun validate(content: String, types: List<ShiftType>): List<PlanProposal> {
        val entries = runCatching {
            (AppJson.parseToJsonElement(content).jsonObject["entries"] as JsonArray).map { it.jsonObject }
        }.getOrDefault(emptyList())
        return entries.mapNotNull { e ->
            val code = (e["code"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val type = types.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: return@mapNotNull null
            val from = DayKey.date((e["from"] as? JsonPrimitive)?.contentOrNull ?: "") ?: return@mapNotNull null
            val to = DayKey.date((e["to"] as? JsonPrimitive)?.contentOrNull ?: "") ?: return@mapNotNull null
            if (from.isAfter(to)) null else PlanProposal(type, from, to)
        }
    }
}
