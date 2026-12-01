package ch.rolfwalker.shiftplanner.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.graphics.toArgb
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.Holidays
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.PlannedShift
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.ui.colorOf
import ch.rolfwalker.shiftplanner.ui.readableForeground
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Shareable files: month plan as PDF/PNG and shifts as ICS (port of ExportService.swift). */
object Export {
    fun fileName(month: LocalDate, ext: String) = "Shiftplanner-${DayKey.key(month).take(7)}.$ext"

    // ---- PDF and image ------------------------------------------------------------------------------------------

    /** A4 portrait (595 × 842 pt), one page. */
    fun pdf(context: Context, month: LocalDate): File? = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(MonthSheet.W, MonthSheet.H, 1).create())
        MonthSheet.draw(page.canvas, month)
        doc.finishPage(page)
        val f = File(FileShare.dir(context), fileName(month, "pdf"))
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        f
    }.getOrNull()

    /** The same sheet as PNG at scale 3 (ImageRenderer.scale = 3). */
    fun png(context: Context, month: LocalDate): File? = runCatching {
        val scale = 3f
        val bmp = Bitmap.createBitmap((MonthSheet.W * scale).toInt(), (MonthSheet.H * scale).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        MonthSheet.draw(c, month)
        val f = File(FileShare.dir(context), fileName(month, "png"))
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        f
    }.getOrNull()

    // ---- ICS ----------------------------------------------------------------------------------------------------

    /** Calendar file (RFC 5545). [prefix] filters e.g. to "2026-10" (month) or "2026-" (year); empty = everything. */
    fun ics(context: Context, prefix: String = "", name: String): File? = runCatching {
        val utc = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
        val dayFmt = DateTimeFormatter.ofPattern("yyyyMMdd")
        val stamp = utc.format(java.time.Instant.now())
        val zone = ZoneId.systemDefault()

        val lines = mutableListOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Shiftplanner//DE", "CALSCALE:GREGORIAN", "X-WR-CALNAME:${escape(name)}")
        for (p in Store.current) {
            if (!p.date.startsWith(prefix)) continue
            val t = p.type
            val day = DayKey.date(p.date) ?: continue
            val title = if (t.allDay) t.name else "${t.code} · ${t.name}"
            val event = mutableListOf("BEGIN:VEVENT", "UID:${p.date}-${t.uuid}@shiftplanner", "DTSTAMP:$stamp")
            if (t.allDay) {
                event += "DTSTART;VALUE=DATE:${dayFmt.format(day)}"
                event += "DTEND;VALUE=DATE:${dayFmt.format(day.plusDays(1))}"
                event += "TRANSP:TRANSPARENT"
            } else {
                val s = p.start ?: continue
                val e = p.end ?: continue
                event += "DTSTART:${utc.format(s.atZone(zone).toInstant())}"
                event += "DTEND:${utc.format(e.atZone(zone).toInstant())}"
            }
            event += "SUMMARY:${escape(title)}"
            if (!t.allDay && t.breakMinutes > 0) event += "DESCRIPTION:${escape(L("Pause %d Min", t.breakMinutes))}"
            event += "END:VEVENT"
            lines += event
        }
        lines += "END:VCALENDAR"
        val fname = if (prefix.isEmpty()) "Shiftplanner.ics" else "Shiftplanner-${prefix.trim('-')}.ics"
        val f = File(FileShare.dir(context), fname)
        f.writeText(lines.joinToString("\r\n") { fold(it) } + "\r\n")
        f
    }.getOrNull()

    private fun escape(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n")

    /** Lines over 75 octets are folded as the RFC requires. */
    private fun fold(line: String): String {
        if (line.toByteArray().size <= 75) return line
        val out = StringBuilder()
        val current = StringBuilder()
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val ch = String(Character.toChars(cp))
            if ((current.toString() + ch).toByteArray().size > 74) { out.append(current).append("\r\n "); current.setLength(0) }
            current.append(ch)
            i += Character.charCount(cp)
        }
        return out.append(current).toString()
    }
}

/** Printable month plan (A4 portrait), drawn on a canvas in PDF points (MonthPlanSheet.swift). */
internal object MonthSheet {
    const val W = 595
    const val H = 842
    private const val PAD = 28f
    private const val GAP = 4f
    private const val CELL_H = 103f   // frame 98 + 5 top padding

    private val secondary = Color.argb(153, 60, 60, 67)   // iOS secondaryLabel (light)
    private val black = Color.BLACK
    private val red = Color.rgb(255, 59, 48)
    private val gray = Color.rgb(142, 142, 147)
    private val cellBg = Color.rgb(242, 242, 242)        // gray.opacity(0.1) on white

    private fun paint(size: Float, color: Int, bold: Boolean = false, semibold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = when {
            bold -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            semibold -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.SANS_SERIF
        }
    }

    fun draw(c: Canvas, month: LocalDate) {
        c.drawColor(Color.WHITE)
        val prefix = DayKey.key(month).take(7)
        val byDate: Map<String, PlannedShift> = Store.current.associateBy { it.date }
        val monthShifts = byDate.filterKeys { it.startsWith(prefix) }.values
        val used = monthShifts.map { it.type }.distinctBy { it.uuid }.sortedBy { it.sortOrder }
        val hours = monthShifts.sumOf { it.type.netHours }
        val width = W - 2 * PAD

        // Header: month (28 bold) and planned hours (13, secondary), first text baselines aligned
        val title = paint(28f, black, bold = true)
        val sub = paint(13f, secondary)
        var y = PAD
        val titleBase = y - title.fontMetrics.ascent
        c.drawText(Fmt.monthYear(month), PAD, titleBase, title)
        val hoursText = L("%s Std. geplant", DayKey.hoursString(hours))
        c.drawText(hoursText, W - PAD - sub.measureText(hoursText), titleBase, sub)
        y += title.fontMetrics.descent - title.fontMetrics.ascent + 14f

        // Weekday symbols
        val colW = (width - 6 * GAP) / 7
        val wd = paint(12f, secondary, semibold = true)
        val wdBase = y - wd.fontMetrics.ascent
        DayKey.weekdaySymbols.forEachIndexed { i, s ->
            val x = PAD + i * (colW + GAP) + (colW - wd.measureText(s)) / 2
            c.drawText(s, x, wdBase, wd)
        }
        y += wd.fontMetrics.descent - wd.fontMetrics.ascent + 14f

        // Grid
        val cells = DayKey.monthCells(month)
        cells.forEachIndexed { i, day ->
            if (day == null) return@forEachIndexed
            val col = i % 7
            val row = i / 7
            cell(c, day, byDate[DayKey.key(day)]?.type, PAD + col * (colW + GAP), y + row * (CELL_H + GAP), colW)
        }
        val rows = (cells.size + 6) / 7
        y += rows * CELL_H + (rows - 1) * GAP + 14f

        // Legend
        if (used.isNotEmpty()) {
            val text = paint(12f, black)
            for (t in used) {
                val chipH = chip(c, t, PAD, y, compact = true)
                val base = y + chipH / 2 - (text.fontMetrics.ascent + text.fontMetrics.descent) / 2
                val chipW = chipWidth(t, compact = true)
                c.drawText("${t.name} · ${t.timeRange}", PAD + chipW + 8f, base, text)
                y += chipH + 4f
            }
        }

        // Footer at the bottom
        val foot = paint(10f, secondary)
        c.drawText(L("Erstellt mit Shiftplanner · %s", Fmt.date(LocalDate.now())), PAD, H - PAD - foot.fontMetrics.descent, foot)
    }

    private fun cell(c: Canvas, day: LocalDate, type: ShiftType?, x: Float, top: Float, w: Float) {
        val key = DayKey.key(day)
        val holiday = Holidays.name(key)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cellBg }
        c.drawRoundRect(RectF(x, top, x + w, top + CELL_H), 8f, 8f, bg)
        val cx = x + w / 2
        var y = top + 5f
        val num = paint(12f, if (holiday != null) red else black, semibold = true)
        val n = Fmt.dayNumber(day)
        c.drawText(n, cx - num.measureText(n) / 2, y - num.fontMetrics.ascent, num)
        y += num.fontMetrics.descent - num.fontMetrics.ascent + 3f
        if (type != null) {
            val cw = chipWidth(type, compact = false).coerceAtMost(w - 4f)
            val h = chip(c, type, cx - cw / 2, y, compact = false, maxWidth = w - 4f)
            y += h + 3f
            if (!type.allDay) {
                val t = paint(7f, gray)
                val s = type.timeRange
                c.drawText(s, cx - t.measureText(s) / 2, y - t.fontMetrics.ascent, t)
                y += t.fontMetrics.descent - t.fontMetrics.ascent + 3f
            }
        }
        if (holiday != null) {
            val hol: String = holiday
            val p = paint(7f, red)
            // lineLimit(1) + minimumScaleFactor(0.6), then truncation
            val avail = w - 4f
            val full = p.measureText(hol)
            if (full > avail) p.textSize = maxOf(7f * 0.6f, 7f * avail / full)
            var s = hol
            while (s.length > 1 && p.measureText(s) > avail) s = s.dropLast(2) + "…"
            c.drawText(s, cx - p.measureText(s) / 2, y - p.fontMetrics.ascent, p)
        }
    }

    private fun chipPaint(compact: Boolean, fg: Int) = paint(if (compact) 11f else 14f, fg, bold = true)

    private fun chipWidth(t: ShiftType, compact: Boolean): Float {
        val p = chipPaint(compact, black)
        return p.measureText(t.code) + (if (compact) 12f else 12f)
    }

    /** Colored rounded label with the code; returns its height. */
    private fun chip(c: Canvas, t: ShiftType, x: Float, y: Float, compact: Boolean, maxWidth: Float = Float.MAX_VALUE): Float {
        val color = colorOf(t.colorHex)
        val p = chipPaint(compact, color.readableForeground.toArgb())
        val padV = if (compact) 3f else 2f
        val h = p.fontMetrics.descent - p.fontMetrics.ascent + 2 * padV
        var w = p.measureText(t.code) + 12f
        if (w > maxWidth) { p.textSize *= maxWidth / w; w = maxWidth }
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toArgb() }
        c.drawRoundRect(RectF(x, y, x + w, y + h), if (compact) 8f else 6f, if (compact) 8f else 6f, bg)
        val base = y + h / 2 - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2
        c.drawText(t.code, x + (w - p.measureText(t.code)) / 2, base, p)
        return h
    }
}
