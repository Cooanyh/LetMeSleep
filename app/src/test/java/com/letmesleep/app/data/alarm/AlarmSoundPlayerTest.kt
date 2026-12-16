package com.letmesleep.app.data.alarm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmSoundPlayerTest {

    private class FakeAudioBackend(
        var outputAvailable: Boolean = true,
        var vibrationSuccess: Boolean = true,
        var alarmUri: String? = "content://settings/system/alarm_alert",
        var mediaPlayerBehavior: () -> Boolean = { true },
        var ringtoneBehavior: () -> Boolean = { true },
        var toneGeneratorBehavior: () -> AlarmToneHandle? = {
            object : AlarmToneHandle {
                override fun startTone(): Boolean = true
                override fun stopTone() = Unit
                override fun release() = Unit
            }
        }
    ) : AlarmAudioBackend {
        var stopMediaCalled = 0
        var stopRingtoneCalled = 0
        var stopVibrationCalled = 0

        override fun isAudioOutputAvailable(): Boolean = outputAvailable
        override fun startVibration(): Boolean = vibrationSuccess
        override fun stopVibration() { stopVibrationCalled++ }
        override fun requestAudioFocus(): Boolean = true
        override fun abandonAudioFocus() = Unit
        override fun resolveDefaultAlarmUri(): String? = alarmUri
        override fun startMediaPlayer(uri: String): Boolean = mediaPlayerBehavior()
        override fun stopMediaPlayer() { stopMediaCalled++ }
        override fun startRingtone(uri: String): Boolean = ringtoneBehavior()
        override fun stopRingtone() { stopRingtoneCalled++ }
        override fun createToneGenerator(): AlarmToneHandle? = toneGeneratorBehavior()
    }

    @Test
    fun `1 normal playback via MediaPlayer succeeds and reports observable playing state`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val backend = FakeAudioBackend()
            val player = AlarmSoundPlayer(backend, scope)

            val res = AlarmPlaybackCoordinator.startPlayback(player)
            assertTrue(res.isSuccess)
            assertTrue(player.isPlaying.value)
            assertEquals("MediaPlayer(USAGE_ALARM)", player.lastPlaybackStatus.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `2 primary MediaPlayer fails and fallback Ringtone succeeds`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val backend = FakeAudioBackend(
                mediaPlayerBehavior = { throw IllegalStateException("MediaPlayer prepare error") },
                ringtoneBehavior = { true }
            )
            val player = AlarmSoundPlayer(backend, scope)

            val res = AlarmPlaybackCoordinator.startPlayback(player)
            assertTrue(res.isSuccess)
            assertTrue(player.isPlaying.value)
            assertEquals("Ringtone(USAGE_ALARM)", player.lastPlaybackStatus.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `3 all three playback paths fail returns failure and never sets isPlaying`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val backend = FakeAudioBackend(
                vibrationSuccess = false,
                mediaPlayerBehavior = { throw RuntimeException("mp fail") },
                ringtoneBehavior = { false },
                toneGeneratorBehavior = { throw RuntimeException("tg fail") }
            )
            val player = AlarmSoundPlayer(backend, scope)

            val res = AlarmPlaybackCoordinator.startPlayback(player)
            assertTrue(res.isFailure)
            assertFalse(player.isPlaying.value)
            assertNotNull(player.lastFailureReason.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `4 inner Result failure is NOT masked as outer success`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val backend = FakeAudioBackend(
                mediaPlayerBehavior = { false },
                ringtoneBehavior = { false },
                toneGeneratorBehavior = {
                    object : AlarmToneHandle {
                        override fun startTone(): Boolean = false
                        override fun stopTone() = Unit
                        override fun release() = Unit
                    }
                }
            )
            val player = AlarmSoundPlayer(backend, scope)

            // Previously runCatching { player.startAlarmSound() } returned Result.success(Result.failure(...))
            val res = AlarmPlaybackCoordinator.startPlayback(player)
            assertTrue("Coordinator must unwrap inner Result.failure", res.isFailure)
            assertFalse(player.isPlaying.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `5 outer exception during start is caught as failure with sanitized reason`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val throwingBackend = object : AlarmAudioBackend {
                override fun isAudioOutputAvailable(): Boolean = throw SecurityException("13800138000 blocked")
                override fun startVibration(): Boolean = false
                override fun stopVibration() = Unit
                override fun requestAudioFocus(): Boolean = false
                override fun abandonAudioFocus() = Unit
                override fun resolveDefaultAlarmUri(): String? = null
                override fun startMediaPlayer(uri: String): Boolean = false
                override fun stopMediaPlayer() = Unit
                override fun startRingtone(uri: String): Boolean = false
                override fun stopRingtone() = Unit
                override fun createToneGenerator(): AlarmToneHandle? = null
            }
            val player = AlarmSoundPlayer(throwingBackend, scope)

            val res = AlarmPlaybackCoordinator.startPlayback(player)
            assertTrue(res.isFailure)
            val reason = res.exceptionOrNull()?.message.orEmpty()
            assertFalse(reason.contains("13800138000"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `6 null player or unavailable audio output returns failure`() = runBlocking {
        val nullRes = AlarmPlaybackCoordinator.startPlayback(null)
        assertTrue(nullRes.isFailure)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val backend = FakeAudioBackend(outputAvailable = false)
            val player = AlarmSoundPlayer(backend, scope)
            val res = AlarmPlaybackCoordinator.startPlayback(player)
            assertTrue(res.isFailure)
            assertFalse(player.isPlaying.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `7 vibration success alone does NOT count as audio playback success`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val backend = FakeAudioBackend(
                vibrationSuccess = true,
                alarmUri = null,
                toneGeneratorBehavior = { null }
            )
            val player = AlarmSoundPlayer(backend, scope)

            val res = AlarmPlaybackCoordinator.startPlayback(player)
            assertTrue(player.isVibrating.value)
            assertTrue("Vibration-only must still report audio failure", res.isFailure)
            assertFalse(player.isPlaying.value)
            assertTrue(player.lastPlaybackStatus.value.startsWith("VIBRATION_ONLY"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `8 concurrent user stop during playback start aborts audio cleanly`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val enteredStart = CompletableDeferred<Unit>()
            val allowFinish = CompletableDeferred<Unit>()
            val backend = FakeAudioBackend(
                mediaPlayerBehavior = {
                    enteredStart.complete(Unit)
                    runBlocking { allowFinish.await() }
                    true
                }
            )
            val player = AlarmSoundPlayer(backend, scope)

            val startJob = scope.launch {
                val res = AlarmPlaybackCoordinator.startPlayback(player)
                assertTrue("Concurrent stop must cancel playback start", res.isFailure)
            }

            enteredStart.await()
            val stopJob = scope.launch {
                player.stopAlarmSound()
            }
            // Give stopAlarmSound a moment to record stop epoch before releasing startMediaPlayer
            kotlinx.coroutines.delay(30)
            allowFinish.complete(Unit)

            startJob.join()
            stopJob.join()
            assertFalse(player.isPlaying.value)
            assertTrue(backend.stopMediaCalled >= 1)
        } finally {
            scope.cancel()
        }
    }
}
