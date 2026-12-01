package ch.rolfwalker.shiftplanner.ai

import android.content.Context
import android.graphics.Bitmap
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import ch.rolfwalker.shiftplanner.ShiftplannerApp
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Image provider. Android has no on-device image generator (Apple Image Playground), so OpenAI is the only provider.
 * The setting key is kept for parity with iOS.
 */
enum class ImageProvider(val raw: String) {
    OPENAI("openai");

    companion object { val current: ImageProvider get() = OPENAI }
}

/**
 * The OpenAI API key (port of OpenAIKeychain). Encrypted with an AES/GCM key that lives in the Android Keystore
 * (never leaves the device); the ciphertext is kept in private SharedPreferences. Never logged.
 */
object OpenAIKey {
    private const val ALIAS = "ch.rolfwalker.shiftplanner.openai"
    private const val PREFS = "openai_secure"
    private const val CT = "apiKey.ct"
    private const val IV = "apiKey.iv"

    private val prefs get() = ShiftplannerApp.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Bumped on every save so composables reading [hasKey] update. */
    private val revision = androidx.compose.runtime.mutableIntStateOf(0)

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun load(): String? = runCatching {
        val ct = prefs.getString(CT, null) ?: return null
        val iv = prefs.getString(IV, null) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(ct, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    /** Saves the trimmed key; an empty key deletes it. */
    fun save(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(CT).remove(IV).apply()
            revision.intValue++
            return
        }
        runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val ct = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(CT, Base64.encodeToString(ct, Base64.NO_WRAP))
                .putString(IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .apply()
        }
        revision.intValue++
    }

    /** Cheap check (no decryption): a key is only stored when it is not empty. */
    val hasKey: Boolean get() = revision.intValue >= 0 && prefs.contains(CT)
}

data class OpenAIImageModel(val id: String, val title: String, val note: String) {
    companion object {
        const val recommended = "gpt-image-1"
        const val custom = "custom"

        val all = listOf(
            OpenAIImageModel("gpt-image-1", "gpt-image-1", "Empfohlen: hält die Figur der Referenz am besten"),
            OpenAIImageModel("gpt-image-1.5", "gpt-image-1.5", "Neuer und schneller, falls für dein Konto freigeschaltet"),
            OpenAIImageModel("gpt-image-1-mini", "gpt-image-1-mini", "Günstiger, etwas weniger Treue zur Referenz"),
        )

        /** The model actually requested (choice or own name). */
        val effective: String
            get() {
                val choice = Settings.string(Settings.Key.openAIModel) ?: recommended
                if (choice == custom) {
                    val name = (Settings.string(Settings.Key.openAICustomModel) ?: "").trim()
                    return name.ifEmpty { recommended }
                }
                return choice
            }

        val quality: String get() = Settings.string(Settings.Key.openAIQuality) ?: "high"
    }
}

class OpenAIException(message: String) : Exception(message) {
    companion object {
        fun noKey() = OpenAIException(L("Kein OpenAI-Schlüssel hinterlegt. Trage ihn in den Bildeinstellungen ein."))
        fun noImage() = OpenAIException(L("OpenAI hat kein Bild geliefert. Bitte erneut versuchen."))
    }
}

/** Shared HTTP access to the OpenAI API (images and the plan assistant). */
internal object OpenAIHttp {
    const val BASE = "https://api.openai.com/v1"

    /** High quality can take more than a minute. */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .writeTimeout(300, TimeUnit.SECONDS)
            .callTimeout(300, TimeUnit.SECONDS)
            .build()
    }

    class Response(val status: Int, val body: ByteArray)

    fun execute(request: Request): Response = client.newCall(request).execute().use { Response(it.code, it.body.bytes()) }

    /** The "error.message" of an OpenAI error response. */
    fun detail(body: ByteArray): String = runCatching {
        val json = ch.rolfwalker.shiftplanner.core.AppJson.parseToJsonElement(String(body)).jsonObject
        (json["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull ?: ""
    }.getOrDefault("")

    fun errorMessage(status: Int, body: ByteArray): String {
        val detail = detail(body)
        return when (status) {
            401 -> L("Der OpenAI-Schlüssel wurde abgelehnt. Prüfe ihn in den Bildeinstellungen.")
            429 -> L("OpenAI-Limit erreicht oder kein Guthaben. %s", detail)
            403, 404 -> L("Das Modell ist für dein OpenAI-Konto nicht verfügbar. Wähle ein anderes Modell. %s", detail)
            else -> detail.ifEmpty { L("OpenAI-Fehler (%d).", status) }
        }
    }
}

/**
 * Creates shift images through the OpenAI image API (port of OpenAIImageService). Prompt and flow match the PWA
 * (edit the reference image with high fidelity, otherwise generate freely).
 */
object OpenAIImageService {
    private const val ENDPOINT = "${OpenAIHttp.BASE}/images"

    /** Returns the finished image (PNG/JPEG bytes) for the shift type. Runs on the IO dispatcher. */
    suspend fun generate(type: ShiftType): ByteArray = withContext(Dispatchers.IO) {
        val key = OpenAIKey.load()
        if (key.isNullOrEmpty()) throw OpenAIException.noKey()
        val model = OpenAIImageModel.effective
        val prompt = OpenAIPromptBuilder.prompt(type)
        val quality = OpenAIImageModel.quality

        val reference = referencePNG()
        if (reference != null) {
            val fidelity = !model.contains("mini")
            try {
                return@withContext edit(model, prompt, quality, reference, fidelity, key)
            } catch (e: OpenAIException) {
                if (fidelity && (e.message ?: "").contains("input_fidelity")) {
                    return@withContext edit(model, prompt, quality, reference, false, key)
                }
                throw e
            }
        }
        create(model, prompt, quality, key)
    }

    // ---- Requests ----

    private fun edit(model: String, prompt: String, quality: String, image: ByteArray, highFidelity: Boolean, key: String): ByteArray {
        val body = MultipartBody.Builder("shiftplanner-${java.util.UUID.randomUUID().toString().uppercase()}")
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("prompt", prompt)
            .addFormDataPart("size", "1024x1024")
            .addFormDataPart("quality", quality)
            .addFormDataPart("n", "1")
            .apply { if (highFidelity) addFormDataPart("input_fidelity", "high") }
            .addFormDataPart("image", "reference.png", image.toRequestBody("image/png".toMediaType()))
            .build()
        val request = Request.Builder().url("$ENDPOINT/edits")
            .header("Authorization", "Bearer $key")
            .post(body)
            .build()
        return send(request)
    }

    private fun create(model: String, prompt: String, quality: String, key: String): ByteArray {
        val json = buildJsonObject {
            put("model", model); put("prompt", prompt); put("size", "1024x1024"); put("quality", quality); put("n", 1)
        }
        val request = Request.Builder().url("$ENDPOINT/generations")
            .header("Authorization", "Bearer $key")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return send(request)
    }

    private fun send(request: Request): ByteArray {
        val response = OpenAIHttp.execute(request)
        if (response.status !in 200..299) throw OpenAIException(OpenAIHttp.errorMessage(response.status, response.body))
        val first = runCatching {
            val json = ch.rolfwalker.shiftplanner.core.AppJson.parseToJsonElement(String(response.body)).jsonObject
            (json["data"] as? JsonArray)?.firstOrNull()?.jsonObject
        }.getOrNull() ?: throw OpenAIException.noImage()
        (first["b64_json"] as? JsonPrimitive)?.contentOrNull?.let { b64 ->
            runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()?.let { return it }
        }
        (first["url"] as? JsonPrimitive)?.contentOrNull?.let { url ->
            val r = OpenAIHttp.execute(Request.Builder().url(url).build())
            if (r.status in 200..299) return r.body
        }
        throw OpenAIException.noImage()
    }

    /** Reference image as PNG (max. 1024 px) when it should be used. */
    private fun referencePNG(): ByteArray? {
        if (!Settings.bool(Settings.Key.imageUseReference, true)) return null
        val ref = ShiftImageService.referenceBitmap() ?: return null
        val maxSide = 1024f
        val scale = minOf(1f, maxSide / maxOf(ref.width, ref.height))
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(ref, (ref.width * scale).toInt(), (ref.height * scale).toInt(), true) else ref
        return ByteArrayOutputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
    }
}

/** The original PWA prompt ("Character Bible"). Workplace, name and role come from the image settings. */
object OpenAIPromptBuilder {
    private val identity = """
        CHARACTER BIBLE — the attached image is the approved clay-3D illustration of the person. New images must look like THE SAME PERSON as in that picture, not a new design and not a photo-real remix.

        Keep unchanged from the attached image:
        - Face: the same round, friendly clay face with full cheeks, soft chin, wide toothy smile, peach blush, warm brown almond eyes, thin light-brown brows.
        - Hair: the same golden-brown / sandy-blonde shoulder-length clay hair, center-ish part, smooth matte clay, ends flicking OUTWARD.
        - Art style: the same polished claymorphism 3D (matte plasticine, soft studio light) as the attached image.

        You MAY change: background, lighting/time of day, what she holds, apron color, pose, and a slightly different expression for the shift mood.
        You may NOT change: her identity, face shape, haircut, or art style into Pixar-caricature, photorealism, or a different woman.
    """.trimIndent()

    private const val style = "Match the attached clay-3D icon exactly. Square composition, character centered, half-body. No watermark, no UI chrome."

    fun prompt(type: ShiftType): String {
        val workplace = (Settings.string(Settings.Key.imageWorkplace) ?: "").trim()
        val person = (Settings.string(Settings.Key.imagePerson) ?: "").trim()
        val role = (Settings.string(Settings.Key.imageRole) ?: "").trim()
        val badgeLines = (if (Settings.bool(Settings.Key.imageBadge)) listOf(workplace, person) else emptyList()).filter { it.isNotEmpty() }

        val badge = if (badgeLines.isEmpty()) {
            "No name badge."
        } else {
            val ordinals = listOf("first", "second")
            val lines = badgeLines.withIndex().joinToString(", ") { "${ordinals[it.index]} line \"${it.value}\"" }
            "On work scenes she wears a small rectangular name badge on the blouse or apron. ${if (badgeLines.size == 1) "One centered line only" else "Two centered lines only"}: $lines."
        }

        val duty = role.ifEmpty {
            "restaurant/cafeteria service AND tray delivery to patient rooms (Zimmerservice). NOT a nurse or clinician. No scrubs, stethoscope, medical cross, hospital bed close-up, IV or clinical tools"
        }
        val job = "She works${if (workplace.isEmpty()) "" else " at $workplace"}: $duty. Uniform: cream/white blouse, colored apron matching the mood. $badge"

        val hours = if (type.allDay || type.startTime == null) "all-day / off-duty" else "${type.startTime}–${type.endTime ?: ""}"
        val userScene = type.sceneDescription.trim()
        val extra = if (userScene.isEmpty()) {
            "No extra user scene text — follow the default scene for this time of day."
        } else {
            "USER SCENE DIRECTION (highest priority — override the default location, lighting and props): $userScene. Change the environment to match these words. If they mention Zimmer, Station, Gang or Lieferung, show room/corridor delivery, not the restaurant. If they mention Speisesaal or Restaurant, show the dining room."
        }

        val codeLine = when {
            type.allDay -> "Do not include any text, letters, numbers, logos, name badges or watermarks in the image."
            type.showCodeInImage ->
                "Integrate the shift code \"${type.code}\" as large soft clay letters in the background, decorative, readable, not a sticker or UI label.${if (badgeLines.isEmpty()) " No other text in the image." else " The only other text in the image is the name badge."}"
            badgeLines.isEmpty() -> "Do not include any text, letters, numbers, logos or watermarks in the image."
            else -> {
                val quoted = badgeLines.joinToString(" and ") { "\"$it\"" }
                "The only text in the image is the name badge with exactly ${if (badgeLines.size == 1) "one line" else "two lines"}: $quoted. No other letters, numbers, logos or watermarks."
            }
        }

        return listOf(
            identity,
            style,
            if (type.allDay) "Off-duty scene: no work uniform and no name badge. Same clay woman as the attached illustration." else job,
            "Shift \"${type.code}\" (${type.name}), $hours.",
            "Mood and setting: ${timeOfDayHint(type.startTime, type.allDay)}.",
            extra,
            codeLine,
        ).joinToString(" ")
    }

    private fun timeOfDayHint(start: String?, allDay: Boolean): String {
        if (allDay) return "off-duty, not at the hospital: different clothes, leisure lighting, relaxed expression"
        val h = (start ?: "08:00").take(2).toIntOrNull() ?: 8
        return when (h) {
            in 5 until 11 -> "DEFAULT SCENE if the user did not specify otherwise: breakfast in the Speisesaal. Strong cool-gold sunrise through large windows, steam from coffee, high-energy wide-awake expression, peach-gold light. Distinct morning mood — not lunch, not evening."
            in 11 until 14 -> "DEFAULT SCENE if the user did not specify otherwise: busy lunch Speisesaal, many tables, clatter, bright overhead noon light, slightly flushed from the rush, professional smile. Distinct midday mood."
            in 14 until 18 -> "DEFAULT SCENE if the user did not specify otherwise: afternoon ZIMMERSERVICE — walking a quiet hospital corridor with a covered meal tray toward a patient room door, soft indoor daylight, calmer expression. Not the restaurant."
            in 18 until 22 -> "DEFAULT SCENE if the user did not specify otherwise: evening tray delivery INTO a patient room, overbed table, warm amber lamp light, dusk in the window, kinder tired smile. Not the busy lunch hall."
            else -> "DEFAULT SCENE if the user did not specify otherwise: late-night last round in a dim corridor, blue moonlight, stacked empty cups, sleepy gentle smile, very quiet. Not daytime restaurant."
        }
    }
}
