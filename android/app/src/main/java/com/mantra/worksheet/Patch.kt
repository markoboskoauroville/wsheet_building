package com.mantra.worksheet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
    var col = 0; var x = 0f; var y = 0f
    val h: Float get() = HEAD + ROW * (ins.size + outs.size) + PAD
}
private class PWire(val a: Int, val o: String, val b: Int, val i: String?)
private const val W = 210f
private const val HEAD = 40f
private const val ROW = 24f
private const val PAD = 10f
private const val GAPX = 64f
private const val GAPY = 18f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatchView(title: String, json: JSONObject, onClose: () -> Unit, onModule: (String) -> Unit) {
    BackHandler { onClose() }
    val s = MaterialTheme.colorScheme
    val (nodes, wires, size) = remember(json) {
        val ns = ArrayList<PNode>(); val ws = ArrayList<PWire>()
        val na = json.optJSONArray("nodes"); val wa = json.optJSONArray("wires")
        if (na != null) for (k in 0 until na.length()) {
            val n = na.getJSONObject(k)
            val ins = ArrayList<Pair<String, Boolean>>(); val outs = ArrayList<Pair<String, String>>()
            n.optJSONArray("ins")?.let { a -> for (j in 0 until a.length()) { val p = a.getJSONObject(j); ins.add(p.optString("n") to p.optBoolean("set", true)) } }
            n.optJSONArray("outs")?.let { a -> for (j in 0 until a.length()) { val p = a.getJSONObject(j); outs.add(p.optString("n") to p.optString("v", "")) } }
            ns.add(PNode(n.optInt("id", k), n.optString("kind", "data"), n.optString("title", ""), n.optInt("line", 0), ins, outs, if (n.isNull("err")) null else n.optString("err")))
        }
        if (wa != null) for (k in 0 until wa.length()) { val w = wa.getJSONObject(k); ws.add(PWire(w.optInt("a"), w.optString("o"), w.optInt("b"), if (w.isNull("i")) null else w.optString("i"))) }
        val shown = ns.filter { n -> n.kind == "module" || ws.any { it.a == n.id || it.b == n.id } || n.outs.isNotEmpty() }
        val byId = shown.associateBy { it.id }
        val live = ws.filter { byId.containsKey(it.a) && byId.containsKey(it.b) }
        repeat(shown.size) { live.forEach { w -> val a = byId[w.a]!!; val b = byId[w.b]!!; if (w.a < w.b && b.col < a.col + 1) b.col = a.col + 1 } }
        val height = HashMap<Int, Float>(); var maxX = 0f; var maxY = 0f
        shown.forEach { n -> val y0 = height[n.col] ?: 16f; n.x = 16f + n.col * (W + GAPX); n.y = y0; height[n.col] = y0 + n.h + GAPY; maxX = maxOf(maxX, n.x + W); maxY = maxOf(maxY, n.y + n.h) }
        Triple(shown, live, Offset(maxX + 24f, maxY + 32f))
    }
    val byId = remember(nodes) { nodes.associateBy { it.id } }
    val wide = LocalConfiguration.current.screenWidthDp.toFloat()
    var fit by remember { mutableStateOf(true) }
    val k = if (fit) (wide / size.x).coerceIn(0.5f, 1f) else 1f          // the whole patch across the screen, as far as it stays readable
    Column(Modifier.fillMaxSize()) {
        TopAppBar(navigationIcon = { IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Column { Text("Patch", fontWeight = FontWeight.SemiBold); Text(title, style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            actions = { if (wide / size.x < 1f) TextButton({ fit = !fit }) { Text(if (fit) "Larger" else "Fit") } })
        if (nodes.none { it.kind == "module" }) Text("This sheet includes no module yet. A line such as  include \"Ring lining\" (p := q) -> N  runs another worksheet with your values and brings its results here; each such line becomes a box.",
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant)
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())) {
            Box(Modifier.size((size.x * k).dp, (size.y * k).dp)) {
                val wire = s.primary; val faint = s.outline
                Canvas(Modifier.size((size.x * k).dp, (size.y * k).dp)) {
                    val d = density * k
                    wires.forEach { w ->
                        val a = byId[w.a] ?: return@forEach; val b = byId[w.b] ?: return@forEach
                        val oi = a.outs.indexOfFirst { it.first == w.o }.coerceAtLeast(0)
                        val ii = b.ins.indexOfFirst { it.first == w.i }
                        val x1 = (a.x + W) * d; val y1 = (a.y + HEAD + ROW * (a.ins.size + oi) + ROW / 2) * d
                        val x2 = b.x * d; val y2 = (b.y + (if (ii >= 0) HEAD + ROW * ii + ROW / 2 else HEAD / 2)) * d
                        val bend = maxOf(40f * d, (x2 - x1) / 2)
                        val p = Path().apply { moveTo(x1, y1); cubicTo(x1 + bend, y1, x2 - bend, y2, x2, y2) }
                        drawPath(p, if (b.kind == "show") faint else wire, style = Stroke(width = 2f * d))
                        drawCircle(wire, 4f * d, Offset(x1, y1)); drawCircle(wire, 4f * d, Offset(x2, y2))
                    }
                }
                nodes.forEach { n ->
                    val module = n.kind == "module"
                    Surface(Modifier.offset((n.x * k).dp, (n.y * k).dp).size((W * k).dp, (n.h * k).dp).semantics { contentDescription = "Box " + n.title }.let { if (module) it.clickable { onModule(n.title) } else it },
                        shape = RoundedCornerShape(12.dp), tonalElevation = if (module) 3.dp else 0.dp,
                        color = if (module) s.primaryContainer else if (n.kind == "show") s.tertiaryContainer.copy(alpha = 0.55f) else s.surfaceVariant,
                        border = BorderStroke(if (n.err != null) 2.dp else 1.dp, if (n.err != null) s.error else if (module) s.primary else s.outlineVariant)) {
                        Column {
                            Row(Modifier.fillMaxWidth().height((HEAD * k).dp).padding(horizontal = (10 * k).dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(n.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = (14 * k).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (module) s.onPrimaryContainer else s.onSurface)
                                Text(if (module) "module" else if (n.kind == "show") "shown" else "data", fontSize = (10 * k).sp, color = s.onSurfaceVariant)
                            }
                            n.ins.forEach { (name, set) -> Row(Modifier.fillMaxWidth().height((ROW * k).dp).padding(horizontal = (10 * k).dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("▸ " + pretty(name) + if (set) "" else "  (its own value)", fontSize = (12 * k).sp, fontFamily = FontFamily.Serif, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (set) s.onSurface else s.onSurfaceVariant) } }
                            n.outs.forEach { (name, v) -> Row(Modifier.fillMaxWidth().height((ROW * k).dp).padding(horizontal = (10 * k).dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(pretty(name) + (if (v.isNotEmpty()) " = $v" else "") + " ▸", Modifier.fillMaxWidth(), fontSize = (12 * k).sp, fontFamily = FontFamily.Serif, fontWeight = if (v.isNotEmpty()) FontWeight.Medium else FontWeight.Normal,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End) } }
                        }
                    }
                }
            }
        }
    }
}
private fun pretty(n: String): String { val d = n.indexOf('.'); return if (d > 0 && d < n.length - 1 && !n[0].isDigit()) n.substring(0, d) + "_" + n.substring(d + 1) else n }
