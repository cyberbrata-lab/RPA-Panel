package com.rpa.panel

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator

/** Plays the alarm sound on the ALARM stream, so its volume is the alarm volume (slider) and it is heard with any keyboard. */
object Alarm {
    private var ring: Ringtone? = null
    private val h = Handler(Looper.getMainLooper())
    private val stopper = Runnable { stop() }

    fun play(c: Context, ms: Long) {
        val ctx = c.applicationContext
        stop()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ring = RingtoneManager.getRingtone(ctx, uri)?.also {
                it.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                it.play()
            }
            ctx.getSystemService(Vibrator::class.java)
                ?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 400), -1))
        } catch (e: Exception) { /* no sound is better than a crash in the timer */ }
        h.removeCallbacks(stopper)
        h.postDelayed(stopper, ms)
    }

    fun stop() {
        try { ring?.stop() } catch (e: Exception) { }
        ring = null
        h.removeCallbacks(stopper)
    }

    fun volume(c: Context): Pair<Int, Int> {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getStreamVolume(AudioManager.STREAM_ALARM) to am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
    }

    fun setVolume(c: Context, v: Int) {
        try { (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_ALARM, v, 0) }
        catch (e: Exception) { }
    }
}
