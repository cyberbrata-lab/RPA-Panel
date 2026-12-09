package com.rpa.panel

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** The panel: timer + points on top, tabs, buttons. A button types its line into the focused field and presses Enter. */
class PanelIME : InputMethodService() {
    private val h = Handler(Looper.getMainLooper())
    private var isTyping = false
    private var busyUntil = 0L
    private var autoGatePending = false
    private var autoGateTries = 0
    private var panel: View? = null                // built once, reused until the layout / theme changes
    private var builtVer = -1
    private var activeTab = 1                       // 1-based like the PC script; tabs.size + 1 = SET

    private lateinit var timerBig: TextView
    private lateinit var timerInfo: TextView
    private lateinit var btnStart: TextView
    private lateinit var btnReset: TextView
    private lateinit var ptsView: TextView
    private lateinit var cView: TextView
    private lateinit var content: LinearLayout
    private var btnDyn: TextView? = null
    private val strip = mutableListOf<TextView>()

    private val listener: () -> Unit = { refresh() }
    private val ticker = object : Runnable {
        override fun run() { refresh(); h.postDelayed(this, 250) }
    }

    override fun onCreate() {
        super.onCreate()
        Core.init(this)
        Core.listeners.add(listener)
    }

    override fun onDestroy() {
        Core.listeners.remove(listener)
        h.removeCallbacksAndMessages(null)
        panel = null
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode() = false
    private fun freshPanel(): View { val p = panel; return if (p != null && builtVer == Store.version) p else build() }
    override fun onCreateInputView(): View = freshPanel()

    private fun startTicker() { h.removeCallbacks(ticker); h.post(ticker) }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val old = panel
        val p = freshPanel()
        if (p !== old) setInputView(p)              // only rebuilt after a layout edit
        startTicker()
    }

    override fun onWindowShown() { super.onWindowShown(); startTicker() }
    override fun onWindowHidden() { h.removeCallbacks(ticker); super.onWindowHidden() }

    override fun onFinishInputView(finishingInput: Boolean) {
        h.removeCallbacks(ticker)
        super.onFinishInputView(finishingInput)
    }

    // ---------------- small view helpers ----------------
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun rr(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(6).toFloat() }
    private fun tip(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun TextView.setIf(s: String) { if (text.toString() != s) text = s }

    private fun tv(t: String, sp: Float = 12f, bold: Boolean = false, color: Int = Theme.fg) = TextView(this).apply {
        text = t; textSize = sp; setTextColor(color); gravity = Gravity.CENTER_VERTICAL
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun chip(t: String, bg: Int = Theme.btn, fgc: Int = Theme.fg, click: () -> Unit) = tv(t, 12f, false, fgc).apply {
        gravity = Gravity.CENTER
        minHeight = dp(40)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        background = rr(bg)
        setOnClickListener { click() }
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    private fun LinearLayout.put(v: View, weight: Float = 0f) {
        val lp = LinearLayout.LayoutParams(if (weight > 0) 0 else ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
        lp.setMargins(dp(2), dp(2), dp(2), dp(2))
        addView(v, lp)
    }

    // ---------------- panel ----------------
    private fun build(): View {
        val tabs = Store.tabs
        val at = Store.get("State", "Tab", "1").toIntOrNull() ?: 1
        activeTab = if (at in 1..tabs.size + 1) at else 1
        btnDyn = null
        strip.clear()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Theme.bg)
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }

        // timer row
        timerBig = tv("10:00", 24f, true)
        timerInfo = tv("", 11f)
        btnStart = chip("Start") { if (Core.counting()) Core.pause() else Core.start(this@PanelIME) }
        btnReset = chip("Reset") { if (Core.counting()) Core.stop() else Core.reset() }
        root.addView(row().apply {
            put(timerBig); put(timerInfo, 1f); put(btnStart); put(btnReset)
        })

        // points row: GATE = +1 point, 2 points = 1 C
        ptsView = tv("0", 14f, true)
        cView = tv("0", 14f, true)
        root.addView(row().apply {
            put(tv("Points")); put(chip("-") { Core.adjust(-1, 0) }); put(ptsView); put(chip("+") { Core.adjust(1, 0) })
            put(tv("   C")); put(chip("-") { Core.adjust(0, -1) }); put(cView); put(chip("+") { Core.adjust(0, 1) })
        })

        // tab strip (first chip = switch to another keyboard)
        val sr = row()
        sr.put(chip("⌨") { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() })
        (tabs.map { it.name } + "SET").forEachIndexed { i, nm ->
            val c = chip(nm) { showTab(i + 1) }
            strip.add(c)
            sr.put(c)
        }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sr) })

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(content) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(170)))

        showTab(activeTab)
        refresh()
        panel = root
        builtVer = Store.version
        return root
    }

    private fun showTab(i: Int) {
        activeTab = i
        Store.set("State", "Tab", i)
        strip.forEachIndexed { j, c ->
            val on = (j + 1 == i)
            c.background = rr(if (on) Theme.accent else Theme.btn)
            c.setTextColor(if (on) 0xFFFFFFFF.toInt() else Theme.fg)
        }
        content.removeAllViews()
        btnDyn = null
        if (i <= Store.tabs.size) buttonsPage(Store.tabs[i - 1]) else setPage()
        refresh()
    }

    private fun buttonsPage(t: Tab) {
        val cells = mutableListOf<View>()
        for (b in t.btns) {
            if (b.text == "@GO") {                  // dynamic GO: last STATION clicked + start timer
                if (btnDyn == null) { btnDyn = chip("GO") { goClick() }; cells.add(btnDyn!!) }
            } else {
                cells.add(chip(b.label) { sendLine(b.text) { afterSend(t.name, b.label, b.trig) } })
            }
        }
        cells.add(chip("+ Add") { openEditor(t.name) })
        for (i in cells.indices step 4) {           // plain rows of 4: much cheaper to measure than GridLayout
            val r = row()
            for (j in i until i + 4) r.put(if (j < cells.size) cells[j] else View(this), 1f)
            content.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun stepper(label: String, key: String, def: Int, min: Int, max: Int, step: Int) {
        val v = tv(Store.int(key, def).toString(), 13f, true).apply { gravity = Gravity.CENTER; minWidth = dp(56) }
        fun change(d: Int) {
            val n = (Store.int(key, def) + d).coerceIn(min, max)
            Store.cfgSet(key, n); v.text = n.toString(); Core.notifyUi()
        }
        content.addView(row().apply { put(tv(label), 1f); put(chip("−") { change(-step) }); put(v); put(chip("+") { change(step) }) })
    }

    private fun toggle(label: String, key: String) {
        val c = chip("") {}
        fun paint() { c.text = "$label: ${if (Store.cfg(key) == "1") "ON" else "OFF"}" }
        c.setOnClickListener { Store.cfgSet(key, if (Store.cfg(key) == "1") "0" else "1"); paint() }
        paint()
        content.addView(row().apply { put(c, 1f) })
    }

    private fun setPage() {
        stepper("Work minutes", "Timer|WorkMins", 10, 1, 99, 1)
        stepper("Pay minutes", "Timer|PayMins", 2, 1, 99, 1)
        stepper("Delay after each send (ms)", "General|ChatDelayMs", 1000, 0, 10000, 100)
        toggle("Auto-send GATE after trigger words", "Pay|AutoGate")
        toggle("Press Enter first (focus chat box)", "General|ChatEnterFirst")
        content.addView(row().apply {
            put(chip("Theme: ${if (Theme.dark) "dark" else "light"} (tap to switch)") {
                Store.cfgSet("General|Theme", if (Theme.dark) "light" else "dark")
                setInputView(build())
            }, 1f)
        })
        content.addView(volumeRow(this, Theme.fg))
        content.addView(row().apply {
            put(chip("Edit tabs / buttons...") { openEditor(null) }, 1f)
            put(chip("PANIC (cancel auto-GATE)") {
                autoGatePending = false; h.removeCallbacks(autoGateTry); tip("PANIC STOP")
            }, 1f)
        })
        content.addView(tv("Files: ${Store.dirPath}", 10f, false, 0xFF808080.toInt()))
    }

    private fun openEditor(addTo: String?) {
        startActivity(Intent(this, EditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .also { if (addTo != null) it.putExtra("addTo", addTo) })
    }

    private fun refresh() {
        if (!::timerBig.isInitialized) return
        val (t, info, k) = Core.display()
        val col = when (k) {
            1 -> 0xFF808080.toInt()
            2 -> if (Theme.dark) 0xFFFFB000.toInt() else 0xFFC06000.toInt()
            3 -> if (Theme.dark) 0xFFFF5050.toInt() else 0xFFD00000.toInt()
            else -> Theme.fg
        }
        timerBig.setIf(t); if (timerBig.currentTextColor != col) timerBig.setTextColor(col)
        timerInfo.setIf(info); if (timerInfo.currentTextColor != col) timerInfo.setTextColor(col)
        btnStart.setIf(if (Core.counting()) "Pause" else "Start")
        btnReset.setIf(if (Core.counting()) "Stop" else "Reset")
        ptsView.setIf(Core.points.toString()); cView.setIf(Core.coins.toString())
        btnDyn?.setIf(if (Core.lastStation.isEmpty()) "GO (pick station)" else "GO > ${Core.lastStation}")
    }

    // ---------------- sending ----------------
    private fun pressEnter() {
        val ic = currentInputConnection ?: return
        val ei = currentInputEditorInfo
        val a = if (ei == null) 0 else (ei.imeOptions and EditorInfo.IME_MASK_ACTION)
        val noAction = ei != null && (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (a == EditorInfo.IME_ACTION_NONE || a == EditorInfo.IME_ACTION_UNSPECIFIED || noAction) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            h.postDelayed({ currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)) }, 60)  // held ~60 ms: an instant Enter is sometimes missed
        } else {
            ic.performEditorAction(a)
        }
    }

    /** Types one line into the focused field and presses Enter; onSent runs only if it really went out. */
    private fun sendLine(text: String, onSent: () -> Unit = {}) {
        if (currentInputConnection == null) { tip("Not sent: no text field is open"); return }
        if (isTyping || SystemClock.uptimeMillis() < busyUntil) { tip("Wait - still sending the last line"); return }
        isTyping = true
        val t = text.replace("{!}", "!")
        var wait = 0L
        if (Store.cfg("General|ChatEnterFirst") == "1") { pressEnter(); wait = 200 }
        h.postDelayed({
            val ic = currentInputConnection
            if (ic == null) { isTyping = false; tip("Not sent: lost the text field"); return@postDelayed }
            ic.deleteSurroundingText(100000, 100000)       // empty the box first
            ic.commitText(t, 1)
            h.postDelayed({                                // let the app take the text before Enter
                pressEnter()
                busyUntil = SystemClock.uptimeMillis() + Store.int("General|ChatDelayMs", 1000)
                isTyping = false
                onSent()
            }, minOf(400L, 80L + t.length * 4L))
        }, wait)
    }

    private fun afterSend(tabName: String, label: String, trig: Int) {
        if (tabName == Store.cfg("Pay|StationTab")) { Core.pickStation(label); Core.seatTimer(this) }
        if (tabName == Store.cfg("Pay|PayTab")) {
            if (label == Store.cfg("Pay|GateLabel")) { autoGatePending = false; h.removeCallbacks(autoGateTry); Core.gateDone() }
            else if (trig == 1 && Store.cfg("Pay|AutoGate") == "1") scheduleAutoGate()
        }
    }

    private fun scheduleAutoGate() {
        if (autoGatePending) return
        autoGatePending = true
        autoGateTries = 0
        tip("Sending GATE")
        h.postDelayed(autoGateTry, maxOf(200L, busyUntil - SystemClock.uptimeMillis() + 150))
    }

    private val autoGateTry = object : Runnable {
        override fun run() {
            if (!autoGatePending) return
            if (isTyping || SystemClock.uptimeMillis() < busyUntil) {      // the last word is still being sent
                if (++autoGateTries < 40) h.postDelayed(this, 250) else autoGatePending = false
                return
            }
            autoGatePending = false
            val g = Store.find(Store.cfg("Pay|PayTab"), Store.cfg("Pay|GateLabel")) ?: return
            sendLine(g.text) { Core.gateDone() }
        }
    }

    private fun goClick() {
        val st = Store.cfg("Pay|StationTab")
        if (Core.lastStation.isEmpty()) { tip("Click a button in the $st tab first"); return }
        val b = Store.find(st, Core.lastStation)
        if (b == null) { tip("Station ${Core.lastStation} no longer exists"); return }
        sendLine(b.text) { Core.seatTimer(this) }
    }
}
