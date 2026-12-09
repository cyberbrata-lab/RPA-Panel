package com.rpa.panel

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Setup screen: enable / pick the keyboard, notification + battery permission, alarm volume, layout editor, test field. */
class MainActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Core.init(this)
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt()) }
        fun txt(t: String, sp: Float = 14f) = col.addView(TextView(this).apply { text = t; textSize = sp; setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt()) })
        fun btn(t: String, f: () -> Unit) = col.addView(Button(this).apply { text = t; isAllCaps = false; setOnClickListener { f() } })
        fun go(i: Intent) { try { startActivity(i) } catch (e: Exception) { Toast.makeText(this, "Not available on this phone", Toast.LENGTH_SHORT).show() } }

        txt("RPA Panel keyboard", 22f)
        txt("The timer runs in the background with its own notification and alarm, so it keeps going when you switch to another keyboard.")
        btn("1. Enable the keyboard") { go(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        btn("2. Select it as current keyboard") { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() }
        btn("3. Allow notifications") { if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
        btn("4. Don't let battery saver stop the timer") {
            go(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        txt("Alarm volume (the timer alarm uses the alarm stream)")
        col.addView(volumeRow(this, 0xFFFFFFFF.toInt()))
        btn("Edit tabs / buttons") { go(Intent(this, EditorActivity::class.java)) }
        txt("Copy settings to or from your PC (pick a folder such as Downloads or Drive):")
        btn("Export RPA_Panel.ini") { pick(Intent.ACTION_CREATE_DOCUMENT, "RPA_Panel.ini", 11) }
        btn("Import RPA_Panel.ini") { pick(Intent.ACTION_OPEN_DOCUMENT, null, 12) }
        btn("Export RPA_Layout.txt") { pick(Intent.ACTION_CREATE_DOCUMENT, "RPA_Layout.txt", 13) }
        btn("Import RPA_Layout.txt") { pick(Intent.ACTION_OPEN_DOCUMENT, null, 14) }
        txt("Settings + layout files (RPA_Panel.ini / RPA_Layout.txt):\n${Store.dirPath}", 11f)
        col.addView(EditText(this).apply { hint = "Test field: select the keyboard, tap here, press a button" })
        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun pick(action: String, name: String?, code: Int) {
        val i = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        if (name != null) i.putExtra(Intent.EXTRA_TITLE, name)
        try { startActivityForResult(i, code) } catch (e: Exception) { Toast.makeText(this, "No file picker on this phone", Toast.LENGTH_SHORT).show() }
    }

    @Deprecated("simple Activity, no AndroidX activity-result API needed")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data
        if (res != RESULT_OK || uri == null) return
        val layout = req == 13 || req == 14
        val ok = if (req == 11 || req == 13) Store.exportFile(this, uri, layout) else Store.importFile(this, uri, layout)
        if (ok && (req == 12 || req == 14)) Core.reload()
        val what = if (layout) "layout" else "settings"
        Toast.makeText(this, when {
            !ok -> "Failed - that file was not usable"
            req == 11 || req == 13 -> "Exported $what"
            else -> "Imported $what - the keyboard picks it up next time it opens"
        }, Toast.LENGTH_LONG).show()
    }
}
