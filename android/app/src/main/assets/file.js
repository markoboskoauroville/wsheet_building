/* The worksheet's own file format, and the one door every file comes in through. Our own code.
   File name: <name>.wsheet   (UTF-8 text, JSON). Written out in full in private_site/sheet/FORMAT.txt.

     SheetFile.write(sheet, meta) -> text of a .wsheet file
     SheetFile.read(text)         -> { doc, kind: "wsheet", warnings }      (throws a sentence if it is not ours)
     SheetFile.open(bytes, name)  -> Promise of { doc, kind: "wsheet"|"xmcd", warnings }: any file a user may pick:
                                     .wsheet / older .json, Mathcad .xmcd (XML), .xmcdz (the same, compressed); it says
                                     plainly why for the kinds it cannot read (.mcd binary, .mcdx of Mathcad Prime). */
(function (root, make) { if (typeof module === "object" && module.exports) module.exports = make(typeof require === "function" ? (() => { try { return require("./xmcd.js"); } catch (e) { return null; } })() : null); else root.SheetFile = make(root.SheetXmcd); })(typeof self !== "undefined" ? self : this, function (Xmcd) {
"use strict";
const EXT = ".wsheet", FORMAT = "worksheet", VERSION = 1, MAX = 250 * 1024;
const num = (v, d) => (typeof v === "number" && Number.isFinite(v) ? v : d);
const TAGS = ["given", "result", "check", "working"], INFO = ["project", "part", "client", "author", "checked", "rev", "date", "codes", "purpose", "assumptions", "history"];
function info(v) { const o = {}; if (v && typeof v === "object") INFO.forEach((k) => { if (v[k]) o[k] = String(v[k]).slice(0, 4000); }); return o; }
function region(r, i) {
  if (!r || typeof r !== "object") throw new Error("region " + (i + 1) + " is not a region");
  const type = r.type === "note" ? "text" : r.type;
  if (!["math", "text", "plot"].includes(type)) throw new Error("region " + (i + 1) + " has an unknown kind: " + r.type);
  const o = { type, x: Math.max(0, num(r.x, 40)), y: Math.max(0, num(r.y, 40 + 40 * i)) };
  if (type === "plot") {
    o.traces = (Array.isArray(r.traces) ? r.traces : []).slice(0, 16).map((t) => { const k = t && (t.type || t.kind); return { x: String((t && t.x) || ""), y: String((t && t.y) || ""), type: ["lines", "points", "bars", "step"].includes(k) ? k : "lines" }; });
    o.w = Math.min(2000, Math.max(120, num(r.w, 420))); o.h = Math.min(2000, Math.max(100, num(r.h, 300))); if (r.equal) o.equal = true;
  } else o.src = String(r.src === undefined ? "" : r.src);
  if (r.c) o.c = String(r.c).slice(0, 2000);                                   // the comment attached to the region (never calculated)
  if (TAGS.includes(r.tag)) o.tag = r.tag;                                     // given | result | check | working: what the region is in the document
  return o;
}
function write(sheet, meta) {
  meta = meta || {}; const now = new Date().toISOString();
  return JSON.stringify({ format: FORMAT, version: VERSION, title: String(meta.title || sheet.title || ""), created: meta.created || sheet.created || now, modified: now,
    settings: { decimals: num(sheet.dec, 3) }, info: info(sheet.info || meta.info), regions: (sheet.regions || []).map(region) }, null, 1) + "\n";
}
function read(text) {
  let d; try { d = JSON.parse(String(text).replace(/^﻿/, "")); } catch (e) { throw new Error("this is not a worksheet file (it is not readable as one)"); }
  if (!d || typeof d !== "object" || !Array.isArray(d.regions)) throw new Error("this is not a worksheet file (no regions in it)");
  const warnings = [];
  const old = d.format === "worksheet-1" || d.format === undefined;                      // files saved before 8.12.2026
  if (!old && d.format !== FORMAT) throw new Error("this file is of another kind: " + d.format);
  if (!old && num(d.version, 1) > VERSION) warnings.push("this file was written by a newer worksheet (version " + d.version + "); parts of it may be missing here");
  const dec = old ? num(d.dec, 3) : num(d.settings && d.settings.decimals, 3);
  const modules = {};                                                                   // the sheets this one includes travel inside its file
  if (d.modules && typeof d.modules === "object") Object.keys(d.modules).slice(0, 200).forEach((k) => { const m = d.modules[k]; if (m && Array.isArray(m.regions)) modules[String(k)] = { dec: Math.min(15, Math.max(0, Math.round(num(m.settings && m.settings.decimals, 3)))), regions: m.regions.map(region) }; });
  return { kind: "wsheet", warnings, modules, doc: { title: String(d.title || ""), created: d.created || null, modified: d.modified || null, dec: Math.min(15, Math.max(0, Math.round(dec))), info: info(d.info), regions: d.regions.map(region) } };
}
const starts = (b, sig) => sig.every((v, i) => b[i] === v);
function decode(b) {
  if (starts(b, [0xff, 0xfe])) return new TextDecoder("utf-16le").decode(b);
  if (starts(b, [0xfe, 0xff])) return new TextDecoder("utf-16be").decode(b);
  return new TextDecoder("utf-8").decode(b);
}
async function inflate(b, kind) { const s = new Blob([b]).stream().pipeThrough(new DecompressionStream(kind)); return new Uint8Array(await new Response(s).arrayBuffer()); }
function fromXml(text) {
  if (!Xmcd) throw new Error("the reader for Mathcad files is not loaded");
  const r = Xmcd.importXmcd(text); if (!r.regions.length) throw new Error(r.warnings[0] || "no regions were found in this file");
  return { kind: "xmcd", warnings: r.warnings || [], doc: { title: "", dec: 3, regions: r.regions.map((q, i) => { try { return region(q, i); } catch (e) { return { type: "text", x: num(q.x, 40), y: num(q.y, 40 + 40 * i), src: String(q.src || "") }; } }) } };
}
async function open(bytes, name) {
  let b = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes); const ext = (String(name || "").toLowerCase().match(/\.([a-z0-9]+)$/) || [])[1] || "";
  if (!b.length) throw new Error("the file is empty");
  if (starts(b, [0x50, 0x4b, 0x03, 0x04])) throw new Error(ext === "mcdx" ? "this is a Mathcad Prime file (.mcdx). This worksheet reads the files of Mathcad 12 to 15 (.xmcd); Prime files are not read yet." : "this is a packed (zip) file; open the worksheet file itself");
  if (starts(b, [0xd0, 0xcf, 0x11, 0xe0]) || ext === "mcd" && b[0] !== 0x3c) throw new Error("this is an old binary Mathcad file (.mcd, version 11 or earlier). Open it in Mathcad and save it as .xmcd, then open that here.");
  if (starts(b, [0x1f, 0x8b]) || (b[0] === 0x78 && [0x01, 0x5e, 0x9c, 0xda].includes(b[1]))) {                 // .xmcdz: the same XML, compressed
    if (typeof DecompressionStream === "undefined") throw new Error("this browser cannot unpack a compressed worksheet (.xmcdz); save it from Mathcad as .xmcd");
    try { b = await inflate(b, b[0] === 0x1f ? "gzip" : "deflate"); } catch (e) { throw new Error("the compressed worksheet (.xmcdz) could not be unpacked; save it from Mathcad as .xmcd"); }
  }
  const text = decode(b).replace(/^﻿/, "");
  if (/^\s*</.test(text)) return fromXml(text);
  if (/^\s*\{/.test(text)) return read(text);
  throw new Error("this kind of file is not known here. The worksheet opens its own .wsheet files and Mathcad .xmcd files.");
}
const safeName = (s) => String(s || "").normalize("NFC").trim().replace(/\.(wsheet|json|xmcdz?|xml)$/i, "").replace(/[^\p{L}\p{N} _.()-]+/gu, " ").replace(/\s+/g, " ").replace(/^[ .]+|[ .]+$/g, "").slice(0, 80);
return { EXT, FORMAT, VERSION, MAX, TAGS, INFO, write, read, open, safeName };
});
