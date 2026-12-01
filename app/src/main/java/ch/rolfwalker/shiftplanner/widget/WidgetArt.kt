package ch.rolfwalker.shiftplanner.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import java.io.File

/*
 * Shift artwork as bitmaps for widgets (port of ShiftArtwork in WidgetViews.swift / ShiftArt.swift).
 * RemoteViews can't clip or layer freely and limit the bitmap memory per widget, so the image is decoded downscaled,
 * the rounded corners and the semi-transparent code band are drawn into the bitmap, and identical tiles share one bitmap.
 */
internal object WidgetArt {
    /** Rendered tiles (same object for identical tiles, so RemoteViews sends them once). */
    private val tiles = object : LruCache<String, Bitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    /** Decoded (downsampled) source images. */
    private val sources = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private val heavy: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)

    fun clear() {
        tiles.evictAll()
        sources.evictAll()
    }

    /** Pixels per dp for widget bitmaps (capped to keep RemoteViews small). */
    fun scale(ctx: Context) = ctx.resources.displayMetrics.density.coerceAtMost(2.25f)

    /** Corner radii in dp: top-left, top-right, bottom-right, bottom-left. */
    data class Corners(val tl: Float, val tr: Float, val br: Float, val bl: Float) {
        constructor(all: Float) : this(all, all, all, all)
    }

    /**
     * Shift image (center-cropped) with the code band at the bottom, or a colored tile with the code.
     * Sizes in dp; [codeSize] like `codeSize` in ShiftArtwork.
     */
    fun tile(
        ctx: Context, shift: ShiftInfo, showImage: Boolean, wDp: Float, hDp: Float, codeSize: Float, corners: Corners,
    ): Bitmap {
        val s = scale(ctx)
        val w = (wDp * s).toInt().coerceIn(8, 1400)
        val h = (hDp * s).toInt().coerceIn(8, 1400)
        val image = if (showImage) shift.image else null
        val key = "${shift.code}|${shift.colorHex}|${image?.key}|$w×$h|$codeSize|$corners|$s"
        tiles.get(key)?.let { return it }

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val path = Path().apply {
            addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()),
                floatArrayOf(corners.tl * s, corners.tl * s, corners.tr * s, corners.tr * s, corners.br * s, corners.br * s, corners.bl * s, corners.bl * s),
                Path.Direction.CW)
        }
        c.clipPath(path)
        val color = parseColor(shift.colorHex)
        val fg = readableForeground(color)
        c.drawColor(color)
        val src = image?.let { source(it, w, h) }
        if (src != null) {
            // scaledToFill
            val sc = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
            val sw = (w / sc).toInt()
            val sh = (h / sc).toInt()
            val sx = (src.width - sw) / 2
            val sy = (src.height - sh) / 2
            c.drawBitmap(src, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
            // Continuous, semi-transparent band at the bottom, code bold and centered.
            val paint = textPaint(fg, codeSize * 0.8f * s)
            fit(paint, shift.code, w - 6 * s, codeSize * 0.8f * s)
            val fm = paint.fontMetrics
            val textH = fm.descent - fm.ascent
            val bandH = textH + 2 * codeSize * 0.06f * s
            val band = Paint().apply { this.color = color; alpha = (0.62f * 255).toInt() }
            c.drawRect(0f, h - bandH, w.toFloat(), h.toFloat(), band)
            c.drawText(ellipsize(paint, shift.code, w - 6 * s), w / 2f, h - bandH + codeSize * 0.06f * s - fm.ascent, paint)
        } else {
            val paint = textPaint(fg, codeSize * s)
            fit(paint, shift.code, w - 8 * s, codeSize * s)
            val fm = paint.fontMetrics
            c.drawText(ellipsize(paint, shift.code, w - 8 * s), w / 2f, h / 2f - (fm.ascent + fm.descent) / 2, paint)
        }
        tiles.put(key, bmp)
        return bmp
    }

    /** Small filled circle (the color dot of the countdown widget). */
    fun dot(ctx: Context, colorHex: String, dp: Float): Bitmap {
        val s = scale(ctx)
        val px = (dp * s).toInt().coerceAtLeast(2)
        val key = "dot|$colorHex|$px"
        tiles.get(key)?.let { return it }
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawCircle(px / 2f, px / 2f, px / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = parseColor(colorHex) })
        tiles.put(key, bmp)
        return bmp
    }

    private fun textPaint(color: Int, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        this.color = color
        textSize = size
        typeface = heavy
        textAlign = Paint.Align.CENTER
    }

    /** minimumScaleFactor(0.5): shrink the text until it fits, at most to half the size. */
    private fun fit(paint: Paint, text: String, maxWidth: Float, size: Float) {
        val width = paint.measureText(text)
        if (width > maxWidth && width > 0) paint.textSize = maxOf(size * 0.5f, size * maxWidth / width)
    }

    private fun ellipsize(paint: Paint, text: String, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var t = text
        while (t.length > 1 && paint.measureText("$t…") > maxWidth) t = t.dropLast(1)
        return "$t…"
    }

    /** Decodes the JPEG downsampled to roughly the target size (widgets have little memory). */
    private fun source(ref: ImageRef, w: Int, h: Int): Bitmap? {
        val f: File = ref.file
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
        val key = "${ref.key}|${f.lastModified()}|$sample"
        sources.get(key)?.let { return it }
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        sources.put(key, bmp)
        return bmp
    }

    fun parseColor(hex: String): Int {
        val v = hex.trim().removePrefix("#").toLongOrNull(16) ?: 0x888888
        return (0xFF000000 or (v and 0xFFFFFF)).toInt()
    }

    /** Same rule as `Color.readableForeground` in the app. */
    fun readableForeground(color: Int): Int {
        val lum = 0.299 * Color.red(color) / 255 + 0.587 * Color.green(color) / 255 + 0.114 * Color.blue(color) / 255
        return if (lum > 0.6) Color.argb((0.85f * 255).toInt(), 0, 0, 0) else Color.WHITE
    }
}
