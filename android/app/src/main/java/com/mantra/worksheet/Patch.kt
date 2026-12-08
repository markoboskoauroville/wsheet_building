package com.mantra.worksheet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

private class PNode(val id: Int, val kind: String, val title: String, val line: Int, val ins: List<Pair<String, Boolean>>, val outs: List<Pair<String, String>>, val err: String?) {
    var y = 0f
    val from = HashMap<String, String>()        // input name -> the master's names that feed it
    val h: Float get() = HEAD + ROW * (ins.size + outs.size) + PAD
    fun inY(name: String?): Float { val i = ins.indexOfFirst { it.first == name }; return y + if (i >= 0) HEAD + ROW * i + ROW / 2 else HEAD / 2 }
    fun outY(name: String): Float { val i = outs.indexOfFirst { it.first == name }.coerceAtLeast(0); return y + HEAD + ROW * (ins.size + i) + ROW / 2 }
}
private class Trunk(val from: Int, val y1: Float, val ends: List<Float>, val toShow: Boolean) { var lane = 0; val y2: Float get() = ends.max() }
private class Laid(val nodes: List<PNode>, val trunks: List<Trunk>, val lanes: Int, val height: Float, val data: Int)
private const val HEAD = 42f
private const val ROW = 26f
private const val PAD = 10f
private const val GAP = 16f
private const val LANE = 7f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatchView(title: String, json: JSONObject, onClose: () -> Unit, onModule: (String) -> Unit) {
    BackHandler { onClose() }
    val s = MaterialTheme.colorScheme
    val laid = remember(json) {
        val all = ArrayList<PNode>(); val ws = ArrayList<Array<Any?>>()
        val na = json.optJSONArray("nodes"); val wa = json.optJSONArray("wires")
        if (na != null) for (k in 0 until na.length()) {
            val n = na.getJSONObject(k)
            val ins = ArrayList<Pair<String, Boolean>>(); val outs = ArrayList<Pair<String, String>>()
            n.optJSONArray("ins")?.let { a -> for (j in 0 until a.length()) { val q = a.getJSONObject(j); ins.add(q.optString("n") to q.optBoolean("set", true)) } }
            n.optJSONArray("outs")?.let { a -> for (j in 0 until a.length()) { val q = a.getJSONObject(j); outs.add(q.optString("n") to q.optString("v", "")) } }
            all.add(PNode(n.optInt("id", k), n.optString("kind", "data"), n.optString("title", ""), n.optInt("line", 0), ins, outs, if (n.isNull("err")) null else n.optString("err")))
        }
        if (wa != null) for (k in 0 until wa.length()) { val w = wa.getJSONObject(k); ws.add(arrayOf(w.optInt("a"), w.optString("o"), w.optInt("b"), if (w.isNull("i")) null else w.optString("i"))) }
        val nodes = all.filter { it.kind == "module" }
        val data = all.filter { it.kind == "data" }.sumOf { it.outs.size }
        val every = all.associateBy { it.id }
        ws.forEach { w -> val b = every[w[2] as Int]; val i = w[3] as String?; val o = w[1] as String
            if (b != null && i != null && !(b.from[i] ?: "").split(", ").contains(o)) b.from[i] = (b.from[i]?.let { "$it, " } ?: "") + o }
        var y = if (data > 0) 12f + HEAD + 6f + GAP else 12f
        nodes.forEach { it.y = y; y += it.h + GAP }
        val byId = nodes.associateBy { it.id }
        val trunks = ws.filter { byId.containsKey(it[0] as Int) && byId.containsKey(it[2] as Int) }.groupBy { (it[0] as Int) to (it[1] as String) }.map { (k, l) ->
            Trunk(k.first, byId[k.first]!!.outY(k.second), l.map { byId[it[2] as Int]!!.inY(it[3] as String?) }, l.all { byId[it[2] as Int]!!.kind == "show" }) }.sortedBy { it.y1 }
        val busy = ArrayList<Float>()                       // per lane: where its last line ends
        trunks.forEach { t -> var l = busy.indexOfFirst { it < t.y1 - 6f }; if (l < 0) { l = busy.size; busy.add(0f) }; busy[l] = t.y2; t.lane = l }
        Laid(nodes, trunks, busy.size, y, data)
    }
    val wide = LocalConfiguration.current.screenWidthDp.toFloat()
    val gutter = 12f + laid.lanes * LANE
    val boxW = (wide - gutter - 12f).coerceAtLeast(180f)
    val palette = listOf(s.primary, s.tertiary, s.secondary, s.error.copy(alpha = 0.75f), s.inversePrimary, s.outline)
    Column(Modifier.fillMaxSize()) {
        TopAppBar(navigationIcon = { IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Column { Text("Patch", fontWeight = FontWeight.SemiBold); Text(title, style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } })
        if (laid.nodes.isEmpty()) Text("This sheet includes no module yet. A line such as  include \"Ring lining\" (p := q) -> N  runs another worksheet with your values and brings its results here; each such line becomes a box.",
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant)
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height((laid.height + 24f).dp)) {
                Canvas(Modifier.fillMaxWidth().height((laid.height + 24f).dp)) {
                    val d = density; val r = 4f * d; val x0 = gutter * d
                    laid.trunks.forEach { t ->
                        val c = if (t.toShow) s.outline else palette[t.from % palette.size]
                        val xl = (gutter - 7f - t.lane * LANE) * d; val y1 = t.y1 * d; val yEnd = t.y2 * d
                        val p = Path().apply {
                            moveTo(x0, y1); lineTo(xl + r, y1); quadraticBezierTo(xl, y1, xl, y1 + r); lineTo(xl, yEnd - r); quadraticBezierTo(xl, yEnd, xl + r, yEnd); lineTo(x0, yEnd)
                            t.ends.forEach { e -> val y = e * d; if (y < yEnd - 1f) { moveTo(xl, y - r); quadraticBezierTo(xl, y, xl + r, y); lineTo(x0, y) } }
                        }
                        drawPath(p, c, style = Stroke(width = 1.8f * d))
                        drawCircle(c, 4.5f * d, Offset(x0, y1))
                        t.ends.forEach { e -> val y = e * d; val a = Path().apply { moveTo(x0 + 1f * d, y); lineTo(x0 - 6f * d, y - 5f * d); lineTo(x0 - 6f * d, y + 5f * d); close() }; drawPath(a, c) }
                    }
                }
                if (laid.data > 0) Surface(Modifier.offset(gutter.dp, 12.dp).size(boxW.dp, (HEAD + 6f).dp).semantics { contentDescription = "Box project data" }.clickable { onClose() },
                    shape = RoundedCornerShape(12.dp), color = s.surfaceVariant, border = BorderStroke(1.dp, s.outlineVariant)) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Project data", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("${laid.data} values in this sheet  ›", fontSize = 11.sp, color = s.onSurfaceVariant) } }
                laid.nodes.forEach { n ->
                    val module = n.kind == "module"
                    Surface(Modifier.offset(gutter.dp, n.y.dp).size(boxW.dp, n.h.dp).semantics { contentDescription = "Box " + n.title }.let { if (module) it.clickable { onModule(n.title) } else it },
                        shape = RoundedCornerShape(12.dp), tonalElevation = if (module) 3.dp else 0.dp,
                        color = if (module) s.primaryContainer else if (n.kind == "show") s.tertiaryContainer.copy(alpha = 0.55f) else s.surfaceVariant,
                        border = BorderStroke(if (n.err != null) 2.dp else 1.dp, if (n.err != null) s.error else if (module) s.primary else s.outlineVariant)) {
                        Column {
                            Row(Modifier.fillMaxWidth().height(HEAD.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(n.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (module) s.onPrimaryContainer else s.onSurface)
                                Text(if (module) "module  ›" else if (n.kind == "show") "shown" else "data", fontSize = 11.sp, color = s.onSurfaceVariant)
                            }
                            n.ins.forEach { (name, set) -> Row(Modifier.fillMaxWidth().height(ROW.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("in", Modifier.width(30.dp), fontSize = 10.sp, color = s.onSurfaceVariant)
                                Text(pretty(name) + (if (!set) "   (its own value)" else n.from[name]?.takeIf { it != name }?.let { "  ←  " + it.split(", ").joinToString(", ") { q -> pretty(q) } } ?: ""), fontSize = 13.sp, fontFamily = FontFamily.Serif, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (set) s.onSurface else s.onSurfaceVariant) } }
                            n.outs.forEach { (name, v) -> Row(Modifier.fillMaxWidth().height(ROW.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("out", Modifier.width(30.dp), fontSize = 10.sp, color = s.onSurfaceVariant)
                                Text(pretty(name) + (if (v.isNotEmpty()) " = $v" else ""), fontSize = 13.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                        }
                    }
                }
            }
        }
    }
}
private fun pretty(n: String): String { val d = n.indexOf('.'); return if (d > 0 && d < n.length - 1 && !n[0].isDigit()) n.substring(0, d) + "_" + n.substring(d + 1) else n }
