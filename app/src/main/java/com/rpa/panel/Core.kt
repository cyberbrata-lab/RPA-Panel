package com.rpa.panel

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Timer + points, one copy per process. Both the keyboard and the foreground service use it, so the timer outlives the keyboard. */
object Core {
    // idle -> Start -> run (work) -> pay (then overtime) -> GATE -> idle.  stopped = frozen by Stop.
    var state = "idle"
    var paused = false
    var overtimeBeeped = false
    var points = 0
    var coins = 0
    var lastStation = ""
    private var tEnd = 0L        // wall clock, so it survives the process being killed
    private var frozen = 0L      // time left while paused / stopped
    private var loaded = false
    private var appCtx: Context? = null
    val listeners = mutableListOf<() -> Unit>()

    @Synchronized
    fun init(c: Context) {
        if (loaded) return
        appCtx = c.applicationContext
        Store.init(c)
        points = Store.get("State", "Points", "0").toIntOrNull() ?: 0
        coins = Store.get("State", "C", "0").toIntOrNull() ?: 0
        lastStation = Store.get("State", "LastStation", "")
        restore()
        loaded = true
    }

    fun notifyUi() { for (l in listeners.toList()) l() }

    private fun now() = System.currentTimeMillis()
    private fun fmtStamp(ms: Long) = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date(ms))

    fun counting() = (state == "run" || state == "pay") && !paused
    fun left(): Long = if (counting()) tEnd - now() else frozen

    private fun persist() {
        val l = left()
        // TEnd (local-time stamp) is what the PC script reads; TEndMs is exact and survives a time zone change
        Store.setMany("State", "TState" to state, "TPaused" to (if (paused) "1" else "0"),
            "TLeftMs" to l.toString(), "TEnd" to fmtStamp(now() + l), "TEndMs" to (now() + l).toString())
        Store.flushNow()
    }

    /** Backup wake-up at the end of the current period: starts the service again if the phone killed it. */
    fun scheduleAlarm() {
        val c = appCtx ?: return
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val op = PendingIntent.getBroadcast(c, 7, Intent(c, TimerReceiver::class.java).setAction("com.rpa.panel.TIMER"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (!counting() || tEnd <= now()) { am.cancel(op); return }
        val show = PendingIntent.getActivity(c, 8, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try { am.setAlarmClock(AlarmManager.AlarmClockInfo(tEnd, show), op) } catch (e: Exception) { }
    }

    private fun restore() {
        val st = Store.get("State", "TState", "idle")
        val lf = Store.get("State", "TLeftMs", "0").toLongOrNull() ?: 0L
        if (st == "run" || st == "pay") {
            if (Store.get("State", "TPaused", "0") == "1") {
                state = st; paused = true; frozen = lf
            } else {
                val end = Store.get("State", "TEndMs", "").toLongOrNull()
                    ?: try { SimpleDateFormat("yyyyMMddHHmmss", Locale.US).parse(Store.get("State", "TEnd", ""))?.time } catch (e: Exception) { null }
                if (end != null) {
                    state = st; tEnd = end
                    if (st == "pay" && end < now()) overtimeBeeped = true
                }
            }
        } else if (st == "stopped") {
            state = st; frozen = lf
        }
    }

    fun start(ctx: Context) {
        if (counting()) return
        if (paused) {
            tEnd = now() + frozen; paused = false
        } else {
            state = "run"
            tEnd = now() + Store.int("Timer|WorkMins", 10) * 60000L
            overtimeBeeped = false
        }
        persist()
        scheduleAlarm()
        ContextCompat.startForegroundService(ctx, Intent(ctx, TimerService::class.java))
        notifyUi()
    }

    fun pause() { frozen = tEnd - now(); paused = true; persist(); scheduleAlarm(); notifyUi() }
    fun stop() { frozen = tEnd - now(); paused = false; state = "stopped"; persist(); scheduleAlarm(); notifyUi() }
    fun reset() { state = "idle"; paused = false; overtimeBeeped = false; persist(); scheduleAlarm(); notifyUi() }

    /** After the ini was replaced by an import: take points / C / station from it and put the timer back to idle. */
    fun reload() {
        points = Store.get("State", "Points", "0").toIntOrNull() ?: 0
        coins = Store.get("State", "C", "0").toIntOrNull() ?: 0
        lastStation = Store.get("State", "LastStation", "")
        reset()
    }

    /** Called by the service. Returns "pay" when work ends, "over" once when overtime starts. */
    fun tick(): String? {
        if (paused) return null
        val t = now()
        if (state == "run" && t >= tEnd) {
            state = "pay"; tEnd = t + Store.int("Timer|PayMins", 2) * 60000L; overtimeBeeped = false
            persist(); scheduleAlarm(); notifyUi()
            return "pay"
        }
        if (state == "pay" && t >= tEnd && !overtimeBeeped) { overtimeBeeped = true; return "over" }
        return null
    }

    /** Walking to the seat: a work run keeps going (paused one resumes); anything else restarts at full work time. */
    fun seatTimer(ctx: Context) { if (state != "run") reset(); start(ctx) }

    fun fmt(s: Long): String { val v = maxOf(0L, s); return "%02d:%02d".format(v / 60, v % 60) }

    /** (big text, info line, colour kind: 0 normal, 1 stopped, 2 pay, 3 overtime) */
    fun display(): Triple<String, String, Int> {
        if (state == "idle") return Triple("%02d:00".format(Store.int("Timer|WorkMins", 10)), "Ready - press Start", 0)
        val l = Math.ceil(left() / 1000.0).toLong()
        val txt = if (state != "run" && l < 0) "+" + fmt(-l) else fmt(l)
        return when {
            state == "stopped" -> Triple(txt, "Stopped (Start = new)", 1)
            state == "run" -> Triple(txt, if (paused) "Paused - press Start" else "Working...", 0)
            l >= 0 -> Triple(txt, if (paused) "PAY paused - Start" else "FINISH PAY - press GATE", 2)
            else -> Triple(txt, if (paused) "OVERTIME paused" else "OVERTIME - press GATE", 3)
        }
    }

    // ---- points: GATE = +1 point, 2 points = 1 C ----
    fun gateDone() {
        points += 1
        normalize(); savePoints()
        if (state == "pay") reset()       // GATE finishes the pay timer
        notifyUi()
    }

    fun adjust(dp: Int, dc: Int) {
        points = maxOf(0, points + dp); coins = maxOf(0, coins + dc)
        normalize(); savePoints(); notifyUi()
    }

    private fun normalize() { if (points >= 2) { coins += points / 2; points %= 2 } }
    private fun savePoints() {
        Store.setMany("State", "Points" to points.toString(), "C" to coins.toString())
        Store.flushNow()
    }

    fun pickStation(label: String) { lastStation = label; Store.set("State", "LastStation", label); notifyUi() }
}
