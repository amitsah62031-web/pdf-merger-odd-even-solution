package com.example.pdfmergerpro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.tom_roster.pdfbox.android.PDFBoxResourceLoader
import com.tom_roster.pdfbox.pdmodel.PDDocument
import com.tom_roster.pdfbox.pdmodel.PDPage
import com.tom_roster.pdfbox.pdmodel.PDPageContentStream
import com.tom_roster.pdfbox.pdmodel.common.PDRectangle
import com.tom_roster.pdfbox.pdmodel.graphics.image.JPEGFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

enum class Level(val label: String, val lo: Int, val hi: Int, val edge: Float) {
    LIGHT("Light", 0, 235, 0f),
    MEDIUM("Medium", 60, 215, 0.005f),
    STRONG("Strong", 90, 190, 0.012f)
}

object PdfTools {

    fun nameOf(ctx: Context, uri: Uri): String =
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && i >= 0) c.getString(i) else null
        } ?: "file.pdf"

    /** Merge all PDFs. Odd-page PDFs get one blank white page at the end. */
    private fun mergeWithBlank(ctx: Context, uris: List<Uri>, out: File) {
        val dest = PDDocument()
        val sources = mutableListOf<PDDocument>()
        try {
            for (u in uris) {
                val doc = ctx.contentResolver.openInputStream(u)!!.use { PDDocument.load(it) }
                sources += doc // must stay open until dest.save()
                val n = doc.numberOfPages
                for (i in 0 until n) dest.importPage(doc.getPage(i))
                if (n % 2 == 1) dest.addPage(PDPage(doc.getPage(n - 1).mediaBox))
            }
            dest.save(out)
        } finally {
            sources.forEach { runCatching { it.close() } }
            runCatching { dest.close() }
        }
    }

    /** level == null -> plain merge, otherwise merge + ink cleaning. */
    suspend fun run(
        ctx: Context, uris: List<Uri>, dest: Uri, level: Level?,
        onProgress: (Float) -> Unit
    ) = withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(ctx)
        val merged = File(ctx.cacheDir, "merged.pdf")
        val cleaned = File(ctx.cacheDir, "cleaned.pdf")
        try {
            mergeWithBlank(ctx, uris, merged)
            onProgress(if (level == null) 0.9f else 0.3f)
            val result = if (level == null) merged else {
                cleanPdf(merged, cleaned, level) { onProgress(0.3f + 0.7f * it) }
                cleaned
            }
            ctx.contentResolver.openOutputStream(dest)!!.use { o ->
                result.inputStream().use { it.copyTo(o) }
            }
            onProgress(1f)
        } finally {
            merged.delete(); cleaned.delete()
        }
    }

    private fun cleanPdf(src: File, out: File, level: Level, onProgress: (Float) -> Unit) {
        val pfd = ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY)
        PdfRenderer(pfd).use { r ->
            PDDocument().use { doc ->
                for (i in 0 until r.pageCount) {
                    r.openPage(i).use { page ->
                        val wPt = page.width
                        val hPt = page.height
                        val scale = min(200f / 72f, 2400f / max(wPt, hPt))
                        val bmp = Bitmap.createBitmap(
                            (wPt * scale).toInt(), (hPt * scale).toInt(), Bitmap.Config.ARGB_8888
                        )
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        cleanBitmap(bmp, level)
                        val pd = PDPage(PDRectangle(wPt.toFloat(), hPt.toFloat()))
                        doc.addPage(pd)
                        val img = JPEGFactory.createFromImage(doc, bmp, 0.8f)
                        PDPageContentStream(doc, pd).use {
                            it.drawImage(img, 0f, 0f, wPt.toFloat(), hPt.toFloat())
                        }
                        bmp.recycle()
                    }
                    onProgress((i + 1f) / r.pageCount)
                }
                doc.save(out)
            }
        }
        pfd.close()
    }

    /** Background normalisation: estimate local paper/ink-shadow level, divide it out, then stretch levels. */
    private fun cleanBitmap(bmp: Bitmap, level: Level) {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            gray[i] = ((Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000)
        }
        val b = 32
        val bw = (w + b - 1) / b
        val bh = (h + b - 1) / b
        val mx = FloatArray(bw * bh)
        for (by in 0 until bh) for (bx in 0 until bw) {
            var m = 0
            for (y in by * b until min(h, by * b + b)) {
                val row = y * w
                for (x in bx * b until min(w, bx * b + b)) if (gray[row + x] > m) m = gray[row + x]
            }
            mx[by * bw + bx] = m.toFloat()
        }
        // 3x3 smoothing of the background map
        val bg = FloatArray(bw * bh)
        for (by in 0 until bh) for (bx in 0 until bw) {
            var s = 0f; var n = 0
            for (dy in -1..1) for (dx in -1..1) {
                val yy = by + dy; val xx = bx + dx
                if (yy in 0 until bh && xx in 0 until bw) { s += mx[yy * bw + xx]; n++ }
            }
            bg[by * bw + bx] = s / n
        }
        val lo = level.lo
        val hi = level.hi
        val edgeX = (w * level.edge).toInt()
        val edgeY = (h * level.edge).toInt()
        for (y in 0 until h) {
            val fy = ((y + 0.5f) / b - 0.5f).coerceIn(0f, bh - 1f)
            val y0 = fy.toInt(); val y1 = min(y0 + 1, bh - 1); val ty = fy - y0
            for (x in 0 until w) {
                val idx = y * w + x
                if (x < edgeX || x >= w - edgeX || y < edgeY || y >= h - edgeY) {
                    px[idx] = Color.WHITE; continue
                }
                val fx = ((x + 0.5f) / b - 0.5f).coerceIn(0f, bw - 1f)
                val x0 = fx.toInt(); val x1 = min(x0 + 1, bw - 1); val tx = fx - x0
                val top = bg[y0 * bw + x0] * (1 - tx) + bg[y0 * bw + x1] * tx
                val bot = bg[y1 * bw + x0] * (1 - tx) + bg[y1 * bw + x1] * tx
                val bgv = max(1f, top * (1 - ty) + bot * ty)
                val norm = min(255f, gray[idx] * 255f / bgv)
                val v = ((norm - lo) * 255f / (hi - lo)).toInt().coerceIn(0, 255)
                px[idx] = Color.rgb(v, v, v)
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }
}
