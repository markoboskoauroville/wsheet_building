package com.mantra.worksheet

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.ViewGroup
import android.webkit.*
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    private var chooser: ValueCallback<Array<Uri>>? = null
    private var host: String = Uri.parse(BuildConfig.SITE_URL).host ?: ""
    private var start: String = BuildConfig.SITE_URL + "/sheet/"
    private var cleartext = false
    private var failed = false
    private var wasFailed = false
    private lateinit var chip: android.widget.TextView

    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        chooser?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        chooser = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val gate = java.io.File(filesDir, "debug.json")
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable && gate.isFile) runCatching {
            val j = org.json.JSONObject(gate.readText())
            val u = j.optString("url")
            if (u.startsWith("https://") || u.startsWith("http://10.0.2.2") || u.startsWith("http://localhost")) {
                start = u; host = Uri.parse(u).host ?: host; cleartext = u.startsWith("http://")
            }
            WebView.setWebContentsDebuggingEnabled(true)
        }
        root = FrameLayout(this)
        root.setBackgroundColor(0xFF0D1117.toInt())
        web = WebView(this)
        root.addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        chip = android.widget.TextView(this).apply {
            textSize = 9f; setTextColor(0x99FFFFFF.toInt()); setBackgroundColor(0x66000000)
            setPadding(10, 2, 10, 2); text = "app v" + BuildConfig.VERSION_NAME; isClickable = false
        }
        root.addView(chip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM or android.view.Gravity.START))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, ins ->
            val b = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mediaPlaybackRequiresUserGesture = true
        s.setSupportZoom(true); s.builtInZoomControls = true; s.displayZoomControls = false
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        val origin = Uri.parse(start).let { (it.scheme ?: "https") + "://" + (it.encodedAuthority ?: "") }
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.WEB_MESSAGE_LISTENER)) {
            androidx.webkit.WebViewCompat.addWebMessageListener(web, "AndroidSaver", setOf(origin)) { _, msg, src, _, _ ->
                val d = msg.data ?: return@addWebMessageListener
                runCatching {
                    val j = org.json.JSONObject(d)
                    when (j.optString("op", "save")) {
                        "print" -> runOnUiThread { printPage(j.optString("title", "Worksheet")) }
                        "share" -> shareFile(j.getString("name"), j.getString("mime"), j.getString("b64"), j.optString("title", ""))
                        else -> saveFile(j.getString("name"), j.getString("mime"), j.getString("b64"))
                    }
                }
            }
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, BRIDGE_JS, setOf(origin))
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                if (u.scheme == "blob" || u.scheme == "about" || u.scheme == "data") return false
                if ((u.scheme == "https" || (cleartext && u.scheme == "http")) && u.host == host) return false
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, u)) }
                return true
            }
            override fun onPageStarted(v: WebView, url: String, f: Bitmap?) { failed = false }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) showOffline(r.url.toString())
            }
            override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: WebResourceResponse) {
                if (r.isForMainFrame && e.statusCode >= 500) showOffline(r.url.toString())
            }
            override fun onPageFinished(v: WebView, url: String) {
                CookieManager.getInstance().flush()
                if (url.startsWith("http")) {
                    if (Uri.parse(url).host == host) v.evaluateJavascript(BRIDGE_JS, null)
                    if (wasFailed) { wasFailed = false; v.clearHistory() }
                    v.evaluateJavascript("(function(){if(window.__dlhook)return;window.__dlhook=1;var o=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){if(this.download)window.__dl=this.download;return o.apply(this,arguments)}})()", null)
                }
                v.evaluateJavascript("(function(){var s=[].slice.call(document.scripts).map(function(x){return x.src}).filter(function(x){return /\\/sheet\\/ui\\.js/.test(x)})[0];var m=s&&s.match(/v=(\\d+)/);return m?m[1]:''})()") { r ->
                    val b = r?.trim('"') ?: ""
                    chip.text = "app v" + BuildConfig.VERSION_NAME + (if (b.isNotEmpty()) " · worksheet " + b else "")
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(w: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                chooser?.onReceiveValue(null); chooser = cb
                val it = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
                return try { pick.launch(it); true } catch (e: Exception) { chooser = null; false }
            }
        }
        web.setDownloadListener { url, _, cd, mime, _ ->
            val name = URLUtil.guessFileName(url, cd, mime)
            if (url.startsWith("blob:")) {
                val js = "(function(){var nm=window.__dl||" + org.json.JSONObject.quote(name) + ";window.__dl=null;fetch('" + url + "').then(function(r){return r.blob()}).then(function(b){var f=new FileReader();" +
                    "f.onloadend=function(){AndroidSaver.postMessage(JSON.stringify({name:nm,mime:b.type||" + org.json.JSONObject.quote(mime ?: "application/octet-stream") +
                    ",b64:f.result.split(',')[1]}))};f.readAsDataURL(b)})})()"
                web.evaluateJavascript(js, null)
            } else {
                val dm = getSystemService(DownloadManager::class.java)
                val rq = DownloadManager.Request(Uri.parse(url))
                rq.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                rq.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                dm.enqueue(rq)
                Toast.makeText(this, "Downloading $name to Downloads", Toast.LENGTH_SHORT).show()
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack() && !failed) web.goBack() else if (failed && web.canGoBack()) { failed = false; web.goBack() } else finish()
            }
        })
        if (savedInstanceState != null) web.restoreState(savedInstanceState) else load()
        if (!debuggable) AppUpdater.checkAtStart(this)
    }

    private fun load() {
        if (host.isEmpty() && start.isEmpty()) { showOffline(""); return }
        web.loadUrl(start)
    }

    private fun online(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork) != null
    }

    private fun showOffline(url: String) {
        failed = true; wasFailed = true
        val msg = if (online()) "The worksheet could not be reached right now. Please try again in a moment."
                  else "There is no internet connection. The worksheet needs the internet. Connect to Wi-Fi or mobile data and try again."
        val html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
            "<body style='font-family:sans-serif;background:#0d1117;color:#e6edf3;margin:0;padding:40px 24px;text-align:center'>" +
            "<h2>Worksheet</h2><p style='font-size:18px;line-height:1.5'>$msg</p>" +
            "<p><a href='$start' style='display:inline-block;background:#e11d48;color:#fff;text-decoration:none;padding:14px 32px;border-radius:8px;font-size:18px'>Try again</a></p></body></html>"
        web.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
    }

    override fun onResume() { super.onResume(); web.onResume(); if (printing) { printing = false; web.postDelayed({ web.evaluateJavascript("window.dispatchEvent(new Event('afterprint'))", null) }, 2500) }; if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) AppUpdater.resume(this) }
    override fun onPause() { CookieManager.getInstance().flush(); web.onPause(); super.onPause() }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); web.saveState(o) }
    override fun onDestroy() { root.removeAllViews(); web.destroy(); super.onDestroy() }

    private fun saveFile(name: String, mime: String, b64: String) {
        val safe = safeName(name, "sheet.wsheet")
        val ok = runCatching {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safe); put(MediaStore.Downloads.MIME_TYPE, mimeFor(safe, mime))
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
            contentResolver.openOutputStream(u)!!.use { it.write(Base64.decode(b64, Base64.DEFAULT)) }
        }.isSuccess
        runOnUiThread { Toast.makeText(this, if (ok) "Saved to Downloads: $safe" else "Could not save the file", Toast.LENGTH_LONG).show() }
    }

    private var printing = false

    private fun mimeFor(name: String, mime: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "wsheet", "xmcd" -> "application/octet-stream"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "html" -> "text/html"; "csv" -> "text/csv"; "txt" -> "text/plain"; "png" -> "image/png"; "pdf" -> "application/pdf"
        else -> mime
    }

    private fun printPage(title: String) {
        val pm = getSystemService(android.print.PrintManager::class.java)
        val name = title.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(60).ifEmpty { "Worksheet" }
        printing = true
        pm.print(name, web.createPrintDocumentAdapter(name), android.print.PrintAttributes.Builder().build())
    }

    private fun safeName(name: String, fallback: String): String {
        val n = name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().trimStart('.').take(120)
        return n.ifEmpty { fallback }
    }

    private fun shareFile(name: String, mime: String, b64: String, title: String) {
        val safe = safeName(name, "worksheet.txt")
        val ok = runCatching {
            val dir = java.io.File(cacheDir, "share").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val f = java.io.File(dir, safe)
            f.writeBytes(Base64.decode(b64, Base64.DEFAULT))
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.share", f)
            val type = if (mime.matches(Regex("[a-z]+/[a-z0-9.+-]+"))) mime else "application/octet-stream"
            val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, title.ifEmpty { safe })
                .setClipData(android.content.ClipData.newRawUri(safe, uri))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runOnUiThread { startActivity(Intent.createChooser(send, "Share " + safe)) }
        }.isSuccess
        if (!ok) runOnUiThread { Toast.makeText(this, "Could not share the file", Toast.LENGTH_LONG).show() }
    }

    companion object {
        const val BRIDGE_JS = """(function(){if(window.__wsbridge||!window.AndroidSaver)return;window.__wsbridge=1;
var P=function(o){AndroidSaver.postMessage(JSON.stringify(o))};
window.print=function(){P({op:'print',title:document.title});};
var rd=function(f){return new Promise(function(ok,no){var r=new FileReader();r.onload=function(){ok(String(r.result).split(',')[1]||'')};r.onerror=no;r.readAsDataURL(f)})};
navigator.canShare=function(d){return !!(d&&d.files&&d.files.length)};
navigator.share=function(d){if(!d||!d.files||!d.files.length)return Promise.reject(new DOMException('Nothing to share','TypeError'));var f=d.files[0];
return rd(f).then(function(b){P({op:'share',name:f.name,mime:f.type||'application/octet-stream',b64:b,title:d.title||''})})};
})();"""
    }
}
