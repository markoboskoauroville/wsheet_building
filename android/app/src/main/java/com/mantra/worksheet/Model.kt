package com.mantra.worksheet

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

data class Trace(val x: String = "", val y: String = "", val type: String = "lines")

data class Reg(
    val id: Long, val type: String, val src: String = "", val x: Double = 40.0, val y: Double = 30.0,
    val c: String = "", val tag: String = "", val traces: List<Trace> = emptyList(),
    val w: Int = 420, val h: Int = 300, val equal: Boolean = false,
)

data class Doc(val title: String, val dec: Int = 3, val created: String = "", val info: JSONObject? = null, val regs: List<Reg> = emptyList())

data class Entry(val name: String, val modified: Long)

class PlotTrace(val pts: DoubleArray, val err: String?, val type: String)

class Res(val box: JSONObject?, val err: String?, val text: String, val plot: List<PlotTrace>?)

object Store {
    const val EXT = ".wsheet"
    private val ids = AtomicLong(1)
    fun newId(): Long = ids.getAndIncrement()

    private fun dir(ctx: Context): File = File(ctx.filesDir, "sheets").apply { mkdirs() }

    fun safeName(s: String): String =
        s.replace(Regex("\\.(wsheet|json|xmcdz?|xml)$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[^\\p{L}\\p{N} _.()-]+"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(80)

    fun list(ctx: Context): List<Entry> =
        (dir(ctx).listFiles() ?: emptyArray()).filter { it.isFile && it.name.endsWith(EXT) }
            .map { Entry(it.name.removeSuffix(EXT), it.lastModified()) }.sortedByDescending { it.modified }

    fun exists(ctx: Context, name: String): Boolean = File(dir(ctx), name + EXT).exists()

    fun unique(ctx: Context, wanted: String): String {
        val base = safeName(wanted).ifEmpty { "Worksheet" }
        if (!exists(ctx, base)) return base
        var k = 2
        while (exists(ctx, "$base $k")) k++
        return "$base $k"
    }

    fun load(ctx: Context, name: String): Doc = parse(File(dir(ctx), name + EXT).readText()).copy(title = name)

    fun save(ctx: Context, doc: Doc) {
        val f = File(dir(ctx), doc.title + EXT)
        val tmp = File(dir(ctx), doc.title + EXT + ".tmp")
        tmp.writeText(text(doc))
        if (!tmp.renameTo(f)) { f.writeText(text(doc)); tmp.delete() }
    }

    fun delete(ctx: Context, name: String) { File(dir(ctx), name + EXT).delete() }

    fun rename(ctx: Context, old: String, wanted: String): String {
        val clean = safeName(wanted)
        if (clean.isEmpty() || clean == old) return old
        val name = unique(ctx, clean)
        return if (File(dir(ctx), old + EXT).renameTo(File(dir(ctx), name + EXT))) name else old
    }

    fun parse(text: String): Doc {
        val d = JSONObject(text.removePrefix("﻿"))
        val arr = d.optJSONArray("regions") ?: throw IllegalArgumentException("this is not a worksheet file (no regions in it)")
        val regs = ArrayList<Reg>()
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            var type = r.optString("type", "math")
            if (type == "note") type = "text"
            if (type != "math" && type != "text" && type != "plot") continue
            val traces = ArrayList<Trace>()
            val ta = r.optJSONArray("traces")
            if (ta != null) for (k in 0 until ta.length()) {
                val t = ta.optJSONObject(k) ?: continue
                val kind = t.optString("type", t.optString("kind", "lines"))
                traces.add(Trace(t.optString("x", ""), t.optString("y", ""), if (kind in listOf("lines", "points", "bars", "step")) kind else "lines"))
            }
            regs.add(Reg(newId(), type, r.optString("src", ""), r.optDouble("x", 40.0), r.optDouble("y", 40.0 + 40 * i),
                r.optString("c", ""), r.optString("tag", ""), traces, r.optInt("w", 420), r.optInt("h", 300), r.optBoolean("equal", false)))
        }
        regs.sortWith(compareBy<Reg> { it.y }.thenBy { it.x })
        val dec = d.optJSONObject("settings")?.optInt("decimals", 3) ?: d.optInt("dec", 3)
        return Doc(d.optString("title", ""), dec.coerceIn(0, 15), d.optString("created", ""), d.optJSONObject("info"), regs)
    }

    private fun regJson(r: Reg, full: Boolean): JSONObject {
        val o = JSONObject().put("type", r.type)
        if (full) { o.put("x", r.x); o.put("y", r.y) }
        if (r.type == "plot") {
            val ta = JSONArray()
            r.traces.forEach { ta.put(JSONObject().put("x", it.x).put("y", it.y).put("type", it.type)) }
            o.put("traces", ta)
            if (full) { o.put("w", r.w); o.put("h", r.h); if (r.equal) o.put("equal", true) }
        } else o.put("src", r.src)
        if (full && r.c.isNotEmpty()) o.put("c", r.c)
        if (full && r.tag.isNotEmpty()) o.put("tag", r.tag)
        return o
    }

    private val INCLUDE = Regex("^\\s*include\\s+[\"“”]([^\"“”]+)[\"“”]")
    fun find(ctx: Context, name: String): String? { val w = name.trim().lowercase(); return list(ctx).firstOrNull { it.name.trim().lowercase() == w }?.name }
    fun moduleDocs(ctx: Context, regs: List<Reg>): Map<String, Doc> {
        val out = LinkedHashMap<String, Doc>()
        fun walk(rs: List<Reg>, depth: Int) {
            if (depth > 12) return
            for (r in rs) {
                if (r.type != "math") continue
                val m = INCLUDE.find(r.src) ?: continue
                val name = find(ctx, m.groupValues[1]) ?: continue
                if (out.containsKey(name)) continue
                val d = try { load(ctx, name) } catch (e: Exception) { continue }
                out[name] = d
                walk(d.regs, depth + 1)
            }
        }
        walk(regs, 0)
        return out
    }
    fun modules(ctx: Context, regs: List<Reg>): JSONObject {
        val o = JSONObject()
        moduleDocs(ctx, regs).forEach { (k, d) -> val a = JSONArray(); d.regs.forEach { a.put(regJson(it, true)) }; o.put(k, a) }
        return o
    }

    fun text(doc: Doc, ctx: Context? = null): String {
        val now = Instant.now().toString()
        val o = JSONObject().put("format", "worksheet").put("version", 1).put("title", doc.title)
            .put("created", doc.created.ifEmpty { now }).put("modified", now)
            .put("settings", JSONObject().put("decimals", doc.dec))
        if (doc.info != null && doc.info.length() > 0) o.put("info", doc.info)
        val arr = JSONArray()
        doc.regs.forEach { arr.put(regJson(it, true)) }
        o.put("regions", arr)
        if (ctx != null) {
            val mods = moduleDocs(ctx, doc.regs)
            if (mods.isNotEmpty()) {
                val mo = JSONObject()
                mods.forEach { (k, d) -> val a = JSONArray(); d.regs.forEach { a.put(regJson(it, true)) }; mo.put(k, JSONObject().put("settings", JSONObject().put("decimals", d.dec)).put("regions", a)) }
                o.put("modules", mo)
            }
        }
        return o.toString(1) + "\n"
    }
    fun adopt(ctx: Context, mods: JSONObject?): List<String> {
        val made = ArrayList<String>()
        if (mods == null) return made
        for (k in mods.keys()) {
            val name = safeName(k)
            if (name.isEmpty() || find(ctx, name) != null) continue
            try { save(ctx, parse(mods.getJSONObject(k).toString()).copy(title = name)); made.add(name) } catch (e: Exception) { }
        }
        return made
    }

    fun calcJson(regs: List<Reg>, dec: Int, title: String = "", modules: JSONObject? = null): String {
        val arr = JSONArray()
        regs.forEach { arr.put(regJson(it, false)) }
        val o = JSONObject().put("dec", dec).put("title", title).put("regions", arr)
        if (modules != null && modules.length() > 0) o.put("modules", modules)
        return o.toString()
    }

    fun results(json: String, n: Int): List<Res> {
        val o = JSONObject(json)
        val arr = o.optJSONArray("r") ?: throw IllegalStateException(o.optString("error", "the calculation gave no answer"))
        val out = ArrayList<Res>()
        for (i in 0 until minOf(n, arr.length())) {
            val r = arr.getJSONObject(i)
            var plot: List<PlotTrace>? = null
            val pa = r.optJSONArray("plot")
            if (pa != null) {
                val l = ArrayList<PlotTrace>()
                for (k in 0 until pa.length()) {
                    val t = pa.getJSONObject(k)
                    val pts = t.optJSONArray("pts") ?: JSONArray()
                    val a = DoubleArray(pts.length() * 2)
                    for (j in 0 until pts.length()) { val p = pts.getJSONArray(j); a[2 * j] = p.optDouble(0); a[2 * j + 1] = p.optDouble(1) }
                    l.add(PlotTrace(a, if (t.isNull("err")) null else t.optString("err"), t.optString("type", "lines")))
                }
                plot = l
            }
            out.add(Res(r.optJSONObject("box"), if (r.has("err")) r.optString("err") else null, r.optString("res", ""), plot))
        }
        return out
    }
}

object Examples {
    private fun doc(title: String, vararg lines: Pair<String, String>): Doc {
        var y = 30.0
        val regs = lines.map { (type, src) ->
            val r = if (type == "plot") { val p = src.split("|"); Reg(Store.newId(), "plot", y = y, traces = listOf(Trace(p[0].trim(), p[1].trim(), "lines"))) }
            else Reg(Store.newId(), type, src, y = y)
            y += if (type == "plot") 320.0 else 45.0 + 20 * src.count { it == '\n' }
            r
        }
        return Doc(title, 3, "", null, regs)
    }
    private const val M = "math"
    private const val T = "text"
    val all: List<Doc> by lazy { listOf(
        doc("First steps", T to "First steps",
            T to "Tap a line to change it. A name gets a value with := and a line that ends with = shows the result. Everything below follows at once.",
            M to "a := 5", M to "b := 12", M to "c := sqrt(a^2 + b^2)", M to "c =", M to "a*b/2 =", M to "2/3 ="),
        doc("Beam with units", T to "A beam under a uniform load",
            T to "Numbers carry units. After = you may write the unit you want to see.",
            M to "q := 12 kN/m", M to "l := 6 m", M to "M.max := q*l^2/8", M to "M.max = kN*m",
            M to "b := 30 cm", M to "h := 50 cm", M to "W := b*h^2/6", M to "W = cm^3", M to "σ := M.max/W", M to "σ = MPa",
            T to "Adding metres to seconds is refused, and the line says why.", M to "3 m + 2 s ="),
        doc("Function and graph", T to "Bending moment along the beam",
            M to "q := 12 kN/m", M to "l := 6 m", M to "M(x) := q*x/2*(l - x)", M to "M(3 m) = kN*m",
            M to "i := 0..12", M to "xs[i] := i*l/12", M to "Mk[i] := M(xs[i])/(1 kN*m)", M to "xm[i] := xs[i]/(1 m)", "plot" to "xm | Mk",
            T to "A graph of a plain function of x:", "plot" to "t | sin(t)/t"),
        doc("Matrices", T to "A system of equations", M to "K := [4, -1, 0; -1, 4, -1; 0, -1, 4]", M to "f := [10; 0; 10]",
            M to "u := lsolve(K, f)", M to "u =", M to "|K| =", M to "K^-1 =", M to "K^T*u ="),
        doc("Sums, integrals, programs", T to "Calculus", M to "summation(k, 1, 100, k^2) =", M to "integral(x, 0, π, sin(x)) =",
            M to "x := 2", M to "deriv(x, x^3) =", T to "A program is several lines under one name.",
            M to "f(n) :=\n  s <- 0\n  for i in 1..n\n    s <- s + i\n  s", M to "f(100) =",
            M to "sgn(x) :=\n  1 if x > 0\n  -1 if x < 0\n  0 otherwise", M to "sgn(-4) ="),
        doc("Tunnel lining", T to "Hoop force in a circular lining",
            M to "γ := 26 kN/m^3", M to "H := 40 m", M to "p := γ*H", M to "p = kPa", M to "r := 5 m", M to "d := 30 cm",
            M to "N := p*r", M to "N = kN/m", M to "σ := N/d", M to "σ = MPa",
            T to "Earth pressure coefficient", M to "φ := 30 deg", M to "K.a := tan(45 deg - φ/2)^2", M to "K.a ="),
    ) }
}
