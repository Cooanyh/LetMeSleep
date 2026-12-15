package com.letmesleep.app.data.notification

import com.letmesleep.app.domain.model.CapturedMessageView
import com.letmesleep.app.domain.model.NotificationSnapshot
import kotlinx.coroutines.flow.Flow

interface NotificationIngestor {
    fun enqueue(snapshot: NotificationSnapshot)
    suspend fun recordListenerGap(cause: String, severity: String = "HIGH")
    fun observeCapturedMessages(): Flow<List<CapturedMessageView>>
    suspend fun clearAllCapturedData()
}
