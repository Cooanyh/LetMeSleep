package com.letmesleep.app.data.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AlarmSoundPlayer(private val context: Context) {
    private var activeRingtone: Ringtone? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    @Synchronized
    fun startAlarmSound(): Result<Unit> {
        return runCatching {
            stopAlarmSound()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: error("系统未提供可用铃声 URI")

            val ringtone = RingtoneManager.getRingtone(context, uri)
                ?: error("无法创建 Ringtone 实例")

            ringtone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                ringtone.isLooping = true
            }
            ringtone.play()
            activeRingtone = ringtone
            _isPlaying.value = true
        }
    }

    @Synchronized
    fun stopAlarmSound() {
        runCatching {
            activeRingtone?.stop()
        }
        activeRingtone = null
        _isPlaying.value = false
    }
}
