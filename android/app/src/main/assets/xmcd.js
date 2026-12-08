/* Importer: reads a Mathcad 12-15 worksheet file (.xmcd, which is XML) and gives back our sheet model, with every math region
   written as source text in the syntax of engine.js. Our own code: written from the public description of the file format and
   from memory of how such files look; nothing of the original program is used. Works in the browser (window.SheetXmcd) and in node.

     importXmcd(xmlText) -> { regions: [{ type: "math"|"text"|"plot"|"note", x, y, src, id, w, h, ... }], warnings: [strings] }
     parseXml(xmlText)   -> the small XML tree used inside ({ name, attrs, kids: [nodes and strings] })

   ---------------------------------------------------------------------------------------------------------------------------
   Not yet checked against a real file
   ---------------------------------------------------------------------------------------------------------------------------
   No file written by Mathcad 15 was at hand when this was written. Each point below is a guess; where there were several
   plausible forms the code accepts all of them. Check each against a real worksheet and then strike it off.
    1. Region frame: attributes region-id, left, top, width, height on <region>, and that left/top are in points (1/72 inch).
       Regions are taken in the order of the file; the align-x / align-y attributes are not used and regions are NOT re-sorted
       by position. If a real file is not written in calculation order (top to bottom, left to right) this must be added.
    2. Where the regions sit: worksheet > regions > region. If that path is missing, the first <regions> anywhere is used.
    3. What stands inside <math>: the first element that is not resultFormat / rendering is taken as the content. A wrapper
       <ml:provenance> is unwrapped by taking its LAST element child (the guess is that the references come first).
    4. <ml:eval>: expression first, then optional <ml:unitOverride> and <ml:result> (found by name, in any order).
       "x := 5 =" (a definition that also shows its value) is accepted in both forms: <eval><define>..</define></eval> and
       <define><id/><eval>..</eval></define>. It becomes two regions: the definition and "x =" to the right of it.
    5. <ml:id>: the literal subscript is read from the attribute subscript="..". If there is no attribute and the text holds
       one dot, the dot is kept as the subscript. Other attributes (labels, font ...) are ignored.
    6. <ml:real>: assumed plain decimal text such as 12, 0.5, 1.5e3. Anything else makes the region a note.
    7. <ml:apply>: first child is the operator (an empty element) or the function; the operands follow. Function arguments and
       matrix subscripts are accepted both as separate operands and wrapped in one <ml:sequence>.
    8. Operator names taken from memory: plus minus mult div pow neg sqrt nthRoot absval equal lessThan greaterThan lessOrEqual
       greaterOrEqual notEqual and or not indexer transpose factorial determinant matcol vectorize crossProduct vectorSum.
       Also accepted as guesses: scale / dotProduct (read as *), matrow, unary minus written as <minus/> with one operand.
    9. <ml:nthRoot/>: operand order guessed as (n, x) = index first, then the value under the root. If the first operand is
       not a plain number and the second is, they are swapped.
   10. <ml:matrix rows= cols=>: the elements are stored column by column (as the task description says).
   11. <ml:range>: either (start, end), or (<sequence>start, next</sequence>, end), or three children (start, next, end).
   12. Function definition target: <ml:function><ml:id>f</ml:id><ml:boundVars>..</ml:boundVars></ml:function>; also accepted
       without boundVars (the ids after the first are the parameters) and as <apply><id>f</id> ..ids.. </apply>.
   13. Big operators: <apply><summation/> <lambda><boundVars><id/></boundVars> body</lambda> <bounds>lo hi</bounds></apply>;
       also accepted: the two limits as plain operands after the lambda, and <ml:summation> etc. as the wrapping element itself.
       <ml:derivative> with a <degree> other than 1, an integral without limits, and a sum over a range variable without
       limits are not imported.
   14. Programs: <ml:program> holds the lines. <localDefine> = (target, value). <ifThen> = (condition, body): if only the SECOND
       child looks like a comparison, the two are swapped. <otherwise> = (body). <for> = (id, range or vector, body).
       <while> = (condition, body). <return> = (value). <break/> <continue/>. A body of several lines is a nested <program>.
   15. Text: <text> holds <p> paragraphs; inline formatting elements (b, i, u, f, c, sub, sup, inlineAttr ...) are dropped and
       their text kept; <br/> is a line break, <tab/> a tab, <sp count="n"/> n spaces; a <region> with <math> inside a paragraph
       is written as its source text in the flow. How Mathcad really stores runs of spaces is not known.
   16. Plots are the least certain part. Assumed: <plot><xyPlot> .. </xyPlot></plot>, the x expressions somewhere below an
       element whose name starts with x (xAxis, x ...), the y expressions below one whose name starts with y (yAxis, y2Axis ...),
       several expressions on one axis either side by side or in one <ml:sequence>; expressions below elements named like
       min/max/limit/bound/marker/title/label are skipped (axis limits). Trace kinds from <trace type="..">, also read from the
       attributes trace-type / style / kind. If nothing is marked x or y and exactly two expressions are found, they are x, y.
       Polar, contour, surface and other plots are not imported.
   17. ORIGIN from the file settings: <builtInVariables array-origin="n"/> anywhere in the file. If n is not 0, one math region
       "ORIGIN := n" is put in front (marked generated: true). TOL and the other built-in variables are not read.
   18. A compressed worksheet (.xmcdz) is not XML text and is refused with a warning.
   Known limits of the engine that touch the import (not schema guesses): a name spelled in / and / or / not is read by the
   engine as an operator (so the unit "in" does not work); a text in quotes cannot hold a quote mark; a range may stand only
   after := , after <- and in a for line. */
(function (X) {
"use strict";

/* ---------- a small XML reader (one pass over the text) ---------- */
const NAMED_ENT = { lt: "<", gt: ">", amp: "&", quot: '"', apos: "'", nbsp: " " };
function decode(s) {
  if (s.indexOf("&") < 0) return s;
  return s.replace(/&(#x[0-9a-fA-F]+|#[0-9]+|[A-Za-z][A-Za-z0-9]*);/g, (all, e) => {
    if (e[0] === "#") { const c = e[1] === "x" || e[1] === "X" ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10); try { return String.fromCodePoint(c); } catch (err) { return all; } }
    return Object.prototype.hasOwnProperty.call(NAMED_ENT, e) ? NAMED_ENT[e] : all;
  });
}
const ATTR = /([^\s=\/<>]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g;
function parseXml(text) {
  const root = { name: "#document", attrs: {}, kids: [] }; const stack = [root]; let cur = root;
  const n = text.length; let i = 0;
  while (i < n) {
    const lt = text.indexOf("<", i);
    if (lt < 0) { cur.kids.push(decode(text.slice(i))); break; }
    if (lt > i) cur.kids.push(decode(text.slice(i, lt)));
    const c1 = text.charCodeAt(lt + 1);
    if (c1 === 33) {                                              // <!
      if (text.startsWith("<!--", lt)) { const e = text.indexOf("-->", lt + 4); i = e < 0 ? n : e + 3; continue; }
      if (text.startsWith("<![CDATA[", lt)) { const e = text.indexOf("]]>", lt + 9); cur.kids.push(text.slice(lt + 9, e < 0 ? n : e)); i = e < 0 ? n : e + 3; continue; }
      let j = lt + 2, depth = 0;                                  // <!DOCTYPE ... [ ... ]>
      for (; j < n; j++) { const c = text.charCodeAt(j); if (c === 91) depth++; else if (c === 93) depth--; else if (c === 62 && depth <= 0) break; }
      i = j + 1; continue;
    }
    if (c1 === 63) { const e = text.indexOf("?>", lt + 2); i = e < 0 ? n : e + 2; continue; }      // <? ... ?>
    if (c1 === 47) {                                              // </name>
      const e = text.indexOf(">", lt + 2); if (e < 0) break;
      const name = text.slice(lt + 2, e).trim();
      let k = stack.length - 1; while (k > 0 && stack[k].name !== name) k--;
      if (k > 0) { stack.length = k; cur = stack[k - 1]; }       // an end tag that matches nothing is skipped
      i = e + 1; continue;
    }
    let j = lt + 1, q = 0;                                        // start tag: find its > outside quotes
    for (; j < n; j++) { const c = text.charCodeAt(j); if (q) { if (c === q) q = 0; } else if (c === 34 || c === 39) q = c; else if (c === 62) break; }
    if (j >= n) { cur.kids.push(text.slice(lt)); break; }
    let body = text.slice(lt + 1, j); let selfClose = false;
    if (body.charCodeAt(body.length - 1) === 47) { selfClose = true; body = body.slice(0, -1); }
    const m = /^[^\s\/>]+/.exec(body);
    if (!m) { cur.kids.push("<"); i = lt + 1; continue; }        // a stray < in the text
    const node = { name: m[0], attrs: {}, kids: [] };
    if (body.length > m[0].length) { ATTR.lastIndex = m[0].length; let a; while ((a = ATTR.exec(body))) node.attrs[a[1]] = decode(a[2] !== undefined ? a[2] : a[3]); }
    cur.kids.push(node);
    if (!selfClose) { stack.push(node); cur = node; }
    i = j + 1;
  }
  return root;
}
const local = (name) => { const k = name.indexOf(":"); return k < 0 ? name : name.slice(k + 1); };
const isEl = (k) => typeof k !== "string";
const els = (node) => node.kids.filter(isEl);
const child = (node, nm) => node.kids.find((k) => isEl(k) && local(k.name) === nm);
function textOf(node) { let s = ""; const go = (x) => { for (const k of x.kids) { if (isEl(k)) go(k); else s += k; } }; go(node); return s; }
function findAll(node, pred, out) { out = out || []; for (const k of node.kids) if (isEl(k)) { if (pred(k)) out.push(k); findAll(k, pred, out); } return out; }
function findFirst(node, pred) { for (const k of node.kids) if (isEl(k)) { if (pred(k)) return k; const r = findFirst(k, pred); if (r) return r; } return null; }

/* ---------- math: XML tree -> engine source text ---------- */
function Skip(msg) { this.msg = msg; }                          // thrown when a region cannot be written in the engine's syntax
const skip = (m) => { throw new Skip(m); };
/* element children of a math node; a provenance wrapper is replaced by the expression it carries */
function unwrap(k) { while (local(k.name) === "provenance") { const e = els(k); if (!e.length) skip("an empty " + k.name); k = e[e.length - 1]; } return k; }
const mkids = (node) => els(node).map(unwrap);

const ID_START = /[A-Za-z_Ͱ-ϿÀ-ɏ%∞°]/, ID_PART = /[A-Za-z0-9_'Ͱ-ϿÀ-ɏ%∞°]/;
function cleanPart(raw, first) {
  let out = ""; for (const ch of raw.replace(/[′’`]/g, "'")) out += ID_PART.test(ch) ? ch : "_";
  if (first && out && !ID_START.test(out[0])) out = "_" + out;
  return out;
}
function idName(node, ctx) {
  let base = textOf(node).trim(), sub = node.attrs.subscript;
  if (!base) skip("a name without letters");
  if ((sub === undefined || sub === "") && /^[^.]+\.[^.]+$/.test(base)) { const k = base.indexOf("."); sub = base.slice(k + 1); base = base.slice(0, k); }
  let out = cleanPart(base, true); if (sub !== undefined && sub !== "") out += "." + cleanPart(String(sub).trim(), false);
  const shown = base + (sub ? "." + sub : "");
  if (out !== shown) ctx.warn("the name " + shown + " holds characters the worksheet cannot read: it was written as " + out);
  if (out === "in" || out === "and" || out === "or" || out === "not") ctx.warn("the name " + out + " is read as an operator by the worksheet: this region will need a different name");
  if (out === "Given" || out === "Find" || out === "Minerr" || out === "Odesolve") ctx.warn("solve blocks (Given ... " + (out === "Given" ? "Find" : out) + ") are not built: this part will not calculate");
  return out;
}

/* precedence, as the engine's parser reads: 1 or, 2 and, 3 not, 4 comparison, 5 + -, 6 * /, 7 unary minus, 8 power, 9 postfix, 10 primary */
const BIN = { plus: ["+", 5, " + "], minus: ["-", 5, " - "], mult: ["*", 6, "*"], scale: ["*", 6, "*"], dotProduct: ["*", 6, "*"], div: ["/", 6, "/"],
  equal: ["==", 4, " == "], lessThan: ["<", 4, " < "], greaterThan: [">", 4, " > "], lessOrEqual: ["≤", 4, " ≤ "], greaterOrEqual: ["≥", 4, " ≥ "], notEqual: ["≠", 4, " ≠ "],
  and: ["∧", 2, " ∧ "], or: ["∨", 1, " ∨ "] };
const OTHER_OPS = new Set(["pow", "neg", "sqrt", "nthRoot", "absval", "not", "indexer", "transpose", "factorial", "determinant", "matcol", "matrow", "vectorize", "crossProduct", "vectorSum",
  "summation", "product", "integral", "derivative"]);
const BIGOP = { summation: "summation", product: "product", integral: "integral", derivative: "deriv" };
const NOT_BUILT = { imag: "complex numbers are not built yet", symEval: "symbolic evaluation is not imported", symResult: "symbolic evaluation is not imported", lambda: "a function without a name is not built",
  indefiniteIntegral: "an integral without limits is symbolic: not imported", rangeSum: "a sum over a range variable without limits is not built", rangeProduct: "a product over a range variable without limits is not built",
  limit: "limits are symbolic: not imported", tryCatch: "on error lines are not built", complexConjugate: "complex numbers are not built yet", xor: "xor is not built", Find: "solve blocks are not built" };
const paren = (e, min) => (e.p < min ? "(" + e.s + ")" : e.s);
const isOperator = (k) => { const l = local(k.name); return !els(k).length && !textOf(k).trim() && (BIN[l] !== undefined || OTHER_OPS.has(l) || (NOT_BUILT[l] !== undefined && l !== "imag")); };
const flatSeq = (list) => (list.length === 1 && local(list[0].name) === "sequence" ? mkids(list[0]) : list);
const flatSeqAll = (list) => [].concat(...list.map((k) => (local(k.name) === "sequence" ? mkids(k) : [k])));

function realSrc(node) {
  const t = textOf(node).trim().replace(/−/g, "-");
  if (!/^-?(\d+\.?\d*|\.\d+)([eE][-+]?\d+)?$/.test(t)) skip("the number " + (t || "(empty)") + " is written in a form I do not know");
  return t[0] === "-" ? { s: t, p: 7 } : { s: t, p: 10 };
}
function rangeSrc(node, ctx) {
  let k = mkids(node), a, b = null, c;
  if (k.length === 2 && local(k[0].name) === "sequence") { const s = mkids(k[0]); if (s.length !== 2) skip("a range with an odd start"); a = s[0]; b = s[1]; c = k[1]; }
  else if (k.length === 3) { a = k[0]; b = k[1]; c = k[2]; }
  else if (k.length === 2) { a = k[0]; c = k[1]; }
  else skip("a range needs a start and an end");
  return expr(a, ctx).s + (b ? "," + expr(b, ctx).s : "") + ".." + expr(c, ctx).s;
}
const valueSrc = (node, ctx) => (local(node.name) === "range" ? rangeSrc(node, ctx) : expr(node, ctx).s);   // the places where the engine reads a range
function bigOp(kind, operands, ctx) {
  const lam = operands.find((k) => local(k.name) === "lambda"); if (!lam) skip("the " + kind + " has no body I can find");
  const lk = mkids(lam), bv = lk.find((k) => local(k.name) === "boundVars"), body = lk.filter((k) => local(k.name) !== "boundVars");
  const vars = bv ? mkids(bv) : []; if (vars.length !== 1 || local(vars[0].name) !== "id" || body.length !== 1) skip("the " + kind + " must have one variable and one body");
  const v = idName(vars[0], ctx), b = expr(body[0], ctx).s;
  const bn = operands.find((k) => local(k.name) === "bounds");
  const lim = bn ? mkids(bn) : operands.filter((k) => !["lambda", "degree", "bounds"].includes(local(k.name)));
  if (kind === "derivative") {
    const dg = operands.find((k) => local(k.name) === "degree"); const dk = dg ? mkids(dg) : lim;
    if (dk.length && !(dk.length === 1 && local(dk[0].name) === "real" && parseFloat(textOf(dk[0])) === 1)) skip("only the first derivative is built");
    return { s: "deriv(" + v + "," + b + ")", p: 9 };
  }
  if (lim.length !== 2) skip(kind === "integral" ? NOT_BUILT.indefiniteIntegral : "the " + kind + " needs a lower and an upper limit");
  return { s: BIGOP[kind] + "(" + v + "," + expr(lim[0], ctx).s + "," + expr(lim[1], ctx).s + "," + b + ")", p: 9 };
}
function callSrc(f, args, ctx) {
  const l = local(f.name); const fe = expr(f, ctx);
  if (!(l === "id" || (l === "apply" && fe.p === 9))) ctx.warn("a function that is itself a formula is called here: the worksheet may not read this");
  return { s: paren(fe, 9) + "(" + args.map((a) => expr(a, ctx).s).join(",") + ")", p: 9 };
}
function applySrc(node, ctx) {
  const k = mkids(node); if (!k.length) skip("an empty " + node.name);
  const head = k[0], rest = k.slice(1), op = local(head.name);
  if (!isOperator(head)) {
    if (!els(head).length && !textOf(head).trim() && op !== "id") skip("unknown operator " + head.name);
    return callSrc(head, flatSeq(rest), ctx);
  }
  if (NOT_BUILT[op]) skip(NOT_BUILT[op]);
  const one = () => (rest.length === 1 ? expr(rest[0], ctx) : skip(head.name + " takes one value, the file has " + rest.length));
  const two = () => { const a = flatSeq(rest); return a.length === 2 ? a : skip(head.name + " takes two values, the file has " + a.length); };
  if (BIN[op]) {
    const [, p, txt] = BIN[op];
    if (rest.length === 1 && op === "minus") return { s: "-" + paren(expr(rest[0], ctx), 7), p: 7 };
    if (rest.length === 1 && op === "plus") return expr(rest[0], ctx);
    if (rest.length < 2) skip(head.name + " needs two values");
    const rightMin = p === 4 ? 5 : p + 1, leftMin = p === 4 ? 5 : p;       // a comparison inside a comparison gets brackets
    let acc = expr(rest[0], ctx);
    for (let i = 1; i < rest.length; i++) acc = { s: paren(acc, leftMin) + txt + paren(expr(rest[i], ctx), rightMin), p };
    return acc;
  }
  switch (op) {
    case "neg": return { s: "-" + paren(one(), 7), p: 7 };
    case "not": return { s: "¬" + paren(one(), 3), p: 3 };
    case "pow": { const [a, b] = two(); return { s: paren(expr(a, ctx), 9) + "^" + paren(expr(b, ctx), 7), p: 8 }; }
    case "sqrt": return { s: "sqrt(" + one().s + ")", p: 9 };
    case "nthRoot": { let [n, x] = two(); if (local(n.name) !== "real" && local(x.name) === "real") { const t = n; n = x; x = t; }
      return { s: paren(expr(x, ctx), 9) + "^(1/" + paren(expr(n, ctx), 7) + ")", p: 8 }; }
    case "absval": case "determinant": return { s: "|" + paren(one(), 5) + "|", p: 10 };
    case "factorial": return { s: paren(one(), 9) + "!", p: 9 };
    case "transpose": return { s: "transpose(" + one().s + ")", p: 9 };
    case "vectorSum": return { s: "sum(" + one().s + ")", p: 9 };
    case "vectorize": ctx.warn("the vectorize arrow is dropped: the worksheet's functions already work element by element, but a product of two arrays under the arrow will differ"); return one();
    case "crossProduct": { const [a, b] = two(); return { s: "cross(" + expr(a, ctx).s + "," + expr(b, ctx).s + ")", p: 9 }; }
    case "matcol": case "matrow": { const [a, b] = two(); return { s: (op === "matcol" ? "col(" : "row(") + expr(a, ctx).s + "," + expr(b, ctx).s + ")", p: 9 }; }
    case "indexer": { const a = flatSeqAll(rest); if (a.length < 2 || a.length > 3) skip("a subscript needs one or two places");
      return { s: paren(expr(a[0], ctx), 9) + "[" + a.slice(1).map((e) => expr(e, ctx).s).join(",") + "]", p: 9 }; }
    case "summation": case "product": case "integral": case "derivative": return bigOp(op, rest, ctx);
  }
  return skip("unknown operator " + head.name);
}
function expr(node, ctx) {
  node = unwrap(node); const l = local(node.name);
  switch (l) {
    case "id": return { s: idName(node, ctx), p: 10 };
    case "real": return realSrc(node);
    case "str": { let t = textOf(node); if (t.indexOf('"') >= 0) { ctx.warn("a quote mark inside a text was changed to '"); t = t.replace(/"/g, "'"); } return { s: '"' + t.replace(/[\r\n]+/g, " ") + '"', p: 10 }; }
    case "parens": { const k = mkids(node); if (k.length !== 1) skip("brackets around nothing"); return { s: "(" + expr(k[0], ctx).s + ")", p: 10 }; }
    case "matrix": {
      const k = mkids(node), rows = parseInt(node.attrs.rows, 10), cols = parseInt(node.attrs.cols, 10);
      if (!(rows > 0) || !(cols > 0) || k.length !== rows * cols) skip("a matrix whose size does not fit its entries (" + node.attrs.rows + " by " + node.attrs.cols + ", " + k.length + " entries)");
      const out = []; for (let r = 0; r < rows; r++) { const row = []; for (let c = 0; c < cols; c++) row.push(expr(k[c * rows + r], ctx).s); out.push(row.join(",")); }
      return { s: "[" + out.join(";") + "]", p: 10 };
    }
    case "apply": return applySrc(node, ctx);
    case "function": { const k = mkids(node); if (!k.length) skip("an empty " + node.name); const bv = k.find((e) => local(e.name) === "boundVars"); return callSrc(k[0], bv ? mkids(bv) : flatSeq(k.slice(1)), ctx); }
    case "range": ctx.warn("a range stands inside a formula: the worksheet reads a range only after := and in a for line"); return { s: rangeSrc(node, ctx), p: 0 };
    case "eval": { const k = mkids(node).filter((e) => !EVAL_EXTRA.has(local(e.name))); if (k.length !== 1) skip("an evaluation without a formula"); return expr(k[0], ctx); }
    case "summation": case "product": case "integral": case "derivative": return bigOp(l, mkids(node), ctx);
    case "program": return skip("a program stands inside a formula: the worksheet reads a program only right after :=");
    case "placeholder": return skip("an empty placeholder (the formula was not finished)");
    case "sequence": return skip("a list of values where one value belongs");
  }
  if (NOT_BUILT[l]) skip(NOT_BUILT[l]);
  return skip("unknown element " + node.name);
}

/* programs: lines indented two spaces per level */
const pad = (n) => "  ".repeat(n);
const CMP = new Set(["equal", "lessThan", "greaterThan", "lessOrEqual", "greaterOrEqual", "notEqual", "and", "or", "not"]);
const looksCond = (n) => { n = unwrap(n); if (local(n.name) === "parens") { const k = mkids(n); return k.length === 1 && looksCond(k[0]); } if (local(n.name) !== "apply") return false; const k = mkids(n); return k.length > 0 && CMP.has(local(k[0].name)) && !els(k[0]).length; };
function bodyLines(node, lv, ctx) { const out = stmt(node, lv, ctx); if (!out.length) skip("a program line without content"); return out; }
function stmt(node, lv, ctx) {
  node = unwrap(node); const l = local(node.name), k = mkids(node);
  switch (l) {
    case "program": return [].concat(...k.map((s) => stmt(s, lv, ctx)));
    case "localDefine": { if (k.length !== 2) skip("a program line with <- needs a name and a value"); const tl = local(k[0].name);
      if (tl !== "id" && !(tl === "apply" && k[0].kids.length && local(mkids(k[0])[0].name) === "indexer")) skip("the left side of <- must be a name or a name with a subscript");
      if (local(k[1].name) === "program") skip("a program inside a program line is not built");
      return [pad(lv) + expr(k[0], ctx).s + " <- " + valueSrc(k[1], ctx)]; }
    case "ifThen": { if (k.length !== 2) skip("an if line needs a condition and a body"); let c = k[0], b = k[1]; if (!looksCond(c) && looksCond(b)) { c = k[1]; b = k[0]; }
      return [pad(lv) + "if " + expr(c, ctx).s].concat(bodyLines(b, lv + 1, ctx)); }
    case "otherwise": { if (k.length !== 1) skip("an otherwise line needs a body"); return [pad(lv) + "otherwise"].concat(bodyLines(k[0], lv + 1, ctx)); }
    case "for": { if (k.length !== 3 || local(k[0].name) !== "id") skip("a for line needs a name, a range and a body");
      return [pad(lv) + "for " + idName(k[0], ctx) + " in " + valueSrc(k[1], ctx)].concat(bodyLines(k[2], lv + 1, ctx)); }
    case "while": { if (k.length !== 2) skip("a while line needs a condition and a body"); return [pad(lv) + "while " + expr(k[0], ctx).s].concat(bodyLines(k[1], lv + 1, ctx)); }
    case "return": { if (k.length > 1) skip("return takes one value"); return [pad(lv) + (k.length ? "return " + expr(k[0], ctx).s : "return")]; }
    case "break": return [pad(lv) + "break"];
    case "continue": return [pad(lv) + "continue"];
  }
  return [pad(lv) + expr(node, ctx).s];
}

/* one math region -> one or two source texts (two when a definition also shows its value) */
const EVAL_EXTRA = new Set(["unitOverride", "result", "unitedValue", "resultFormat", "symResult"]);
function targetSrc(t, ctx) {
  const l = local(t.name);
  if (l === "id" || l === "function") return expr(t, ctx).s;
  if (l === "apply") { const h = mkids(t)[0]; if (h && (local(h.name) === "indexer" || local(h.name) === "id")) return expr(t, ctx).s; }
  return skip("the left side of := must be a name, a name with a subscript, or a function like f(x)");
}
function defineSrc(node, ctx) {
  const k = mkids(node); if (k.length !== 2) skip("a definition needs a left and a right side");
  const sign = local(node.name) === "globalDefine" ? " ≡" : " :="; const lhs = targetSrc(k[0], ctx); let v = k[1], shown = null;
  if (local(v.name) === "eval") { const p = evalParts(v, ctx); v = p.e; shown = lhs + " =" + p.unit; }
  const def = local(v.name) === "program" ? lhs + sign + "\n" + bodyLines(v, 1, ctx).join("\n") : lhs + sign + " " + valueSrc(v, ctx);
  return { def, lhs, shown };
}
function evalParts(node, ctx) {
  const k = mkids(node), e = k.filter((x) => !EVAL_EXTRA.has(local(x.name))); if (e.length !== 1) skip("an evaluation without a formula");
  const uo = k.find((x) => local(x.name) === "unitOverride"); const uk = uo ? mkids(uo).filter((x) => local(x.name) !== "placeholder") : [];
  if (uk.length > 1) skip("the unit after = is not one formula");
  return { e: e[0], unit: uk.length ? " " + expr(uk[0], ctx).s : "" };
}
function mathSrc(node, ctx) {
  node = unwrap(node); const l = local(node.name);
  if (l === "define" || l === "globalDefine") { const d = defineSrc(node, ctx); return d.shown ? [d.def, d.shown] : [d.def]; }
  if (l === "eval") {
    const p = evalParts(node, ctx); const il = local(p.e.name);
    if (il === "define" || il === "globalDefine") { const d = defineSrc(p.e, ctx); return [d.def, d.lhs + " =" + p.unit]; }
    return [expr(p.e, ctx).s + " =" + p.unit];
  }
  if (l === "program") skip("a program without a name in front of it");
  return [expr(node, ctx).s];
}
const MATH_SKIP = new Set(["resultFormat", "rendering"]);
function mathContent(mathEl) { const k = els(mathEl).filter((e) => !MATH_SKIP.has(local(e.name))); return k.length ? k[0] : skip("an empty math region"); }

/* ---------- text ---------- */
function textSrc(textEl, ctx) {
  const paras = []; let cur = "";
  const flush = () => { paras.push(cur.replace(/[ \t]+$/g, "")); cur = ""; };
  const go = (node) => {
    for (const k of node.kids) {
      if (!isEl(k)) { if (/^\s*$/.test(k) && /\n/.test(k)) continue; cur += k.replace(/\s*[\r\n]+\s*/g, " "); continue; }
      const l = local(k.name);
      if (l === "p") { if (cur.trim()) flush(); else cur = ""; go(k); flush(); }
      else if (l === "br") cur += "\n";
      else if (l === "tab") cur += "\t";
      else if (l === "sp") cur += " ".repeat(Math.max(1, Math.min(200, parseInt(k.attrs.count, 10) || 1)));
      else if (l === "region" || l === "math") {
        const m = l === "math" ? k : child(k, "math");
        if (!m) { cur += "[not imported]"; ctx.warn("something inside a text that is not math was left out"); continue; }
        try { cur += mathSrc(mathContent(m), ctx).join("   "); } catch (e) { if (!(e instanceof Skip)) throw e; cur += "[math not imported]"; ctx.warn("math inside a text was left out: " + e.msg); }
      }
      else if (l === "rendering" || l === "binaryContent") continue;
      else go(k);
    }
  };
  go(textEl); if (cur.trim()) flush();
  while (paras.length && !paras[paras.length - 1]) paras.pop();
  return paras.join("\n").replace(/^\n+/, "");
}

/* ---------- plots ---------- */
const MATH_NAMES = new Set(["id", "apply", "real", "define", "globalDefine", "eval", "matrix", "range", "sequence", "parens", "function", "program", "str", "placeholder", "provenance"]);
const isMathEl = (k) => k.name.slice(0, 3) === "ml:" || MATH_NAMES.has(local(k.name));
const TRACE_KIND = { lines: "lines", line: "lines", draw: "lines", points: "points", point: "points", symbols: "points", bar: "bars", bars: "bars", solidbar: "bars", "solid-bar": "bars", stem: "bars", step: "step", steps: "step", error: "lines" };
function plotTraces(xy, ctx) {
  const found = [];
  const go = (node, cls) => {
    for (const k of node.kids) {
      if (!isEl(k)) continue;
      if (isMathEl(k)) { found.push({ node: k, cls }); continue; }
      const l = local(k.name).toLowerCase();
      if (/min|max|limit|bound|marker|title|label|low|high|start|end/.test(l)) continue;
      go(k, /^(x(?!y)|abscissa)/.test(l) ? "x" : /^(y|ordinate)/.test(l) ? "y" : cls);
    }
  };
  go(xy, null);
  const list = (cls) => [].concat(...found.filter((f) => f.cls === cls).map((f) => (local(unwrap(f.node).name) === "sequence" ? mkids(unwrap(f.node)) : [unwrap(f.node)]))).filter((n) => local(n.name) !== "placeholder");
  let xs = list("x"), ys = list("y");
  if (!ys.length) { const all = list(null); if (!xs.length && all.length === 2) { xs = [all[0]]; ys = [all[1]]; } else skip("I could not find which formulas are x and which are y"); }
  const kinds = findAll(xy, (k) => local(k.name) === "trace").map((t) => { const a = t.attrs; const v = String(a.type || a["trace-type"] || a.style || a.kind || "lines").toLowerCase(); return TRACE_KIND[v] || "lines"; });
  return ys.map((y, i) => { const x = xs.length ? xs[xs.length === ys.length ? i : Math.min(i, xs.length - 1)] : null; return { x: x ? expr(x, ctx).s : "", y: expr(y, ctx).s, type: kinds[i] || "lines" }; });
}

/* ---------- the worksheet ---------- */
const PX = 96 / 72;
const KIND_NOTE = { picture: "A picture stood here (not imported)", component: "A component (a linked program or table) stood here (not imported)", ole: "An embedded object stood here (not imported)", control: "A control stood here (not imported)",
  polarPlot: "A polar plot stood here (not imported)", plot3D: "A 3D plot stood here (not imported)", plot3d: "A 3D plot stood here (not imported)", contourPlot: "A contour plot stood here (not imported)", surfacePlot: "A surface plot stood here (not imported)",
  area: "A collapsible area mark stood here (not imported)", pageBreak: "A page break stood here" };
function importXmcd(xmlText) {
  const warnings = [], regions = [];
  if (typeof xmlText !== "string" || !/^\s*(﻿)?\s*</.test(xmlText)) { warnings.push("this is not XML text: a compressed worksheet (.xmcdz) must first be saved from Mathcad as .xmcd"); return { regions, warnings }; }
  let doc; try { doc = parseXml(xmlText); } catch (e) { warnings.push("the file could not be read as XML: " + e.message); return { regions, warnings }; }
  const ws = child(doc, "worksheet"); const holder = (ws && child(ws, "regions")) || findFirst(doc, (k) => local(k.name) === "regions");
  if (!ws) warnings.push("the file has no <worksheet> element: it may not be a Mathcad worksheet");
  if (!holder) { warnings.push("no regions were found in the file"); return { regions, warnings }; }
  const biv = findFirst(doc, (k) => local(k.name) === "builtInVariables");
  if (biv && biv.attrs["array-origin"] !== undefined) { const o = parseInt(biv.attrs["array-origin"], 10); if (o) { regions.push({ type: "math", x: 0, y: 0, src: "ORIGIN := " + o, generated: true }); warnings.push("the file sets ORIGIN to " + o + " in its settings: a region ORIGIN := " + o + " was put first"); } }
  const num = (v) => { const f = parseFloat(v); return Number.isFinite(f) ? f : 0; };
  for (const reg of els(holder)) {
    if (local(reg.name) !== "region") continue;
    const a = reg.attrs, id = a["region-id"] !== undefined ? a["region-id"] : a.id !== undefined ? a.id : "?";
    const base = { x: Math.round(num(a.left) * PX), y: Math.round(num(a.top) * PX), id: String(id) };
    if (a.width !== undefined) base.w = Math.round(num(a.width) * PX); if (a.height !== undefined) base.h = Math.round(num(a.height) * PX);
    const ctx = { warn: (m) => warnings.push("region " + id + ": " + m) };
    const note = (msg, warn) => { regions.push(Object.assign({ type: "note", src: msg }, base)); if (warn) ctx.warn(warn); };
    const body = els(reg).find((e) => local(e.name) !== "rendering");
    if (!body) { note("An empty region stood here", "the region is empty"); continue; }
    const kind = local(body.name); const mark = warnings.length;
    try {
      if (kind === "math") {
        const srcs = mathSrc(mathContent(body), ctx);
        regions.push(Object.assign({ type: "math", src: srcs[0] }, base));
        if (srcs.length > 1) regions.push(Object.assign({}, base, { type: "math", src: srcs[1], x: base.x + (base.w || 120) + 8, id: base.id + "b", generated: true }));
      } else if (kind === "text") {
        regions.push(Object.assign({ type: "text", src: textSrc(body, ctx) }, base));
      } else if (kind === "plot") {
        const inner = els(body).find((e) => !isMathEl(e) && local(e.name) !== "rendering"); const ik = inner ? local(inner.name) : "";
        if (inner && !/^xy/i.test(ik)) { note(KIND_NOTE[ik] || "A plot of the kind " + ik + " stood here (not imported)", "a plot of the kind " + ik + " is not imported"); continue; }
        regions.push(Object.assign({ type: "plot", src: "", traces: plotTraces(body, ctx) }, base));
      } else if (KIND_NOTE[kind]) note(KIND_NOTE[kind], "a " + kind + " region is not imported");
      else note("A region of the kind " + kind + " stood here (not imported)", "unknown kind of region <" + body.name + ">: not imported");
    } catch (e) {
      if (!(e instanceof Skip)) { if (e instanceof RangeError) e = new Skip("the formula is nested too deep"); else e = new Skip("unexpected trouble (" + (e && e.message ? e.message : e) + ")"); }
      warnings.length = mark;                                       // warnings of a region that was dropped say nothing useful
      note(kind === "plot" ? "A plot stood here, but it could not be imported: " + e.msg : kind === "math" ? "A formula stood here, but it could not be imported: " + e.msg : "This region could not be imported: " + e.msg, e.msg);
    }
  }
  return { regions, warnings };
}
Object.assign(X, { importXmcd, parseXml });
})(typeof module !== "undefined" && module.exports ? module.exports : (window.SheetXmcd = {}));
