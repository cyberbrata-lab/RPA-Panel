package com.rpa.panel

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Add / rename / remove / reorder tabs and buttons, move or copy buttons, set triggers. Works on a copy; "Save and apply" writes RPA_Layout.txt. */
class EditorActivity : Activity() {
    private lateinit var tabs: MutableList<Tab>
    private lateinit var body: LinearLayout
    private var payTab = ""
    private var stationTab = ""
    private var gateLabel = ""
    private var cur = 0

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Core.init(this)
        tabs = Store.tabs.map { t -> Tab(t.name, t.btns.map { Btn(it.label, it.text, it.trig) }.toMutableList()) }.toMutableList()
        payTab = Store.cfg("Pay|PayTab"); stationTab = Store.cfg("Pay|StationTab"); gateLabel = Store.cfg("Pay|GateLabel")
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(24)) }
        setContentView(ScrollView(this).apply { addView(body) })
        val addTo = intent.getStringExtra("addTo")
        if (addTo != null) cur = maxOf(0, tabs.indexOfFirst { it.name == addTo })
        render()
        if (addTo != null) addBtn()
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun bt(t: String, f: () -> Unit) = Button(this).apply { text = t; isAllCaps = false; setOnClickListener { f() } }
    private fun head(t: String) = TextView(this).apply { text = t; textSize = 16f; setPadding(0, dp(12), 0, dp(4)) }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun clean(s: String) = s.replace("\t", " ").replace("\r", "").replace("\n", " ").trim()

    private fun render() {
        body.removeAllViews()
        body.addView(row().apply { addView(bt("Save and apply") { save() }); addView(bt("Cancel") { finish() }) })
        body.addView(head("Tabs"))
        body.addView(HorizontalScrollView(this).apply {
            addView(row().apply { tabs.forEachIndexed { i, t -> addView(bt((if (i == cur) "● " else "") + t.name) { cur = i; render() }) } })
        })
        body.addView(HorizontalScrollView(this).apply {
            addView(row().apply {
                addView(bt("+ Tab") { addTab() }); addView(bt("Rename") { renameTab() }); addView(bt("Remove") { removeTab() })
                addView(bt("◀") { moveTab(-1) }); addView(bt("▶") { moveTab(1) })
            })
        })
        val t = tabs.getOrNull(cur) ?: return
        body.addView(head("Buttons in ${t.name}"))
        t.btns.forEachIndexed { i, x ->
            val r = row()
            r.addView(TextView(this).apply {
                text = (if (x.text == "@GO") "${x.label}  →  (GO: last station + start timer)" else "${x.label}  →  ${x.text}") +
                    (if (x.trig == 1) "   [trigger]" else "")
                setOnClickListener { menu(i) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(bt("⋮") { menu(i) })
            body.addView(r)
        }
        body.addView(bt("+ Button") { addBtn() })
        body.addView(TextView(this).apply {
            text = "In the PAY tab, buttons marked [trigger] send GATE after them. The STATION tab feeds the GO button. Renaming PAY / GATE / STATION here keeps that link."
            textSize = 11f
            setPadding(0, dp(12), 0, 0)
        })
    }

    /** Small prompt with one text box per hint; nothing happens if any box is left empty. */
    private fun ask(title: String, hints: List<String>, initial: List<String>, ok: (List<String>) -> Unit) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val ets = hints.mapIndexed { i, hnt ->
            EditText(this).apply { hint = hnt; setText(initial.getOrElse(i) { "" }); setSingleLine() }.also { col.addView(it) }
        }
        AlertDialog.Builder(this).setTitle(title).setView(col)
            .setPositiveButton("OK") { _, _ ->
                val v = ets.map { clean(it.text.toString()) }
                if (v.all { it.isNotEmpty() }) ok(v)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun exists(nm: String, skip: Int = -1) = nm == "SET" || tabs.withIndex().any { it.index != skip && it.value.name == nm }

    private fun addTab() = ask("New tab", listOf("Tab name"), listOf("")) { v ->
        if (exists(v[0])) toast("A tab named ${v[0]} already exists.")
        else { tabs.add(cur + 1, Tab(v[0])); cur += 1; render() }
    }

    private fun renameTab() {
        val old = tabs[cur].name
        ask("Rename tab", listOf("Tab name"), listOf(old)) { v ->
            if (v[0] != old) {
                if (exists(v[0], cur)) { toast("A tab named ${v[0]} already exists."); return@ask }
                if (old == payTab) payTab = v[0]
                if (old == stationTab) stationTab = v[0]
                tabs[cur].name = v[0]; render()
            }
        }
    }

    private fun removeTab() {
        if (tabs.size <= 1) { toast("You need at least one tab."); return }
        if (tabs[cur].name == payTab || tabs[cur].name == stationTab) { toast("${tabs[cur].name} feeds GATE / GO - rename it instead of removing it."); return }
        AlertDialog.Builder(this).setMessage("Remove the tab ${tabs[cur].name} and all its buttons?")
            .setPositiveButton("Remove") { _, _ -> tabs.removeAt(cur); cur = minOf(cur, tabs.size - 1); render() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun moveTab(d: Int) {
        val j = cur + d
        if (j < 0 || j >= tabs.size) return
        val tmp = tabs[cur]; tabs[cur] = tabs[j]; tabs[j] = tmp
        cur = j; render()
    }

    private fun addBtn() = ask("Add button", listOf("Label (shown on the button)", "Text sent to the chat"), listOf("", "")) { v ->
        tabs[cur].btns.add(Btn(v[0], v[1], 0)); render()
    }

    private fun menu(i: Int) {
        val t = tabs[cur]
        val x = t.btns[i]
        val items = arrayOf("Edit", "Remove", "Up", "Down", "Trigger yes/no", "Move to tab", "Copy to tab")
        AlertDialog.Builder(this).setTitle(x.label).setItems(items) { _, w ->
            if (x.text == "@GO" && w !in 2..3) { toast("GO can only be moved (Up / Down)."); return@setItems }
            if (t.name == payTab && x.label == gateLabel && (w == 1 || w == 5)) { toast("$gateLabel is needed for auto-GATE - edit its label instead."); return@setItems }
            when (w) {
                0 -> ask("Edit button", listOf("Label", "Text sent to the chat"), listOf(x.label, x.text)) { v ->
                    if (t.name == payTab && x.label == gateLabel) gateLabel = v[0]
                    x.label = v[0]; x.text = v[1]; render()
                }
                1 -> { t.btns.removeAt(i); render() }
                2 -> swap(t, i, i - 1)
                3 -> swap(t, i, i + 1)
                4 -> { x.trig = 1 - x.trig; render() }
                5 -> toTab(t, i, true)
                6 -> toTab(t, i, false)
            }
        }.show()
    }

    private fun swap(t: Tab, i: Int, j: Int) {
        if (j < 0 || j >= t.btns.size) return
        val tmp = t.btns[i]; t.btns[i] = t.btns[j]; t.btns[j] = tmp
        render()
    }

    private fun toTab(t: Tab, i: Int, move: Boolean) {
        val others = tabs.indices.filter { it != cur }
        if (others.isEmpty()) { toast("No other tab."); return }
        AlertDialog.Builder(this).setTitle(if (move) "Move to tab" else "Copy to tab")
            .setItems(others.map { tabs[it].name }.toTypedArray()) { _, w ->
                val x = t.btns[i]
                tabs[others[w]].btns.add(Btn(x.label, x.text, x.trig))
                if (move) t.btns.removeAt(i)
                render()
            }.show()
    }

    private fun save() {
        val pt = tabs.firstOrNull { it.name == payTab }
        if (pt == null) { toast("The tab $payTab is missing."); return }
        if (pt.btns.none { it.label == gateLabel }) { toast("$payTab needs a button labelled $gateLabel."); return }
        Store.cfgSet("Pay|PayTab", payTab); Store.cfgSet("Pay|StationTab", stationTab); Store.cfgSet("Pay|GateLabel", gateLabel)
        Store.saveTabs(tabs)
        Core.notifyUi()
        toast("Saved - the keyboard picks it up next time it opens")
        finish()
    }
}
