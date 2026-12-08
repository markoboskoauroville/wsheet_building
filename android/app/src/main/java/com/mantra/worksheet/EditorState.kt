package com.mantra.worksheet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

class Key(val label: String, val ins: String = label, val unit: Boolean = false)

const val CUR = '\u0001'

class EditorState(doc: Doc) {
    var title by mutableStateOf(doc.title)
    var dec by mutableIntStateOf(doc.dec)
    val created = doc.created
    val info = doc.info
    var regs by mutableStateOf(doc.regs)
    var sel by mutableStateOf<Long?>(null)
    var edit by mutableStateOf(TextFieldValue(""))
    var results by mutableStateOf<Map<Long, Res>>(emptyMap())
    var engineError by mutableStateOf<String?>(null)
    var version by mutableIntStateOf(0)
    var undoN by mutableIntStateOf(0)
    var redoN by mutableIntStateOf(0)
    private val undo = ArrayDeque<List<Reg>>()
    private val redo = ArrayDeque<List<Reg>>()
    private var plotSnap = false

    fun doc(): Doc = Doc(title, dec, created, info, regs)
    fun selected(): Reg? = sel?.let { id -> regs.find { it.id == id } }

    fun live(): List<Reg> {
        val id = sel ?: return regs
        val t = edit.text
        return regs.map { if (it.id == id && it.type != "plot" && it.src != t) it.copy(src = t) else it }
    }

    private fun push() { undo.addLast(regs); if (undo.size > 200) undo.removeFirst(); redo.clear(); undoN = undo.size; redoN = 0 }
    fun change(new: List<Reg>) { if (new == regs) return; push(); regs = new; version++ }

    fun commit() {
        val r = selected() ?: return
        if (r.type != "plot" && r.src != edit.text) change(regs.map { if (it.id == r.id) it.copy(src = edit.text) else it })
    }

    fun select(id: Long?) {
        if (id == sel) return
        commit()
        val old = selected()
        if (old != null && old.type != "plot" && old.src.isBlank()) { regs = regs.filter { it.id != old.id }; version++ }
        sel = id; plotSnap = false
        val r = selected()
        edit = TextFieldValue(r?.src ?: "", TextRange((r?.src ?: "").length))
    }

    fun onEdit(v: TextFieldValue) {
        val r = selected()
        var n = v
        if (r != null && r.type == "math" && v.text.length == edit.text.length + 1 && v.selection.collapsed) {
            val p = v.selection.start
            if (p > 0 && v.text[p - 1] == ':' && (p >= v.text.length || v.text[p] != '=')) {
                val before = v.text.substring(0, p - 1).trimEnd()
                n = TextFieldValue(before + " := " + v.text.substring(p).trimStart(), TextRange(before.length + 4))
            }
        }
        edit = n
    }

    fun insert(k: Key) {
        val t = edit.text; val a = edit.selection.min; val b = edit.selection.max
        var s = k.ins
        if (k.unit && a > 0 && (t[a - 1].isDigit() || t[a - 1] == '.')) s = " $s"
        val cur = s.indexOf(CUR); val clean = s.replace(CUR.toString(), "")
        edit = TextFieldValue(t.substring(0, a) + clean + t.substring(b), TextRange(a + if (cur >= 0) cur else clean.length))
    }

    fun insertAfter(after: Long?, type: String): Long {
        commit()
        val idx = if (after == null) regs.size - 1 else regs.indexOfFirst { it.id == after }
        val list = regs.toMutableList()
        val prev = list.getOrNull(idx); val next = list.getOrNull(idx + 1)
        val below = if (prev == null) 30.0 else prev.y + (if (prev.type == "plot") prev.h + 20.0 else 45.0 + 20 * prev.src.count { it == '\n' })
        var y = below
        if (next != null && next.y <= below + 1) {
            val shift = below + 45.0 - next.y
            for (i in idx + 1 until list.size) list[i] = list[i].copy(y = list[i].y + shift)
        }
        if (prev == null && next != null) y = next.y - 45.0
        val r = Reg(Store.newId(), type, y = y, traces = if (type == "plot") listOf(Trace("x", "", "lines")) else emptyList())
        list.add(idx + 1, r)
        push(); regs = list; version++
        select(r.id)
        return r.id
    }

    fun delete(id: Long) { if (sel == id) { sel = null; edit = TextFieldValue("") }; change(regs.filter { it.id != id }) }

    fun move(id: Long, dir: Int) {
        commit()
        val i = regs.indexOfFirst { it.id == id }; val j = i + dir
        if (i < 0 || j < 0 || j >= regs.size) return
        val list = regs.toMutableList(); val a = list[i]; val b = list[j]
        list[i] = b.copy(x = a.x, y = a.y); list[j] = a.copy(x = b.x, y = b.y)
        change(list)
    }

    fun duplicate(id: Long) {
        commit()
        val i = regs.indexOfFirst { it.id == id }; if (i < 0) return
        val src = regs[i]
        val newId = insertAfter(id, src.type)
        regs = regs.map { if (it.id == newId) src.copy(id = newId, x = it.x, y = it.y) else it }
        edit = TextFieldValue(src.src, TextRange(src.src.length)); version++
    }

    fun setPlot(id: Long, f: (Reg) -> Reg) {
        if (!plotSnap) { push(); plotSnap = true }
        regs = regs.map { if (it.id == id) f(it) else it }; version++
    }

    fun enter() {
        val r = selected() ?: return
        if (edit.text.isBlank()) { select(null); return }
        insertAfter(r.id, "math")
    }

    fun undo() {
        commit(); if (undo.isEmpty()) return
        redo.addLast(regs); regs = undo.removeLast(); after()
    }
    fun redo() {
        if (redo.isEmpty()) return
        undo.addLast(regs); regs = redo.removeLast(); after()
    }
    private fun after() {
        undoN = undo.size; redoN = redo.size; version++
        val r = selected()
        if (r == null) { sel = null; edit = TextFieldValue("") } else edit = TextFieldValue(r.src, TextRange(r.src.length))
    }
}

private fun fn(n: String) = Key(n, "$n($CUR)")
private fun un(n: String) = Key(n, n, true)

val PALETTE: List<Pair<String, List<Key>>> = listOf(
    "Basic" to listOf(Key(":=", " := "), Key("=", " = "), Key("+", " + "), Key("−", " - "), Key("×", "*"), Key("÷", "/"), Key("xⁿ", "^"), Key("( )", "($CUR)"),
        Key("√", "sqrt($CUR)"), Key("π"), Key("x.sub", "."), Key("xᵢ", "[$CUR]"), Key(","), Key(".."), Key("|x|", "|$CUR|"), Key("!"), Key("<"), Key(">"), Key("≤"), Key("≥"), Key("≠"), Key("∞"), Key("e", "exp($CUR)"), Key("deg", "deg", true)),
    "Functions" to listOf(fn("sin"), fn("cos"), fn("tan"), fn("asin"), fn("acos"), fn("atan"), fn("ln"), fn("log"), fn("exp"),
        Key("∑", "summation(i, 1, n, $CUR)"), Key("∏", "product(i, 1, n, $CUR)"), Key("∫", "integral(x, 0, 1, $CUR)"), Key("d/dx", "deriv(x, $CUR)"), Key("root", "root($CUR, x)"),
        Key("if", "if($CUR, , )"), fn("max"), fn("min"), fn("mean"), fn("stdev"), fn("floor"), fn("ceil"), fn("round"), fn("mod"), fn("sinh"), fn("cosh"), fn("tanh")),
    "Matrix" to listOf(Key("[ 2×2 ]", "[$CUR, ; , ]"), Key("[ column ]", "[$CUR; ; ]"), Key("row ;", "; "), fn("lsolve"), Key("A⁻¹", "^-1"), Key("Aᵀ", "^T"), Key("|A|", "|$CUR|"),
        fn("rows"), fn("cols"), fn("identity"), fn("augment"), fn("stack"), fn("diag"), fn("tr"), fn("sort"), fn("dot"), fn("cross"), fn("length"), Key("i := 0..n", "i := 0..$CUR")),
    "Greek" to "αβγδεζηθλμνξρστφχψωΓΔΘΛΣΦΨΩ".map { Key(it.toString()) },
    "Units" to listOf("m", "cm", "mm", "km", "kN", "MN", "N", "kPa", "MPa", "GPa", "Pa", "kN/m", "kN*m", "kN/m^2", "kN/m^3", "kg", "tonne", "kg/m^3", "m^2", "m^3", "cm^2", "cm^3", "cm^4", "mm^2",
        "s", "min", "hr", "deg", "rad", "J", "kJ", "W", "kW", "Hz", "bar", "L").map { un(it) },
    "Program" to listOf(Key("new line ⏎", "\n  "), Key("←", " <- "), Key("for", "for i in 1..$CUR"), Key("while", "while "), Key("… if", " if "), Key("otherwise", " otherwise"),
        Key("return", "return "), Key("break"), Key("continue"), Key("indent", "  ")),
    "Modules" to listOf(Key("include", "include \"$CUR\" ()"), Key("( inputs )", " ($CUR := )"), Key("→ outputs", " -> "), Key("input", "input "), Key("output", "output "), Key("\"", "\""), Key(":=", " := "), Key(",", ", ")),
)
