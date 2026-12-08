package com.mantra.worksheet

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

private class PNode(val id: Int, val title: String, val line: Int, val ins: List<Pair<String, Boolean>>, val outs: List<Pair<String, String>>, val err: String?) {
    var y = 0f                                    // front side
    var yb = 0f                                   // back side
    val from = HashMap<String, String>()          // input name -> the names in the sheet that feed it
    val h: Float get() = HEAD + ROW * (ins.size + outs.size) + PAD
    val bh: Float get() = HEAD + CELL * (rows(ins.size) + rows(outs.size)) + (if (ins.isNotEmpty() && outs.isNotEmpty()) SEP else 0f) + PAD
}
private fun rows(n: Int) = (n + COLS - 1) / COLS
private class Jack(val node: PNode, val out: Boolean, val name: String, val x: Float, val y: Float)
private class Cable(val a: Int, val o: String, val b: Int, val i: String) { var x = 0f }      // x: where it runs down, between the sockets
private class Laid(val nodes: List<PNode>, val cables: List<Cable>, val data: Int, val height: Float, val backHeight: Float)
private const val HEAD = 42f
private const val ROW = 26f
private const val PAD = 10f
private const val GAP = 16f
private const val COLS = 3
private const val CELL = 94f
private const val SEP = 10f
private const val SIDE = 12f

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PatchView(title: String, json: JSONObject, onClose: () -> Unit, onWire: (line: Int, input: String, expr: String?) -> Unit, onModule: (String) -> Unit) {
    BackHandler { onClose() }
    val s = MaterialTheme.colorScheme
    val laid = remember(json) {
        val all = HashMap<Int, PNode>(); val kinds = HashMap<Int, String>(); val nodes = ArrayList<PNode>(); var data = 0
        val na = json.optJSONArray("nodes"); val wa = json.optJSONArray("wires")
        if (na != null) for (k in 0 until na.length()) {
            val n = na.getJSONObject(k)
            val ins = ArrayList<Pair<String, Boolean>>(); val outs = ArrayList<Pair<String, String>>()
            n.optJSONArray("ins")?.let { a -> for (j in 0 until a.length()) { val q = a.getJSONObject(j); ins.add(q.optString("n") to q.optBoolean("set", true)) } }
            n.optJSONArray("outs")?.let { a -> for (j in 0 until a.length()) { val q = a.getJSONObject(j); outs.add(q.optString("n") to q.optString("v", "")) } }
            val kind = n.optString("kind", "data"); val id = n.optInt("id", k); kinds[id] = kind
            if (kind == "data") data += outs.size
            if (kind == "module") { val p = PNode(id, n.optString("title", ""), n.optInt("line", 0), ins, outs, if (n.isNull("err")) null else n.optString("err")); all[id] = p; nodes.add(p) }
        }
        val cables = ArrayList<Cable>()
        if (wa != null) for (k in 0 until wa.length()) {
            val w = wa.getJSONObject(k); val a = w.optInt("a"); val b = all[w.optInt("b")] ?: continue; if (w.isNull("i")) continue
            val i = w.optString("i"); val o = w.optString("o")
            if (!(b.from[i] ?: "").split(", ").contains(o)) b.from[i] = (b.from[i]?.let { "$it, " } ?: "") + o
            if (all.containsKey(a)) cables.add(Cable(a, o, b.id, i))
        }
        var y = if (data > 0) 12f + HEAD + 6f + GAP else 12f
        var y2 = 12f
        nodes.forEach { it.y = y; y += it.h + GAP; it.yb = y2; y2 += it.bh + GAP }
        Laid(nodes, cables, data, y, y2)
    }
    val wide = LocalConfiguration.current.screenWidthDp.toFloat()
    val boxW = (wide - 2 * SIDE).coerceAtLeast(200f)
    val cw = (boxW - 16f) / COLS
    val jacks = remember(laid, boxW) {
        val l = ArrayList<Jack>()
        laid.nodes.forEach { n ->
            n.ins.forEachIndexed { k, q -> l.add(Jack(n, false, q.first, SIDE + 8f + (k % COLS) * cw + cw / 2, n.yb + HEAD + (k / COLS) * CELL + 24f)) }
            val top = n.yb + HEAD + rows(n.ins.size) * CELL + (if (n.ins.isNotEmpty() && n.outs.isNotEmpty()) SEP else 0f)
            n.outs.forEachIndexed { k, q -> l.add(Jack(n, true, q.first, SIDE + 8f + (k % COLS) * cw + cw / 2, top + (k / COLS) * CELL + 24f)) }
        }
        l
    }
    remember(laid, jacks) {
        val busy = HashMap<Int, ArrayList<Float>>()
        laid.cables.forEach { w ->
            val a = jacks.firstOrNull { it.out && it.node.id == w.a && it.name == w.o }; val b = jacks.firstOrNull { !it.out && it.node.id == w.b && it.name == w.i }
            if (a == null || b == null) return@forEach
            val ch = (0..COLS).minByOrNull { k -> val cx = SIDE + 8f + k * cw; kotlin.math.abs(a.x - cx) + kotlin.math.abs(b.x - cx) + (if (k == 0 || k == COLS) 1f else 0f) } ?: 1
            val lanes = busy.getOrPut(ch) { ArrayList() }
            var l = lanes.indexOfFirst { it < a.y - 4f }; if (l < 0) { l = lanes.size; lanes.add(0f) }; lanes[l] = b.y
            val off = ((l + 1) / 2) * 7f * (if (l % 2 == 1) 1f else -1f)
            w.x = SIDE + 8f + ch * cw + (if (ch == 0) kotlin.math.abs(off) + 2f else if (ch == COLS) -kotlin.math.abs(off) - 2f else off)
        }
        0
    }
    val haptic = LocalHapticFeedback.current
    val palette = listOf(Color(0xFFE0A257), Color(0xFF8FB8A8), Color(0xFFC98A6B), Color(0xFFB9A3D0), Color(0xFFD6C27A), Color(0xFF7FA6C9))
    fun colour(n: PNode) = palette[laid.nodes.indexOf(n).coerceAtLeast(0) % palette.size]
    var back by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (back) 180f else 0f, tween(420), label = "turn")
    var sel by remember(laid) { mutableStateOf<Jack?>(null) }            // tapped first, waiting for the second
    var drag by remember(laid) { mutableStateOf<Jack?>(null) }           // the socket a cable is being pulled from
    var pos by remember { mutableStateOf(Offset.Zero) }                   // where the finger is, in the units of the layout
    var note by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    var viewH by remember { mutableStateOf(0) }
    val wire by rememberUpdatedState(onWire)

    fun connect(a: Jack, b: Jack) {
        val o = if (a.out) a else b; val i = if (a.out) b else a
        note = when {
            a.out == b.out -> if (a.out) "Two outputs cannot be joined. A cable goes from an output to an input." else "Two inputs cannot be joined. A cable goes from an output to an input."
            o.node === i.node -> "A module cannot feed itself."
            laid.nodes.indexOf(o.node) > laid.nodes.indexOf(i.node) -> "A value goes down the sheet. \"${o.node.title}\" stands below \"${i.node.title}\": move it above in the sheet first."
            else -> { wire(i.node.line, i.name, o.name); null }
        }
    }
    fun tap(j: Jack) { val f = sel; note = null
        if (f == null) sel = j else if (f === j) sel = null else if (f.out != j.out) { sel = null; connect(f, j) } else sel = j }
    fun fed(j: Jack) = !j.out && j.node.ins.any { it.first == j.name && it.second }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(navigationIcon = { IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Column { Text(if (back) "Cables" else "Patch", fontWeight = FontWeight.SemiBold); Text(title, style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            actions = { if (laid.nodes.isNotEmpty()) TextButton({ back = !back; sel = null; note = null }) { Text(if (back) "Front side" else "Cables") } })
        if (laid.nodes.isEmpty()) Text("This sheet includes no module yet. A line such as  include \"Ring lining\" (p := q) -> N  runs another worksheet with your values and brings its results here; each such line becomes a box.",
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant)
        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewH = it.height }.graphicsLayer { rotationY = turn; cameraDistance = 14f * density }) {
            if (turn <= 90f) Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height((laid.height + 24f).dp)) {
                    if (laid.data > 0) Surface(Modifier.offset(SIDE.dp, 12.dp).size(boxW.dp, (HEAD + 6f).dp).semantics { contentDescription = "Box project data" }.clickable { onClose() },
                        shape = RoundedCornerShape(12.dp), color = s.surfaceVariant, border = BorderStroke(1.dp, s.outlineVariant)) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Project data", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("${laid.data} values in this sheet  ›", fontSize = 11.sp, color = s.onSurfaceVariant) } }
                    laid.nodes.forEach { n ->
                        Surface(Modifier.offset(SIDE.dp, n.y.dp).size(boxW.dp, n.h.dp).semantics { contentDescription = "Box " + n.title }.combinedClickable(onLongClick = { back = true }) { onModule(n.title) },
                            shape = RoundedCornerShape(12.dp), tonalElevation = 3.dp, color = s.primaryContainer,
                            border = BorderStroke(if (n.err != null) 2.dp else 1.dp, if (n.err != null) s.error else s.primary)) {
                            Column {
                                Row(Modifier.fillMaxWidth().height(HEAD.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(10.dp).background(colour(n), CircleShape)); Box(Modifier.width(8.dp))
                                    Text(n.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = s.onPrimaryContainer)
                                    Text("module  ›", fontSize = 11.sp, color = s.onSurfaceVariant)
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
            } else Column(Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }) {
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                    Box(Modifier.fillMaxWidth().height((laid.backHeight + 24f).dp)) {
                        laid.nodes.forEach { n ->
                            Surface(Modifier.offset(SIDE.dp, n.yb.dp).size(boxW.dp, n.bh.dp), shape = RoundedCornerShape(12.dp), color = s.surfaceVariant, border = BorderStroke(1.dp, if (n.err != null) s.error else s.outlineVariant)) {
                                Box {
                                    Row(Modifier.fillMaxWidth().height(HEAD.dp).clickable { onModule(n.title) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(10.dp).background(colour(n), CircleShape)); Box(Modifier.width(8.dp))
                                        Text(n.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("open  ›", fontSize = 11.sp, color = s.onSurfaceVariant)
                                    }
                                    if (n.ins.isNotEmpty() && n.outs.isNotEmpty()) Box(Modifier.offset(12.dp, (HEAD + rows(n.ins.size) * CELL + SEP / 2).dp).size((boxW - 24f).dp, 1.dp).background(s.outlineVariant))
                                }
                            }
                        }
                        Canvas(Modifier.fillMaxWidth().height((laid.backHeight + 24f).dp)) {
                            val d = this.density
                            laid.cables.forEach { w ->
                                val a = jacks.firstOrNull { it.out && it.node.id == w.a && it.name == w.o }; val b = jacks.firstOrNull { !it.out && it.node.id == w.b && it.name == w.i }
                                if (a != null && b != null && !(drag === b)) {
                                    val c = colour(a.node); val x1 = a.x * d; val y1 = a.y * d; val x2 = b.x * d; val y2 = b.y * d; val cx = w.x * d; val r = 34f * d
                                    val p = Path().apply { moveTo(x1, y1)
                                        if (y2 - y1 > 2 * r) { quadraticBezierTo(cx, y1, cx, y1 + r); lineTo(cx, y2 - r); quadraticBezierTo(cx, y2, x2, y2) } else cubicTo(cx, y1, cx, y2, x2, y2) }
                                    drawPath(p, Color.Black.copy(alpha = 0.3f), style = Stroke(width = 7f * d, cap = StrokeCap.Round))
                                    drawPath(p, c.copy(alpha = 0.9f), style = Stroke(width = 4f * d, cap = StrokeCap.Round))
                                }
                            }
                        }
                        jacks.forEach { j ->
                            val c = colour(j.node); val on = sel === j || drag === j
                            val set = fed(j); val src = if (j.out) j.node.outs.firstOrNull { it.first == j.name }?.second ?: "" else j.node.from[j.name]?.split(", ")?.joinToString(", ") { pretty(it) }?.let { "← $it" } ?: if (set) "set in the sheet" else "its own value"
                            Box(Modifier.offset((j.x - cw / 2).dp, (j.y - 24f).dp).size(cw.dp, CELL.dp)
                                .semantics { contentDescription = (if (j.out) "Output " else "Input ") + j.name + " of " + j.node.title }
                                .clickable { tap(j) }
                                .pointerInput(j) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { at -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); sel = null; note = null; drag = j; pos = Offset(j.x - cw / 2 + at.x / density, j.y - 24f + at.y / density) },
                                        onDrag = { ch, amt -> ch.consume(); pos += amt / density
                                            val vy = pos.y * density - scroll.value                      // the finger, from the top of what is seen
                                            val step = if (vy > viewH - 170f * density) 22f else if (vy < 60f * density && scroll.value > 0) -22f else 0f
                                            if (step != 0f) { val before = scroll.value; scroll.dispatchRawDelta(step); pos += Offset(0f, (scroll.value - before) / density) } },
                                        onDragEnd = { val from = drag; drag = null
                                            if (from != null) { val to = jacks.filter { it !== from }.minByOrNull { (it.x - pos.x) * (it.x - pos.x) + (it.y - pos.y) * (it.y - pos.y) }
                                                val near = to != null && (to.x - pos.x) * (to.x - pos.x) + (to.y - pos.y) * (to.y - pos.y) < 46f * 46f
                                                if (near) connect(from, to!!) else if (fed(from)) wire(from.node.line, from.name, null) } },
                                        onDragCancel = { drag = null })
                                }) {
                                Box(Modifier.align(Alignment.TopCenter).padding(top = 4.dp).size(40.dp).background(if (j.out) c else s.surface, CircleShape).border(if (on) 4.dp else 3.dp, if (on) s.primary else if (j.out) c else if (set) s.onSurface else s.outline, CircleShape), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(14.dp).background(if (j.out) s.surface else if (set) s.onSurface else Color.Transparent, CircleShape)) }
                                Column(Modifier.align(Alignment.TopCenter).padding(top = 46.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text((if (j.out) "" else "") + pretty(j.name), fontSize = 13.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                    Text(src, fontSize = 11.sp, lineHeight = 15.sp, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                            }
                        }
                        if (drag != null) Canvas(Modifier.fillMaxWidth().height((laid.backHeight + 24f).dp)) {
                            val d = this.density
                            drag?.let { f -> val held = if (!f.out) laid.cables.firstOrNull { it.b == f.node.id && it.i == f.name }?.let { w -> jacks.firstOrNull { it.out && it.node.id == w.a && it.name == w.o } } else null
                                val o = held ?: f; val c = if (o.out) colour(o.node) else s.primary
                                val sag = (kotlin.math.abs(pos.y - o.y) * 0.35f).coerceIn(30f, 140f) * d
                                val p = Path().apply { moveTo(o.x * d, o.y * d); cubicTo(o.x * d, o.y * d + sag, pos.x * d, pos.y * d - sag, pos.x * d, pos.y * d) }
                                drawPath(p, Color.Black.copy(alpha = 0.35f), style = Stroke(width = 10f * d, cap = StrokeCap.Round))
                                drawPath(p, c, style = Stroke(width = 6f * d, cap = StrokeCap.Round))
                                drawCircle(c, 16f * d, Offset(pos.x * d, pos.y * d)) }
                        }
                    }
                }
                Surface(tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                    val f = sel
                    Row(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(note ?: when {
                            drag != null -> "Let go on " + (if (drag!!.out) "an input" else "an output") + ". Let go elsewhere to pull the cable out."
                            f == null -> "Hold a socket and drag the cable to another, or tap one and then the other."
                            f.out -> pretty(f.name) + " of " + f.node.title + ": now tap the input it should feed."
                            else -> pretty(f.name) + " of " + f.node.title + ": now tap the output that should feed it." },
                            Modifier.weight(1f), fontSize = 13.sp, color = if (note != null) s.error else s.onSurface)
                        if (f != null && fed(f)) TextButton({ sel = null; wire(f.node.line, f.name, null) }) { Text("Unplug") }
                    }
                }
            }
        }
    }
}
private fun pretty(n: String): String { val d = n.indexOf('.'); return if (d > 0 && d < n.length - 1 && !n[0].isDigit()) n.substring(0, d) + "_" + n.substring(d + 1) else n }
