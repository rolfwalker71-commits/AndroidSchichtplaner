package ch.rolfwalker.shiftplanner.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.ShiftType
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.text.Normalizer
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A day read from the roster. */
data class ImportedDay(
    val date: String,          // yyyy-MM-dd
    val rawCode: String?,      // normalized code (e.g. F2, Frei) or null
    val typeId: String? = null // matched shift type (uuid)
)

data class ImportResult(val person: String, val days: List<ImportedDay>)

class PlanImportException(message: String) : Exception(message)

/**
 * Reads a monthly duty roster (PDF) on the device (port of PlanPDFImporter.swift): text layer (pdfbox) for names,
 * day numbers and month labels; colour analysis of the rendered page (PdfRenderer) for the symbols
 * (dot/X = off, palm = vacation) and the code cells.
 *
 * Differences to iOS: Android has no built-in OCR (Vision). Code cells that are images (as in POLYPOINT PEP plans)
 * are read by comparing the ink shape against built-in glyph templates of that roster font ([Glyphs]); cells that
 * still can't be read take the code of an identical-looking cell (as on iOS) or stay open for correction.
 * PDFs without a text layer (scans) can't be read.
 */
object PlanPdfImporter {
    private var pdfboxReady = false

    private fun unreadable() = PlanImportException(L("Die PDF-Datei konnte nicht gelesen werden."))
    private fun personNotFound(n: String) = PlanImportException(L("Keine Zeile für «%s» gefunden.", n))
    private fun noDays() = PlanImportException(L("Die Tageszahlen des Monats wurden nicht erkannt."))

    private fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private fun tokens(name: String): List<String> =
        fold(name).split(Regex("[^\\p{L}]+")).filter { it.length >= 3 }

    fun normalize(raw: String?): String? {
        val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val low = t.lowercase()
        if (low in listOf("frei", "free", "off", "x", "•", "●", ".", "…", "punkt", "dot")) return "Frei"
        if (low in listOf("ferien", "urlaub", "palme", "palm", "u")) return "Ferien"
        val compact = t.uppercase().filter { it.isLetterOrDigit() }
        return compact.ifEmpty { t }
    }

    /** Blocking; call off the main thread. */
    fun read(context: Context, uri: Uri, year: Int, month: Int, person: String): ImportResult {
        val wanted = tokens(person)
        if (wanted.isEmpty()) throw personNotFound(person)
        if (!pdfboxReady) { PDFBoxResourceLoader.init(context.applicationContext); pdfboxReady = true }
        val tmp = File(context.cacheDir, "import-plan.pdf")
        try {
            val ok = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } != null
            }.getOrDefault(false)
            if (!ok) throw unreadable()
            val doc = runCatching { PDDocument.load(tmp) }.getOrNull() ?: throw unreadable()
            doc.use { pdf ->
                if (pdf.numberOfPages == 0) throw unreadable()
                val pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = runCatching { PdfRenderer(pfd) }.getOrNull() ?: run { pfd.close(); throw unreadable() }
                renderer.use { r ->
                    var anyText = false
                    readTextLayer(pdf, r, year, month, wanted) { anyText = true }?.let { return it }
                    // No OCR fallback on Android: without a text layer the PDF can't be read.
                    if (!anyText) throw unreadable()
                    throw personNotFound(person)
                }
            }
        } finally {
            tmp.delete()
        }
    }

    // ---- Text layer -------------------------------------------------------------------------------------------------

    /** A text run with its rectangle in page points, origin bottom left (like PDFKit). [xs] = x of each char of [text]. */
    private class TextItem(val text: String, val minX: Float, val maxX: Float, val minY: Float, val maxY: Float, val xs: FloatArray) {
        val midX get() = (minX + maxX) / 2
        val midY get() = (minY + maxY) / 2
    }

    private class Collector : PDFTextStripper() {
        val positions = ArrayList<TextPosition>()
        private val seen = HashSet<String>()

        /** Collects every glyph; text drawn twice at the same place (bold imitation, e.g. the month labels) only once. */
        override fun processTextPosition(text: TextPosition) {
            val key = "${text.unicode}|${Math.round(text.xDirAdj * 2)}|${Math.round(text.yDirAdj * 2)}"
            if (seen.add(key)) positions += text
        }
    }

    /**
     * Words/cells and whole lines of a page. Chars on the same baseline are joined; a gap wider than ~1.6 spaces
     * starts a new item (table cells), so "01" "02" … are separate items while "Muster Anna" stays one.
     */
    private fun textItems(doc: PDDocument, pageIndex: Int, pageH: Float): Pair<List<TextItem>, List<TextItem>> {
        val c = Collector().apply { startPage = pageIndex + 1; endPage = pageIndex + 1; sortByPosition = true }
        runCatching { c.getText(doc) }
        val chars = c.positions.filter { it.unicode != null }
        if (chars.isEmpty()) return emptyList<TextItem>() to emptyList()
        val lines = ArrayList<MutableList<TextPosition>>()
        for (p in chars.sortedWith(compareBy({ it.yDirAdj }, { it.xDirAdj }))) {
            val line = lines.firstOrNull { abs(it[0].yDirAdj - p.yDirAdj) < 2f }
            if (line != null) line += p else lines += mutableListOf(p)
        }
        val words = ArrayList<TextItem>()
        val full = ArrayList<TextItem>()
        for (line in lines) {
            line.sortBy { it.xDirAdj }
            full += item(line, pageH, keepGaps = true)
            var cur = ArrayList<TextPosition>()
            var lastEnd = Float.NaN
            for (p in line) {
                val space = max(p.widthOfSpace.takeIf { it > 0 && !it.isNaN() } ?: (p.fontSizeInPt * 0.28f), 1.5f)
                if (cur.isNotEmpty() && p.xDirAdj - lastEnd > space * 1.6f) { words += item(cur, pageH, keepGaps = false); cur = ArrayList() }
                cur += p
                lastEnd = max(if (lastEnd.isNaN() || cur.size == 1) p.xDirAdj + p.widthDirAdj else lastEnd, p.xDirAdj + p.widthDirAdj)
            }
            if (cur.isNotEmpty()) words += item(cur, pageH, keepGaps = false)
        }
        return words.filter { it.text.isNotBlank() } to full.filter { it.text.isNotBlank() }
    }

    private fun item(ps: List<TextPosition>, pageH: Float, keepGaps: Boolean): TextItem {
        val sb = StringBuilder()
        val xs = ArrayList<Float>()
        var lastEnd = Float.NaN
        for (p in ps) {
            val u = p.unicode
            if (keepGaps && !lastEnd.isNaN() && p.xDirAdj - lastEnd > max(p.widthOfSpace, 1.5f) * 1.6f && sb.isNotEmpty() && sb.last() != ' ') {
                sb.append(' '); xs += lastEnd
            }
            for (ch in u) { sb.append(ch); xs += p.xDirAdj }
            lastEnd = p.xDirAdj + p.widthDirAdj
        }
        val minX = ps.minOf { it.xDirAdj }
        val maxX = ps.maxOf { it.xDirAdj + it.widthDirAdj }
        val baseline = ps.maxOf { it.yDirAdj }
        val h = ps.maxOf { it.heightDir }.coerceAtLeast(1f)
        // pdfbox: y from top (baseline). PDFKit-like: origin bottom left, from baseline up to the glyph height.
        val minY = pageH - baseline
        // trim leading/trailing spaces but keep the char positions aligned
        var s = sb.toString()
        var xArr = xs.toFloatArray()
        val lead = s.length - s.trimStart().length
        s = s.trim()
        xArr = xArr.copyOfRange(lead, min(xArr.size, lead + s.length))
        return TextItem(s, minX, maxX, minY, minY + h, xArr)
    }

    private val monthNames = listOf("januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember")
    private val monthRe = Regex("(Januar|Februar|März|April|Mai|Juni|Juli|August|September|Oktober|November|Dezember)\\s+(20\\d\\d)")

    /** Month labels ("Dezember 2026") of the day header, left to right, without duplicates. */
    private fun monthLabels(lines: List<TextItem>, headerY: Float): List<Pair<Int, Int>> {
        val found = ArrayList<Pair<Int, Float>>()   // key, x
        for (line in lines) {
            // only the label right above the weekdays (not the page title)
            if (!(line.midY > headerY && line.midY - headerY < 45)) continue
            for (m in monthRe.findAll(line.text)) {
                val mi = monthNames.indexOf(m.groupValues[1].lowercase())
                val yr = m.groupValues[2].toIntOrNull() ?: continue
                if (mi < 0) continue
                val x = line.xs.getOrElse(m.range.first) { line.minX }
                val key = yr * 12 + mi
                val i = found.indexOfFirst { it.first == key }
                if (i >= 0) found[i] = key to min(found[i].second, x) else found += key to x
            }
        }
        return found.sortedBy { it.second }.map { it.first / 12 to it.first % 12 + 1 }
    }

    private fun readTextLayer(doc: PDDocument, renderer: PdfRenderer, year: Int, month: Int, wanted: List<String>, sawText: () -> Unit): ImportResult? {
        for (pageIndex in 0 until min(doc.numberOfPages, renderer.pageCount)) {
            val pdPage = doc.getPage(pageIndex)
            val box = pdPage.cropBox
            val rotated = pdPage.rotation % 180 != 0
            val pageW = if (rotated) box.height else box.width
            val pageH = if (rotated) box.width else box.height
            val (items, lines) = textItems(doc, pageIndex, pageH)
            if (items.isNotEmpty()) sawText()
            val match = { t: TextItem -> val low = fold(t.text); wanted.all { w -> low.contains(w) } }
            val name = items.firstOrNull(match) ?: lines.firstOrNull(match) ?: continue

            // Day header: the row above the name with the most two-digit day numbers 01…31
            val days = items.filter { it.text.length == 2 && it.midY > name.midY && (it.text.toIntOrNull()?.let { n -> n in 1..31 } ?: false) }
            val clusters = ArrayList<MutableList<TextItem>>()
            for (d in days) {
                val c = clusters.firstOrNull { abs(it[0].midY - d.midY) < 2 }
                if (c != null) c += d else clusters += mutableListOf(d)
            }
            val header = clusters.maxByOrNull { it.size }?.sortedBy { it.midX } ?: continue
            if (header.size < 10) continue

            // Multi-month plans (e.g. 01.12.–03.01.): split into segments where the day number jumps back.
            val segments = ArrayList<MutableList<TextItem>>()
            var last = 0
            for (h in header) {
                val n = h.text.toIntOrNull() ?: 0
                if (segments.isEmpty() || n <= last) segments += mutableListOf(h) else segments.last() += h
                last = n
            }
            val labels = monthLabels(lines, header[0].midY)
            var segment: List<TextItem> = when {
                labels.size == segments.size && labels.indexOfFirst { it.first == year && it.second == month } >= 0 ->
                    segments[labels.indexOfFirst { it.first == year && it.second == month }]
                labels.size > 1 -> continue   // month not contained in this file
                else -> segments[0]
            }
            val dim = YearMonth.of(year, month).lengthOfMonth()
            segment = segment.filter { (it.text.toIntOrNull() ?: 99) <= dim }
            val minDays = if (segments.size > 1) 1 else 10
            if (segment.size < minDays) throw noDays()

            val bmp = render(renderer, pageIndex) ?: continue
            try {
                val sx = bmp.width / pageW
                val sy = bmp.height / pageH
                val pitch = if (segment.size > 1) (segment.last().midX - segment.first().midX) / (segment.size - 1) else 17f
                val cells = segment.map { col ->
                    analyzeCell(bmp, Rect(
                        (col.midX - pitch * 0.46f) * sx,
                        (pageH - name.midY - 8.5f) * sy,
                        pitch * 0.92f * sx,
                        17f * sy,
                    ))
                }
                val texts = recognizeCodes(cells)
                val result = segment.mapIndexed { i, col ->
                    val code = when (cells[i].kind) {
                        CellKind.TEXT -> texts[i]?.let(::fixCode)
                        CellKind.PALM -> "Ferien"
                        CellKind.FREE -> "Frei"
                        CellKind.EMPTY -> null
                    }
                    ImportedDay(String.format("%04d-%02d-%02d", year, month, col.text.toIntOrNull() ?: 0), code)
                }
                val person = name.text.replace(Regex("\\s+\\d+(?:[.,]\\d+)?\\s+[A-Za-z]$"), "")
                return ImportResult(person, result)
            } finally {
                bmp.recycle()
            }
        }
        return null
    }

    /** Page as white-backed bitmap, at most 4× and about 4200 px on the long side. */
    private fun render(renderer: PdfRenderer, index: Int): Bitmap? = runCatching {
        renderer.openPage(index).use { page ->
            val scale = min(4f, 4200f / max(page.width, page.height))
            val bmp = Bitmap.createBitmap(max(1, (page.width * scale).toInt()), max(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }.getOrNull()

    // ---- Cell analysis ------------------------------------------------------------------------------------------

    private data class Rect(val x: Float, val y: Float, val w: Float, val h: Float)

    private enum class CellKind { TEXT, PALM, FREE, EMPTY }

    private class CellInfo(
        val kind: CellKind,
        var mask: ByteArray = ByteArray(0),   // 0 = ink, 1 = background (only for TEXT)
        var w: Int = 0,
        var h: Int = 0,
        var forced: String? = null,
    )

    private class Px(val w: Int, val h: Int, val r: IntArray, val g: IntArray, val b: IntArray)

    /** Text recognition turns "S2" into "52": codes are letters, optionally followed by a digit. */
    private fun fixCode(raw: String): String? {
        var t = raw.uppercase().filter { it.isLetterOrDigit() }
        if (t == "5") t = "S"
        if (t.length == 2 && t.first() == '5' && t.last().isDigit()) t = "S" + t.drop(1)
        return t.ifEmpty { null }
    }

    private fun pixels(bmp: Bitmap, rect: Rect): Px? {
        val x0 = max(0, floor(rect.x).toInt())
        val y0 = max(0, floor(rect.y).toInt())
        val x1 = min(bmp.width, ceil(rect.x + rect.w).toInt())
        val y1 = min(bmp.height, ceil(rect.y + rect.h).toInt())
        val w = x1 - x0
        val h = y1 - y0
        if (w <= 4 || h <= 4) return null
        val argb = IntArray(w * h)
        bmp.getPixels(argb, 0, w, x0, y0, w, h)
        return Px(w, h, IntArray(w * h) { (argb[it] shr 16) and 0xFF }, IntArray(w * h) { (argb[it] shr 8) and 0xFF }, IntArray(w * h) { argb[it] and 0xFF })
    }

    /** Decides from the colours what the cell holds (code, palm, dot/X or nothing); for codes also the ink mask. */
    private fun analyzeCell(bmp: Bitmap, rect: Rect): CellInfo {
        // exclude border and underline (red/coloured bars for "Fix", "Büro" …)
        fun innerRect(dx: Float) = Rect(rect.x + rect.w * dx, rect.y + rect.h * 0.10f, rect.w * (1 - 2 * dx), rect.h * 0.58f)
        var p = pixels(bmp, innerRect(0.12f)) ?: return CellInfo(CellKind.EMPTY)
        val n = (p.w * p.h).toDouble()
        var red = 0.0; var navy = 0.0; var fill = 0.0; var green = 0.0; var brown = 0.0; var grey = 0.0; var blue = 0.0
        for (i in 0 until p.w * p.h) {
            val r = p.r[i]; val g = p.g[i]; val b = p.b[i]
            if (r > 200 && g < 90 && b < 90) red++ else if (b > r + 50 && b > g + 20 && b < 200 && r < 120) navy++
            if ((r < 70 && g > 90 && g < 200 && b > 180) || (r < 140 && g > 200 && b > 200) || (r > 230 && g > 100 && g < 170 && b < 110)) fill++
            if (g > r + 25 && g > b + 15) green++
            if (r > g + 25 && r < 190 && r + g + b < 360 && b < 120) brown++
            if (abs(r - g) < 14 && abs(g - b) < 14 && r > 80 && r < 190) grey++
            if (b > r + 60) blue++
        }
        red /= n; navy /= n; fill /= n; green /= n; brown /= n; grey /= n; blue /= n

        // Palm: much green; an "E" (green letter with red frame) has little green. (Globe: much blue as well → stays open.)
        // Filled cells: the letter (e.g. "W") fills almost the whole cell, so cut less of the border.
        if (fill > 0.35) pixels(bmp, innerRect(0.08f))?.let { p = it }
        if (green > 0.12 && red < 0.03) return if (blue > 0.25) CellInfo(CellKind.EMPTY) else CellInfo(CellKind.PALM)
        if (fill > 0.35 || navy > 0.04 || red > 0.04) {
            val mask = inkMask(p)
            val info = CellInfo(CellKind.TEXT, mask, p.w, p.h)
            if (fill > 0.35 && looksLikeW(mask, p.w, p.h)) info.forced = "W"
            info.mask = dropEdgeBlobs(mask, p.w, p.h)
            // Android: the glyph templates need the whole glyph. The iOS crop (10–68 % of the band) cuts the lower part,
            // so the mask for reading is taken from almost the full band height, without blobs touching any edge.
            val dx = if (fill > 0.35) 0.08f else 0.12f
            pixels(bmp, Rect(rect.x + rect.w * dx, rect.y + rect.h * 0.03f, rect.w * (1 - 2 * dx), rect.h * 0.94f))?.let { tall ->
                val m = dropEdgeBlobs(inkMask(tall), tall.w, tall.h, allEdges = true)
                if (m.any { it.toInt() == 0 }) { info.mask = m; info.w = tall.w; info.h = tall.h }
            }
            return info
        }
        if (green > 0.06) return CellInfo(CellKind.PALM)
        if (brown > 0.03 || grey > 0.04) return CellInfo(CellKind.FREE)
        return CellInfo(CellKind.EMPTY)
    }

    /** Dominant colour = background; everything clearly different (except red) is ink (0). */
    private fun inkMask(p: Px): ByteArray {
        val hist = HashMap<Int, Int>()
        for (q in 0 until p.w * p.h) {
            val k = (p.r[q] / 32 shl 6) or (p.g[q] / 32 shl 3) or (p.b[q] / 32)
            hist[k] = (hist[k] ?: 0) + 1
        }
        val dom = hist.maxByOrNull { it.value }?.key ?: 0
        val dr = ((dom shr 6) and 7) * 32 + 16
        val dg = ((dom shr 3) and 7) * 32 + 16
        val db = (dom and 7) * 32 + 16
        val mask = ByteArray(p.w * p.h) { 1 }
        for (q in 0 until p.w * p.h) {
            val r = p.r[q]; val g = p.g[q]; val b = p.b[q]
            if (abs(r - dr) + abs(g - dg) + abs(b - db) > 130 && !(r > 200 && g < 90 && b < 90)) mask[q] = 0
        }
        return mask
    }

    /**
     * Removes ink touching the left/right edge of the crop and thin lines (cell frame remains, underlines).
     * [allEdges] (Android glyph mask): also blobs touching top/bottom and specks smaller than 2 % of the ink.
     */
    private fun dropEdgeBlobs(mask: ByteArray, w: Int, h: Int, allEdges: Boolean = false): ByteArray {
        val inkTotal = if (allEdges) mask.count { it.toInt() == 0 } else 0
        val out = mask.copyOf()
        val seen = BooleanArray(w * h)
        var removedAny = false
        for (start in 0 until w * h) {
            if (mask[start].toInt() != 0 || seen[start]) continue
            val stack = ArrayDeque<Int>().apply { add(start) }
            val blob = ArrayList<Int>()
            var touches = false
            var bx0 = w; var bx1 = -1; var by0 = h; var by1 = -1
            seen[start] = true
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                blob += i
                val x = i % w; val y = i / w
                bx0 = min(bx0, x); bx1 = max(bx1, x); by0 = min(by0, y); by1 = max(by1, y)
                if (x == 0 || x == w - 1 || (allEdges && (y == 0 || y == h - 1))) touches = true
                for ((nx, ny) in arrayOf(x + 1 to y, x - 1 to y, x to y + 1, x to y - 1)) {
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                    val j = ny * w + nx
                    if (mask[j].toInt() == 0 && !seen[j]) { seen[j] = true; stack.add(j) }
                }
            }
            val thin = min(bx1 - bx0, by1 - by0) < 2 && max(bx1 - bx0, by1 - by0) >= 8
            val speck = allEdges && blob.size < max(4, inkTotal / 50)
            if (touches || thin || speck) { for (i in blob) out[i] = 1; removedAny = true }
        }
        if (allEdges) return out
        return if (removedAny && out.any { it.toInt() == 0 }) out else mask
    }

    /** The roster's "W" (two continuous side strokes, a block at the bottom), recognized by its raster shape (8 × 12). */
    private fun looksLikeW(mask: ByteArray, w: Int, h: Int): Boolean {
        var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x].toInt() == 0) { x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        if (x1 - x0 < 12 || y1 - y0 < 12) return false
        val bw = (x1 - x0 + 1).toDouble(); val bh = (y1 - y0 + 1).toDouble()
        fun ink(gx: Int, gy: Int): Boolean {
            val xa = (x0 + bw * gx / 8).toInt(); val xb = max((x0 + bw * (gx + 1) / 8).toInt(), xa + 1)
            val ya = (y0 + bh * gy / 12).toInt(); val yb = max((y0 + bh * (gy + 1) / 12).toInt(), ya + 1)
            var n = 0; var t = 0
            for (y in ya until min(yb, h)) for (x in xa until min(xb, w)) { t++; if (mask[y * w + x].toInt() == 0) n++ }
            return n * 2 > t
        }
        var sides = 0; var middle = 0
        for (gy in 0 until 8) {
            if (ink(0, gy) && ink(1, gy) && ink(6, gy) && ink(7, gy)) sides++
            if (!ink(3, gy) && !ink(4, gy)) middle++
        }
        var bottom = 0
        for (gy in 9..10) for (gx in 0 until 8) if (ink(gx, gy)) bottom++
        return sides >= 7 && middle >= 7 && bottom >= 12
    }

    /**
     * Reads the code cells. iOS uses Vision OCR here; Android compares each glyph of the ink mask with templates
     * ([Glyphs]). Cells that can't be read take the code of an identical-looking read cell (same codes are
     * pixel-identical images).
     */
    private fun recognizeCodes(cells: List<CellInfo>): Map<Int, String> {
        val out = HashMap<Int, String>()
        cells.forEachIndexed { index, cell ->
            if (cell.kind != CellKind.TEXT) return@forEachIndexed
            cell.forced?.let { out[index] = it; return@forEachIndexed }
            Glyphs.read(cell.mask, cell.w, cell.h)?.let { out[index] = it }
        }
        val known = out.mapNotNull { (i, code) -> shapeSignature(cells[i])?.let { it to code } }
        cells.forEachIndexed { index, cell ->
            if (cell.kind != CellKind.TEXT || out[index] != null) return@forEachIndexed
            val sig = shapeSignature(cell) ?: return@forEachIndexed
            val best = known.map { shapeDistance(sig, it.first) to it.second }.minByOrNull { it.first }
            if (best != null && best.first < 0.08) out[index] = best.second
        }
        return out
    }

    private class Signature(val bits: BooleanArray, val aspect: Double)

    /** Reduced ink image (raster 10 × 14 over the ink bounds) plus aspect ratio. */
    private fun shapeSignature(cell: CellInfo): Signature? {
        val w = cell.w; val h = cell.h
        var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if (cell.mask[y * w + x].toInt() == 0) { x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        if (x1 - x0 < 6 || y1 - y0 < 6) return null
        val bw = (x1 - x0 + 1).toDouble(); val bh = (y1 - y0 + 1).toDouble()
        val bits = BooleanArray(140)
        var k = 0
        for (gy in 0 until 14) for (gx in 0 until 10) {
            val xa = (x0 + bw * gx / 10).toInt(); val xb = max((x0 + bw * (gx + 1) / 10).toInt(), xa + 1)
            val ya = (y0 + bh * gy / 14).toInt(); val yb = max((y0 + bh * (gy + 1) / 14).toInt(), ya + 1)
            var n = 0; var t = 0
            for (y in ya until min(yb, h)) for (x in xa until min(xb, w)) { t++; if (cell.mask[y * w + x].toInt() == 0) n++ }
            bits[k++] = t > 0 && n * 2 > t
        }
        return Signature(bits, bw / bh)
    }

    private fun shapeDistance(a: Signature, b: Signature): Double {
        if (abs(a.aspect - b.aspect) >= 0.2) return 1.0
        var diff = 0
        for (i in a.bits.indices) if (a.bits[i] != b.bits[i]) diff++
        return diff.toDouble() / a.bits.size
    }

    /** Matches a code to an existing shift type (incl. aliases like in the PWA). */
    fun match(code: String?, types: List<ShiftType>): ShiftType? {
        code ?: return null
        val key = code.lowercase()
        types.firstOrNull { it.code.lowercase() == key }?.let { return it }
        val aliases = mapOf(
            "frei" to listOf("frei", "dienstfrei", "x", "punkt", "off", "day off"),
            "ferien" to listOf("ferien", "urlaub", "u", "palme", "vacation", "holiday"),
        )
        for ((canon, names) in aliases) {
            if (key in names || key == canon) {
                types.firstOrNull { it.code.lowercase() in names || it.name.lowercase() in names }?.let { return it }
            }
        }
        return types.firstOrNull { it.name.lowercase() == key }
    }
}

/**
 * Tiny template OCR for the code images of POLYPOINT PEP rosters (pixel font, two sizes): splits the ink mask into
 * glyphs (empty columns between them) and compares each glyph on a 7 × 14 raster with the templates below.
 * Returns null as soon as one glyph is unknown.
 */
internal object Glyphs {
    private const val GW = 7
    private const val GH = 14

    private class T(val ch: Char, val bits: BooleanArray, val aspect: Double)

    private val templates: List<T> by lazy {
        RAW.trimIndent().split(Regex("\\n\\s*\\n")).mapNotNull { block ->
            val lines = block.trim().lines().map { it.trim() }
            val ch = lines.firstOrNull()?.firstOrNull() ?: return@mapNotNull null
            val rows = lines.drop(1)
            val h = rows.size
            val w = rows.maxOf { it.length }
            val mask = ByteArray(w * h) { 1 }
            rows.forEachIndexed { y, r -> r.forEachIndexed { x, c -> if (c == '#') mask[y * w + x] = 0 } }
            raster(mask, w, 0, w - 1, 0, h - 1)?.let { T(ch, it.first, it.second) }
        }
    }

    private fun raster(mask: ByteArray, w: Int, x0: Int, x1: Int, y0: Int, y1: Int): Pair<BooleanArray, Double>? {
        if (x1 < x0 || y1 < y0) return null
        val bw = (x1 - x0 + 1).toDouble(); val bh = (y1 - y0 + 1).toDouble()
        val bits = BooleanArray(GW * GH)
        var k = 0
        for (gy in 0 until GH) for (gx in 0 until GW) {
            val xa = (x0 + bw * gx / GW).toInt(); val xb = max((x0 + bw * (gx + 1) / GW).toInt(), xa + 1)
            val ya = (y0 + bh * gy / GH).toInt(); val yb = max((y0 + bh * (gy + 1) / GH).toInt(), ya + 1)
            var n = 0; var t = 0
            for (y in ya until min(yb, y1 + 1)) for (x in xa until min(xb, x1 + 1)) { t++; if (mask[y * w + x].toInt() == 0) n++ }
            bits[k++] = t > 0 && n * 2 > t
        }
        return bits to bw / bh
    }

    fun read(mask: ByteArray, w: Int, h: Int): String? {
        if (w == 0 || h == 0) return null
        val colInk = IntArray(w)
        for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x].toInt() == 0) colInk[x]++
        val total = colInk.sum()
        if (total == 0) return null
        // glyph column ranges
        val ranges = ArrayList<IntRange>()
        var x = 0
        while (x < w) {
            if (colInk[x] > 0) {
                val s = x
                while (x < w && colInk[x] > 0) x++
                ranges += s until x
            } else x++
        }
        val glyphs = ranges.filter { r -> r.sumOf { colInk[it] } >= max(4, total / 40) }
        if (glyphs.isEmpty() || glyphs.size > 4) return null
        val sb = StringBuilder()
        for (r in glyphs) {
            var y0 = h; var y1 = -1
            for (y in 0 until h) for (xx in r) if (mask[y * w + xx].toInt() == 0) { y0 = min(y0, y); y1 = max(y1, y) }
            if (y1 - y0 < 4) return null
            val (bits, aspect) = raster(mask, w, r.first, r.last, y0, y1) ?: return null
            var best: T? = null
            var bestD = 1.0
            for (t in templates) {
                if (abs(t.aspect - aspect) > 0.28) continue
                var d = 0
                for (i in bits.indices) if (bits[i] != t.bits[i]) d++
                val dist = d.toDouble() / bits.size
                if (dist < bestD) { bestD = dist; best = t }
            }
            if (best == null || bestD > 0.2) return null
            sb.append(best.ch)
        }
        return sb.toString()
    }

    /** Glyphs taken from the code images of real rosters (small font of two-character codes, large font of single letters). */
    private const val RAW = """
        S
        .######
        #######
        ##.....
        ##.....
        ##.....
        ##.....
        ######.
        .######
        .....##
        .....##
        .....##
        .....##
        #######
        ######.

        2
        ..###..
        .#####.
        ##...##
        ##...##
        .....##
        .....##
        .....##
        ....##.
        ...##..
        ..##...
        .##....
        ##.....
        #######
        #######

        F
        #######
        #######
        ##.....
        ##.....
        ##.....
        ##.....
        ######.
        ######.
        ##.....
        ##.....
        ##.....
        ##.....
        ##.....
        ##.....

        4
        ....##..
        ...###..
        ...###..
        ..####..
        ..####..
        .##.##..
        .##.##..
        ##..##..
        ########
        ########
        ....##..
        ....##..
        ....##..
        ....##..

        3
        .#####.
        #######
        ##...##
        .....##
        .....##
        .....##
        ..####.
        ..####.
        .....##
        .....##
        .....##
        ##...##
        #######
        .#####.

        E
        ..#########
        .##########
        ###########
        ###........
        ###........
        ###........
        ########...
        ########...
        ########...
        ###........
        ###........
        ###........
        ###########
        .##########
        ..#########

        T
        ###########
        ###########
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....
        ....###....

        S
        ..########..
        .##########.
        ############
        ###......###
        ###.........
        ###.........
        ##########..
        .##########.
        ..##########
        .........###
        .........###
        ###......###
        ############
        .##########.
        ..########..

        W
        ###......###
        ###......###
        ###......###
        ###......###
        ###......###
        ###......###
        ###......###
        ###......###
        ###..##..###
        ###.####.###
        ############
        ############
        #####..#####
        ####....####
        ###......###

        F
        ###########
        ###########
        ###########
        ###........
        ###........
        ###........
        ########...
        ########...
        ########...
        ###........
        ###........
        ###........
        ###........
        ###........
        ###........

        A
        ...######...
        .##########.
        ############
        ####....####
        ###......###
        ###......###
        ###......###
        ############
        ############
        ############
        ###......###
        ###......###
        ###......###
        ###......###
        ###......###
        """
}
