package com.letmesleep.app.data.diagnostics

import com.letmesleep.app.domain.model.NotificationSampleItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class ListenerConnectionTracker {
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _lastCapturedAtMillis = MutableStateFlow<Long?>(null)
    val lastCapturedAtMillis: StateFlow<Long?> = _lastCapturedAtMillis.asStateFlow()

    private val _samplingActive = MutableStateFlow(false)
    val samplingActive: StateFlow<Boolean> = _samplingActive.asStateFlow()

    private val _samples = MutableStateFlow<List<NotificationSampleItem>>(emptyList())
    val samples: StateFlow<List<NotificationSampleItem>> = _samples.asStateFlow()

    fun setConnected(connected: Boolean) {
        _isConnected.value = connected
    }

    fun recordCapturedAt(timestampMillis: Long) {
        _lastCapturedAtMillis.value = timestampMillis
    }

    fun setSamplingActive(active: Boolean) {
        _samplingActive.value = active
        if (!active) {
            _samples.value = emptyList()
        }
    }

    fun addSampleIfSampling(item: NotificationSampleItem) {
        if (!_samplingActive.value) return
        _samples.update { current ->
            (listOf(item) + current).distinctBy { it.id }.take(20)
        }
    }

    fun clearSamples() {
        _samples.value = emptyList()
    }
}
