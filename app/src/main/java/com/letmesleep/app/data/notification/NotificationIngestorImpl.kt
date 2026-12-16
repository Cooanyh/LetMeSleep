package com.letmesleep.app.data.notification

import androidx.room.withTransaction
import com.letmesleep.app.data.db.AnalysisTaskDao
import com.letmesleep.app.data.db.AnalysisTaskEntity
import com.letmesleep.app.data.db.ConversationEntity
import com.letmesleep.app.data.db.CoverageGapDao
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.db.MessageEntity
import com.letmesleep.app.data.db.NotificationDao
import com.letmesleep.app.data.db.NotificationRecordEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.SenderAliasEntity
import com.letmesleep.app.data.diagnostics.ListenerConnectionTracker
import com.letmesleep.app.data.notification.parser.NotificationParserRegistry
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.model.CapturedMessageView
import com.letmesleep.app.domain.model.ContentVisibility
import com.letmesleep.app.domain.model.ConversationType
import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.NotificationSnapshot
import com.letmesleep.app.domain.model.SourceApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class NotificationIngestorImpl(
    private val selfPackageName: String,
    private val notificationDao: NotificationDao,
    private val restSessionDao: RestSessionDao,
    private val coverageGapDao: CoverageGapDao,
    private val settingsRepository: AppSettingsRepository,
    private val listenerTracker: ListenerConnectionTracker,
    private val cipher: TextCipher,
    private val parserRegistry: NotificationParserRegistry = NotificationParserRegistry(),
    private val analysisTaskDao: AnalysisTaskDao? = null,
    private val database: LetMeSleepDatabase? = null,
    private val onMessagePersisted: (suspend (messageId: String) -> Unit)? = null,
    private val onClearPendingTasks: (suspend () -> Unit)? = null
) : NotificationIngestor {
    private val decryptCache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 256
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<NotificationSnapshot>(capacity = QUEUE_CAPACITY)
    private val ingestMutex = Mutex()

    @Volatile
    private var clearEpoch: Long = 0L

    private val loadedSettings = MutableStateFlow<AppSettings?>(null)

    init {
        scope.launch {
            settingsRepository.settings.collect { latest ->
                loadedSettings.value = latest
            }
        }
        scope.launch {
            for (snapshot in queue) {
                try {
                    processSnapshot(snapshot)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (err: Exception) {
                    runCatching {
                        recordListenerGap(
                            cause = "通知落库失败（${err.javaClass.simpleName}），该条通知未能归档",
                            severity = "HIGH"
                        )
                    }
                }
            }
        }
    }

    override fun enqueue(snapshot: NotificationSnapshot) {
        if (snapshot.packageName == selfPackageName) return
        if (snapshot.isOngoing) return
        if (snapshot.isGroupSummary && snapshot.messagingStyleMessages.isEmpty()) return

        // Fast-path filter only after real DataStore settings have emitted; otherwise defer filtering to processSnapshot
        val settings = loadedSettings.value
        if (settings != null && !isAppEnabled(SourceApp.fromPackage(snapshot.packageName), settings)) {
            return
        }

        val sent = queue.trySend(snapshot)
        if (sent.isFailure) {
            scope.launch {
                recordListenerGap("通知采集队列已满（容量 $QUEUE_CAPACITY），存在溢出缺口", "HIGH")
            }
        }
    }

    private fun isAppEnabled(app: SourceApp, settings: AppSettings): Boolean = when (app) {
        SourceApp.WECHAT -> settings.listenWeChat
        SourceApp.QQ -> settings.listenQq
        SourceApp.OTHER -> settings.listenOther
    }

    private suspend fun awaitRealSettings(): AppSettings =
        loadedSettings.value ?: settingsRepository.settings.first().also { loadedSettings.value = it }

    private suspend fun processSnapshot(snapshot: NotificationSnapshot) {
        val settings = awaitRealSettings()
        val parsed = parserRegistry.parse(snapshot)
        if (!isAppEnabled(parsed.sourceApp, settings)) return

        val epochAtStart = clearEpoch
        val persistedMessageId = ingestMutex.withLock {
            if (clearEpoch != epochAtStart) return@withLock null

            // Deduplicate within recent 10 minutes window
            val isDuplicate = notificationDao.existsRecentFingerprint(
                fingerprint = parsed.fingerprint,
                sinceMillis = snapshot.postedAtMillis - DEDUP_WINDOW_MILLIS
            )
            if (isDuplicate) return@withLock null

            val activeSession = restSessionDao.getActiveSession()
            if (settings.captureOnlyDuringRest && activeSession == null) {
                return@withLock null
            }

            val encryptedRes = cipher.encryptResult(parsed.content)
            if (encryptedRes.isFailure) {
                recordListenerGapLocked(
                    activeSession = activeSession,
                    settings = settings,
                    cause = "通知正文加密失败（${encryptedRes.exceptionOrNull()?.javaClass?.simpleName ?: "CipherError"}），已拒绝明文落库",
                    severity = "HIGH"
                )
                return@withLock null
            }
            val encryptedContent = encryptedRes.getOrThrow()

            val recordId = UUID.randomUUID().toString()
            val messageId = UUID.randomUUID().toString()
            val nowMillis = System.currentTimeMillis()

            val writeBlock: suspend () -> Unit = {
                notificationDao.insertRecord(
                    NotificationRecordEntity(
                        id = recordId,
                        packageName = snapshot.packageName,
                        notificationKey = snapshot.notificationKey,
                        postedAtMillis = snapshot.postedAtMillis,
                        visibility = parsed.contentVisibility.name,
                        parserVersion = parsed.parserVersion
                    )
                )

                val existingConv = notificationDao.findConversation(parsed.sourceApp.name, parsed.conversationKey)
                val conversationId = if (existingConv != null) {
                    existingConv.id
                } else {
                    val candidateId = UUID.randomUUID().toString()
                    val rowId = notificationDao.insertConversationIfAbsent(
                        ConversationEntity(
                            id = candidateId,
                            app = parsed.sourceApp.name,
                            conversationKey = parsed.conversationKey,
                            type = parsed.conversationType.name,
                            displayName = parsed.conversationLabel,
                            identityConfidence = parsed.conversationConfidence.name
                        )
                    )
                    if (rowId == -1L) {
                        notificationDao.findConversation(parsed.sourceApp.name, parsed.conversationKey)?.id ?: candidateId
                    } else {
                        candidateId
                    }
                }

                val senderId: String? = parsed.senderKey?.let { sKey ->
                    val existingSender = notificationDao.findSenderAlias(conversationId, sKey)
                    if (existingSender != null) {
                        existingSender.id
                    } else {
                        val candidateSenderId = UUID.randomUUID().toString()
                        val rowId = notificationDao.insertSenderAliasIfAbsent(
                            SenderAliasEntity(
                                id = candidateSenderId,
                                conversationId = conversationId,
                                senderKey = sKey,
                                displayName = parsed.senderLabel,
                                identityConfidence = parsed.senderConfidence.name,
                                userConfirmed = false
                            )
                        )
                        if (rowId == -1L) {
                            notificationDao.findSenderAlias(conversationId, sKey)?.id ?: candidateSenderId
                        } else {
                            candidateSenderId
                        }
                    }
                }

                notificationDao.insertMessage(
                    MessageEntity(
                        id = messageId,
                        sessionId = activeSession?.id,
                        notificationRecordId = recordId,
                        conversationId = conversationId,
                        senderId = senderId,
                        senderLabel = parsed.senderLabel,
                        contentEncrypted = encryptedContent,
                        visibility = parsed.contentVisibility.name,
                        receivedAtMillis = parsed.receivedAtMillis,
                        fingerprint = parsed.fingerprint
                    )
                )

                // Only create executable analysis tasks while an active rest session exists
                if (activeSession != null) {
                    analysisTaskDao?.insertIfAbsent(
                        AnalysisTaskEntity(
                            messageId = messageId,
                            sessionId = activeSession.id,
                            conversationId = conversationId,
                            state = "PENDING",
                            priority = 0,
                            attempts = 0,
                            lastError = null,
                            createdAtMillis = nowMillis,
                            updatedAtMillis = nowMillis
                        )
                    )
                }
            }

            if (database != null) {
                database.withTransaction { writeBlock() }
            } else {
                writeBlock()
            }

            if (activeSession != null) messageId else null
        }

        listenerTracker.recordCapturedAt(snapshot.postedAtMillis)
        if (persistedMessageId != null && clearEpoch == epochAtStart) {
            onMessagePersisted?.invoke(persistedMessageId)
        }
    }

    override suspend fun recordListenerGap(cause: String, severity: String) {
        val settings = awaitRealSettings()
        val activeSession = restSessionDao.getActiveSession()
        recordListenerGapLocked(activeSession, settings, cause, severity)
    }

    private suspend fun recordListenerGapLocked(
        activeSession: com.letmesleep.app.data.db.RestSessionEntity?,
        settings: AppSettings,
        cause: String,
        severity: String
    ) {
        if (settings.captureOnlyDuringRest && activeSession == null) {
            return
        }
        coverageGapDao.insert(
            CoverageGapEntity(
                id = UUID.randomUUID().toString(),
                sessionId = activeSession?.id,
                startAtMillis = System.currentTimeMillis(),
                endAtMillis = null,
                cause = cause,
                severity = severity
            )
        )
    }

    override fun observeCapturedMessages(): Flow<List<CapturedMessageView>> {
        return combine(
            notificationDao.observeRecentMessages(),
            notificationDao.observeConversations(),
            notificationDao.observeSenderAliases(),
            notificationDao.observeRecentRecords()
        ) { messages, conversations, senders, records ->
            val convMap = conversations.associateBy { it.id }
            val senderMap = senders.associateBy { it.id }
            val recordPkgMap = records.associate { it.id to it.packageName }
            messages.map { msg ->
                val conv = convMap[msg.conversationId]
                val sender = msg.senderId?.let { senderMap[it] }
                val sourceApp = runCatching { SourceApp.valueOf(conv?.app ?: "OTHER") }.getOrDefault(SourceApp.OTHER)
                val pkg = recordPkgMap[msg.notificationRecordId]
                    ?: sourceApp.packageNames.firstOrNull().orEmpty()
                val cacheKey = "${msg.id}:${msg.contentEncrypted.hashCode()}"
                val cachedPlain = synchronized(decryptCache) { decryptCache[cacheKey] }
                val decrypted = cachedPlain ?: (cipher.decrypt(msg.contentEncrypted) ?: "(密钥不可用，无法解密)").also {
                    synchronized(decryptCache) { decryptCache[cacheKey] = it }
                }
                CapturedMessageView(
                    id = msg.id,
                    packageName = pkg,
                    sourceApp = sourceApp,
                    conversationId = msg.conversationId,
                    conversationType = runCatching { ConversationType.valueOf(conv?.type ?: "UNKNOWN") }.getOrDefault(ConversationType.UNKNOWN),
                    conversationLabel = conv?.displayName ?: "未知会话",
                    senderLabel = msg.senderLabel,
                    senderConfidence = runCatching {
                        IdentityConfidence.valueOf(sender?.identityConfidence ?: "UNKNOWN")
                    }.getOrDefault(IdentityConfidence.UNKNOWN),
                    content = decrypted,
                    visibility = runCatching { ContentVisibility.valueOf(msg.visibility) }.getOrDefault(ContentVisibility.PARTIAL),
                    receivedAtMillis = msg.receivedAtMillis
                )
            }
        }.flowOn(Dispatchers.IO)
    }

    override suspend fun clearAllCapturedData() {
        clearEpoch++
        while (queue.tryReceive().isSuccess) {
            // Drain queued snapshots before waiting for any in-flight ingest
        }
        ingestMutex.withLock {
            clearEpoch++
            while (queue.tryReceive().isSuccess) {
                // Drain snapshots queued while waiting for lock
            }
            synchronized(decryptCache) { decryptCache.clear() }
            onClearPendingTasks?.invoke()
            notificationDao.clearAllNotificationData()
            analysisTaskDao?.deleteAll()
            coverageGapDao.deleteAll()
        }
    }

    companion object {
        private const val QUEUE_CAPACITY = 256
        private const val DEDUP_WINDOW_MILLIS = 10 * 60 * 1000L
    }
}
