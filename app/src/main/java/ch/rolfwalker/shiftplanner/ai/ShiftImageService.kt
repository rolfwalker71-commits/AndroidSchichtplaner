package ch.rolfwalker.shiftplanner.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import ch.rolfwalker.shiftplanner.ShiftplannerApp
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Image could not be created or read. */
class ImageFailedException : Exception(L("Das Bild konnte nicht erzeugt werden. Bitte erneut versuchen."))

/**
 * Shift images (port of ShiftImageService.swift): imported photos, generated images, bundled placeholders, the
 * character reference. Everything is stored as a 512 px JPEG via [Store.setImage].
 *
 * Android differences: no Image Playground (generation runs through OpenAI, see [OpenAIImageService]); the bundled
 * reference image is `assets/reference/CharacterReference.jpg`, a custom one is `files/reference.jpg`.
 */
object ShiftImageService {
    const val outputSize = 512

    private val context: Context get() = ShiftplannerApp.context

    // ---- Reference image ----

    private val referenceFile: File get() = File(context.filesDir, "reference.jpg")

    /** Custom reference image or the bundled character reference. */
    fun referenceBitmap(): Bitmap? {
        referenceFile.takeIf { it.exists() }?.let { f -> decode(f.readBytes())?.let { return it } }
        return runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.assets, "reference/CharacterReference.jpg")) { d, _, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
    }

    /** Sets a custom reference image (any image bytes), or restores the standard one with null. */
    fun setReference(data: ByteArray?) {
        val img = data?.let(::decode)
        if (img != null) {
            runCatching { referenceFile.writeBytes(jpeg(img, 85)) }
        } else {
            referenceFile.delete()
        }
    }

    /** Description (concepts) for an image generator; the reference image is used separately when enabled. */
    fun concepts(type: ShiftType): List<String> = ImagePromptBuilder.phrases(type) + ImagePromptBuilder.styleHints(type)

    // ---- Applying images ----

    /** Takes an own image (photo, ChatGPT, PWA, OpenAI result) unchanged, cropped square to 512 px, without overlays. */
    suspend fun applyImported(data: ByteArray, typeUuid: String) {
        val jpg = withContext(Dispatchers.Default) {
            val image = decode(data) ?: throw ImageFailedException()
            val side = min(image.width, image.height)
            val crop = Rect((image.width - side) / 2, (image.height - side) / 2, (image.width - side) / 2 + side, (image.height - side) / 2 + side)
            val out = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(image, crop, Rect(0, 0, outputSize, outputSize), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            ImageCornerCleaner.clean(jpeg(out, 88))
        }
        withContext(Dispatchers.Main) { store(jpg, typeUuid) }
    }

    /** Takes a generated image and puts the name badge and code on top (for generators that cannot draw text). */
    suspend fun applyGenerated(data: ByteArray, typeUuid: String) {
        val type = withContext(Dispatchers.Main) { Store.type(typeUuid) } ?: throw ImageFailedException()
        val jpg = withContext(Dispatchers.Default) {
            val image = decode(data) ?: throw ImageFailedException()
            ImageCornerCleaner.clean(compose(image, type))
        }
        withContext(Dispatchers.Main) { store(jpg, typeUuid) }
    }

    private fun placeholderPath(type: ShiftType) = "placeholders/Placeholder-${type.code}.jpg"

    private val placeholderNames: Set<String> by lazy {
        runCatching { context.assets.list("placeholders")?.toSet() }.getOrNull() ?: emptySet()
    }

    /** A bundled placeholder image with badge/code overlay (JPEG), or null if there is none for the code. */
    fun placeholder(type: ShiftType): ByteArray? {
        if (!hasPlaceholder(type)) return null
        val img = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.assets, placeholderPath(type))) { d, _, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull() ?: return null
        return runCatching { compose(img, type) }.getOrNull()
    }

    fun hasPlaceholder(type: ShiftType): Boolean = "Placeholder-${type.code}.jpg" in placeholderNames

    /** Saves JPEG bytes as the type's image (cleans burnt-in corners first). Main thread. */
    fun apply(data: ByteArray, typeUuid: String) = store(ImageCornerCleaner.clean(data), typeUuid)

    private fun store(cleaned: ByteArray, typeUuid: String) {
        Store.setImage(typeUuid, cleaned)
        ImageCornerCleaner.markCleaned(typeUuid, cleaned.size)
    }

    fun remove(typeUuid: String) = Store.setImage(typeUuid, null)

    // ---- Rendering ----

    /** Draws the name badge and code over the image (port of ComposedShiftImage) and returns a JPEG. */
    private fun compose(image: Bitmap, type: ShiftType): ByteArray {
        val size = outputSize.toFloat()
        val showBadge = Settings.bool(Settings.Key.imageBadge) && !type.allDay
        val showCode = type.showCodeInImage && !type.allDay
        val workplace = if (showBadge) Settings.string(Settings.Key.imageWorkplace) ?: "" else ""
        val person = if (showBadge) Settings.string(Settings.Key.imagePerson) ?: "" else ""

        val out = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // scaledToFill + clipped
        val scale = max(size / image.width, size / image.height)
        val w = image.width * scale
        val h = image.height * scale
        canvas.drawBitmap(image, null, RectF((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))

        if (showCode) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 76f
                typeface = Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 900, false)
                color = Color.argb((0.32f * 255).toInt(), 255, 255, 255)
                setShadowLayer(4f, 0f, 0f, withAlpha(parseHex(type.colorHex), 0.5f))
            }
            val tw = paint.measureText(type.code)
            canvas.drawText(type.code, size - 18f - tw, 18f - paint.fontMetrics.ascent, paint)
        }

        if (workplace.isNotEmpty() || person.isNotEmpty()) {
            val fg = withAlpha(parseHex("#2B2D42"), 0.9f)
            val wp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; color = fg; typeface = Typeface.create(Typeface.DEFAULT, 500, false) }
            val pp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f; color = fg; typeface = Typeface.create(Typeface.DEFAULT, 600, false) }
            val lines = listOfNotNull(workplace.takeIf { it.isNotEmpty() }?.let { it to wp }, person.takeIf { it.isNotEmpty() }?.let { it to pp })
            val textW = lines.maxOf { (t, p) -> p.measureText(t) }
            val textH = lines.sumOf { (_, p) -> (p.fontMetrics.descent - p.fontMetrics.ascent).toDouble() }.toFloat()
            val boxW = textW + 20f
            val boxH = textH + 10f
            val left = 14f
            val top = size - 14f - boxH
            canvas.drawRoundRect(RectF(left, top, left + boxW, top + boxH), 9f, 9f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((0.6f * 255).toInt(), 255, 255, 255) })
            var y = top + 5f
            for ((t, p) in lines) {
                canvas.drawText(t, left + 10f, y - p.fontMetrics.ascent, p)
                y += p.fontMetrics.descent - p.fontMetrics.ascent
            }
        }
        return jpeg(out, 85)
    }

    // ---- Helpers ----

    /** Decodes any image (applies EXIF orientation), downsampled to at most ~2048 px, software bitmap. */
    internal fun decode(data: ByteArray): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > 2048) d.setTargetSampleSize(longest / 2048)
        }
    }.getOrNull()

    internal fun jpeg(bitmap: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it); it.toByteArray() }

    private fun parseHex(hex: String): Int = runCatching { Color.parseColor(if (hex.startsWith("#")) hex else "#$hex") }.getOrDefault(Color.GRAY)

    private fun withAlpha(color: Int, alpha: Float) = Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))
}

/**
 * Removes burnt-in corners (port of ImageCornerCleaner.swift): some images (placeholders, exports from other apps) have
 * rounded corners saved in black or white. If such an artifact is found, a narrow border is cut off.
 */
object ImageCornerCleaner {
    /** Share cut off per edge (the artifacts reach about 2 to 3.5 % into the image). */
    private const val inset = 0.04f

    private val prefs get() = ShiftplannerApp.context.getSharedPreferences("image_cleaner", Context.MODE_PRIVATE)

    /** Returns cleaned JPEG bytes; without a detected artifact the unchanged bytes. */
    fun clean(data: ByteArray): ByteArray {
        val image = ShiftImageService.decode(data) ?: return data
        if (!hasCornerArtifact(image)) return data
        val side = max(image.width, image.height)
        val out = if (side >= 512) 512 else side
        val margin = out * inset
        val rendered = Bitmap.createBitmap(out, out, Bitmap.Config.ARGB_8888)
        Canvas(rendered).drawBitmap(image, null, RectF(-margin, -margin, out + margin, out + margin), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return runCatching { ShiftImageService.jpeg(rendered, 90) }.getOrDefault(data)
    }

    /** Detects a strikingly dark or light corner that differs strongly from the image color right next to it. */
    fun hasCornerArtifact(image: Bitmap): Boolean {
        val n = 128
        val small = Bitmap.createScaledBitmap(image, n, n, true)
        val pixels = IntArray(n * n)
        small.getPixels(pixels, 0, n, 0, 0, n, n)
        fun rgb(x: Int, y: Int): Triple<Int, Int, Int> {
            val p = pixels[y * n + x]
            return Triple(Color.red(p), Color.green(p), Color.blue(p))
        }
        val inner = n / 12   // about 8 % from the corner
        val corners = listOf(intArrayOf(0, 0, 1, 1), intArrayOf(n - 1, 0, -1, 1), intArrayOf(0, n - 1, 1, -1), intArrayOf(n - 1, n - 1, -1, -1))
        for ((x, y, dx, dy) in corners.map { listOf(it[0], it[1], it[2], it[3]) }) {
            val c = rgb(x + dx, y + dy)
            val i = rgb(x + dx * inner, y + dy * inner)
            val lum = (299 * c.first + 587 * c.second + 114 * c.third) / 1000
            val distance = abs(c.first - i.first) + abs(c.second - i.second) + abs(c.third - i.third)
            if (distance > 150 && (lum < 60 || lum > 235)) return true
        }
        return false
    }

    internal fun markCleaned(uuid: String, size: Int) = prefs.edit().putBoolean("cornersCleaned-$uuid-$size", true).apply()

    /** Cleans existing shift images once (per type and image), afterwards only when new images are applied. Main thread. */
    fun migrate(types: List<ShiftType>) {
        for (type in types) {
            if (!type.hasImage) continue
            val data = ShiftImages.bytes(type.uuid) ?: continue
            val key = "cornersCleaned-${type.uuid}-${data.size}"
            if (prefs.getBoolean(key, false)) continue
            val cleaned = clean(data)
            if (!cleaned.contentEquals(data)) Store.setImage(type.uuid, cleaned)
            markCleaned(type.uuid, cleaned.size)
            prefs.edit().putBoolean(key, true).apply()
        }
    }
}
