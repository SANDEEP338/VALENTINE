package app.wristline

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager

/** Rings and buzzes the watch until stopped, or for a minute. */
class FindAlarm(private val context: Context, private val main: Handler, private val onStopped: () -> Unit) {
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private var player: MediaPlayer? = null
    var ringing = false
        private set
    private val timeout = Runnable { stop() }

    fun start() {
        if (ringing) return
        ringing = true
        vibrator.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 500, 300), 0),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
        )
        // The alarm stream still sounds when the watch is muted. Buzzing alone if there is no tone.
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                setDataSource(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                isLooping = true
                prepare()
                start()
            }
        }.getOrNull()
        Presenter.find(context, true)
        main.postDelayed(timeout, 60_000)
    }

    fun stop() {
        if (!ringing) return
        ringing = false
        main.removeCallbacks(timeout)
        vibrator.cancel()
        player?.release()
        player = null
        Presenter.find(context, false)
        onStopped()
    }
}
