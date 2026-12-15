package com.letmesleep.app.data.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AlarmSoundPlayer(private val context: Context) {
    private var activeMediaPlayer: MediaPlayer? = null
    private var activeRingtone: Ringtone? = null
    private var activeToneGenerator: ToneGenerator? = null
    private var toneJob: Job? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private val playerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _lastPlaybackStatus = MutableStateFlow("IDLE")
    val lastPlaybackStatus: StateFlow<String> = _lastPlaybackStatus.asStateFlow()

    @Synchronized
    fun startAlarmSound(): Result<Unit> {
        return runCatching {
            stopAlarmSound()

            // Start vibration independently first so audio errors never block tactile wake
            startAlarmVibration()

            val audioManager = context.getSystemService(AudioManager::class.java)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            if (audioManager != null) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(audioAttrs)
                    .build()
                audioManager.requestAudioFocus(req)
                audioFocusRequest = req
            }

            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            if (uri != null) {
                val mpAttempt = runCatching {
                    val mp = MediaPlayer().apply {
                        setAudioAttributes(audioAttrs)
                        setDataSource(context, uri)
                        isLooping = true
                        prepare()
                        start()
                    }
                    activeMediaPlayer = mp
                }
                if (mpAttempt.isSuccess) {
                    _lastPlaybackStatus.value = "MediaPlayer(USAGE_ALARM)"
                    _isPlaying.value = true
                    Log.i(TAG, "Started alarm via MediaPlayer")
                    return@runCatching
                }

                val ringtoneAttempt = runCatching {
                    val ringtone = RingtoneManager.getRingtone(context, uri)
                        ?: error("Ringtone null")
                    ringtone.audioAttributes = audioAttrs
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ringtone.isLooping = true
                    }
                    ringtone.play()
                    activeRingtone = ringtone
                }
                if (ringtoneAttempt.isSuccess) {
                    _lastPlaybackStatus.value = "Ringtone(USAGE_ALARM)"
                    _isPlaying.value = true
                    Log.i(TAG, "Started alarm via Ringtone fallback")
                    return@runCatching
                }
            }

            // Last-resort fallback: ToneGenerator on STREAM_ALARM
            val tg = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            activeToneGenerator = tg
            toneJob = playerScope.launch {
                while (isActive) {
                    runCatching { tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600) }
                    delay(1000L)
                }
            }
            _lastPlaybackStatus.value = "ToneGenerator(STREAM_ALARM)"
            _isPlaying.value = true
            Log.i(TAG, "Started alarm via ToneGenerator fallback")
        }.onFailure { err ->
            _lastPlaybackStatus.value = "ERROR:${err.javaClass.simpleName}"
            Log.e(TAG, "Failed to start alarm sound: ${err.message}")
        }
    }

    @Synchronized
    fun stopAlarmSound() {
        toneJob?.cancel()
        toneJob = null
        runCatching { activeToneGenerator?.stopTone() }
        runCatching { activeToneGenerator?.release() }
        activeToneGenerator = null

        runCatching { activeMediaPlayer?.stop() }
        runCatching { activeMediaPlayer?.release() }
        activeMediaPlayer = null

        runCatching { activeRingtone?.stop() }
        activeRingtone = null

        runCatching {
            val audioManager = context.getSystemService(AudioManager::class.java)
            audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        }
        audioFocusRequest = null
        stopAlarmVibration()
        _isPlaying.value = false
    }

    private fun startAlarmVibration() {
        runCatching {
            val vibrator = obtainVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            val pattern = longArrayOf(0L, 600L, 400L)
            val effect = VibrationEffect.createWaveform(pattern, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(
                    effect,
                    VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build()
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect)
            }
        }
    }

    private fun stopAlarmVibration() {
        runCatching { obtainVibrator()?.cancel() }
    }

    @Suppress("DEPRECATION")
    private fun obtainVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }
    }

    companion object {
        private const val TAG = "AlarmSoundPlayer"
    }
}
