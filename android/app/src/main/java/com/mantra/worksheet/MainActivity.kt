@file:OptIn(ExperimentalMaterial3Api::class)

package com.mantra.worksheet

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.text.DateFormat
import java.util.Date
import java.util.zip.GZIPInputStream
import java.io.File
import java.util.zip.InflaterInputStream

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val engine = Engine.get(this)
        setContent { App(engine) }
        if (!debuggable()) AppUpdater.checkAtStart(this)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); Incoming.take(this) }
    private fun debuggable() = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
    override fun onResume() { super.onResume(); Incoming.take(this); if (!debuggable()) AppUpdater.resume(this) }
}

object Incoming {
    class Item(val name: String, val text: String, val error: Boolean)
    val item = mutableStateOf<Item?>(null)
    private fun file(c: Context) = File(c.cacheDir, "incoming.json")
    fun put(c: Context, name: String, text: String, error: Boolean) { file(c).writeText(JSONObject().put("name", name).put("text", text).put("error", error).toString()) }
    fun take(c: Context) { val f = file(c); if (!f.exists()) return
        try { val o = JSONObject(f.readText()); item.value = Item(o.optString("name"), o.optString("text"), o.optBoolean("error")) } catch (_: Exception) {}
        f.delete() }
}

class OpenActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val u = intent?.data
        if (u != null) try { val (name, text) = readPicked(this, u); Incoming.put(this, name, text, false) }
            catch (e: Exception) { Incoming.put(this, "", e.message ?: "The file could not be opened.", true) }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

@Composable
fun App(engine: Engine) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var theme by remember { mutableStateOf(prefs.getString("theme", "system") ?: "system") }
    var settings by rememberSaveable { mutableStateOf(false) }
    val dark = if (theme == "dark") true else if (theme == "light") false else isSystemInDarkTheme()
    val scheme = if (Build.VERSION.SDK_INT >= 31) { if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx) } else if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var open by rememberSaveable { mutableStateOf<String?>(null) }
            var session by rememberSaveable { mutableIntStateOf(0) }
            var trail by rememberSaveable { mutableStateOf<List<String>>(ArrayList()) }
            var toPatch by rememberSaveable { mutableStateOf(false) }             // coming back from a module that was opened from the patch          // the sheets a module was opened from
            if (Incoming.item.value != null && (open != null || settings)) { open = null; settings = false; trail = ArrayList() }
            val name = open
            if (settings) Settings(theme, { theme = it; prefs.edit().putString("theme", it).apply() }) { settings = false }
            else if (name == null) Home(engine, { settings = true }) { open = it; session++ }
            else key(session) { Editor(engine, name, startPatch = toPatch, onBack = { toPatch = trail.isNotEmpty(); open = trail.lastOrNull(); trail = ArrayList(trail.dropLast(1)); session++ }, onRenamed = { open = it }, onOpen = { toPatch = false; trail = ArrayList(trail + name); open = it; session++ }) }
        }
    }
}

internal fun readPicked(ctx: Context, uri: Uri): Pair<String, String> {
    var name = "Worksheet"
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) name = c.getString(0) ?: name }
    var b = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("the file could not be read")
    if (b.isEmpty()) throw IllegalStateException("the file is empty")
    if (b.size > 8 * 1024 * 1024) throw IllegalStateException("the file is too large for a worksheet")
    fun sig(vararg v: Int) = b.size >= v.size && v.indices.all { (b[it].toInt() and 0xff) == v[it] }
    if (sig(0x50, 0x4b, 0x03, 0x04)) throw IllegalStateException(if (name.lowercase().endsWith(".mcdx")) "This is a Mathcad Prime file (.mcdx). The worksheet reads the files of Mathcad 12 to 15 (.xmcd); Prime files are not read yet." else "This is a packed (zip) file; open the worksheet file itself.")
    if (sig(0xd0, 0xcf, 0x11, 0xe0)) throw IllegalStateException("This is an old binary Mathcad file (.mcd, version 11 or earlier). Open it in Mathcad and save it as .xmcd, then open that here.")
    try {
        if (sig(0x1f, 0x8b)) b = GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }
        else if (b.size > 2 && (b[0].toInt() and 0xff) == 0x78 && (b[1].toInt() and 0xff) in listOf(0x01, 0x5e, 0x9c, 0xda)) b = InflaterInputStream(ByteArrayInputStream(b)).use { it.readBytes() }
    } catch (e: Exception) { throw IllegalStateException("The compressed worksheet (.xmcdz) could not be unpacked; save it from Mathcad as .xmcd.") }
    val text = if (sig(0xff, 0xfe)) String(b, Charsets.UTF_16LE) else if (sig(0xfe, 0xff)) String(b, Charsets.UTF_16BE) else String(b, Charsets.UTF_8)
    return name to text
}

@Composable
fun Home(engine: Engine, onSettings: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf(Store.list(ctx)) }
    var menu by remember { mutableStateOf(false) }
    var examples by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var afterMessage by remember { mutableStateOf<String?>(null) }
    var rename by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<String?>(null) }
    val newDec = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("decimals", 3) }
    fun create(doc: Doc) { val d = doc.copy(title = Store.unique(ctx, doc.title), dec = newDec); Store.save(ctx, d); onOpen(d.title) }
    fun load(uri: Uri?, given: Incoming.Item? = null) {
        scope.launch {
            try {
                if (given != null && given.error) throw IllegalStateException(given.text)
                val (name, text) = if (given != null) given.name to given.text else withContext(Dispatchers.IO) { readPicked(ctx, uri!!) }
                val o = JSONObject(engine.call("wsImport", text))
                if (o.has("error")) throw IllegalStateException(o.getString("error").replaceFirstChar { it.uppercase() })
                val d = Store.parse(o.getJSONObject("doc").toString())
                val saved = d.copy(title = Store.unique(ctx, Store.safeName(d.title.ifEmpty { name }).ifEmpty { Store.safeName(name) }))
                Store.adopt(ctx, o.optJSONObject("modules"))
                Store.save(ctx, saved)
                val w = o.optJSONArray("warnings")
                if (w != null && w.length() > 0) { message = "Opened, with notes:\n\n" + (0 until w.length()).joinToString("\n") { "• " + w.getString(it) }; afterMessage = saved.title; entries = Store.list(ctx) }
                else onOpen(saved.title)
            } catch (e: Exception) { message = e.message ?: "The file could not be opened." }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) load(uri) }
    val asked = Incoming.item.value
    LaunchedEffect(asked) { if (asked != null) { Incoming.item.value = null; load(null, asked) } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(title = { Text("Worksheet", fontWeight = FontWeight.SemiBold) }, actions = {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Open a file…") }, { menu = false; picker.launch(arrayOf("*/*")) })
                    DropdownMenuItem({ Text("Settings") }, { menu = false; onSettings() })
                    DropdownMenuItem({ Text("Examples") }, { menu = false; examples = true })
                }
            })
            if (entries.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Σ", fontSize = 64.sp, fontFamily = FontFamily.Serif, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text("No worksheets yet", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Text("Calculations with units, matrices, graphs and programs. Everything is kept on this phone.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(24.dp))
                    Button({ create(Doc("Worksheet")) }) { Text("New worksheet") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton({ examples = true }) { Text("Examples") }
                    Spacer(Modifier.height(8.dp))
                    TextButton({ picker.launch(arrayOf("*/*")) }) { Text("Open a file…") }
                }
            } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 110.dp)) {
                items(entries, key = { it.name }) { e ->
                    var m by remember { mutableStateOf(false) }
                    Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onOpen(e.name) }, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)) {
                        Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.modified)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box {
                                IconButton({ m = true }) { Icon(Icons.Filled.MoreVert, "Actions for " + e.name) }
                                DropdownMenu(m, { m = false }) {
                                    DropdownMenuItem({ Text("Rename") }, { m = false; rename = e.name })
                                    DropdownMenuItem({ Text("Duplicate") }, { m = false; val d = Store.load(ctx, e.name); Store.save(ctx, d.copy(title = Store.unique(ctx, e.name + " copy"))); entries = Store.list(ctx) })
                                    DropdownMenuItem({ Text("Share file") }, { m = false; val f = Export.cacheFile(ctx, e.name + Store.EXT); f.writeText(Store.text(Store.load(ctx, e.name), ctx)); Export.share(ctx, f, "application/octet-stream") })
                                    DropdownMenuItem({ Text("Delete") }, { m = false; remove = e.name })
                                }
                            }
                        }
                    }
                }
            }
        }
        if (entries.isNotEmpty()) ExtendedFloatingActionButton(onClick = { create(Doc("Worksheet")) }, modifier = Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp).semantics { contentDescription = "New worksheet" },
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New worksheet") })
    }
    if (examples) AlertDialog(onDismissRequest = { examples = false }, confirmButton = { TextButton({ examples = false }) { Text("Close") } }, title = { Text("Examples") }, text = {
        Column { Examples.all.forEach { d -> TextButton({ examples = false; create(d) }, Modifier.fillMaxWidth()) { Text(d.title, Modifier.fillMaxWidth()) } } }
    })
    message?.let { msg -> AlertDialog(onDismissRequest = { message = null; afterMessage?.let(onOpen); afterMessage = null }, confirmButton = { TextButton({ message = null; afterMessage?.let(onOpen); afterMessage = null }) { Text("OK") } }, text = { Text(msg) }) }
    rename?.let { old -> NameDialog("Rename", old, { rename = null }) { Store.rename(ctx, old, it); rename = null; entries = Store.list(ctx) } }
    remove?.let { n -> AlertDialog(onDismissRequest = { remove = null }, title = { Text("Delete \"$n\"?") }, text = { Text("The worksheet is removed from this phone.") },
        confirmButton = { TextButton({ Store.delete(ctx, n); remove = null; entries = Store.list(ctx) }) { Text("Delete") } }, dismissButton = { TextButton({ remove = null }) { Text("Cancel") } }) }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { OutlinedTextField(v, { v = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton({ if (v.isNotBlank()) onOk(v) }) { Text("OK") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

const val RELEASES = "https://github.com/markoboskoauroville/wsheet_building/releases/latest"

@Composable
fun Settings(theme: String, onTheme: (String) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var dec by remember { mutableFloatStateOf(prefs.getInt("decimals", 3).toFloat()) }
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Settings") }, actions = {
            Text("v" + BuildConfig.VERSION_NAME, Modifier.clickable {
                try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(RELEASES)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (e: Exception) { android.widget.Toast.makeText(ctx, "No browser on this phone to open the page.", android.widget.Toast.LENGTH_LONG).show() }
            }.padding(16.dp).semantics { contentDescription = "Version " + BuildConfig.VERSION_NAME }, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        })
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text("Look", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to "As the phone", "light" to "Light", "dark" to "Dark").forEach { (k, label) -> FilterChip(theme == k, { onTheme(k) }, { Text(label) }) }
            }
            Text("Decimals in a new worksheet: " + dec.toInt(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 24.dp))
            Slider(dec, { dec = it; prefs.edit().putInt("decimals", it.toInt()).apply() }, valueRange = 0f..10f, steps = 9)
            Text("Every worksheet keeps its own number of decimals (the menu of the worksheet).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Worksheets are kept on this phone only. The app uses the internet for one thing: to ask at start whether a newer version exists.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp))
        }
        Text("© " + java.time.Year.now().value + " Mantra Productions", modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = 24.dp),
            textAlign = TextAlign.Center, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
    }
}

@Composable
fun mathColors(): MathColors {
    val s = MaterialTheme.colorScheme
    return MathColors(s.onSurface.toArgb(), s.onSurface.toArgb(), s.tertiary.toArgb(), s.secondary.toArgb(), s.primary.toArgb(), s.tertiary.toArgb(), s.onSurfaceVariant.toArgb())
}

@Composable
fun MathView(box: JSONObject, sizeSp: Float, colors: MathColors) {
    val d = LocalDensity.current
    val px = with(d) { sizeSp.sp.toPx() }
    val b = remember(box, px, colors) { MathLayout(px, colors).build(box) }
    Canvas(Modifier.size(with(d) { (b.w + 4f).toDp() }, with(d) { (b.h + 4f).toDp() })) { drawIntoCanvas { b.draw(it.nativeCanvas, 2f, 2f + b.asc) } }
}

@Composable
fun PlotView(r: Reg, res: Res?) {
    val fg = MaterialTheme.colorScheme.onSurface.toArgb(); val grid = MaterialTheme.colorScheme.outlineVariant.toArgb()
    val d = LocalDensity.current; val tp = with(d) { 11.sp.toPx() }
    val traces = res?.plot ?: emptyList()
    Column {
        Canvas(Modifier.fillMaxWidth().height(230.dp)) { drawIntoCanvas { PlotDraw.draw(it.nativeCanvas, size.width, size.height, traces, fg, grid, tp, r.equal) } }
        r.traces.forEachIndexed { k, t ->
            val e = traces.getOrNull(k)?.err
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.size(10.dp), shape = RoundedCornerShape(5.dp), color = androidx.compose.ui.graphics.Color(PlotDraw.palette[k % PlotDraw.palette.size])) {}
                Spacer(Modifier.width(6.dp))
                Text(if (t.y.isBlank()) "tap to say what to draw" else t.y + (if (t.x.isNotBlank()) "  against  " + t.x else ""), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (e != null) Text(e, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun RegionRow(n: Int, r: Reg, src: String, res: Res?, selected: Boolean, colors: MathColors, onTap: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp).clickable(onClick = onTap).semantics { contentDescription = "Line $n: " + (if (r.type == "plot") "graph" else src) + (if (res != null && res.text.isNotEmpty()) " gives " + res.text else "") },
        shape = RoundedCornerShape(10.dp), color = if (selected) s.primaryContainer.copy(alpha = 0.4f) else androidx.compose.ui.graphics.Color.Transparent,
        border = if (selected) BorderStroke(1.5.dp, s.primary) else null) {
        Row(Modifier.padding(start = 4.dp, end = 8.dp, top = 7.dp, bottom = 7.dp)) {
            Text(n.toString(), Modifier.width(26.dp).padding(top = 3.dp), style = MaterialTheme.typography.labelSmall, color = s.outline)
            Column(Modifier.weight(1f)) {
                when (r.type) {
                    "text" -> {
                        val head = !src.contains('\n') && src.length < 70 && !src.trimEnd().endsWith(".") && !src.trimEnd().endsWith(":")
                        if (src.isBlank()) Text("text…", color = s.outline, fontStyle = FontStyle.Italic)
                        else Text(src, style = if (head) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, color = if (head) s.onSurface else s.onSurfaceVariant)
                    }
                    "plot" -> PlotView(r, res)
                    else -> {
                        val box = res?.box
                        if (src.isBlank()) Text("type math…", color = s.outline, fontStyle = FontStyle.Italic)
                        else if (box != null) Row(Modifier.horizontalScroll(rememberScrollState())) { MathView(box, 19f, colors) }
                        else Text(src, fontFamily = FontFamily.Monospace, fontSize = 16.sp)
                        if (res?.err != null && src.isNotBlank()) Text(res.err.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = s.error)
                        if (r.c.isNotBlank()) Text(r.c, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = s.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun Editor(engine: Engine, name: String, startPatch: Boolean = false, onBack: () -> Unit, onRenamed: (String) -> Unit, onOpen: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = remember { EditorState(try { Store.load(ctx, name) } catch (e: Exception) { Doc(name) }) }
    val colors = mathColors()
    val listState = rememberLazyListState()
    val focus = LocalFocusManager.current
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var decimals by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var patch by remember { mutableStateOf<JSONObject?>(null) }
    val live = st.live()
    val dec = st.dec
    LaunchedEffect(Unit) { if (startPatch) try { val p = engine.patch(st.regs, st.dec); if (!p.has("error")) patch = p } catch (_: Exception) {} }
    patch?.let { p -> PatchView(st.title, p, onClose = { patch = null }, onWire = { line, input, expr ->
        scope.launch { try {
            val r = st.regs.getOrNull(line - 1) ?: return@launch
            val o = JSONObject(engine.call("wsRewire", JSONObject().put("src", r.src).put("input", input).put("expr", expr ?: JSONObject.NULL).toString()))
            if (o.has("error")) { message = o.getString("error"); return@launch }
            st.select(null)
            st.change(st.regs.map { if (it.id == r.id) it.copy(src = o.getString("src")) else it }); Store.save(ctx, st.doc())
            val q = engine.patch(st.regs, st.dec); if (q.has("error")) message = q.getString("error") else patch = q
        } catch (e: Exception) { message = e.message ?: "The cable could not be changed." } } }) { m -> val found = Store.find(ctx, m); if (found == null) message = "The module \"$m\" is not among your worksheets." else { patch = null; st.commit(); Store.save(ctx, st.doc()); onOpen(found) } }; return }

    LaunchedEffect(live, dec) {
        delay(70)
        try { val out = engine.calc(live, dec); st.results = live.mapIndexedNotNull { i, r -> out.getOrNull(i)?.let { r.id to it } }.toMap(); st.engineError = null }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { st.engineError = e.message ?: "The calculator did not start." }
    }
    LaunchedEffect(st.version, st.dec, st.title) { delay(350); val d = st.doc(); withContext(Dispatchers.IO) { Store.save(ctx, d) } }
    fun leave() { st.select(null); focus.clearFocus(); Store.save(ctx, st.doc()); onBack() }
    DisposableEffect(Unit) { onDispose { st.commit(); try { Store.save(ctx, st.doc()) } catch (_: Exception) {} } }
    BackHandler { if (st.sel != null) { st.select(null); focus.clearFocus() } else leave() }
    LaunchedEffect(st.sel) { val i = st.regs.indexOfFirst { it.id == st.sel }; if (i >= 0) { delay(250); listState.animateScrollToItem(maxOf(0, i - 1)) } }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) try { ctx.contentResolver.openOutputStream(uri)?.use { it.write(Store.text(st.doc(), ctx).toByteArray()) }; message = "Saved." } catch (e: Exception) { message = "The file could not be written." }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton({ leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text(st.title, Modifier.clickable { rename = true }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            actions = {
                TextButton({ st.undo() }, enabled = st.undoN > 0 || st.sel != null, modifier = Modifier.semantics { contentDescription = "Undo" }) { Text("↶", fontSize = 22.sp) }
                TextButton({ st.redo() }, enabled = st.redoN > 0, modifier = Modifier.semantics { contentDescription = "Redo" }) { Text("↷", fontSize = 22.sp) }
                IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Rename") }, { menu = false; rename = true })
                    DropdownMenuItem({ Text("Decimals: " + st.dec) }, { menu = false; decimals = true })
                    DropdownMenuItem({ Text("Patch view") }, { menu = false; st.commit(); Store.save(ctx, st.doc()); scope.launch { try { val p = engine.patch(st.regs, st.dec); if (p.has("error")) message = p.getString("error") else patch = p } catch (e: Exception) { message = e.message } } })
                    HorizontalDivider()
                    DropdownMenuItem({ Text("Share as PDF") }, { menu = false; st.commit(); try { Export.share(ctx, Export.pdf(ctx, st.title, st.regs, st.results), "application/pdf") } catch (e: Exception) { message = "The PDF could not be made: " + e.message } })
                    DropdownMenuItem({ Text("Share as text") }, { menu = false; st.commit(); scope.launch { try { Export.shareText(ctx, st.title, engine.text(st.regs, st.dec, st.title)) } catch (e: Exception) { message = e.message } } })
                    DropdownMenuItem({ Text("Share worksheet file") }, { menu = false; st.commit(); val f = Export.cacheFile(ctx, st.title + Store.EXT); f.writeText(Store.text(st.doc(), ctx)); Export.share(ctx, f, "application/octet-stream") })
                    DropdownMenuItem({ Text("Save a copy to…") }, { menu = false; st.commit(); saver.launch(st.title + Store.EXT) })
                }
            })
        st.engineError?.let { Text(it, Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (live.isEmpty()) Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("An empty sheet", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text("Add a line below. Write  a := 5  to give a name a value, and  a^2 =  to see a result.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
                itemsIndexed(live, key = { _, r -> r.id }) { i, r -> RegionRow(i + 1, r, r.src, st.results[r.id], r.id == st.sel, colors) { if (st.sel == r.id) { st.select(null); focus.clearFocus() } else st.select(r.id) } }
            }
        }
        Dock(st)
    }
    if (rename) NameDialog("Name of the worksheet", st.title, { rename = false }) { n -> st.commit(); Store.save(ctx, st.doc()); val got = Store.rename(ctx, st.title, n); st.title = got; onRenamed(got); rename = false }
    if (decimals) {
        var v by remember { mutableFloatStateOf(st.dec.toFloat()) }
        AlertDialog(onDismissRequest = { decimals = false }, title = { Text("Decimals shown: " + v.toInt()) }, text = { Slider(v, { v = it }, valueRange = 0f..10f, steps = 9) },
            confirmButton = { TextButton({ st.dec = v.toInt(); decimals = false }) { Text("OK") } }, dismissButton = { TextButton({ decimals = false }) { Text("Cancel") } })
    }
    message?.let { m -> AlertDialog(onDismissRequest = { message = null }, confirmButton = { TextButton({ message = null }) { Text("OK") } }, text = { Text(m) }) }
}

@Composable
fun Dock(st: EditorState) {
    val s = MaterialTheme.colorScheme
    val r = st.selected()
    val fr = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var tab by remember { mutableIntStateOf(0) }
    Surface(color = s.surfaceContainer, tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
            if (r == null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ st.insertAfter(null, "math") }, Modifier.weight(1.3f)) { Text("+ Math") }
                    FilledTonalButton({ st.insertAfter(null, "text") }, Modifier.weight(1f)) { Text("+ Text") }
                    FilledTonalButton({ st.insertAfter(null, "plot") }, Modifier.weight(1f)) { Text("+ Graph") }
                }
                return@Column
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ st.move(r.id, -1) }) { Icon(Icons.Filled.KeyboardArrowUp, "Move up") }
                IconButton({ st.move(r.id, 1) }) { Icon(Icons.Filled.KeyboardArrowDown, "Move down") }
                IconButton({ st.delete(r.id); focus.clearFocus() }) { Icon(Icons.Filled.Delete, "Delete line") }
                TextButton({ st.duplicate(r.id) }) { Text("Copy") }
                Spacer(Modifier.weight(1f))
                TextButton({ st.insertAfter(r.id, "text") }) { Text("+Text") }
                TextButton({ st.insertAfter(r.id, "plot") }) { Text("+Graph") }
                IconButton({ st.select(null); focus.clearFocus() }) { Icon(Icons.Filled.Check, "Done") }
            }
            if (r.type == "plot") {
                Column(Modifier.padding(horizontal = 10.dp).heightIn(max = 230.dp)) {
                    r.traces.forEachIndexed { k, t ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(t.y, { v -> st.setPlot(r.id) { p -> p.copy(traces = p.traces.mapIndexed { j, q -> if (j == k) q.copy(y = v) else q }) } }, Modifier.weight(1.5f), singleLine = true, label = { Text("draw (y)") }, textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii))
                            OutlinedTextField(t.x, { v -> st.setPlot(r.id) { p -> p.copy(traces = p.traces.mapIndexed { j, q -> if (j == k) q.copy(x = v) else q }) } }, Modifier.weight(1f), singleLine = true, label = { Text("against (x)") }, textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii))
                            if (r.traces.size > 1) IconButton({ st.setPlot(r.id) { p -> p.copy(traces = p.traces.filterIndexed { j, _ -> j != k }) } }) { Icon(Icons.Filled.Close, "Remove this curve") }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val kind = r.traces.firstOrNull()?.type ?: "lines"
                        listOf("lines", "points", "bars", "step").forEach { k -> FilterChip(kind == k, { st.setPlot(r.id) { p -> p.copy(traces = p.traces.map { it.copy(type = k) }) } }, { Text(k) }) }
                        FilterChip(r.equal, { st.setPlot(r.id) { p -> p.copy(equal = !p.equal) } }, { Text("equal scales") })
                        if (r.traces.size < 6) TextButton({ st.setPlot(r.id) { p -> p.copy(traces = p.traces + Trace("x", "", kind)) } }) { Text("+ curve") }
                    }
                }
                Spacer(Modifier.height(6.dp))
                return@Column
            }
            val math = r.type == "math"
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(st.edit, { st.onEdit(it) }, Modifier.weight(1f).focusRequester(fr), maxLines = if (math) 6 else 5,
                    placeholder = { Text(if (math) "a := 5     or     a^2 =" else "Text") },
                    textStyle = if (math) TextStyle(fontFamily = FontFamily.Monospace, fontSize = 17.sp) else TextStyle(fontSize = 16.sp),
                    keyboardOptions = if (math) KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next) else KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    keyboardActions = KeyboardActions(onNext = { st.enter() }))
                if (math) { Spacer(Modifier.width(6.dp)); FilledTonalButton({ st.enter() }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Next ↵") } }
            }
            LaunchedEffect(r.id) { delay(60); try { fr.requestFocus(); keyboard?.show() } catch (_: Exception) {} }
            if (math) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PALETTE.forEachIndexed { i, p -> TextButton({ tab = i }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(p.first, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal, color = if (tab == i) s.primary else s.onSurfaceVariant) } }
                }
                LazyRow(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(PALETTE[tab].second) { k ->
                        Surface(onClick = { st.insert(k) }, shape = RoundedCornerShape(8.dp), color = s.surfaceContainerHighest, modifier = Modifier.height(42.dp).widthIn(min = 44.dp)) {
                            Box(Modifier.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) { Text(k.label, fontSize = 17.sp, fontFamily = FontFamily.Serif) }
                        }
                    }
                }
            } else Spacer(Modifier.height(8.dp))
        }
    }
}
