package com.mantra.worksheet

import android.content.Context
import androidx.javascriptengine.JavaScriptIsolate
import androidx.javascriptengine.JavaScriptSandbox
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Engine private constructor(private val ctx: Context) {
    companion object {
        @Volatile private var one: Engine? = null
        fun get(c: Context): Engine = one ?: synchronized(this) { one ?: Engine(c.applicationContext).also { one = it } }
    }
    private val exec = Executors.newSingleThreadExecutor()
    private val dispatcher = exec.asCoroutineDispatcher()
    private var sandbox: JavaScriptSandbox? = null
    private var iso: JavaScriptIsolate? = null

    private fun ensure(): JavaScriptIsolate {
        iso?.let { return it }
        if (!JavaScriptSandbox.isSupported()) throw IllegalStateException("This phone's system component \"Android System WebView\" is too old for the calculator. Update it in the Play Store.")
        val sb = JavaScriptSandbox.createConnectedInstanceAsync(ctx.applicationContext).get(30, TimeUnit.SECONDS)
        sandbox = sb          // kept from here on, so a failure below still closes it (a second connection while one is open is refused)
        val i = sb.createIsolate()
        val pre = "var window = globalThis, self = globalThis; if (!Object.hasOwn) Object.hasOwn = function (o, k) { return Object.prototype.hasOwnProperty.call(o, k); };\n"
        i.evaluateJavaScriptAsync("$pre;''").get(30, TimeUnit.SECONDS)
        for (f in listOf("engine.js", "xmcd.js", "file.js", "bridge.js")) {
            val code = ctx.assets.open(f).bufferedReader().use { it.readText() }
            i.evaluateJavaScriptAsync("$code\n;''").get(30, TimeUnit.SECONDS)
        }
        sandbox = sb; iso = i
        return i
    }

    private fun reset() {
        try { iso?.close() } catch (_: Throwable) {}
        try { sandbox?.close() } catch (_: Throwable) {}
        iso = null; sandbox = null
    }

    private fun callBlocking(fn: String, arg: String): String {
        var last: Throwable? = null
        repeat(3) { n ->
            try { return ensure().evaluateJavaScriptAsync("$fn(${JSONObject.quote(arg)})").get(60, TimeUnit.SECONDS) }
            catch (e: Throwable) { last = e; reset(); try { Thread.sleep(250L * (n + 1)) } catch (_: InterruptedException) {} }
        }
        throw IllegalStateException(last?.cause?.message ?: last?.message ?: "the calculator did not answer")
    }

    suspend fun call(fn: String, arg: String): String = withContext(dispatcher) { callBlocking(fn, arg) }
    suspend fun calc(regs: List<Reg>, dec: Int): List<Res> = Store.results(call("wsCalc", Store.calcJson(regs, dec, modules = Store.modules(ctx, regs))), regs.size)
    suspend fun patch(regs: List<Reg>, dec: Int): JSONObject = JSONObject(call("wsPatch", Store.calcJson(regs, dec, modules = Store.modules(ctx, regs))))
    suspend fun text(regs: List<Reg>, dec: Int, title: String): String = call("wsText", Store.calcJson(regs, dec, title, Store.modules(ctx, regs)))
}
