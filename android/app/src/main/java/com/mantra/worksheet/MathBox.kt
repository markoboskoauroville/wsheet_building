package com.mantra.worksheet

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class MathColors(val text: Int, val defined: Int, val keyword: Int, val unit: Int, val result: Int, val string: Int, val faint: Int)

class Box(val w: Float, val asc: Float, val desc: Float, val draw: (Canvas, Float, Float) -> Unit) { val h: Float get() = asc + desc }

class MathLayout(private val base: Float, private val colors: MathColors) {
    private val serif: Typeface = Typeface.SERIF
    private val bold: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    private val italic: Typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    private fun paint(sz: Float, k: String): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sz
        typeface = when (k) { "rs", "lh" -> bold; "kw" -> italic; else -> serif }
        color = when (k) { "lh" -> colors.defined; "kw" -> colors.keyword; "un" -> colors.unit; "rs" -> colors.result; "st" -> colors.string; "df" -> colors.faint; else -> colors.text }
    }
    private fun line(sz: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.text; style = Paint.Style.STROKE; strokeWidth = max(1.2f, sz * 0.055f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private fun small(sz: Float): Float = max(base * 0.58f, sz * 0.72f)

    private fun leaf(s: String, k: String, sz: Float): Box {
        val p = paint(sz, k); val fm = p.fontMetrics
        return Box(p.measureText(s), -fm.ascent * 0.92f, fm.descent, { c, x, y -> c.drawText(s, x, y, p) })
    }
    private fun rowOf(items: List<Box>, sz: Float): Box {
        if (items.isEmpty()) return Box(0f, sz * 0.8f, sz * 0.2f, { _, _, _ -> })
        val w = items.sumOf { it.w.toDouble() }.toFloat()
        return Box(w, items.maxOf { it.asc }, items.maxOf { it.desc }, { c, x, y -> var cx = x; for (b in items) { b.draw(c, cx, y); cx += b.w } })
    }
    private fun kids(o: JSONObject, sz: Float): List<Box> {
        val a = o.optJSONArray("c") ?: return emptyList()
        return (0 until a.length()).map { build(a.getJSONObject(it), sz) }
    }
    private fun fence(inner: Box, sz: Float, open: String, close: String): Box {
        val normal = sz * 1.35f
        if (inner.h <= normal) return rowOf(listOf(leaf(open, "o", sz), inner, leaf(close, "o", sz)), sz)
        val fw = sz * 0.32f; val pad = sz * 0.06f; val ln = line(sz)
        return Box(inner.w + 2 * fw + 2 * pad, inner.asc + pad, inner.desc + pad, { c, x, y ->
            val top = y - inner.asc - pad; val bot = y + inner.desc + pad; val mid = (top + bot) / 2
            if (open == "(") {
                val p = Path(); p.moveTo(x + fw, top); p.quadTo(x - fw * 0.25f, mid, x + fw, bot); c.drawPath(p, ln)
                val q = Path(); val r = x + inner.w + 2 * fw + 2 * pad; q.moveTo(r - fw, top); q.quadTo(r + fw * 0.25f, mid, r - fw, bot); c.drawPath(q, ln)
            } else {
                c.drawLine(x + fw * 0.5f, top, x + fw * 0.5f, bot, ln)
                val r = x + inner.w + 2 * fw + 2 * pad - fw * 0.5f; c.drawLine(r, top, r, bot, ln)
            }
            inner.draw(c, x + fw + pad, y)
        })
    }

    fun build(o: JSONObject, sz: Float = base): Box {
        val axis = sz * 0.27f
        when (o.optString("t")) {
            "s" -> return leaf(o.optString("s"), o.optString("k", "o"), sz)
            "sp" -> return Box((o.optDouble("w", 0.2) * sz).toFloat(), sz * 0.5f, 0f, { _, _, _ -> })
            "r" -> return rowOf(kids(o, sz), sz)
            "par" -> return fence(build(o.getJSONObject("a"), sz), sz, "(", ")")
            "abs" -> return fence(build(o.getJSONObject("a"), sz), sz, "|", "|")
            "f" -> {
                val fs = max(base * 0.62f, sz * 0.92f)
                val n = build(o.getJSONObject("a"), fs); val d = build(o.getJSONObject("b"), fs)
                val gap = sz * 0.12f; val pad = sz * 0.14f; val w = max(n.w, d.w) + 2 * pad; val ln = line(sz)
                return Box(w + sz * 0.1f, axis + gap + n.h, d.h + gap - axis, { c, x0, y ->
                    val x = x0 + sz * 0.05f
                    c.drawLine(x, y - axis, x + w, y - axis, ln)
                    n.draw(c, x + (w - n.w) / 2, y - axis - gap - n.desc)
                    d.draw(c, x + (w - d.w) / 2, y - axis + gap + d.asc)
                })
            }
            "p" -> {
                val b = build(o.getJSONObject("a"), sz); val e = build(o.getJSONObject("b"), small(sz))
                val shift = max(sz * 0.38f, b.asc - e.asc * 0.55f)
                return Box(b.w + e.w + sz * 0.04f, max(b.asc, shift + e.asc), max(b.desc, e.desc - shift), { c, x, y -> b.draw(c, x, y); e.draw(c, x + b.w + sz * 0.04f, y - shift) })
            }
            "b" -> {
                val b = build(o.getJSONObject("a"), sz); val s = build(o.getJSONObject("b"), small(sz))
                val drop = max(sz * 0.22f, b.desc - sz * 0.05f)
                return Box(b.w + s.w + sz * 0.03f, max(b.asc, s.asc - drop), max(b.desc, drop + s.desc), { c, x, y -> b.draw(c, x, y); s.draw(c, x + b.w + sz * 0.03f, y + drop) })
            }
            "q" -> {
                val a = build(o.getJSONObject("a"), sz); val rw = sz * 0.6f; val pad = sz * 0.1f; val top = sz * 0.16f; val ln = line(sz)
                return Box(rw + a.w + 2 * pad, a.asc + top, a.desc + sz * 0.04f, { c, x, y ->
                    val p = Path(); val yt = y - a.asc - top * 0.5f; val yb = y + a.desc
                    p.moveTo(x + rw * 0.08f, y - a.asc * 0.25f); p.lineTo(x + rw * 0.28f, y - a.asc * 0.33f); p.lineTo(x + rw * 0.52f, yb); p.lineTo(x + rw * 0.9f, yt); p.lineTo(x + rw + a.w + 2 * pad, yt)
                    c.drawPath(p, ln); a.draw(c, x + rw + pad, y)
                })
            }
            "g" -> {
                val op = leaf(o.optString("op"), "o", sz * 1.7f)
                val lo = build(o.getJSONObject("lo"), small(sz)); val hi = build(o.getJSONObject("hi"), small(sz))
                val w = max(op.w, max(lo.w, hi.w)); val oa = op.asc * 0.82f; val od = op.desc * 0.9f
                return Box(w, oa + hi.h, od + lo.h, { c, x, y ->
                    op.draw(c, x + (w - op.w) / 2, y); hi.draw(c, x + (w - hi.w) / 2, y - oa - hi.desc); lo.draw(c, x + (w - lo.w) / 2, y + od + lo.asc)
                })
            }
            "m" -> {
                val ra = o.getJSONArray("rows")
                val cells = (0 until ra.length()).map { i -> val r = ra.getJSONArray(i); (0 until r.length()).map { build(r.getJSONObject(it), sz) } }
                val nc = cells.maxOfOrNull { it.size } ?: 0
                val cw = FloatArray(nc); cells.forEach { r -> r.forEachIndexed { j, b -> cw[j] = max(cw[j], b.w) } }
                val ras = cells.map { r -> r.maxOfOrNull { it.asc } ?: sz * 0.8f }; val rds = cells.map { r -> r.maxOfOrNull { it.desc } ?: sz * 0.2f }
                val cg = sz * 0.75f; val rg = sz * 0.3f; val br = sz * 0.3f
                val hh = ras.sum() + rds.sum() + rg * max(0, cells.size - 1) + sz * 0.2f
                val ww = cw.sum() + cg * max(0, nc - 1) + 2 * br + sz * 0.2f; val ln = line(sz)
                return Box(ww, hh / 2 + axis, hh / 2 - axis, { c, x, y ->
                    val top = y - axis - hh / 2; val bot = top + hh
                    val l = Path(); l.moveTo(x + br, top); l.lineTo(x + br * 0.35f, top); l.lineTo(x + br * 0.35f, bot); l.lineTo(x + br, bot); c.drawPath(l, ln)
                    val r = Path(); r.moveTo(x + ww - br, top); r.lineTo(x + ww - br * 0.35f, top); r.lineTo(x + ww - br * 0.35f, bot); r.lineTo(x + ww - br, bot); c.drawPath(r, ln)
                    var cy = top + sz * 0.1f
                    cells.forEachIndexed { i, row ->
                        var cx = x + br + sz * 0.1f
                        row.forEachIndexed { j, b -> b.draw(c, cx + (cw[j] - b.w) / 2, cy + ras[i]); cx += cw[j] + cg }
                        cy += ras[i] + rds[i] + rg
                    }
                })
            }
            "v" -> {
                val rows = kids(o, sz); val rg = sz * 0.22f; val ind = sz * 0.5f
                val hh = rows.sumOf { it.h.toDouble() }.toFloat() + rg * max(0, rows.size - 1); val ww = (rows.maxOfOrNull { it.w } ?: 0f) + ind; val ln = line(sz)
                return Box(ww, hh / 2 + axis, hh / 2 - axis, { c, x, y ->
                    val top = y - axis - hh / 2
                    c.drawLine(x + sz * 0.15f, top, x + sz * 0.15f, top + hh, ln)
                    var cy = top
                    for (b in rows) { b.draw(c, x + ind, cy + b.asc); cy += b.h + rg }
                })
            }
        }
        return leaf("?", "o", sz)
    }
}

object PlotDraw {
    val palette = intArrayOf(0xFF1565C0.toInt(), 0xFFC62828.toInt(), 0xFF2E7D32.toInt(), 0xFFEF6C00.toInt(), 0xFF6A1B9A.toInt(), 0xFF00838F.toInt())

    private fun step(range: Double, n: Int): Double {
        val raw = range / n; val p = 10.0.pow(floor(log10(raw))); val f = raw / p
        return (if (f <= 1) 1.0 else if (f <= 2) 2.0 else if (f <= 5) 5.0 else 10.0) * p
    }
    private fun label(v: Double, st: Double): String {
        val a = kotlin.math.abs(v)
        if (a != 0.0 && (a >= 1e6 || a < 1e-4)) return String.format(java.util.Locale.US, "%.2e", v)
        val d = max(0, min(6, -floor(log10(st)).toInt()))
        return String.format(java.util.Locale.US, "%.${d}f", if (kotlin.math.abs(v) < st * 1e-9) 0.0 else v)
    }

    fun draw(c: Canvas, w: Float, h: Float, traces: List<PlotTrace>, fg: Int, grid: Int, textPx: Float, equal: Boolean) {
        var x0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var y1 = -Double.MAX_VALUE; var any = false
        for (t in traces) { var i = 0; while (i + 1 < t.pts.size) { val x = t.pts[i]; val y = t.pts[i + 1]; if (x.isFinite() && y.isFinite()) { any = true; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }; i += 2 } }
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; textSize = textPx }
        if (!any) { c.drawText("nothing to draw yet", textPx, h / 2, tp); return }
        if (x1 - x0 < 1e-300) { x0 -= 1; x1 += 1 }
        if (y1 - y0 < 1e-300) { y0 -= 1; y1 += 1 }
        val py = (y1 - y0) * 0.06; y0 -= py; y1 += py
        val left = textPx * 4.2f; val right = textPx * 0.8f; val top = textPx * 0.8f; val bottom = textPx * 2f
        var pw = w - left - right; var ph = h - top - bottom
        if (pw < 10 || ph < 10) return
        if (equal) { val sx = pw / (x1 - x0); val sy = ph / (y1 - y0); if (sx > sy) { val m = (pw / sy - (x1 - x0)) / 2; x0 -= m; x1 += m } else { val m = (ph / sx - (y1 - y0)) / 2; y0 -= m; y1 += m } }
        val fx = { x: Double -> (left + (x - x0) / (x1 - x0) * pw).toFloat() }
        val fy = { y: Double -> (top + ph - (y - y0) / (y1 - y0) * ph).toFloat() }
        val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = grid; strokeWidth = max(1f, textPx * 0.06f) }
        val ap = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; strokeWidth = max(1.5f, textPx * 0.1f) }
        val sx = step(x1 - x0, max(2, (pw / (textPx * 5)).toInt())); val sy = step(y1 - y0, max(2, (ph / (textPx * 3)).toInt()))
        var gx = ceil(x0 / sx) * sx
        tp.textAlign = Paint.Align.CENTER
        while (gx <= x1 + sx * 1e-9) { val X = fx(gx); c.drawLine(X, top, X, top + ph, gp); c.drawText(label(gx, sx), X, top + ph + textPx * 1.3f, tp); gx += sx }
        var gy = ceil(y0 / sy) * sy
        tp.textAlign = Paint.Align.RIGHT
        while (gy <= y1 + sy * 1e-9) { val Y = fy(gy); c.drawLine(left, Y, left + pw, Y, gp); c.drawText(label(gy, sy), left - textPx * 0.4f, Y + textPx * 0.35f, tp); gy += sy }
        if (y0 < 0 && y1 > 0) c.drawLine(left, fy(0.0), left + pw, fy(0.0), ap)
        if (x0 < 0 && x1 > 0) c.drawLine(fx(0.0), top, fx(0.0), top + ph, ap)
        val frame = Paint(ap).apply { style = Paint.Style.STROKE; strokeWidth = max(1f, textPx * 0.07f) }
        c.drawRect(left, top, left + pw, top + ph, frame)
        c.save(); c.clipRect(left, top, left + pw, top + ph)
        traces.forEachIndexed { k, t ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette[k % palette.size]; strokeWidth = max(2.5f, textPx * 0.16f); style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
            val n = t.pts.size / 2
            when (t.type) {
                "points" -> { p.style = Paint.Style.FILL; for (i in 0 until n) c.drawCircle(fx(t.pts[2 * i]), fy(t.pts[2 * i + 1]), textPx * 0.28f, p) }
                "bars" -> { p.style = Paint.Style.FILL; val bw = max(2f, pw / max(1, n) * 0.6f); val zero = fy(max(y0, min(y1, 0.0))); for (i in 0 until n) { val X = fx(t.pts[2 * i]); val Y = fy(t.pts[2 * i + 1]); c.drawRect(X - bw / 2, min(Y, zero), X + bw / 2, max(Y, zero), p) } }
                else -> {
                    val path = Path(); var pen = false; var lastY = 0f
                    for (i in 0 until n) {
                        val x = t.pts[2 * i]; val y = t.pts[2 * i + 1]
                        if (!x.isFinite() || !y.isFinite()) { pen = false; continue }
                        val X = fx(x); val Y = fy(y)
                        if (!pen) { path.moveTo(X, Y); pen = true } else { if (t.type == "step") path.lineTo(X, lastY); path.lineTo(X, Y) }
                        lastY = Y
                    }
                    c.drawPath(path, p)
                    if (n == 1) { p.style = Paint.Style.FILL; c.drawCircle(fx(t.pts[0]), fy(t.pts[1]), textPx * 0.3f, p) }
                }
            }
        }
        c.restore()
    }
}
