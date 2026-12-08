/* Worksheet engine: our own code, written from the public description of how a Mathcad 15 worksheet reads and calculates
   (User's Guide and textbooks). No code or artwork of the original program is used. Works in the browser and in node (tests).
   Source of a math region is one line (or, for a program, a first line ending in := and indented lines below it):
     a := 5        f(x) := x^2 + 1      i := 1..5       i := 1,3..9      v[i] := i^2      M := [1,2;3,4]
     f(3) =        F = kN               x.max := 3  (literal subscript)  |x|  x!  sqrt(x)  A^T  A^-1
   Typing ; gives the range dots, : gives := (the page does that; the engine reads both). */
(function (X) {
"use strict";
const Z = [0, 0, 0, 0, 0, 0, 0];                       // m kg s A K mol cd
const isQ = (x) => x !== null && typeof x === "object" && x.q === 1;
const isN = (x) => typeof x === "number";
const isS = (x) => isN(x) || isQ(x);
const isM = Array.isArray;
const isR = (x) => x !== null && typeof x === "object" && x.range === 1;
const isF = (x) => typeof x === "function" || (x !== null && typeof x === "object" && x.fn === 1);
const val = (x) => (isQ(x) ? x.v : x);
const dim = (x) => (isQ(x) ? x.d : Z);
const mkQ = (v, d) => (d.every((e) => Math.abs(e) < 1e-12) ? v : { q: 1, v, d });
const sameD = (a, b) => a.every((e, i) => Math.abs(e - b[i]) < 1e-9);
class SheetError extends Error {}
const fail = (m) => { throw new SheetError(m); };

/* ---------- tokens ---------- */
const GREEK = { alpha: "α", beta: "β", gamma: "γ", delta: "δ", epsilon: "ε", zeta: "ζ", eta: "η", theta: "θ", lambda: "λ", mu: "μ", nu: "ν", xi: "ξ", rho: "ρ", sigma: "σ", tau: "τ", phi: "φ", chi: "χ", psi: "ψ", omega: "ω", Gamma: "Γ", Delta: "Δ", Theta: "Θ", Lambda: "Λ", Sigma: "Σ", Phi: "Φ", Psi: "Ψ", Omega: "Ω" };
const isIdStart = (c) => /[A-Za-z_Ͱ-ϿÀ-ɏ%∞°]/.test(c);
const isIdPart = (c) => /[A-Za-z0-9_'Ͱ-ϿÀ-ɏ%∞°]/.test(c);
function tokens(src) {
  const out = []; let i = 0; const n = src.length;
  const push = (t, v) => out.push({ t, v, at: i });
  while (i < n) {
    const c = src[i];
    if (c === " " || c === "\t") { i++; continue; }
    if (/[0-9]/.test(c) || (c === "." && /[0-9]/.test(src[i + 1] || "") && src[i + 1] !== ".")) {
      let j = i; while (j < n && /[0-9]/.test(src[j])) j++;
      if (src[j] === "." && src[j + 1] !== ".") { j++; while (j < n && /[0-9]/.test(src[j])) j++; }
      if (/[eE]/.test(src[j] || "") && /[-+0-9]/.test(src[j + 1] || "") && /[0-9]/.test(src[j + 1] === "-" || src[j + 1] === "+" ? src[j + 2] || "" : src[j + 1])) {
        j += 2; while (j < n && /[0-9]/.test(src[j])) j++;
      }
      push("num", parseFloat(src.slice(i, j))); i = j; continue;
    }
    if (isIdStart(c)) {
      let j = i + 1; while (j < n && isIdPart(src[j])) j++;
      if (src[j] === "." && src[j + 1] !== "." && isIdPart(src[j + 1] || "")) { j++; while (j < n && isIdPart(src[j])) j++; }   // literal subscript
      let w = src.slice(i, j);
      const low = { and: "∧", or: "∨", not: "¬" }[w];
      if (low) push("op", low); else push("id", w);
      i = j; continue;
    }
    if (c === '"') { let j = i + 1; while (j < n && src[j] !== '"') j++; push("str", src.slice(i + 1, j)); i = j + 1; continue; }
    const two = src.slice(i, i + 2);
    const map2 = { ":=": ":=", "..": "..", "<=": "≤", ">=": "≥", "!=": "≠", "<>": "≠", "==": "==", "<-": "←" };
    if (map2[two]) { push("op", map2[two]); i += 2; continue; }
    const map1 = { "≡": "≡", "~": "≡", "·": "*", "×": "*", "÷": "/", "−": "-", "≤": "≤", "≥": "≥", "≠": "≠", "∧": "∧", "∨": "∨", "¬": "¬", "←": "←", "∈": "∈", "π": null, "√": null, "ᵀ": "ᵀ" };
    if (c === "π") { push("id", "π"); i++; continue; }
    if (c === "√") { push("id", "sqrt"); i++; continue; }
    if (map1[c]) { push("op", map1[c]); i++; continue; }
    if ("+-*/^!()[],;=<>|:".includes(c)) { push("op", c); i++; continue; }
    fail("I cannot read the character " + c);
  }
  return out;
}

/* ---------- parser ---------- */
function Parser(toks) {
  let p = 0, matDepth = 0, absDepth = 0;
  const peek = () => toks[p], isOp = (v) => toks[p] && toks[p].t === "op" && toks[p].v === v;
  const eat = (v) => (isOp(v) ? (p++, true) : false);
  const need = (v) => eat(v) || fail("expected " + v);
  const done = () => p >= toks.length;
  function expr() { return orE(); }
  function orE() { let a = andE(); while (isOp("∨")) { p++; a = { t: "bin", op: "∨", a, b: andE() }; } return a; }
  function andE() { let a = notE(); while (isOp("∧")) { p++; a = { t: "bin", op: "∧", a, b: notE() }; } return a; }
  function notE() { if (eat("¬")) return { t: "not", a: notE() }; return cmp(); }
  function cmp() {
    let a = add();
    for (;;) { const k = peek(); if (k && k.t === "op" && ["<", ">", "≤", "≥", "≠", "=="].includes(k.v)) { p++; a = { t: "bin", op: k.v, a, b: add() }; } else return a; }
  }
  function add() { let a = mul(); for (;;) { if (eat("+")) a = { t: "bin", op: "+", a, b: mul() }; else if (eat("-")) a = { t: "bin", op: "-", a, b: mul() }; else return a; } }
  function mul() {
    let a = unary();
    for (;;) {
      if (eat("*")) a = { t: "bin", op: "*", a, b: unary() };
      else if (eat("/")) a = { t: "bin", op: "/", a, b: unary() };
      else return a;
    }
  }
  function unary() { if (eat("-")) return { t: "neg", a: unary() }; if (eat("+")) return unary(); return implied(); }
  function implied() {          // 5 m, 2x, 3(x+1): a number directly followed by a name or a bracket is a product
    const a = pow(); const k = peek();
    if (k && a.t === "num" && (k.t === "id" || (k.t === "op" && k.v === "("))) return { t: "bin", op: "*", a, b: pow(), implied: 1 };
    return a;
  }
  function pow() { const a = postfix(); if (eat("^")) return { t: "bin", op: "^", a, b: unary() }; return a; }
  function args(close) { const a = []; if (eat(close)) return a; do a.push(expr()); while (eat(",")); need(close); return a; }
  function postfix() {
    let a = primary();
    for (;;) {
      if (isOp("(") && (a.t === "id" || a.t === "call" || a.t === "idx")) { p++; a = { t: "call", f: a, args: args(")") }; }
      else if (isOp("[")) { p++; a = { t: "idx", a, i: args("]") }; }
      else if (eat("!")) a = { t: "fact", a };
      else if (eat("ᵀ")) a = { t: "tr", a };
      else return a;
    }
  }
  function primary() {
    const k = peek(); if (!k) fail("something is missing here");
    if (k.t === "num") { p++; return { t: "num", v: k.v }; }
    if (k.t === "str") { p++; return { t: "str", v: k.v }; }
    if (k.t === "id") { p++; return { t: "id", n: k.v }; }
    if (eat("(")) { const e = expr(); need(")"); return { t: "par", a: e }; }
    if (eat("[")) {
      matDepth++; const rows = [[]];
      if (!isOp("]")) for (;;) { rows[rows.length - 1].push(expr()); if (eat(",")) continue; if (eat(";")) { rows.push([]); continue; } break; }
      need("]"); matDepth--;
      const w = rows[0].length; if (!w || rows.some((r) => r.length !== w)) fail("every row of the matrix needs the same number of entries");
      return { t: "mat", rows };
    }
    if (isOp("|") && true) { p++; absDepth++; const e = add(); need("|"); absDepth--; return { t: "abs", a: e }; }
    fail("I did not expect " + (k.v === undefined ? "this" : k.v));
  }
  function rangeOrExpr() {
    const a = expr();
    if (eat(",")) { const b = expr(); (eat("..") || eat(";")) || fail("a range needs .. before its last value"); return { t: "range", a, b, c: expr() }; }
    if (eat("..") || (matDepth === 0 && eat(";"))) return { t: "range", a, b: null, c: expr() };
    return a;
  }
  return { expr, rangeOrExpr, done, peek, eat, isOp, need, pos: () => p };
}
function topIndex(toks, pred) { let d = 0, at = -1; toks.forEach((k, i) => { if (k.t === "op") { if ("([".includes(k.v) && k.v.length === 1) d++; else if (")]".includes(k.v) && k.v.length === 1) d--; else if (d === 0 && pred(k.v)) at = i; } }); return at; }
function parseAll(toks) { const P = Parser(toks); const e = P.rangeOrExpr(); if (!P.done()) fail("I did not expect " + P.peek().v); return e; }
function parseLhs(toks) {
  const e = parseAll(toks);
  if (e.t === "id") return { k: "name", n: e.n };
  if (e.t === "call" && e.f.t === "id" && e.args.every((a) => a.t === "id")) return { k: "fn", n: e.f.n, params: e.args.map((a) => a.n) };
  if (e.t === "idx" && e.a.t === "id") return { k: "idx", n: e.a.n, i: e.i };
  fail("the left side of := must be a name, a name with a subscript, or a function like f(x)");
}
function indentOf(l) { return l.match(/^[ \t]*/)[0].replace(/\t/g, "  ").length; }
function parseBlock(lines, from, ind) {
  const body = []; let i = from;
  while (i < lines.length) {
    const L = lines[i]; if (!L.trim()) { i++; continue; }
    const d = indentOf(L); if (d < ind) break; if (d > ind) fail("this line is indented too far: " + L.trim());
    const s = L.trim(); i++;
    const sub = () => { let j = i; while (j < lines.length && !lines[j].trim()) j++; if (j < lines.length && indentOf(lines[j]) > ind) { const r = parseBlock(lines, j, indentOf(lines[j])); i = r.next; return r.body; } return null; };
    let m;
    if ((m = s.match(/^for\s+(.+?)\s*(?:∈|\bin\b)\s*(.+)$/))) { const b = sub() || fail("a for line needs lines below it, indented"); body.push({ s: "for", v: m[1].trim(), it: parseAll(tokens(m[2])), body: b }); continue; }
    if ((m = s.match(/^while\s+(.+)$/))) { const b = sub() || fail("a while line needs lines below it, indented"); body.push({ s: "while", c: parseAll(tokens(m[1])), body: b }); continue; }
    if ((m = s.match(/^if\s+(.+)$/))) { const b = sub() || fail("an if line needs lines below it, indented (or write: value if condition)"); body.push({ s: "if", c: parseAll(tokens(m[1])), body: b }); continue; }
    if (s === "otherwise" || s === "else") { const b = sub() || fail("otherwise needs lines below it, indented (or write: value otherwise)"); body.push({ s: "else", body: b }); continue; }
    body.push(simpleStmt(s));
  }
  return { body, next: i };
}
function simpleStmt(s) {
  let m;
  if ((m = s.match(/^(.*\S)\s+if\s+(.+)$/)) && !/^return\b/.test(m[1]) ) return { s: "if", c: parseAll(tokens(m[2])), body: [simpleStmt(m[1])], inline: 1 };
  if ((m = s.match(/^(.*\S)\s+if\s+(.+)$/))) return { s: "if", c: parseAll(tokens(m[2])), body: [simpleStmt(m[1])], inline: 1 };
  if ((m = s.match(/^(.*\S)\s+otherwise$/))) return { s: "else", body: [simpleStmt(m[1])], inline: 1 };
  if (s === "break") return { s: "brk" };
  if (s === "continue") return { s: "cont" };
  if ((m = s.match(/^return\b\s*(.*)$/))) return { s: "ret", e: m[1] ? parseAll(tokens(m[1])) : null };
  const tk = tokens(s); const at = topIndex(tk, (v) => v === "←");
  if (at >= 0) return { s: "asg", lhs: parseLhs(tk.slice(0, at)), rhs: parseAll(tk.slice(at + 1)) };
  return { s: "ex", e: parseAll(tk) };
}
/* modules: a worksheet used inside another one.
     input p := 250 kPa                         in the module: a value the including sheet may replace
     output N, σ                                 in the module: the names it gives back
     include "Ring lining" (p := q, R := 4 m) -> N.1 := N, σ      in the master: run it with these inputs and take these outputs
   Without the arrow every declared output comes in under its own name (every name of the module when it declares none). */
function splitTop(tk) { const out = [[]]; let d = 0; tk.forEach((k) => { if (k.t === "op" && k.v.length === 1) { if ("([".includes(k.v)) d++; else if (")]".includes(k.v)) d--; } if (d === 0 && k.t === "op" && k.v === ",") out.push([]); else out[out.length - 1].push(k); }); return out.filter((a) => a.length); }
function plainName(tk, what) { const L = parseLhs(tk); if (L.k !== "name") fail(what + " is a plain name"); return L.n; }
function parseModuleLine(first) {
  let m = /^\s*input\s+(?=[^\s:=])(.*)$/.exec(first);
  if (m && /:=|≡|:/.test(m[1])) { const a = parseRegion(m[1]); if (a.k !== "def" || a.lhs.k !== "name") fail("after input comes a name and its value: input p := 250 kPa"); a.input = true; return a; }
  m = /^\s*output\s+(?=[^\s:=])(.*)$/.exec(first);
  if (m && !/:=|≡|=/.test(m[1])) return { k: "output", names: splitTop(tokens(m[1])).map((a) => plainName(a, "an output")) };
  m = /^\s*include\s+["“”]([^"“”]+)["“”]\s*(.*)$/.exec(first);
  if (!m) { if (/^\s*include\s+\S/.test(first)) fail("write the name of the module in quotes: include \"Ring lining\" (p := q)"); return null; }
  let rest = m[2], outs = null; const ar = rest.search(/->|→/);
  if (ar >= 0) { const o = rest.slice(ar).replace(/^(->|→)/, ""); rest = rest.slice(0, ar).trim(); outs = splitTop(tokens(o)).map((a) => { const at = topIndex(a, (v) => v === ":=" || v === ":" || v === "="); return at < 0 ? { to: plainName(a, "an output"), from: plainName(a, "an output") } : { to: plainName(a.slice(0, at), "an output"), from: plainName(a.slice(at + 1), "an output") }; }); if (!outs.length) fail("after the arrow come the names to take from the module"); }
  let ins = [];
  if (rest) { if (!/^\(.*\)$/.test(rest)) fail("the inputs go in brackets: include \"" + m[1] + "\" (p := q, R := 4 m)"); ins = splitTop(tokens(rest.slice(1, -1))).map((a) => { const at = topIndex(a, (v) => v === ":=" || v === ":" || v === "="); if (at < 0) fail("each input is a name and its value: p := q"); return { n: plainName(a.slice(0, at), "an input"), e: parseAll(a.slice(at + 1)) }; }); }
  return { k: "include", module: m[1].trim(), ins, outs };
}
function parseRegion(src) {
  const lines = src.replace(/\r/g, "").split("\n"); const first = lines[0]; const rest = lines.slice(1).filter((l) => l.trim());
  if (/^\s*(input|output|include)\s/.test(first)) { const a = parseModuleLine(first); if (a) { if (rest.length && a.k !== "def") fail("this line stands alone"); if (a.k === "def" && rest.length) { const b = parseRegion(first.replace(/^\s*input\s+/, "") + "\n" + lines.slice(1).join("\n")); b.input = true; return b; } return a; } }
  const tk = tokens(first);
  if (!tk.length) return { k: "empty" };
  const at = topIndex(tk, (v) => v === ":=" || v === "≡" || v === ":");
  if (at >= 0) {
    const lhs = parseLhs(tk.slice(0, at)); const g = tk[at].v === "≡"; const r = tk.slice(at + 1);
    if (!r.length) { if (!rest.length) fail("the right side is empty"); return { k: "def", lhs, global: g, rhs: { t: "prog", body: parseBlock(lines, 1, indentOf(rest[0])).body } }; }
    if (rest.length) fail("lines below belong to a program: leave the right side of := empty on the first line");
    return { k: "def", lhs, global: g, rhs: parseAll(r) };
  }
  const ev = topIndex(tk, (v) => v === "=");
  if (ev >= 0) { const u = tk.slice(ev + 1); return { k: "eval", e: parseAll(tk.slice(0, ev)), unit: u.length ? parseAll(u) : null }; }
  return { k: "expr", e: parseAll(tk) };
}

/* ---------- numbers with units, matrices ---------- */
function addS(a, b, sg) { if (!sameD(dim(a), dim(b))) fail("these units do not match"); return mkQ(val(a) + sg * val(b), dim(a)); }
function mulS(a, b) { return mkQ(val(a) * val(b), dim(a).map((e, i) => e + dim(b)[i])); }
function divS(a, b) { return mkQ(val(a) / val(b), dim(a).map((e, i) => e - dim(b)[i])); }
function powS(a, b) {
  if (isQ(b)) fail("an exponent cannot carry a unit");
  const r = Math.pow(val(a), b); if (Number.isNaN(r)) fail("this power has no real value (complex numbers are not built yet)");
  return mkQ(r, dim(a).map((e) => e * b));
}
const mapM = (A, f) => A.map((r) => r.map(f));
const zip = (A, B, f) => { if (A.length !== B.length || A[0].length !== B[0].length) fail("the two arrays have different sizes"); return A.map((r, i) => r.map((x, j) => f(x, B[i][j]))); };
const num = (x, what) => (isS(x) ? x : fail((what || "this") + " must be a number"));
const sumS = (list) => (list.length ? list.reduce((s, x) => addS(s, x, 1)) : 0);
function matmul(A, B) {
  if (A[0].length === 1 && B[0].length === 1 && A.length === B.length) return sumS(A.map((r, i) => mulS(r[0], B[i][0])));
  if (A[0].length !== B.length) fail("matrix sizes do not fit for a product: " + A.length + "×" + A[0].length + " by " + B.length + "×" + B[0].length);
  return A.map((r) => B[0].map((_, j) => r.reduce((s, x, k) => (k === 0 ? mulS(x, B[k][j]) : addS(s, mulS(x, B[k][j]), 1)), 0)));
}
function identity(n) { return Array.from({ length: n }, (_, i) => Array.from({ length: n }, (_, j) => (i === j ? 1 : 0))); }
/* one common unit taken out of an array: [plain numbers, the unit's dimensions] */
function stripU(A, what) { let d = null; const P = mapM(A, (x) => { if (!isS(x)) fail(what + " needs numbers"); if (val(x) !== 0 || isQ(x)) { if (d === null) d = dim(x); else if (!sameD(d, dim(x))) fail(what + ": every place of the array must carry the same unit"); } return val(x); }); return [P, d || Z]; }
function invM(a) { const [P, d] = stripU(a, "the inverse"); const inv = luSolve(P, identity(P.length))[0] || fail("this matrix has no inverse (it is singular)"); return mapM(inv, (x) => mkQ(x, d.map((e) => -e))); }
function detM(a) { const [P, d] = stripU(a, "the determinant"); return mkQ(luSolve(P, P.map(() => []))[1], d.map((e) => e * P.length)); }
function plain(A) { return mapM(A, (x) => (isN(x) ? x : fail("this operation is built for plain numbers only (no units inside the matrix yet)"))); }
function luSolve(A, B) {            // Gauss with partial pivoting; returns [solution, determinant]
  const n = A.length; if (A[0].length !== n) fail("the matrix must be square");
  const M = plain(A).map((r) => r.slice()), R = B.map((r) => r.slice()); let det = 1;
  for (let c = 0; c < n; c++) {
    let pv = c; for (let r = c + 1; r < n; r++) if (Math.abs(M[r][c]) > Math.abs(M[pv][c])) pv = r;
    if (Math.abs(M[pv][c]) < 1e-300) return [null, 0];
    if (pv !== c) { [M[pv], M[c]] = [M[c], M[pv]]; [R[pv], R[c]] = [R[c], R[pv]]; det = -det; }
    det *= M[c][c];
    for (let r = c + 1; r < n; r++) { const f = M[r][c] / M[c][c]; if (f) { for (let k = c; k < n; k++) M[r][k] -= f * M[c][k]; for (let k = 0; k < R[r].length; k++) R[r][k] -= f * R[c][k]; } }
  }
  for (let c = n - 1; c >= 0; c--) for (let k = 0; k < R[c].length; k++) { let s = R[c][k]; for (let j = c + 1; j < n; j++) s -= M[c][j] * R[j][k]; R[c][k] = s / M[c][c]; }
  return [R, det];
}
function binop(op, a, b) {
  const sa = isS(a), sb = isS(b), ma = isM(a), mb = isM(b);
  if (!(sa || ma) || !(sb || mb)) {
    if (op === "==" || op === "≠") { const eq = typeof a === "string" && typeof b === "string" && a === b; return (op === "==") === eq ? 1 : 0; }
    fail("this operation needs numbers");
  }
  switch (op) {
    case "+": case "-": { const sg = op === "+" ? 1 : -1;
      if (sa && sb) return addS(a, b, sg); if (ma && mb) return zip(a, b, (x, y) => addS(x, y, sg));
      return ma ? mapM(a, (x) => addS(x, b, sg)) : mapM(b, (y) => addS(a, y, sg)); }
    case "*": if (sa && sb) return mulS(a, b); if (ma && mb) return matmul(a, b); return ma ? mapM(a, (x) => mulS(x, b)) : mapM(b, (y) => mulS(a, y));
    case "/": if (sb && val(b) === 0) fail("division by zero");
      if (sa && sb) return divS(a, b); if (ma && sb) return mapM(a, (x) => divS(x, b)); if (sa && mb) return mapM(b, (y) => divS(a, y)); return fail("a matrix cannot be divided by a matrix (use the inverse)");
    case "^": if (sa && sb) return powS(a, b);
      if (ma && isN(b) && Number.isInteger(b)) { if (a.length !== a[0].length) fail("only a square matrix has powers");
        if (b < 0) return binop("^", invM(a), -b);
        let r = identity(a.length); for (let k = 0; k < b; k++) r = matmul(r, a); return r; }
      return fail("this power is not defined");
    default: { if (!sa || !sb) fail("only single numbers can be compared"); if (!sameD(dim(a), dim(b))) fail("these units do not match");
      const x = val(a), y = val(b); return ({ "<": x < y, ">": x > y, "≤": x <= y, "≥": x >= y, "==": x === y, "≠": x !== y, "∧": x !== 0 && y !== 0, "∨": x !== 0 || y !== 0 })[op] ? 1 : 0; }
  }
}
function rangeList(r) {
  const a = val(r.a), c = val(r.c), d = dim(r.a); const st = r.b === null ? (c >= a ? 1 : -1) : val(r.b) - a;
  if (st === 0) fail("the step of the range is zero"); const n = Math.floor((c - a) / st + 1e-9); const out = [];
  if (n > 2e6) fail("this range has too many values");
  for (let k = 0; k <= n; k++) out.push(mkQ(a + k * st, d)); return out;
}

/* ---------- built-in names ---------- */
const U = (v, d) => ({ q: 1, v, d });
const L = [1, 0, 0, 0, 0, 0, 0], Mass = [0, 1, 0, 0, 0, 0, 0], T = [0, 0, 1, 0, 0, 0, 0], F = [1, 1, -2, 0, 0, 0, 0], P = [-1, 1, -2, 0, 0, 0, 0], E = [2, 1, -2, 0, 0, 0, 0], W = [2, 1, -3, 0, 0, 0, 0];
const UNITS = { m: U(1, L), cm: U(0.01, L), mm: U(0.001, L), km: U(1000, L), in: U(0.0254, L), ft: U(0.3048, L), yd: U(0.9144, L), mi: U(1609.344, L),
  kg: U(1, Mass), gm: U(0.001, Mass), tonne: U(1000, Mass), lb: U(0.45359237, Mass),
  s: U(1, T), sec: U(1, T), min: U(60, T), hr: U(3600, T), day: U(86400, T),
  N: U(1, F), kN: U(1e3, F), MN: U(1e6, F), lbf: U(4.4482216152605, F), kgf: U(9.80665, F), kip: U(4448.2216152605, F),
  Pa: U(1, P), kPa: U(1e3, P), MPa: U(1e6, P), GPa: U(1e9, P), bar: U(1e5, P), psi: U(6894.757293168, P), ksi: U(6894757.293168, P),
  J: U(1, E), kJ: U(1e3, E), W: U(1, W), kW: U(1e3, W), Hz: U(1, [0, 0, -1, 0, 0, 0, 0]),
  L: U(0.001, [3, 0, 0, 0, 0, 0, 0]), liter: U(0.001, [3, 0, 0, 0, 0, 0, 0]), g: U(9.80665, [1, 0, -2, 0, 0, 0, 0]),
  A: U(1, [0, 0, 0, 1, 0, 0, 0]), K: U(1, [0, 0, 0, 0, 1, 0, 0]), mol: U(1, [0, 0, 0, 0, 0, 1, 0]), cd: U(1, [0, 0, 0, 0, 0, 0, 1]),
  rad: 1, deg: Math.PI / 180, "°": Math.PI / 180, "%": 0.01 };
const CONST = { "π": Math.PI, pi: Math.PI, e: Math.E, "∞": 1e307, ORIGIN: 0, TOL: 1e-3, CTOL: 1e-3 };
const pure = (x, name) => (isN(x) ? x : isQ(x) ? fail(name + " needs a plain number: divide by the unit first") : fail(name + " needs a number"));
const elem = (name, f) => function self(x) { return isM(x) ? mapM(x, self) : f(pure(x, name)); };
const flat = (args) => { const o = []; const go = (x) => { if (isM(x)) x.forEach((r) => r.forEach(go)); else if (isR(x)) rangeList(x).forEach(go); else o.push(num(x, "every value")); }; args.forEach(go); return o; };
const colV = (x, name) => (isM(x) && x[0].length === 1 ? x : fail(name + " needs a vector (one column); for a row, use the transpose first"));
const asMat = (x, name) => (isM(x) ? x : fail(name + " needs a matrix or a vector"));
const int = (x, name) => (isN(x) && Number.isInteger(x) ? x : fail(name + " must be a whole number"));
function gammaFn(x) { if (x < 0.5) return Math.PI / (Math.sin(Math.PI * x) * gammaFn(1 - x)); x -= 1; const g = 7, c = [0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313, -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7]; let a = c[0]; const t = x + g + 0.5; for (let i = 1; i < g + 2; i++) a += c[i] / (x + i); return Math.sqrt(2 * Math.PI) * Math.pow(t, x + 0.5) * Math.exp(-t) * a; }
function factorial(x) { pure(x, "the factorial"); if (x < 0 || !Number.isInteger(x)) fail("the factorial needs a whole number that is not negative"); let r = 1; for (let k = 2; k <= x; k++) r *= k; return r; }
const BUILT = {
  sin: elem("sin", Math.sin), cos: elem("cos", Math.cos), tan: elem("tan", Math.tan), cot: elem("cot", (x) => 1 / Math.tan(x)), sec: elem("sec", (x) => 1 / Math.cos(x)), csc: elem("csc", (x) => 1 / Math.sin(x)),
  asin: elem("asin", Math.asin), acos: elem("acos", Math.acos), atan: elem("atan", Math.atan), sinh: elem("sinh", Math.sinh), cosh: elem("cosh", Math.cosh), tanh: elem("tanh", Math.tanh),
  asinh: elem("asinh", Math.asinh), acosh: elem("acosh", Math.acosh), atanh: elem("atanh", Math.atanh),
  exp: elem("exp", Math.exp), ln: elem("ln", (x) => (x <= 0 ? fail("ln needs a number above zero") : Math.log(x))),
  log: (x, b) => (b === undefined ? elem("log", (y) => (y <= 0 ? fail("log needs a number above zero") : Math.log10(y)))(x) : Math.log(pure(x, "log")) / Math.log(pure(b, "log"))),
  sqrt: function sq(x) { return isM(x) ? mapM(x, sq) : val(num(x, "the square root")) < 0 ? fail("the square root of a negative number is complex (not built yet)") : powS(x, 0.5); },
  abs: function ab(x) { return isM(x) ? mapM(x, ab) : mkQ(Math.abs(val(num(x))), dim(x)); },
  sign: elem("sign", Math.sign), floor: elem("floor", Math.floor), ceil: elem("ceil", Math.ceil), trunc: elem("trunc", Math.trunc),
  round: (x, n) => { const k = Math.pow(10, n === undefined ? 0 : int(n, "the number of places")); const f = (y) => Math.sign(y) * Math.round(Math.abs(y) * k + 1e-9) / k; return isM(x) ? mapM(x, (y) => f(pure(y, "round"))) : f(pure(x, "round")); },
  mod: (x, y) => { pure(x, "mod"); pure(y, "mod"); return y === 0 ? fail("mod by zero") : x % y; },
  atan2: (x, y) => Math.atan2(pure(y, "atan2"), pure(x, "atan2")), angle: (x, y) => { const a = Math.atan2(pure(y, "angle"), pure(x, "angle")); return a < 0 ? a + 2 * Math.PI : a; },
  Gamma: elem("Γ", gammaFn), "Γ": elem("Γ", gammaFn),
  max: (...a) => { const f = flat(a); if (!f.length) fail("max needs values"); return f.reduce((m, x) => (binop(">", x, m) ? x : m)); },
  min: (...a) => { const f = flat(a); if (!f.length) fail("min needs values"); return f.reduce((m, x) => (binop("<", x, m) ? x : m)); },
  mean: (...a) => { const f = flat(a); return divS(f.reduce((s, x) => addS(s, x, 1)), f.length); },
  median: (...a) => { const f = flat(a).map((x) => pure(x, "median")).sort((p, q) => p - q), n = f.length; return n % 2 ? f[(n - 1) / 2] : (f[n / 2 - 1] + f[n / 2]) / 2; },
  var: (...a) => { const f = flat(a).map((x) => pure(x, "var")), m = f.reduce((s, x) => s + x, 0) / f.length; return f.reduce((s, x) => s + (x - m) * (x - m), 0) / f.length; },
  stdev: (...a) => Math.sqrt(BUILT.var(...a)), Stdev: (...a) => { const f = flat(a), n = f.length; return Math.sqrt(BUILT.var(...a) * n / (n - 1)); },
  rows: (A) => (isS(A) ? 0 : asMat(A, "rows").length), cols: (A) => (isS(A) ? 0 : asMat(A, "cols")[0].length), length: (A) => asMat(A, "length").length,
  identity: (n) => identity(int(n, "the size")),
  augment: (...a) => { a = a.map((x) => (isS(x) ? [[x]] : asMat(x, "augment"))); if (a.some((x) => x.length !== a[0].length)) fail("augment needs arrays with the same number of rows"); return a[0].map((_, i) => [].concat(...a.map((x) => x[i]))); },
  stack: (...a) => { a = a.map((x) => (isS(x) ? [[x]] : asMat(x, "stack"))); if (a.some((x) => x[0].length !== a[0][0].length)) fail("stack needs arrays with the same number of columns"); return [].concat(...a.map((x) => x.map((r) => r.slice()))); },
  diag: (v) => { v = colV(v, "diag"); return v.map((r, i) => v.map((_, j) => (i === j ? r[0] : 0))); },
  tr: (A) => sumS(asMat(A, "tr").map((r, i) => r[i])),
  transpose: (A) => asMat(A, "the transpose")[0].map((_, j) => A.map((r) => r[j])),
  lsolve: (A, b) => { const B = isM(b) ? b : fail("lsolve needs a vector on the right"); const [PA, da] = stripU(asMat(A, "lsolve"), "lsolve"), [PB, db] = stripU(B, "lsolve"); if (PA.length !== PB.length) fail("lsolve: the matrix and the vector have different numbers of rows"); const R = luSolve(PA, PB)[0] || fail("the matrix is singular: no single solution"); return mapM(R, (x) => mkQ(x, db.map((e, i) => e - da[i]))); },
  reverse: (v) => asMat(v, "reverse").slice().reverse(),
  sort: (v) => { v = colV(v, "sort"); return v.map((r) => r[0]).sort((a, b) => val(a) - val(b)).map((x) => [x]); },
  dot: (a, b) => matmul(asMat(a, "dot"), asMat(b, "dot")),
  cross: (a, b) => { if (!isM(a) || !isM(b) || a.length !== 3 || b.length !== 3) fail("the cross product needs two vectors of three"); const x = a.map((r) => r[0]), y = b.map((r) => r[0]); const s = (p, q) => addS(mulS(x[p], y[q]), mulS(x[q], y[p]), -1); return [[s(1, 2)], [s(2, 0)], [s(0, 1)]]; },
  linterp: (vx, vy, x) => { const X = flat([vx]).map(val), Y = flat([vy]); const t = pure(val(x), "linterp"); let i = 0; while (i < X.length - 2 && t > X[i + 1]) i++; const f = (t - X[i]) / (X[i + 1] - X[i]); return addS(Y[i], mulS(addS(Y[i + 1], Y[i], -1), f), 1); },
  concat: (...s) => s.map((x) => (typeof x === "string" ? x : fail("concat needs texts"))).join(""), strlen: (s) => String(s).length,
  num2str: (x) => String(pure(x, "num2str")), str2num: (s) => { const x = Number(String(s).trim()); return String(s).trim() === "" || Number.isNaN(x) ? fail("str2num: this text is not a number") : x; },
  IsScalar: (x) => (isS(x) ? 1 : 0), IsArray: (x) => (isM(x) ? 1 : 0), IsString: (x) => (typeof x === "string" ? 1 : 0),
  rnd: (x) => Math.random() * pure(x, "rnd"), error: (s) => fail(String(s)),
};
BUILT.sec = elem("sec", (x) => 1 / Math.cos(x));
const LAZY = new Set(["if", "summation", "product", "integral", "deriv", "root", "matrix", "submatrix", "last", "col", "row", "sum"]);

/* ---------- evaluation ---------- */
function Scope(parent) { return { v: new Map(), parent }; }
function look(sc, n) { for (let s = sc; s; s = s.parent) if (s.v.has(n)) return s.v.get(n); return undefined; }
function origin(sc) { const o = look(sc, "ORIGIN"); return isN(o) ? o : 0; }
function lookName(sc, n) {
  let v = look(sc, n); if (v !== undefined) return v;
  if (GREEK[n] && (v = look(sc, GREEK[n])) !== undefined) return v;
  if (n === "sec") return UNITS.sec;
  if (BUILT[n]) return BUILT[n];
  if (LAZY.has(n)) return { fn: 1, lazy: n };
  fail("the name " + n + " is not defined above this place");
}
const Brk = { brk: 1 }, Cont = { cont: 1 };
function Ret(v) { this.v = v; }
let steps = 0;
function tick() { if (++steps > 2e7) fail("this calculation runs too long: it was stopped"); }
function truthy(x) { return isS(x) ? val(x) !== 0 : fail("a condition must be a number: zero is false, anything else is true"); }
function idxList(sc, node) { const o = origin(sc); return node.i.map((e) => { const k = ev(e, sc); if (!isN(k) || !Number.isInteger(k)) fail("a subscript must be a whole number"); if (k < o) fail("the subscript " + k + " is below ORIGIN (" + o + ")"); return k - o; }); }
function ev(n, sc) {
  tick();
  switch (n.t) {
    case "num": case "str": return n.v;
    case "par": return ev(n.a, sc);
    case "id": { const v = lookName(sc, n.n); return v; }
    case "neg": { const a = ev(n.a, sc); return isM(a) ? mapM(a, (x) => mkQ(-val(x), dim(x))) : mkQ(-val(num(a)), dim(a)); }
    case "not": return truthy(ev(n.a, sc)) ? 0 : 1;
    case "fact": return factorial(ev(n.a, sc));
    case "tr": return BUILT.transpose(ev(n.a, sc));
    case "abs": { const a = ev(n.a, sc); if (isM(a)) { if (a[0].length === 1) return powS(sumS(a.map((r) => mulS(r[0], r[0]))), 0.5); return detM(a); } return mkQ(Math.abs(val(num(a))), dim(a)); }
    case "mat": { const rows = n.rows.map((r) => r.map((e) => ev(e, sc)));
      if (rows.every((r) => r.every(isS))) return rows;
      fail("a matrix holds numbers here (arrays inside arrays are not built yet)"); }
    case "range": return { range: 1, a: num(ev(n.a, sc), "the start of the range"), b: n.b ? num(ev(n.b, sc), "the second value of the range") : null, c: num(ev(n.c, sc), "the end of the range") };
    case "bin": {
      if (n.op === "∧") return truthy(ev(n.a, sc)) && truthy(ev(n.b, sc)) ? 1 : 0;
      if (n.op === "∨") return truthy(ev(n.a, sc)) || truthy(ev(n.b, sc)) ? 1 : 0;
      if (n.op === "^" && n.b.t === "id" && n.b.n === "T" && look(sc, "T") === undefined) return BUILT.transpose(ev(n.a, sc));
      return binop(n.op, ev(n.a, sc), ev(n.b, sc)); }
    case "idx": { const A = ev(n.a, sc); if (!isM(A)) fail("only a vector or a matrix has subscripts"); const k = idxList(sc, n);
      if (k.length === 1) { if (A[0].length !== 1 && A.length === 1) { if (k[0] >= A[0].length) fail("this subscript is past the end"); return A[0][k[0]]; } if (k[0] >= A.length) fail("this subscript is past the end of the vector"); if (A[0].length !== 1) fail("a matrix needs two subscripts: row, column"); return A[k[0]][0]; }
      if (k.length !== 2) fail("one or two subscripts"); if (k[0] >= A.length || k[1] >= A[0].length) fail("this subscript is outside the matrix"); return A[k[0]][k[1]]; }
    case "call": return call(n, sc);
    case "prog": { const r = runBlock(n.body, Scope(sc)); if (r instanceof Ret) return r.v; if (r === Brk || r === Cont) fail("break or continue outside a loop"); return r === undefined ? fail("the program gave no value") : r; }
  }
  fail("I cannot work this out");
}
function applyFn(f, args, sc) {
  if (typeof f === "function") return f(...args);
  if (f && f.fn && f.params) { if (args.length !== f.params.length) fail("this function takes " + f.params.length + " value(s), not " + args.length); const s = Scope(f.scope); f.params.forEach((p, i) => s.v.set(p, args[i])); return ev(f.body, s); }
  fail("this is not a function");
}
function withVar(sc, name, f) { const s = Scope(sc); return (x) => { s.v.set(name, x); return f(s); }; }
const GKX = [0.991455371120813, 0.949107912342759, 0.864864423359769, 0.741531185599394, 0.586087235467691, 0.405845151377397, 0.207784955007898, 0];
const GKW = [0.022935322010529, 0.063092092629979, 0.104790010322250, 0.140653259715525, 0.169004726639267, 0.190350578064785, 0.204432940075298, 0.209482141084728];
const GW = [0, 0.129484966168870, 0, 0.279705391489277, 0, 0.381830050505119, 0, 0.417959183673469];
/* adaptive Gauss-Kronrod 7/15: the end points are never evaluated, so 1/sqrt(x) from 0 works */
function quad(f, a, b) {
  let nq = 0; const g = (x) => { if (++nq > 300000) fail("this integral does not settle on a value (it may be infinite)"); const y = f(x); return isN(y) ? y : fail("the integral needs plain numbers"); };
  const one = (a, b) => { const c = (a + b) / 2, h = (b - a) / 2; let k = 0, gs = 0; for (let i = 0; i < 8; i++) { const y = i === 7 ? g(c) : g(c - h * GKX[i]) + g(c + h * GKX[i]); k += GKW[i] * y; gs += GW[i] * y; } return [k * h, Math.abs((k - gs) * h)]; };
  let floor = 0; const rec = (a, b, w, eps, d) => { const m = (a + b) / 2, l = one(a, m), r = one(m, b); if (d <= 0 || l[1] + r[1] <= eps || m === a || m === b) return l[0] + r[0]; const e2 = Math.max(eps / 1.5, floor); return rec(a, m, l[0], e2, d - 1) + rec(m, b, r[0], e2, d - 1); };
  const w = one(a, b); floor = 1e-13 * Math.max(1e-30, Math.abs(w[0])); const r = rec(a, b, w[0], 1e-9 * Math.max(1e-30, Math.abs(w[0])), 60);
  return Number.isFinite(r) ? r : fail("this integral does not come to a finite value");
}
function simpson(f, a, b) {
  const INF = 1e306, ia = a <= -INF, ib = b >= INF;
  if (a >= INF || b <= -INF) fail("the limits of the integral are both at the same infinity");
  const safe = (x, j) => { const y = f(x); return y === 0 || !Number.isFinite(j) ? (y === 0 ? 0 : fail("this integral does not come to a finite value")) : y * j; };
  if (ia && ib) return quad((t) => { const q = 1 - t * t; return safe(t / q, (1 + t * t) / (q * q)); }, -1, 1);
  if (ib) return quad((t) => safe(a + t / (1 - t), 1 / ((1 - t) * (1 - t))), 0, 1);
  if (ia) return quad((t) => safe(b - t / (1 - t), 1 / ((1 - t) * (1 - t))), 0, 1);
  return quad(f, a, b);
}
function call(n, sc) {
  const name = n.f.t === "id" ? n.f.n : null;
  const user = name ? look(sc, name) : undefined;
  if (name && typeof BUILT[name] === "function" && (user === undefined || user === UNITS[name])) return BUILT[name](...n.args.map((e) => ev(e, sc)));
  if (name && user === undefined && LAZY.has(name)) {
    const a = n.args, need = (k) => (a.length === k ? 0 : fail(name + " takes " + k + " values"));
    const o = origin(sc);
    switch (name) {
      case "if": need(3); return truthy(ev(a[0], sc)) ? ev(a[1], sc) : ev(a[2], sc);
      case "sum": { if (a.length === 1) { return sumS(flat([ev(a[0], sc)])); } }   // falls through to summation with 4
      case "summation": case "product": { need(4); if (a[0].t !== "id") fail("the first place holds the counting name"); const lo = int(ev(a[1], sc), "the lower limit"), hi = int(ev(a[2], sc), "the upper limit"); const f = withVar(sc, a[0].n, (s) => ev(a[3], s));
        let r = name === "product" ? 1 : 0, first = true; for (let k = lo; k <= hi; k++) { const y = f(k); r = first ? (name === "product" ? y : y) : name === "product" ? binop("*", r, y) : binop("+", r, y); first = false; } return r; }
      case "integral": { need(4); if (a[0].t !== "id") fail("the first place holds the variable of the integral"); const lo = ev(a[1], sc), hi = ev(a[2], sc); const inf = (x) => isN(x) && Math.abs(x) >= 1e306; if (!inf(lo) && !inf(hi) && !sameD(dim(lo), dim(hi))) fail("the limits have different units");
        const d = inf(lo) ? (inf(hi) ? Z : dim(hi)) : dim(lo); let yd = null; const f = withVar(sc, a[0].n, (s) => ev(a[3], s)); const mid = inf(lo) ? (inf(hi) ? 0.5 : val(hi) - 1) : inf(hi) ? val(lo) + 1 : (val(lo) + val(hi)) / 2 + 1e-7 * (val(hi) - val(lo)); const y0 = f(mkQ(mid, d)); yd = dim(y0);
        const r = simpson((x) => { const y = f(mkQ(x, d)); return isS(y) ? val(y) : fail("the integral needs a number"); }, val(lo), val(hi)); return mkQ(r, yd.map((e, i) => e + d[i])); }
      case "deriv": { need(2); if (a[0].t !== "id") fail("the first place holds the variable"); const x0 = num(lookName(sc, a[0].n), "the variable"); const d = dim(x0), x = val(x0); const f = withVar(sc, a[0].n, (s) => ev(a[1], s));
        const g = (t) => { const y = f(mkQ(t, d)); return isS(y) ? y : fail("the derivative needs a number"); }; const yd = dim(g(x)); const h0 = Math.max(1e-3 * Math.abs(x), 1e-4);
        const D = (h) => (val(g(x + h)) - val(g(x - h))) / (2 * h); const r = (4 * D(h0 / 2) - D(h0)) / 3; return mkQ(r, yd.map((e, i) => e - d[i])); }
      case "root": { if (a.length !== 2 && a.length !== 4) fail("root takes the expression and the variable, or those and two limits"); if (a[1].t !== "id") fail("the second place holds the variable"); const vn = a[1].n;
        const f = withVar(sc, vn, (s) => ev(a[0], s)); let d = Z; const g = (t) => { const y = f(mkQ(t, d)); return isS(y) ? val(y) : fail("root needs a number"); };
        if (a.length === 4) { const lo = ev(a[2], sc), hi = ev(a[3], sc); d = dim(lo); let x1 = val(lo), x2 = val(hi), f1 = g(x1), f2 = g(x2); if (f1 * f2 > 0) fail("root: the expression must change sign between the two limits");
          for (let k = 0; k < 200; k++) { const xm = (x1 + x2) / 2, fm = g(xm); if (fm === 0 || Math.abs(x2 - x1) < 1e-14 * Math.max(1, Math.abs(xm))) return mkQ(xm, d); if (f1 * fm < 0) { x2 = xm; f2 = fm; } else { x1 = xm; f1 = fm; } } return mkQ((x1 + x2) / 2, d); }
        const g0 = num(lookName(sc, vn), "the guess value"); d = dim(g0); let x0 = val(g0), x1 = x0 === 0 ? 1e-3 : x0 * 1.001 , f0 = g(x0), f1 = g(x1);
        for (let k = 0; k < 200; k++) { if (Math.abs(f1) < 1e-12) return mkQ(x1, d); if (f1 === f0) break; const x2 = x1 - f1 * (x1 - x0) / (f1 - f0); x0 = x1; f0 = f1; x1 = x2; f1 = g(x1); if (Math.abs(x1 - x0) < 1e-13 * Math.max(1, Math.abs(x1))) return mkQ(x1, d); }
        fail("root: no solution found from this guess value"); }
      case "matrix": { need(3); const m = int(ev(a[0], sc), "the number of rows"), c = int(ev(a[1], sc), "the number of columns"), f = ev(a[2], sc); return Array.from({ length: m }, (_, i) => Array.from({ length: c }, (_, j) => applyFn(f, [i, j], sc))); }
      case "submatrix": { need(5); const A = asMat(ev(a[0], sc), "submatrix"); const [r1, r2, c1, c2] = a.slice(1).map((e) => int(ev(e, sc), "a limit") - o); if (r1 < 0 || c1 < 0 || r2 >= A.length || c2 >= A[0].length || r2 < r1 || c2 < c1) fail("submatrix: the limits are outside the matrix"); return A.slice(r1, r2 + 1).map((r) => r.slice(c1, c2 + 1)); }
      case "last": need(1); return asMat(ev(a[0], sc), "last").length - 1 + o;
      case "col": { need(2); const A = asMat(ev(a[0], sc), "col"), j = int(ev(a[1], sc), "the column") - o; if (j < 0 || j >= A[0].length) fail("there is no such column"); return A.map((r) => [r[j]]); }
      case "row": { need(2); const A = asMat(ev(a[0], sc), "row"), i = int(ev(a[1], sc), "the row") - o; if (i < 0 || i >= A.length) fail("there is no such row"); return [A[i].slice()]; }
    }
  }
  const f = ev(n.f, sc);
  if (!isF(f)) { if (isS(f) && n.args.length === 1) return binop("*", f, ev(n.args[0], sc)); fail((name || "this") + " is not a function"); }
  return applyFn(f, n.args.map((e) => ev(e, sc)), sc);
}
function assign(sc, lhs, v, where) {
  if (lhs.k === "name") { where.v.set(lhs.n, v); return; }
  if (lhs.k === "fn") fail("a function cannot be defined inside a program line");
  let A = look(sc, lhs.n); const k = idxList(sc, lhs); if (!isS(v)) fail("one place of an array holds one number");
  if (A === undefined || !isM(A)) A = [[0]]; else A = A.map((r) => r.slice());
  const r = k[0], c = k.length > 1 ? k[1] : 0; if (k.length > 2) fail("one or two subscripts");
  if (r > 5e6 || c > 5e6) fail("this array would be too large");
  while (A.length <= r) A.push(A[0].map(() => 0)); if (A[0].length <= c) A = A.map((row) => row.concat(Array(c + 1 - row.length).fill(0)));
  A[r][c] = v; where.v.set(lhs.n, A);
}
function runBlock(body, sc) {
  let last, ifHit = null;
  for (const st of body) {
    tick();
    switch (st.s) {
      case "asg": { const v = ev(st.rhs, sc); assign(sc, st.lhs, v, sc); last = v; ifHit = null; break; }
      case "ex": last = ev(st.e, sc); ifHit = null; break;
      case "ret": return new Ret(st.e ? ev(st.e, sc) : last);
      case "brk": return Brk; case "cont": return Cont;
      case "if": { const hit = truthy(ev(st.c, sc)); ifHit = (ifHit || false) || hit; if (hit) { const r = runBlock(st.body, sc); if (r instanceof Ret || r === Brk || r === Cont) return r; if (r !== undefined) last = r; } break; }
      case "else": { if (ifHit === null) fail("otherwise must follow an if line"); if (!ifHit) { const r = runBlock(st.body, sc); if (r instanceof Ret || r === Brk || r === Cont) return r; if (r !== undefined) last = r; } ifHit = null; break; }
      case "for": { const it = ev(st.it, sc); const list = isR(it) ? rangeList(it) : isM(it) ? flat([it]) : isS(it) ? [it] : fail("for needs a range or a vector"); ifHit = null;
        for (const x of list) { sc.v.set(st.v, x); const r = runBlock(st.body, sc); if (r instanceof Ret) return r; if (r === Brk) break; if (r !== undefined && r !== Cont) last = r; } break; }
      case "while": { ifHit = null; while (truthy(ev(st.c, sc))) { tick(); const r = runBlock(st.body, sc); if (r instanceof Ret) return r; if (r === Brk) break; if (r !== undefined && r !== Cont) last = r; } break; }
    }
  }
  return last;
}
/* names used freely in an expression (not bound by a function, a program or an operator) */
function freeNames(n, bound, out) {
  if (!n || typeof n !== "object") return out;
  switch (n.t) {
    case "id": if (!bound.has(n.n)) out.add(n.n); return out;
    case "call": { const nm = n.f.t === "id" ? n.f.n : null;
      if (nm && ["summation", "product", "integral"].includes(nm) && n.args.length === 4 && n.args[0].t === "id") { freeNames(n.args[1], bound, out); freeNames(n.args[2], bound, out); const b = new Set(bound); b.add(n.args[0].n); freeNames(n.args[3], b, out); return out; }
      if (nm === "sum" && n.args.length === 4 && n.args[0].t === "id") { freeNames(n.args[1], bound, out); freeNames(n.args[2], bound, out); const b = new Set(bound); b.add(n.args[0].n); freeNames(n.args[3], b, out); return out; }
      freeNames(n.f, bound, out); n.args.forEach((a) => freeNames(a, bound, out)); return out; }
    case "prog": return out;                      // a program handles its own loops
    case "mat": n.rows.forEach((r) => r.forEach((e) => freeNames(e, bound, out))); return out;
    case "idx": freeNames(n.a, bound, out); n.i.forEach((e) => freeNames(e, bound, out)); return out;
    case "range": freeNames(n.a, bound, out); freeNames(n.b, bound, out); freeNames(n.c, bound, out); return out;
    default: freeNames(n.a, bound, out); freeNames(n.b, bound, out); return out;
  }
}
function rangeVars(sc, nodes) { const s = new Set(); nodes.forEach((n) => freeNames(n, new Set(), s)); return [...s].filter((x) => isR(look(sc, x))); }
function eachCombo(sc, names, f) {
  const lists = names.map((x) => rangeList(look(sc, x))); const s = Scope(sc); let count = 0;
  const go = (k) => { if (k === names.length) { count++; f(s); return; } for (const x of lists[k]) { s.v.set(names[k], x); go(k + 1); } }; go(0); return count;
}
function newGlobals() { const g = Scope(null); Object.entries(CONST).forEach(([k, v]) => g.v.set(k, v)); Object.entries(UNITS).forEach(([k, v]) => { if (k !== "sec") g.v.set(k, v); }); return g; }

/* run one math region against the sheet's names; returns what the page shows */
function userNames(g) { const base = newGlobals().v, out = []; g.v.forEach((v, k) => { if (!base.has(k) || base.get(k) !== v) out.push(k); }); return out; }
function findModule(mods, name) { const want = name.trim().toLowerCase(); for (const k of Object.keys(mods || {})) if (k.trim().toLowerCase() === want) return { name: k, regions: mods[k] }; return null; }
function runInclude(ast, g, ctx) {
  const stack = ctx.stack || []; const mod = findModule(ctx.modules, ast.module);
  if (!mod) fail("the module \"" + ast.module + "\" is not among your worksheets");
  if (stack.some((s) => s.toLowerCase() === mod.name.toLowerCase()) || stack.length > 12) fail("the modules include each other in a circle");
  const given = new Map(); ast.ins.forEach((p) => { if (given.has(p.n)) fail("the input " + p.n + " is given twice"); given.set(p.n, ev(p.e, g)); });
  const regs = (mod.regions || []).slice().sort((a, b) => (a.y - b.y) || (a.x - b.x));
  const keep = steps; const sub = runSheet(regs, { modules: ctx.modules, given, stack: stack.concat([mod.name]) }); steps = keep;
  const bad = sub.results.findIndex((r) => r && r.error); if (bad >= 0) fail("in the module \"" + mod.name + "\", line " + (bad + 1) + ": " + sub.results[bad].error);
  const inputs = [], declared = []; sub.results.forEach((r) => { const a = r && r.ast; if (a && a.k === "def" && a.input) inputs.push(a.lhs.n); if (a && a.k === "output") a.names.forEach((n) => declared.push(n)); });
  given.forEach((v, n) => { if (!inputs.includes(n)) fail("the module \"" + mod.name + "\" has no input called " + n + (inputs.length ? " (its inputs: " + inputs.join(", ") + ")" : "")); });
  const take = ast.outs || (declared.length ? declared : userNames(sub.globals).filter((n) => !inputs.includes(n))).map((n) => ({ to: n, from: n }));
  const outs = take.map((o) => { if (!sub.globals.v.has(o.from) || (ast.outs && declared.length && !declared.includes(o.from))) fail("the module \"" + mod.name + "\" gives no value called " + o.from + (declared.length ? " (its outputs: " + declared.join(", ") + ")" : "")); const v = sub.globals.v.get(o.from); g.v.set(o.to, v); return { n: o.to, from: o.from, value: v }; });
  return { include: { module: mod.name, ins: ast.ins.map((p) => ({ n: p.n, value: given.get(p.n) })), outs, inputs, outputs: declared } };
}
function runRegion(ast, g, ctx) {
  ctx = ctx || {};
  if (ast.k === "empty") return {};
  if (ast.k === "include") return runInclude(ast, g, ctx);
  if (ast.k === "output") return { outputs: ast.names.map((n) => { const v = g.v.has(n) ? g.v.get(n) : undefined; if (v === undefined) fail("the output " + n + " is not defined above this place"); return { n, value: v }; }) };
  if (ast.k === "def" && ast.input && ctx.given && ctx.given.has(ast.lhs.n)) { g.v.set(ast.lhs.n, ctx.given.get(ast.lhs.n)); return { given: true }; }
  if (ast.k === "def") {
    const L = ast.lhs;
    if (L.k === "fn") { const snap = Scope(g.parent); snap.v = new Map(g.v); const f = { fn: 1, params: L.params, body: ast.rhs, scope: snap, name: L.n }; snap.v.set(L.n, f); g.v.set(L.n, f); return {}; }
    if (ast.rhs.t === "range") { if (L.k !== "name") fail("a range goes to a plain name"); g.v.set(L.n, ev(ast.rhs, g)); return {}; }
    const rv = rangeVars(g, L.k === "idx" ? [ast.rhs, ...L.i] : [ast.rhs]);
    if (!rv.length) { const v = ev(ast.rhs, g); assign(g, L, v, g); return {}; }
    if (L.k === "name") { const out = []; eachCombo(g, rv, (s) => out.push([num(ev(ast.rhs, s), "each value")])); g.v.set(L.n, out); return {}; }
    eachCombo(g, rv, (s) => assign(s, L, ev(ast.rhs, s), g)); return {};
  }
  const e = ast.e; const rv = rangeVars(g, [e]); let v;
  if (rv.length) { const out = []; eachCombo(g, rv, (s) => { const y = ev(e, s); out.push([isS(y) ? y : fail("a table of results holds single numbers")]); }); v = out; } else v = ev(e, g);
  if (ast.k === "expr") return { value: v, shown: false };
  let unit = null; if (ast.unit) { unit = ev(ast.unit, g); if (!isS(unit)) fail("after = comes a unit"); const chk = (x) => { if (!sameD(dim(x), dim(unit))) fail("the result cannot be shown in this unit: it is a different kind of quantity"); }; if (isM(v)) v.forEach((r) => r.forEach(chk)); else if (isS(v)) chk(v); else fail("only numbers have units"); }
  return { value: v, unit, shown: true };
}
/* the whole sheet: regions in reading order; ≡ definitions are read first, as Mathcad does */
function runSheet(regions, ctx) {
  ctx = ctx || {}; steps = 0; const g = newGlobals(); const res = regions.map(() => ({}));
  const parsed = regions.map((r, i) => { if (r.type !== "math") return null; try { return parseRegion(r.src); } catch (e) { res[i] = { error: e instanceof SheetError ? e.message : String(e) }; return null; } });
  const run = (i) => { try { steps = 0; res[i] = Object.assign({ ast: parsed[i] }, runRegion(parsed[i], g, ctx)); } catch (e) { res[i] = { ast: parsed[i], error: e instanceof SheetError ? e.message : e instanceof RangeError ? "this calculation goes too deep (a function that calls itself without end?)" : String(e) }; } };
  parsed.forEach((a, i) => { if (a && a.k === "def" && a.global) run(i); });
  regions.forEach((r, i) => {
    const a = parsed[i]; if (a && !(a.k === "def" && a.global)) run(i);
    if (r.type === "plot") res[i] = { traces: (r.traces || []).map((t) => { if (!t.y || !t.y.trim()) return { pts: [] }; try { steps = 0; return { pts: traceData(g, t.x, t.y) }; } catch (e) { return { pts: [], error: e instanceof SheetError ? e.message : String(e) }; } }) };
  });
  return { results: res, globals: g };
}
/* values for a plot trace: x and y expressions, with range variables or vectors */
function traceData(g, xs, ys) {
  const ya = parseAll(tokens(ys)); let xa = xs && xs.trim() ? parseAll(tokens(xs)) : null;
  const pts = []; const push = (x, y) => { if (isS(x) && isS(y) && Number.isFinite(val(x)) && Number.isFinite(val(y))) pts.push([val(x), val(y)]); };
  let rv = rangeVars(g, xa ? [xa, ya] : [ya]);
  if (!rv.length && xa && xa.t === "id" && look(g, xa.n) === undefined && !BUILT[xa.n]) { const s = Scope(g); for (let k = 0; k <= 400; k++) { const x = -10 + k * 0.05; s.v.set(xa.n, x); try { push(x, ev(ya, s)); } catch (e) { /* gap */ } } return pts; }
  if (rv.length) { eachCombo(g, rv, (s) => { try { push(xa ? ev(xa, s) : ev({ t: "id", n: rv[0] }, s), ev(ya, s)); } catch (e) { if (!(e instanceof SheetError)) throw e; } }); return pts; }
  const Y = ev(ya, g); const X = xa ? ev(xa, g) : null; const fy = flat([Y]); const fx = X === null ? fy.map((_, i) => i + origin(g)) : flat([X]);
  const nn = Math.min(fx.length, fy.length); for (let i = 0; i < nn; i++) push(fx[i], fy[i]); return pts;
}

/* ---------- numbers as text ---------- */
function fmtNum(x, o) {
  o = o || {}; const dec = o.dec === undefined ? 3 : o.dec, et = o.et === undefined ? 3 : o.et;
  if (!Number.isFinite(x)) return { m: Number.isNaN(x) ? "NaN" : x > 0 ? "∞" : "-∞" };
  if (x === 0 || Math.abs(x) < 1e-15) return { m: "0" };
  const ex = Math.floor(Math.log10(Math.abs(x)) + 1e-12);
  const trim = (s) => (s.includes(".") ? s.replace(/0+$/, "").replace(/\.$/, "") : s);
  if (ex >= et || ex <= -et) { let m = x / Math.pow(10, ex); let ms = trim(m.toFixed(dec)); let e2 = ex; if (Math.abs(parseFloat(ms)) >= 10) { ms = trim((m / 10).toFixed(dec)); e2++; } if (e2 < et && e2 > -et) return { m: trim(x.toFixed(dec)) }; return { m: ms, e: e2 }; }
  const s = trim(x.toFixed(dec)); if (Math.abs(parseFloat(s)) >= Math.pow(10, et)) return { m: trim((parseFloat(s) / Math.pow(10, et)).toFixed(dec)), e: et };
  return { m: s === "-0" ? "0" : s };
}
const NAMED = [["N", F], ["Pa", P], ["J", E], ["W", W]];
function unitOf(d) {       // [[name, power], ...]
  for (const [nm, dd] of NAMED) if (sameD(d, dd)) return [[nm, 1]];
  const names = ["m", "kg", "s", "A", "K", "mol", "cd"], order = [1, 0, 2, 3, 4, 5, 6]; return order.filter((i) => Math.abs(d[i]) > 1e-12).map((i) => [names[i], d[i]]);
}
/* a result as one line of plain text, for programs and assistants that read the sheet without the picture.
   res = one entry of runSheet().results, src = the region's source, dec = decimals */
function numText(x, dec) { const f = fmtNum(x, { dec }); return f.e === undefined ? f.m : f.m + "e" + f.e; }
function unitText(d) { return unitOf(d).map(([n, p]) => (p === 1 ? n : n + "^" + (Number.isInteger(p) ? p : +p.toFixed(3)))).join("*"); }
function valueText(v, dec, unit, unitSrc) {
  if (typeof v === "string") return JSON.stringify(v);
  if (isM(v)) return "[" + v.map((r) => r.map((x) => valueText(x, dec, unit, null)).join(", ")).join("; ") + "]" + (unit && unitSrc ? " " + unitSrc : "");
  if (isR(v)) return rangeList(v).map((x) => valueText(x, dec)).join(", ");
  if (isF(v)) return "function";
  if (!isS(v)) return String(v);
  if (unit && isS(unit) && sameD(dim(v), dim(unit))) return numText(val(v) / val(unit), dec) + (unitSrc ? " " + unitSrc : "");
  const u = unitText(dim(v)); return numText(val(v), dec) + (u ? " " + u : "");
}
function resultText(res, src, dec) {
  if (!res) return ""; if (res.error) return "ERROR: " + res.error;
  dec = dec === undefined ? 3 : dec; let unitSrc = null;
  if (res.include) return res.include.outs.map((o) => o.n + " = " + valueText(o.value, dec)).join(", ");
  if (res.outputs) return res.outputs.map((o) => o.n + " = " + valueText(o.value, dec)).join(", ");
  if (!res.shown) return "";
  if (res.unit) { const first = String(src || "").split("\n")[0]; const k = first.lastIndexOf("="); unitSrc = k >= 0 ? first.slice(k + 1).trim() : null; }
  if (res.table) return res.table.map((row) => row.map((x) => valueText(x, dec, res.unit, null)).join("\t")).join(" | ") + (unitSrc ? " " + unitSrc : "");
  return valueText(res.value, dec, res.unit, unitSrc);
}
/* a whole sheet in, plain results out: [{n, type, src, result}] in reading order */
function calcSheet(doc) {
  const regs = (doc.regions || []).slice().sort((a, b) => a.y - b.y || a.x - b.x); const dec = doc.settings && doc.settings.decimals !== undefined ? doc.settings.decimals : doc.dec === undefined ? 3 : doc.dec;
  const out = runSheet(regs, { modules: doc.modules || {} }).results;
  return regs.map((r, i) => { const o = { n: i + 1, type: r.type, x: r.x, y: r.y }; if (r.type === "plot") { o.traces = (r.traces || []).map((t, k) => ({ x: t.x, y: t.y, points: ((out[i].traces || [])[k] || { pts: [] }).pts.length, error: ((out[i].traces || [])[k] || {}).error })); } else { o.src = r.src; if (r.type === "math") o.result = resultText(out[i], r.src, dec); } return o; });
}
Object.assign(X, { resultText, valueText, calcSheet, userNames, freeNames });
Object.assign(X, { parseRegion, runSheet, runRegion, newGlobals, traceData, fmtNum, unitOf, tokens, parseAll, GREEK, SheetError, isQ, isM, isR, isF, isS, val, dim, rangeList, UNITS, BUILT, look });
})(typeof module !== "undefined" && module.exports ? module.exports : (window.SheetEngine = {}));
