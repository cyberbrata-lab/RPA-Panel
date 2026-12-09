package com.rpa.panel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/** Foreground service: keeps the timer ticking, raises the alarm and shows the countdown notification while any keyboard is in use. */
class TimerService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var wl: PowerManager.WakeLock? = null
    private var nextRepeat = 0L
    private var lastKey = ""
    private val loop = object : Runnable {
        override fun run() { step(); h.postDelayed(this, 1000) }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Core.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("timer", "Timer", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("alert", "Timer alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)            // the sound is played by Alarm on the alarm stream
            enableVibration(true)
        })
        wl = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rpa:timer")
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {                  // notification buttons mirror Start/Pause and Reset/Stop
            "a1" -> if (Core.counting()) Core.pause() else Core.start(this)
            "a2" -> if (Core.counting()) Core.stop() else Core.reset()
        }
        ServiceCompat.startForeground(this, 1, build(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        h.removeCallbacks(loop)
        h.post(loop)
        return START_STICKY
    }

    private fun step() {
        val ev = Core.tick()
        val now = System.currentTimeMillis()
        if (ev == "pay") {
            Alarm.play(this, 4000)
            alert("Work timer done", "Finish PAY now, then press GATE")
        } else if (ev == "over") {
            nextRepeat = now + 20000
            Alarm.play(this, 2500)
            alert("OVERTIME", "Press GATE")
        } else if (Core.state == "pay" && Core.counting() && Core.left() < 0 && now >= nextRepeat) {
            nextRepeat = now + 20000        // keep nagging every 20 s until GATE / Reset
            Alarm.play(this, 2500)
        }
        if (Core.counting()) { if (wl?.isHeld != true) wl?.acquire(10 * 60 * 1000L) }
        else if (wl?.isHeld == true) wl?.release()

        if (Core.state == "idle" || Core.state == "stopped") {
            Alarm.stop()
            getSystemService(NotificationManager::class.java).cancel(2)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val (t, info, _) = Core.display()
        val key = "$t|$info|${Core.counting()}|${Core.points}|${Core.coins}"
        if (key != lastKey) {
            lastKey = key
            getSystemService(NotificationManager::class.java).notify(1, build())
        }
    }

    private fun act(code: Int, a: String) = PendingIntent.getService(this, code,
        Intent(this, TimerService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun open() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun build() = Core.display().let { (t, info, _) ->
        val c = Core.counting()
        NotificationCompat.Builder(this, "timer")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("$t  $info")
            .setContentText("Points ${Core.points}   C ${Core.coins}")
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open())
            .addAction(0, if (c) "Pause" else "Start", act(1, "a1"))
            .addAction(0, if (c) "Stop" else "Reset", act(2, "a2"))
            .build()
    }

    private fun alert(title: String, text: String) {
        val n = NotificationCompat.Builder(this, "alert")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title).setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true).setContentIntent(open()).build()
        getSystemService(NotificationManager::class.java).notify(2, n)
    }

    override fun onDestroy() {
        h.removeCallbacks(loop)
        if (wl?.isHeld == true) wl?.release()
        Alarm.stop()
        super.onDestroy()
    }
}
