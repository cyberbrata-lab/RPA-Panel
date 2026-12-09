package com.rpa.panel

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

object Theme {
    val dark: Boolean get() = Store.cfg("General|Theme").trim().lowercase() == "dark"
    val bg: Int get() = if (dark) 0xFF1E1E1E.toInt() else 0xFFF0F0F0.toInt()
    val fg: Int get() = if (dark) 0xFFE6E6E6.toInt() else 0xFF000000.toInt()
    val btn: Int get() = if (dark) 0xFF333333.toInt() else 0xFFDADADA.toInt()
    val accent: Int get() = 0xFF0078D7.toInt()
}

/** Alarm volume slider + Test button (same widget in the keyboard SET tab and in the app). */
fun volumeRow(ctx: Context, textColor: Int): View {
    val (cur, top) = Alarm.volume(ctx)
    val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    row.addView(TextView(ctx).apply { text = "Alarm volume"; setTextColor(textColor); textSize = 12f })
    val sb = SeekBar(ctx).apply {
        max = top
        progress = cur
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) Alarm.setVolume(ctx, p) }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) { Alarm.play(ctx, 1500) }
        })
    }
    row.addView(sb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(Button(ctx).apply { text = "Test"; isAllCaps = false; setOnClickListener { Alarm.play(ctx, 1500) } })
    return row
}
