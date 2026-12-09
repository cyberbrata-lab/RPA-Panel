package com.rpa.panel

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors

class Btn(var label: String, var text: String, var trig: Int = 0)
class Tab(var name: String, val btns: MutableList<Btn> = mutableListOf())

/** RPA_Panel.ini + RPA_Layout.txt, same formats as the PC script. Every change is written to the file at once. */
object Store {
    private lateinit var iniFile: File
    private lateinit var layoutFile: File
    private val ini = LinkedHashMap<String, LinkedHashMap<String, String>>()
    private var utf16 = false            // the PC script writes the ini as UTF-16; keep whatever the file uses
    private var layoutUtf16 = false      // same for the layout file
    private var ready = false
    var version = 0                      // bumped when the layout changes, so the keyboard knows to rebuild its views
    private val main = Handler(Looper.getMainLooper())
    // one writer thread: files are written strictly in the order they were queued, so an old write can never land after a newer one
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } }
    private val flush = Runnable { writeIni() }
    var tabs: MutableList<Tab> = mutableListOf()
    val dirPath: String get() = iniFile.parent ?: ""

    private val defs = mapOf(
        "General|ChatEnterFirst" to "0", "General|ChatDelayMs" to "1000", "General|Theme" to "dark",
        "Timer|WorkMins" to "10", "Timer|PayMins" to "2",
        "Pay|PayTab" to "PAY", "Pay|GateLabel" to "GATE", "Pay|StationTab" to "STATION", "Pay|AutoGate" to "1"
    )

    @Synchronized
    fun init(c: Context) {
        if (ready) return
        val ctx = c.applicationContext
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        iniFile = File(dir, "RPA_Panel.ini")
        layoutFile = File(dir, "RPA_Layout.txt")
        for (f in listOf(iniFile, layoutFile))
            if (!f.exists()) ctx.assets.open(f.name).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        loadIni(iniFile.readBytes())
        loadLayout(layoutFile.readBytes())
        ready = true
    }

    // ---- text encoding: UTF-8, or UTF-16 with BOM (what the PC script writes) ----
    private fun decode(b: ByteArray): Pair<String, Boolean> {
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE) to true
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE) to true
        return String(b, Charsets.UTF_8) to false
    }

    private fun encode(s: String, u16: Boolean): ByteArray =
        if (u16) byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(Charsets.UTF_16LE) else s.toByteArray(Charsets.UTF_8)

    private fun writeAtomic(f: File, bytes: ByteArray) {
        io.execute {
            try {
                val tmp = File(f.path + ".tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(f)) f.writeBytes(bytes)
            } catch (e: Exception) { /* keep running; the next change writes again */ }
        }
    }

    // ---- ini ----
    private fun loadIni(b: ByteArray) {
        val (txt, u) = decode(b)
        utf16 = u
        ini.clear()
        var sec = ""
        for (raw in txt.lines()) {
            val l = raw.trim().removePrefix("\uFEFF")
            if (l.startsWith("[") && l.endsWith("]")) {
                sec = l.substring(1, l.length - 1)
                ini.getOrPut(sec) { LinkedHashMap() }
            } else if (l.isNotEmpty() && !l.startsWith(";") && l.contains("=")) {
                ini.getOrPut(sec) { LinkedHashMap() }[l.substringBefore("=").trim()] = l.substringAfter("=").trim()
            }
        }
    }

    private fun iniBytes(): ByteArray {
        val sb = StringBuilder()
        for ((s, mm) in ini) {
            sb.append("[").append(s).append("]\r\n")
            for ((k, v) in mm) sb.append(k).append("=").append(v).append("\r\n")
        }
        return encode(sb.toString(), utf16)
    }

    private fun writeIni() = writeAtomic(iniFile, iniBytes())

    fun get(sec: String, key: String, def: String): String = ini[sec]?.get(key) ?: def

    fun set(sec: String, key: String, v: Any) = setMany(sec, key to v.toString())

    @Synchronized
    fun setMany(sec: String, vararg kv: Pair<String, String>) {
        val m = ini.getOrPut(sec) { LinkedHashMap() }
        var changed = false
        for ((k, v) in kv) if (m[k] != v) { m[k] = v; changed = true }
        if (!changed) return
        main.removeCallbacks(flush)
        main.postDelayed(flush, 300)         // several quick changes = one write, off the UI thread
    }

    /** Write the ini right now (timer and points changes use this, so a killed app loses nothing). */
    fun flushNow() { main.removeCallbacks(flush); writeIni() }

    /** "Section|Key" settings with the PC script's defaults. */
    fun cfg(k: String): String { val p = k.split("|"); return get(p[0], p[1], defs[k] ?: "") }
    fun cfgSet(k: String, v: Any) { val p = k.split("|"); set(p[0], p[1], v) }
    fun int(k: String, def: Int): Int = cfg(k).toIntOrNull() ?: def

    // ---- layout: "T<tab>NAME" starts a tab, "B<tab>LABEL<tab>TEXT<tab>TRIGGER" adds a button ----
    private fun loadLayout(b: ByteArray) {
        val (txt, u) = decode(b)
        layoutUtf16 = u
        tabs = parseLayout(txt)
    }

    private fun parseLayout(txt: String): MutableList<Tab> {
        val out = mutableListOf<Tab>()
        val payTab = cfg("Pay|PayTab")
        for (raw in txt.lines()) {
            val line = raw.trimEnd('\r').removePrefix("\uFEFF")
            if (line.isEmpty()) continue
            val f = line.split("\t")
            if (f[0] == "T" && f.size >= 2) {
                out.add(Tab(f[1]))
            } else if (f[0] == "B" && f.size >= 3 && out.isNotEmpty()) {
                // old files without the TRIGGER column: the six original PAY words count as triggers
                val old = out.last().name == payTab && " empire future goals inspire money success ".contains(" ${f[1]} ")
                out.last().btns.add(Btn(f[1], f[2], if (f.size >= 4) (if (f[3] == "1") 1 else 0) else (if (old) 1 else 0)))
            }
        }
        if (out.isEmpty()) out.add(Tab("MAIN"))
        ensureGo(out)
        return out
    }

    private fun ensureGo(t: List<Tab>) {            // the PAY tab always has a GO button
        val p = cfg("Pay|PayTab")
        for (tab in t) if (tab.name == p && tab.btns.none { it.text == "@GO" }) tab.btns.add(Btn("GO", "@GO", 0))
    }

    private fun layoutBytes(t: List<Tab>): ByteArray {
        val sb = StringBuilder()
        for (tab in t) {
            sb.append("T\t").append(tab.name).append("\n")
            for (b in tab.btns) sb.append("B\t").append(b.label).append("\t").append(b.text).append("\t").append(b.trig).append("\n")
        }
        return encode(sb.toString(), layoutUtf16)
    }

    fun saveTabs(t: MutableList<Tab>) {
        ensureGo(t)
        tabs = t
        version++
        writeAtomic(layoutFile, layoutBytes(t))
    }

    fun find(tabName: String, label: String): Btn? =
        tabs.firstOrNull { it.name == tabName }?.btns?.firstOrNull { it.label == label }

    // ---- import / export through the system file picker (the app folder itself is hidden on newer Android) ----
    fun exportFile(c: Context, uri: Uri, layout: Boolean): Boolean = try {
        flushNow()
        val bytes = if (layout) layoutBytes(tabs) else iniBytes()
        c.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null
    } catch (e: Exception) { false }

    /** Replace the ini or the layout with a file the person picked. Returns false (and changes nothing) if it doesn't look right. */
    fun importFile(c: Context, uri: Uri, layout: Boolean): Boolean = try {
        val bytes = c.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
        val txt = decode(bytes).first
        if (layout) {
            if (txt.lines().none { it.trimEnd('\r').removePrefix("\uFEFF").startsWith("T\t") }) false
            else { loadLayout(bytes); saveTabs(tabs); true }
        } else {
            if (!txt.contains("[")) false
            else { main.removeCallbacks(flush); loadIni(bytes); writeAtomic(iniFile, bytes); version++; true }
        }
    } catch (e: Exception) { false }
}
