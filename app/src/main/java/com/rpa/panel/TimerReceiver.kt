package com.rpa.panel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Wakes the timer up when the phone killed the service (alarm at the end of work / pay) and after a reboot. */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent?) {
        Core.init(c)
        if (Core.state != "run" && Core.state != "pay") return
        Core.scheduleAlarm()                       // an alarm does not survive a reboot, so arm it again
        if (!Core.counting()) return
        try {
            ContextCompat.startForegroundService(c, Intent(c, TimerService::class.java))
        } catch (e: Exception) {
            // the system refused to start the service: at least move the timer on and make the sound
            val ev = Core.tick()
            if (ev == "pay" || ev == "over") Alarm.play(c, 4000)
        }
    }
}
