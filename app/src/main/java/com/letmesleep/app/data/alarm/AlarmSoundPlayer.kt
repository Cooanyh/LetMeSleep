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
import com.letmesleep.app.domain.security.SensitiveTextRedactor
import kotlinx.coroutines.CancellationException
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
import java.util.concurrent.atomic.AtomicLong

interface AlarmToneHandle {
    fun startTone(): Boolean
    fun stopTone()
    fun release()
}

interface AlarmAudioBackend {
    fun isAudioOutputAvailable(): Boolean = true
    fun startVibration(): Boolean
    fun stopVibration()
    fun requestAudioFocus(): Boolean
    fun abandonAudioFocus()
    fun resolveDefaultAlarmUri(): String?
    fun startMediaPlayer(uri: String): Boolean
    fun stopMediaPlayer()
    fun startRingtone(uri: String): Boolean
    fun stopRingtone()
    fun createToneGenerator(): AlarmToneHandle?
}

class DefaultAlarmAudioBackend(private val context: Context) : AlarmAudioBackend {
    private var activeMediaPlayer: MediaPlayer? = null
    private var activeRingtone: Ringtone? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private val audioAttrs: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }

    override fun isAudioOutputAvailable(): Boolean {
        return context.getSystemService(AudioManager::class.java) != null
    }

    override fun startVibration(): Boolean {
        val vibrator = obtainVibrator() ?: return false
        if (!vibrator.hasVibrator()) return false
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
        return true
    }

    override fun stopVibration() {
        runCatching { obtainVibrator()?.cancel() }
    }

    override fun requestAudioFocus(): Boolean {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return false
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(audioAttrs)
            .build()
        val granted = audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        audioFocusRequest = req
        return granted
    }

    override fun abandonAudioFocus() {
        runCatching {
            val audioManager = context.getSystemService(AudioManager::class.java)
            audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        }
        audioFocusRequest = null
    }

    override fun resolveDefaultAlarmUri(): String? {
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        return uri?.toString()
    }

    override fun startMediaPlayer(uri: String): Boolean {
        stopMediaPlayer()
        val parsed = android.net.Uri.parse(uri)
        val mp = MediaPlayer().apply {
            setAudioAttributes(audioAttrs)
            setDataSource(context, parsed)
            isLooping = true
            prepare()
            start()
        }
        activeMediaPlayer = mp
        return runCatching { mp.isPlaying }.getOrDefault(false)
    }

    override fun stopMediaPlayer() {
        runCatching { activeMediaPlayer?.stop() }
        runCatching { activeMediaPlayer?.release() }
        activeMediaPlayer = null
    }

    override fun startRingtone(uri: String): Boolean {
        stopRingtone()
        val parsed = android.net.Uri.parse(uri)
        val ringtone = RingtoneManager.getRingtone(context, parsed) ?: return false
        ringtone.audioAttributes = audioAttrs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ringtone.isLooping = true
        }
        ringtone.play()
        activeRingtone = ringtone
        return runCatching { ringtone.isPlaying }.getOrDefault(true)
    }

    override fun stopRingtone() {
        runCatching { activeRingtone?.stop() }
        activeRingtone = null
    }

    override fun createToneGenerator(): AlarmToneHandle? {
        val tg = ToneGenerator(AudioManager.STREAM_ALARM, 100)
        return object : AlarmToneHandle {
            override fun startTone(): Boolean =
                tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600)

            override fun stopTone() {
                runCatching { tg.stopTone() }
            }

            override fun release() {
                runCatching { tg.release() }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun obtainVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }
    }
}

class AlarmSoundPlayer(
    private val backend: AlarmAudioBackend,
    private val playerScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    constructor(context: Context) : this(DefaultAlarmAudioBackend(context.applicationContext))

    private var activeToneHandle: AlarmToneHandle? = null
    private var toneJob: Job? = null
    private val playEpoch = AtomicLong(0L)
    private val stoppedEpoch = AtomicLong(0L)

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isVibrating = MutableStateFlow(false)
    val isVibrating: StateFlow<Boolean> = _isVibrating.asStateFlow()

    private val _lastPlaybackStatus = MutableStateFlow("IDLE")
    val lastPlaybackStatus: StateFlow<String> = _lastPlaybackStatus.asStateFlow()

    private val _lastFailureReason = MutableStateFlow<String?>(null)
    val lastFailureReason: StateFlow<String?> = _lastFailureReason.asStateFlow()

    fun startAlarmSound(): Result<Unit> {
        val myEpoch = playEpoch.incrementAndGet()
        return startAlarmSoundInternal(myEpoch)
    }

    @Synchronized
    private fun startAlarmSoundInternal(myEpoch: Long): Result<Unit> {
        if (stoppedEpoch.get() >= myEpoch) {
            _isPlaying.value = false
            return Result.failure(CancellationException("PlaybackStoppedBeforeStart"))
        }

        stopHandlesOnly()

        // Vibration is tactile fallback only; never treat vibration success as audio playback success.
        val vibrated = runCatching { backend.startVibration() }.getOrDefault(false)
        _isVibrating.value = vibrated

        if (!backend.isAudioOutputAvailable()) {
            val msg = "AudioOutputUnavailable"
            _isPlaying.value = false
            _lastFailureReason.value = msg
            _lastPlaybackStatus.value = if (vibrated) "VIBRATION_ONLY:$msg" else "ERROR:$msg"
            return Result.failure(IllegalStateException(msg))
        }

        if (stoppedEpoch.get() >= myEpoch) {
            stopHandlesOnly()
            return Result.failure(CancellationException("PlaybackStoppedBeforeAudio"))
        }

        runCatching { backend.requestAudioFocus() }

        val failures = mutableListOf<String>()
        val uri = runCatching { backend.resolveDefaultAlarmUri() }
            .onFailure { err -> failures.add("Uri:${err.javaClass.simpleName}") }
            .getOrNull()

        if (uri != null) {
            val mpRes = runCatching { backend.startMediaPlayer(uri) }
            val mpOk = mpRes.getOrDefault(false)
            if (mpOk) {
                if (stoppedEpoch.get() >= myEpoch) {
                    stopHandlesOnly()
                    return Result.failure(CancellationException("PlaybackStoppedConcurrently"))
                }
                _lastFailureReason.value = null
                _lastPlaybackStatus.value = "MediaPlayer(USAGE_ALARM)"
                _isPlaying.value = true
                runCatching { Log.i(TAG, "Started alarm via MediaPlayer") }
                return Result.success(Unit)
            }
            runCatching { backend.stopMediaPlayer() }
            failures.add("MediaPlayer:${mpRes.exceptionOrNull()?.javaClass?.simpleName ?: "NotPlaying"}")

            val rtRes = runCatching { backend.startRingtone(uri) }
            val rtOk = rtRes.getOrDefault(false)
            if (rtOk) {
                if (stoppedEpoch.get() >= myEpoch) {
                    stopHandlesOnly()
                    return Result.failure(CancellationException("PlaybackStoppedConcurrently"))
                }
                _lastFailureReason.value = null
                _lastPlaybackStatus.value = "Ringtone(USAGE_ALARM)"
                _isPlaying.value = true
                runCatching { Log.i(TAG, "Started alarm via Ringtone fallback") }
                return Result.success(Unit)
            }
            runCatching { backend.stopRingtone() }
            failures.add("Ringtone:${rtRes.exceptionOrNull()?.javaClass?.simpleName ?: "NotPlaying"}")
        } else {
            failures.add("Uri:Null")
        }

        val tgAttempt = runCatching {
            val tg = backend.createToneGenerator() ?: error("ToneGeneratorNull")
            val firstToneStarted = runCatching { tg.startTone() }.getOrElse { err ->
                runCatching { tg.release() }
                throw err
            }
            if (!firstToneStarted) {
                runCatching { tg.release() }
                error("ToneGeneratorStartFalse")
            }
            tg
        }

        val tgHandle = tgAttempt.getOrNull()
        if (tgHandle != null) {
            if (stoppedEpoch.get() >= myEpoch) {
                runCatching { tgHandle.stopTone() }
                runCatching { tgHandle.release() }
                stopHandlesOnly()
                return Result.failure(CancellationException("PlaybackStoppedConcurrently"))
            }
            activeToneHandle = tgHandle
            toneJob = playerScope.launch {
                while (isActive && playEpoch.get() == myEpoch && stoppedEpoch.get() < myEpoch) {
                    delay(1000L)
                    if (!isActive || playEpoch.get() != myEpoch || stoppedEpoch.get() >= myEpoch) break
                    runCatching { tgHandle.startTone() }
                }
            }
            _lastFailureReason.value = null
            _lastPlaybackStatus.value = "ToneGenerator(STREAM_ALARM)"
            _isPlaying.value = true
            runCatching { Log.i(TAG, "Started alarm via ToneGenerator fallback") }
            return Result.success(Unit)
        }

        failures.add("ToneGenerator:${tgAttempt.exceptionOrNull()?.javaClass?.simpleName ?: "Failed"}")
        runCatching { backend.abandonAudioFocus() }
        val sanitized = SensitiveTextRedactor.redact(failures.joinToString("; ")).take(160)
        _isPlaying.value = false
        _lastFailureReason.value = sanitized
        _lastPlaybackStatus.value = if (vibrated) "VIBRATION_ONLY_AUDIO_FAILED" else "ERROR:$sanitized"
        runCatching { Log.e(TAG, "Failed to start alarm audio: $sanitized") }
        return Result.failure(IllegalStateException(sanitized))
    }

    fun stopAlarmSound() {
        // Record cancellation epoch BEFORE acquiring lock so an in-flight start aborts cleanly.
        stoppedEpoch.updateAndGet { prev -> maxOf(prev, playEpoch.get()) }
        stopAlarmSoundSynchronized()
    }

    @Synchronized
    private fun stopAlarmSoundSynchronized() {
        stopHandlesOnly()
        _isVibrating.value = false
        _isPlaying.value = false
    }

    private fun stopHandlesOnly() {
        toneJob?.cancel()
        toneJob = null
        runCatching { activeToneHandle?.stopTone() }
        runCatching { activeToneHandle?.release() }
        activeToneHandle = null

        runCatching { backend.stopMediaPlayer() }
        runCatching { backend.stopRingtone() }
        runCatching { backend.abandonAudioFocus() }
        runCatching { backend.stopVibration() }
    }

    companion object {
        private const val TAG = "AlarmSoundPlayer"
    }
}

object AlarmPlaybackCoordinator {
    /**
     * Invokes [AlarmSoundPlayer.startAlarmSound] without nested Result wrapping,
     * verifies observable playback state and concurrent stop guards, and returns
     * sanitized failure reasons when audio playback did not genuinely start.
     */
    fun startPlayback(
        player: AlarmSoundPlayer?,
        isStopped: () -> Boolean = { false }
    ): Result<String> {
        if (player == null) {
            return Result.failure(IllegalStateException("AudioPlayerUnavailable"))
        }
        if (isStopped()) {
            return Result.failure(CancellationException("StoppedBeforePlayback"))
        }
        val innerResult = try {
            player.startAlarmSound()
        } catch (t: Throwable) {
            Result.failure(t)
        }
        if (innerResult.isFailure) {
            val err = innerResult.exceptionOrNull()
            val sanitized = SensitiveTextRedactor.redact(
                err?.message?.takeIf { it.isNotBlank() } ?: err?.javaClass?.simpleName ?: "AudioStartFailed"
            ).take(160)
            return Result.failure(IllegalStateException(sanitized, err))
        }
        if (isStopped()) {
            player.stopAlarmSound()
            return Result.failure(CancellationException("StoppedDuringPlayback"))
        }
        if (!player.isPlaying.value) {
            val fallbackReason = player.lastFailureReason.value ?: "AudioNotObservablePlaying"
            return Result.failure(IllegalStateException(fallbackReason))
        }
        return Result.success(player.lastPlaybackStatus.value)
    }
}
