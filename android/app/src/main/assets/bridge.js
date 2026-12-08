/* The app's side of the calculation engine: one door in, text out. Loaded after engine.js, xmcd.js, file.js.
   wsCalc(docJson)   -> JSON {r: [{box, err, res, plot}]}: for every region the formula as a tree of boxes
                        (drawn by the app's own renderer), the error sentence, the result as plain text, plot points.
   wsImport(text)    -> JSON {doc, kind, warnings} or {error}: a .wsheet or a Mathcad .xmcd file text.
   wsText(docJson)   -> the sheet as plain text, every line with its result. */
var E = window.SheetEngine, F = window.SheetFile, Xm = window.SheetXmcd;
(function () {
"use strict";
var L = function (s, k) { return { t: "s", s: String(s), k: k || "o" }; };
var row = function (c) { return { t: "r", c: c }; };
var sp = function (w) { return { t: "sp", w: w }; };
function name(n, k) {
  k = k || "v"; var d = n.indexOf("."); var one = function (w) { return L(E.GREEK[w] || w, k); };
  if (d > 0 && d < n.length - 1) return { t: "b", a: one(n.slice(0, d)), b: L(n.slice(d + 1), k) };
  return one(n);
}
var PREC = { "∨": 1, "∧": 2, "<": 4, ">": 4, "≤": 4, "≥": 4, "≠": 4, "==": 4, "+": 5, "-": 5, "*": 6, "/": 6, "^": 8 };
var par = function (a) { return { t: "par", a: a }; };
function prec(n) { switch (n.t) { case "bin": return n.op === "/" ? 9 : PREC[n.op]; case "neg": return 7; case "not": return 3; case "range": return 0; default: return 10; } }
function wrap(n, min) { var s = ex(n); return prec(n) < min ? par(s) : s; }
function bare(n) { return n.t === "par" ? bare(n.a) : n; }
function list(a) { var o = []; a.forEach(function (x, i) { if (i) o.push(L(", ")); o.push(ex(bare(x))); }); return row(o); }
function ex(n) {
  switch (n.t) {
    case "num": { var tx = String(n.v); return /^-?\d+(\.\d+)?$/.test(tx) ? L(tx.replace("-", "−"), "n") : num(n.v, { dec: 15, et: 15 }, "n"); } // shortest text that reads back as the same number: 38.9, not 38.899999999999999
    case "str": return L("\"" + n.v + "\"", "st");
    case "id": return name(n.n);
    case "par": return par(ex(n.a));
    case "neg": return row([L("−"), wrap(n.a, 7)]);
    case "not": return row([L("¬"), wrap(n.a, 3)]);
    case "fact": return row([wrap(n.a, 10), L("!")]);
    case "tr": return { t: "p", a: wrap(n.a, 10), b: L("T", "v") };
    case "abs": return { t: "abs", a: ex(n.a) };
    case "range": return row([ex(n.a)].concat(n.b ? [L(", "), ex(n.b)] : [], [L(" ‥ "), ex(n.c)]));
    case "mat": return { t: "m", rows: n.rows.map(function (r) { return r.map(ex); }) };
    case "idx": return { t: "b", a: wrap(n.a, 10), b: list(n.i) };
    case "prog": return block(n.body);
    case "bin": {
      if (n.op === "/") return { t: "f", a: ex(bare(n.a)), b: ex(bare(n.b)) };
      if (n.op === "^") { if (n.b.t === "id" && n.b.n === "T") return { t: "p", a: wrap(n.a, 10), b: L("T", "v") }; return { t: "p", a: wrap(n.a, 9.5), b: ex(bare(n.b)) }; }
      var p = PREC[n.op]; var sym = { "*": "·", "-": "−", "==": "=" }[n.op] || n.op;
      return row([wrap(n.a, p), L(n.op === "*" ? sym : " " + sym + " "), wrap(n.b, n.op === "-" || n.op === "*" ? p + 0.5 : p)]);
    }
    case "call": {
      var nm = n.f.t === "id" ? n.f.n : null, a = n.args;
      if (nm === "sqrt" && a.length === 1) return { t: "q", a: ex(a[0]) };
      if (nm === "abs" && a.length === 1) return { t: "abs", a: ex(a[0]) };
      if (nm === "transpose" && a.length === 1) return { t: "p", a: wrap(a[0], 10), b: L("T", "v") };
      if ((nm === "summation" || nm === "product" || nm === "sum") && a.length === 4) return row([{ t: "g", op: nm === "product" ? "∏" : "∑", lo: row([ex(a[0]), L(" = "), ex(a[1])]), hi: ex(a[2]) }, sp(0.15), wrap(a[3], 6)]);
      if (nm === "integral" && a.length === 4) return row([{ t: "g", op: "∫", lo: ex(a[1]), hi: ex(a[2]) }, sp(0.15), wrap(a[3], 6), sp(0.2), L("d", "v"), ex(a[0])]);
      if (nm === "deriv" && a.length === 2) return row([{ t: "f", a: L("d", "v"), b: row([L("d", "v"), ex(a[0])]) }, sp(0.15), wrap(a[1], 6)]);
      return row([n.f.t === "id" ? name(n.f.n, "fn") : wrap(n.f, 10), par(list(a))]);
    }
  }
  return L("?");
}
function lhs(Lh) {
  if (Lh.k === "name") return name(Lh.n, "lh");
  if (Lh.k === "fn") { var o = []; Lh.params.forEach(function (p, i) { if (i) o.push(L(", ")); o.push(name(p)); }); return row([name(Lh.n, "lh"), par(row(o))]); }
  return { t: "b", a: name(Lh.n, "lh"), b: list(Lh.i) };
}
var kw = function (s) { return L(s, "kw"); };
function stmt(st) {
  switch (st.s) {
    case "asg": return row([lhs(st.lhs), L(" ← "), ex(st.rhs)]);
    case "ex": return ex(st.e);
    case "ret": return row([kw("return ")].concat(st.e ? [ex(st.e)] : []));
    case "brk": return kw("break"); case "cont": return kw("continue");
    case "if": return row([stmt(st.body[0]), kw("  if "), ex(st.c)]);
    case "else": return row([stmt(st.body[0]), kw("  otherwise")]);
  }
  return L("");
}
function block(body) {
  var rows = [];
  body.forEach(function (st) {
    if (st.s === "for" || st.s === "while" || ((st.s === "if" || st.s === "else") && !st.inline)) {
      rows.push(st.s === "for" ? row([kw("for "), name(st.v), L(" ∈ "), ex(st.it)]) : st.s === "while" ? row([kw("while "), ex(st.c)]) : st.s === "if" ? row([kw("if "), ex(st.c)]) : kw("otherwise"));
      rows.push(row([sp(1.2), block(st.body)]));
    } else rows.push(stmt(st));
  });
  return { t: "v", c: rows };
}
function num(x, fmt, k) { var f = E.fmtNum(x, fmt); var m = L(f.m.replace("-", "−"), k); return f.e === undefined ? m : row([m, L("×", k), { t: "p", a: L("10", k), b: L(String(f.e).replace("-", "−"), k) }]); }
function unitBox(d) { var o = []; E.unitOf(d).forEach(function (u, i) { if (i) o.push(L("·", "un")); o.push(u[1] === 1 ? name(u[0], "un") : { t: "p", a: name(u[0], "un"), b: L(String(Math.round(u[1] * 1000) / 1000).replace("-", "−"), "un") }); }); return row(o); }
function scalar(v, fmt, unit) {
  if (unit !== null && unit !== undefined) return num(E.val(v) / E.val(unit), fmt, "rs");
  if (E.isQ(v)) return row([num(v.v, fmt, "rs"), sp(0.25), unitBox(v.d)]);
  return num(v, fmt, "rs");
}
function value(v, fmt, unit) {
  var MAXR = 16, MAXC = 10;
  if (typeof v === "string") return L("\"" + v + "\"", "rs");
  if (E.isS(v)) return scalar(v, fmt, unit);
  if (E.isR(v)) v = E.rangeList(v).map(function (x) { return [x]; });
  if (E.isM(v)) { var rows = v.slice(0, MAXR).map(function (r) { return r.slice(0, MAXC).map(function (c) { return typeof c === "string" ? L("\"" + c + "\"", "rs") : E.isS(c) ? scalar(c, fmt, unit) : L("[…]", "rs"); }).concat(r.length > MAXC ? [L("…")] : []); }); if (v.length > MAXR) rows.push(rows[0].map(function () { return L("⋮"); })); return { t: "m", rows: rows }; }
  if (E.isF(v)) return kw("function");
  return L("?");
}
function unitSrc(ast) { return ast.unit ? ex(ast.unit) : null; }
function recolor(b, k) { if (!b) return b; if (b.t === "s") { b.k = k; return b; } ["a", "b", "lo", "hi"].forEach(function (f) { if (b[f]) recolor(b[f], k); }); if (b.c) b.c.forEach(function (x) { recolor(x, k); }); if (b.rows) b.rows.forEach(function (r) { r.forEach(function (x) { recolor(x, k); }); }); return b; }
function region(res, fmt) {
  var a = res.ast; if (!a || a.k === "empty") return null; var c;
  if (a.k === "output") { c = [kw("output ")]; a.names.forEach(function (n, i) { if (i) c.push(L(",  ")); c.push(name(n, "lh")); var o = (res.outputs || [])[i]; if (o) { c.push(L(" = ", "df")); c.push(value(o.value, fmt, null)); } }); return row(c); }
  if (a.k === "include") {
    var rows = [row([kw("include "), L("\"" + ((res.include || {}).module || a.module) + "\"", "st")])];
    a.ins.forEach(function (p) { rows.push(row([sp(1.2), name(p.n, "lh"), L(" := ", "df"), ex(p.e)])); });
    ((res.include || {}).outs || (a.outs || []).map(function (o) { return { n: o.to }; })).forEach(function (o) { var r = [sp(1.2), kw("→ "), name(o.n, "lh")]; if (o.value !== undefined) { r.push(L(" = ", "df")); r.push(value(o.value, fmt, null)); } rows.push(row(r)); });
    return { t: "v", c: rows };
  }
  if (a.k === "def" && a.input) c = [kw("input "), lhs(a.lhs), L(" := ", "df"), ex(a.rhs)];
  else if (a.k === "def") c = [lhs(a.lhs), L(a.global ? " ≡ " : " := ", "df"), ex(a.rhs)];
  else if (a.k === "expr") c = [ex(a.e)];
  else {
    c = [ex(a.e), L(" = ", "df")];
    if (!res.error && res.value !== undefined) { c.push(value(res.value, fmt, res.unit)); if (a.unit) { c.push(sp(0.25)); c.push(recolor(unitSrc(a), "un")); } if (E.isM(res.value) && res.value.length > 16) c.push(L("  " + res.value.length + " rows", "kw")); }
    else if (a.unit) { c.push(sp(0.25)); c.push(recolor(unitSrc(a), "un")); }
  }
  return row(c);
}
function calc(doc) {
  var regs = doc.regions || [], dec = doc.dec === undefined ? 3 : doc.dec, fmt = { dec: dec };
  var out = E.runSheet(regs, { modules: doc.modules || {} }).results;
  return { r: regs.map(function (r, i) {
    var o = {}, res = out[i] || {};
    if (r.type === "math") { if (res.error) o.err = res.error; try { o.box = region(res, fmt); } catch (e) { o.box = null; } o.res = E.resultText(res, r.src, dec); }
    else if (r.type === "plot") o.plot = (res.traces || []).map(function (t, k) { var p = t.pts || []; if (p.length > 2000) { var st = Math.ceil(p.length / 2000); p = p.filter(function (_, j) { return j % st === 0; }); } return { pts: p, err: t.error || null, type: (r.traces[k] || {}).type || "lines" }; });
    return o; }) };
}
window.wsCalc = function (text) { try { return JSON.stringify(calc(JSON.parse(text))); } catch (e) { return JSON.stringify({ error: String(e && e.message ? e.message : e) }); } };
window.wsImport = function (text) {
  try {
    text = String(text).replace(/^﻿/, "");
    if (/^\s*</.test(text)) { var r = Xm.importXmcd(text); if (!r.regions.length) throw new Error(r.warnings[0] || "no regions were found in this file"); return JSON.stringify({ kind: "xmcd", warnings: r.warnings || [], doc: { title: "", dec: 3, regions: r.regions.map(function (q, i) { var t = q.type === "note" ? "text" : q.type; var o = { type: t, x: +q.x || 40, y: +q.y || 40 + 40 * i }; if (t === "plot") { o.traces = q.traces || []; o.w = q.w || 420; o.h = q.h || 300; } else o.src = String(q.src || ""); return o; }) } }); }
    if (/^\s*\{/.test(text)) return JSON.stringify(F.read(text));
    throw new Error("this kind of file is not known here. The worksheet opens its own .wsheet files and Mathcad .xmcd files.");
  } catch (e) { return JSON.stringify({ error: String(e && e.message ? e.message : e) }); }
};
/* wsPatch(docJson) -> JSON {nodes, wires}: the sheet as boxes with inputs and outputs. A box is a module (an include line),
   a run of definitions ("data", named by the text line above it), or a run of shown results or a graph ("show").
   A wire goes from the box that gives a name to every box that uses it. */
window.wsPatch = function (text) {
  try {
    var doc = JSON.parse(text), regs = doc.regions || [], dec = doc.dec === undefined ? 3 : doc.dec, out = E.runSheet(regs, { modules: doc.modules || {} }).results;
    var nodes = [], wires = [], maker = {}, cur = null, lastText = "";
    var free = function (ast, bound) { var s = new Set(); try { E.freeNames(ast, new Set(bound || []), s); } catch (e) {} return Array.from(s); };
    var wire = function (names, node, port) { names.forEach(function (n) { var m = maker[n]; if (!m || m.node === node.id) return; if (!wires.some(function (w) { return w.a === m.node && w.o === n && w.b === node.id && w.i === port; })) wires.push({ a: m.node, o: n, b: node.id, i: port }); if (port === n && !node.ins.some(function (q) { return q.n === n; })) node.ins.push({ n: n }); var src = nodes[m.node]; if (!src.outs.some(function (q) { return q.n === n; })) src.outs.push({ n: n, v: m.v }); }); };
    var open = function (kind, i) { if (cur && cur.kind === kind) return cur; cur = { id: nodes.length, kind: kind, title: lastText || (kind === "data" ? "Data" : "Results"), line: i + 1, ins: [], outs: [] }; nodes.push(cur); lastText = ""; return cur; };
    var txt = function (v) { try { return E.valueText(v, dec); } catch (e) { return ""; } };
    regs.forEach(function (r, i) {
      var res = out[i] || {}, a = res.ast;
      if (r.type === "text") { var s = String(r.src || "").split("\n")[0].trim(); if (s) lastText = s.length > 40 ? s.slice(0, 39) + "…" : s; cur = null; return; }
      if (r.type === "plot") { cur = null; var g = { id: nodes.length, kind: "show", title: lastText || "Graph", line: i + 1, ins: [], outs: [], graph: true }; nodes.push(g); lastText = ""; (r.traces || []).forEach(function (t) { [t.x, t.y].forEach(function (s) { if (s && s.trim()) try { wire(free(E.parseAll(E.tokens(s))), g, null); } catch (e) {} }); }); g.ins = Array.from(new Set(wires.filter(function (w) { return w.b === g.id; }).map(function (w) { return w.o; }))).map(function (n) { return { n: n }; }); wires.forEach(function (w) { if (w.b === g.id) w.i = w.o; }); return; }
      if (!a || a.k === "empty") return;
      if (a.k === "include") {
        cur = null; var inc = res.include || {}, n = { id: nodes.length, kind: "module", title: inc.module || a.module, line: i + 1, ins: [], outs: [], err: res.error || null }; nodes.push(n);
        (inc.inputs || a.ins.map(function (p) { return p.n; })).forEach(function (q) { n.ins.push({ n: q, set: a.ins.some(function (p) { return p.n === q; }) }); });
        a.ins.forEach(function (p) { wire(free(p.e), n, p.n); });
        (inc.outs || []).forEach(function (o) { n.outs.push({ n: o.n, v: txt(o.value) }); maker[o.n] = { node: n.id, v: txt(o.value) }; });
        lastText = ""; return;
      }
      if (a.k === "def") { var d = open("data", i), nm = a.lhs.n, bound = a.lhs.k === "fn" ? a.lhs.params : []; var uses = free(a.rhs, bound).concat(a.lhs.k === "idx" ? [].concat.apply([], a.lhs.i.map(function (x) { return free(x); })) : []); uses.forEach(function (u) { var m = maker[u]; if (m && m.node !== d.id) { wire([u], d, u); } }); var v = ""; try { var gv = E.look(out.globals || null, nm); } catch (e) {} maker[nm] = { node: d.id, v: "" }; return; }
      if (a.k === "eval" || a.k === "expr" || a.k === "output") { var sh = open("show", i); var names = a.k === "output" ? a.names : free(a.e); names.forEach(function (u) { if (maker[u]) wire([u], sh, u); }); if (a.k === "eval" && !res.error) sh.outs.push({ n: String(r.src).split("\n")[0].replace(/\s*=\s*[^=]*$/, ""), v: E.resultText(res, r.src, dec), shown: true }); return; }
    });
    return JSON.stringify({ nodes: nodes, wires: wires });
  } catch (e) { return JSON.stringify({ error: String(e && e.message ? e.message : e) }); }
};
/* wsRewire({src, input, expr}) -> {src}: an include line with one input set to expr, or taken away when expr is null.
   This is what a cable in the patch does to the sheet. */
window.wsRewire = function (text) {
  try {
    var q = JSON.parse(text), s = String(q.src || ""), m = /^(\s*include\s+["“”][^"“”]+["“”])\s*/.exec(s);
    if (!m) return JSON.stringify({ error: "This line is not an include line." });
    var rest = s.slice(m[0].length), args = [], tail = rest;
    if (rest.charAt(0) === "(") {
      var d = 0, k = 0, cut = [], start = 1;
      for (; k < rest.length; k++) { var c = rest.charAt(k); if (c === "(" || c === "[" || c === "{") d++; else if (c === ")" || c === "]" || c === "}") { d--; if (d === 0) break; } else if (c === "," && d === 1) { cut.push(rest.slice(start, k)); start = k + 1; } }
      if (d !== 0) return JSON.stringify({ error: "The brackets of this include line do not close." });
      cut.push(rest.slice(start, k)); args = cut.map(function (a) { return a.trim(); }).filter(Boolean); tail = rest.slice(k + 1);
    }
    var name = function (a) { var i = a.indexOf(":="); return (i < 0 ? a : a.slice(0, i)).trim(); };
    var at = -1; args.forEach(function (a, i) { if (name(a) === q.input) at = i; });
    if (q.expr === null || q.expr === undefined) { if (at >= 0) args.splice(at, 1); }
    else { var line = q.input + " := " + q.expr; if (at >= 0) args[at] = line; else args.push(line); }
    return JSON.stringify({ src: m[1] + (args.length ? " (" + args.join(", ") + ")" : "") + (tail.trim() ? " " + tail.trim() : "") });
  } catch (e) { return JSON.stringify({ error: String(e && e.message ? e.message : e) }); }
};
window.wsText = function (text) {
  var doc = JSON.parse(text), rows = E.calcSheet({ regions: doc.regions, dec: doc.dec, modules: doc.modules || {} }), o = [];
  if (doc.title) o.push(doc.title, "");
  rows.forEach(function (r) { if (r.type === "plot") o.push("[graph: " + r.traces.map(function (t) { return t.y + (t.x ? " against " + t.x : ""); }).join("; ") + "]"); else if (r.type === "text") o.push("", r.src, ""); else o.push(r.src + (r.result ? "   →   " + r.result : "")); });
  return o.join("\n").replace(/\n{3,}/g, "\n\n");
};
})();
