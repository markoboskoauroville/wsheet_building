package com.mantra.worksheet

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File

object Export {
    fun cacheFile(ctx: Context, name: String): File {
        val d = File(ctx.cacheDir, "share"); d.mkdirs()
        d.listFiles()?.forEach { it.delete() }
        return File(d, name)
    }

    fun share(ctx: Context, f: File, mime: String) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".share", f)
        val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri(f.name, uri)
        ctx.startActivity(Intent.createChooser(i, f.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareText(ctx: Context, title: String, text: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, text)
        ctx.startActivity(Intent.createChooser(i, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun pdf(ctx: Context, title: String, regs: List<Reg>, results: Map<Long, Res>): File {
        val pw = 595; val ph = 842; val m = 48f; val width = pw - 2 * m
        val black = MathColors(Color.BLACK, Color.BLACK, Color.DKGRAY, Color.BLACK, Color.BLACK, Color.DKGRAY, Color.DKGRAY)
        val layout = MathLayout(12.5f, black)
        val pdf = PdfDocument(); var pageNo = 0
        var page: PdfDocument.Page? = null; var y = 0f
        val foot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GRAY; textSize = 8f; textAlign = Paint.Align.CENTER }
        fun newPage() {
            page?.let { pdf.finishPage(it) }
            pageNo++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pw, ph, pageNo).create())
            page!!.canvas.drawText(title + "   ·   " + pageNo, pw / 2f, ph - 24f, foot)
            y = m
        }
        fun need(h: Float) { if (page == null || y + h > ph - m) newPage() }
        newPage()
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f }
        val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 17f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val err = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(176, 0, 32); textSize = 9f }
        val note = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 9f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC) }
        fun para(s: String, p: TextPaint, gap: Float) {
            val sl = StaticLayout.Builder.obtain(s, 0, s.length, p, width.toInt()).build()
            need(sl.height + gap)
            val c = page!!.canvas; c.save(); c.translate(m, y); sl.draw(c); c.restore(); y += sl.height + gap
        }
        para(title, head, 14f)
        for (r in regs) {
            val res = results[r.id]
            when (r.type) {
                "text" -> if (r.src.isNotBlank()) para(r.src, tp, 9f)
                "plot" -> {
                    val h = 230f; need(h + 10f)
                    val c = page!!.canvas; c.save(); c.translate(m, y)
                    PlotDraw.draw(c, width.coerceAtMost(420f), h, res?.plot ?: emptyList(), Color.BLACK, Color.LTGRAY, 8.5f, r.equal)
                    c.restore(); y += h + 4f
                    para(r.traces.joinToString("; ") { it.y + if (it.x.isNotBlank()) " against " + it.x else "" }, note, 10f)
                }
                else -> {
                    if (r.src.isBlank()) continue
                    val bj = res?.box
                    if (bj != null) {
                        val b = layout.build(bj); val sc = if (b.w > width) width / b.w else 1f
                        need(b.h * sc + 9f)
                        val c = page!!.canvas; c.save(); c.translate(m, y); c.scale(sc, sc); b.draw(c, 0f, b.asc); c.restore(); y += b.h * sc + 5f
                    } else para(r.src, tp, 4f)
                    if (res?.err != null) para(res.err, err, 4f)
                    if (r.c.isNotBlank()) para(r.c, note, 4f)
                    y += 4f
                }
            }
        }
        page?.let { pdf.finishPage(it) }
        val f = cacheFile(ctx, Store.safeName(title).ifEmpty { "Worksheet" } + ".pdf")
        f.outputStream().use { pdf.writeTo(it) }
        pdf.close()
        return f
    }
}
