package com.letmesleep.app.data.briefing

import androidx.room.withTransaction
import com.letmesleep.app.data.db.BriefingBookmarkEntity
import com.letmesleep.app.data.db.BriefingDao
import com.letmesleep.app.data.db.BriefingGenerationTaskEntity
import com.letmesleep.app.data.db.BriefingIssueEntity
import com.letmesleep.app.data.db.EventDao
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.domain.briefing.BriefingContent
import com.letmesleep.app.domain.briefing.BriefingGenerationSource
import com.letmesleep.app.domain.briefing.BriefingGenerationState
import com.letmesleep.app.domain.briefing.BriefingIssue
import com.letmesleep.app.domain.policy.RestMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

data class DecryptedBookmarkItem(
    val id: String,
    val sessionId: String,
    val articleId: String,
    val articleTitle: String,
    val category: String,
    val isBookmarked: Boolean,
    val isRead: Boolean,
    val isHandled: Boolean,
    val updatedAtMillis: Long
)

class BriefingRepository(
    private val database: LetMeSleepDatabase? = null,
    private val briefingDao: BriefingDao,
    private val eventDao: EventDao? = database?.eventDao(),
    private val cipher: TextCipher
) {
    private suspend fun <T> runTx(block: suspend () -> T): T {
        return if (database != null) {
            database.withTransaction { block() }
        } else {
            block()
        }
    }
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // Cache decrypted & parsed BriefingContent keyed by sessionId -> Pair(encryptedPayload, parsedContent)
    // so bookmark/read/scroll updates or unrelated issue inserts never re-decrypt/re-parse all issues.
    private val parsedContentCache = ConcurrentHashMap<String, Pair<String, BriefingContent>>()
    private val sessionLocks = ConcurrentHashMap<String, Mutex>()

    suspend fun <T> withSessionLock(sessionId: String, block: suspend () -> T): T {
        val lock = sessionLocks.getOrPut(sessionId) { Mutex() }
        return lock.withLock { block() }
    }

    fun observeAllIssues(): Flow<List<BriefingIssue>> =
        briefingDao.observeAllIssues()
            .map { entities -> entities.mapNotNull(::toDomainIssue) }
            .flowOn(Dispatchers.IO)

    fun observeIssue(sessionId: String): Flow<BriefingIssue?> =
        briefingDao.observeIssueBySessionId(sessionId)
            .map { entity -> entity?.let(::toDomainIssue) }
            .flowOn(Dispatchers.IO)

    fun observeBookmarksForSession(sessionId: String): Flow<Map<String, BriefingBookmarkEntity>> =
        briefingDao.observeBookmarksForSession(sessionId)
            .map { list -> list.associateBy { it.articleId } }

    fun observeAllBookmarkedArticles(): Flow<List<DecryptedBookmarkItem>> =
        briefingDao.observeAllBookmarkedArticles()
            .map { list ->
                list.map { b ->
                    DecryptedBookmarkItem(
                        id = b.id,
                        sessionId = b.sessionId,
                        articleId = b.articleId,
                        articleTitle = cipher.decrypt(b.articleTitleEncrypted) ?: "已加密报道",
                        category = b.category,
                        isBookmarked = b.isBookmarked,
                        isRead = b.isRead,
                        isHandled = b.isHandled,
                        updatedAtMillis = b.updatedAtMillis
                    )
                }
            }
            .flowOn(Dispatchers.IO)

    suspend fun getIssue(sessionId: String): BriefingIssue? = withContext(Dispatchers.IO) {
        briefingDao.getIssueBySessionId(sessionId)?.let(::toDomainIssue)
    }

    suspend fun getAllIssues(): List<BriefingIssue> = withContext(Dispatchers.IO) {
        briefingDao.getAllIssuesSync().mapNotNull(::toDomainIssue)
    }

    /**
     * Resolves the default issue to show when opening the Briefing tab:
     * 1. Most recently ended issue published today;
     * 2. Otherwise the latest historical issue overall (whose actual date will be shown).
     */
    suspend fun getDefaultIssue(todayDateIso: String): BriefingIssue? = withContext(Dispatchers.IO) {
        val todayLatest = briefingDao.getLatestIssueForDate(todayDateIso)
        val chosen = todayLatest ?: briefingDao.getLatestIssueSync()
        chosen?.let(::toDomainIssue)
    }

    suspend fun getLatestUnpresentedSessionId(): String? = withContext(Dispatchers.IO) {
        briefingDao.getLatestUnpresentedIssue()?.sessionId
    }

    suspend fun hasUndecryptableIssue(sessionId: String): Boolean = withContext(Dispatchers.IO) {
        val entity = briefingDao.getIssueBySessionId(sessionId) ?: return@withContext false
        toDomainIssue(entity) == null
    }

    suspend fun saveIssue(issue: BriefingIssue) = withContext(Dispatchers.IO) {
        val encrypted = cipher.encryptResult(json.encodeToString(issue.content)).getOrElse { err ->
            throw IllegalStateException("简报内容加密失败: ${err.message ?: err.javaClass.simpleName}", err)
        }
        briefingDao.upsertIssue(
            BriefingIssueEntity(
                sessionId = issue.sessionId,
                issueNumber = issue.issueNumber,
                publicationDateIso = issue.publicationDateIso,
                yearMonth = issue.yearMonth,
                restMode = issue.restMode.name,
                editionLabel = issue.editionLabel,
                greetingText = issue.greetingText,
                restStartAtMillis = issue.restStartAtMillis,
                restEndAtMillis = issue.restEndAtMillis,
                generatedAtMillis = issue.generatedAtMillis,
                generationState = issue.generationState.name,
                generationSource = issue.generationSource.name,
                contentEncrypted = encrypted,
                isBookmarked = issue.isBookmarked,
                isRead = issue.isRead,
                autoPresentedAtMillis = issue.autoPresentedAtMillis,
                scrollAnchorIndex = issue.scrollAnchorIndex,
                generationRevision = issue.generationRevision,
                lastError = issue.lastError,
                updatedAtMillis = issue.updatedAtMillis
            )
        )
    }

    suspend fun markAutoPresented(sessionId: String, nowMillis: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            briefingDao.markAutoPresented(sessionId, nowMillis)
        }

    suspend fun markRead(sessionId: String, isRead: Boolean = true) = withContext(Dispatchers.IO) {
        briefingDao.updateIssueRead(sessionId, isRead, System.currentTimeMillis())
    }

    suspend fun toggleIssueBookmark(sessionId: String): Boolean = withContext(Dispatchers.IO) {
        val current = briefingDao.getIssueBySessionId(sessionId) ?: return@withContext false
        val next = !current.isBookmarked
        briefingDao.updateIssueBookmarked(sessionId, next, System.currentTimeMillis())
        next
    }

    suspend fun updateScrollAnchor(sessionId: String, anchorIndex: Int) = withContext(Dispatchers.IO) {
        briefingDao.updateScrollAnchor(sessionId, anchorIndex.coerceAtLeast(0))
    }

    suspend fun toggleArticleBookmark(
        sessionId: String,
        articleId: String,
        articleTitle: String,
        category: String
    ): Boolean = withContext(Dispatchers.IO) {
        withSessionLock(sessionId) {
            runTx {
                if (briefingDao.getTaskBySessionId(sessionId)?.state == TASK_STATE_DELETED) {
                    return@runTx false
                }
                val id = "$sessionId:$articleId"
                val existing = briefingDao.getBookmarkById(id)
                val next = !(existing?.isBookmarked ?: false)
                val encTitle = existing?.articleTitleEncrypted ?: cipher.encrypt(articleTitle)
                briefingDao.upsertBookmark(
                    BriefingBookmarkEntity(
                        id = id,
                        sessionId = sessionId,
                        articleId = articleId,
                        articleTitleEncrypted = encTitle,
                        category = category,
                        isBookmarked = next,
                        isRead = existing?.isRead ?: true,
                        isHandled = existing?.isHandled ?: false,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
                next
            }
        }
    }

    suspend fun markArticleRead(
        sessionId: String,
        articleId: String,
        articleTitle: String,
        category: String
    ) = withContext(Dispatchers.IO) {
        withSessionLock(sessionId) {
            runTx {
                if (briefingDao.getTaskBySessionId(sessionId)?.state == TASK_STATE_DELETED) {
                    return@runTx
                }
                val id = "$sessionId:$articleId"
                val existing = briefingDao.getBookmarkById(id)
                if (existing?.isRead == true) return@runTx
                briefingDao.upsertBookmark(
                    BriefingBookmarkEntity(
                        id = id,
                        sessionId = sessionId,
                        articleId = articleId,
                        articleTitleEncrypted = existing?.articleTitleEncrypted ?: cipher.encrypt(articleTitle),
                        category = category,
                        isBookmarked = existing?.isBookmarked ?: false,
                        isRead = true,
                        isHandled = existing?.isHandled ?: false,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    suspend fun markArticleHandled(
        sessionId: String,
        articleId: String,
        articleTitle: String,
        category: String,
        relatedEventIds: List<String>,
        handled: Boolean = true
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        withSessionLock(sessionId) {
            runTx {
                if (briefingDao.getTaskBySessionId(sessionId)?.state == TASK_STATE_DELETED) {
                    return@runTx
                }
                val id = "$sessionId:$articleId"
                val existing = briefingDao.getBookmarkById(id)
                briefingDao.upsertBookmark(
                    BriefingBookmarkEntity(
                        id = id,
                        sessionId = sessionId,
                        articleId = articleId,
                        articleTitleEncrypted = existing?.articleTitleEncrypted ?: cipher.encrypt(articleTitle),
                        category = category,
                        isBookmarked = existing?.isBookmarked ?: false,
                        isRead = true,
                        isHandled = handled,
                        updatedAtMillis = now
                    )
                )
            }
        }
    }

    suspend fun deleteIssue(sessionId: String) = withContext(Dispatchers.IO) {
        withSessionLock(sessionId) {
            val now = System.currentTimeMillis()
            runTx {
                val existingTask = briefingDao.getTaskBySessionId(sessionId)
                val nextRev = (existingTask?.generationRevision ?: 1) + 1
                briefingDao.upsertTask(
                    BriefingGenerationTaskEntity(
                        sessionId = sessionId,
                        state = TASK_STATE_DELETED,
                        generationRevision = nextRev,
                        allowAiRetry = false,
                        attempts = existingTask?.attempts ?: 0,
                        lastError = null,
                        createdAtMillis = existingTask?.createdAtMillis ?: now,
                        updatedAtMillis = now
                    )
                )
                briefingDao.deleteBookmarksForSession(sessionId)
                briefingDao.deleteIssueBySessionId(sessionId)
                parsedContentCache.remove(sessionId)
            }
        }
    }

    suspend fun clearAllBriefingData() = withContext(Dispatchers.IO) {
        parsedContentCache.clear()
        runTx {
            briefingDao.deleteAllBookmarks()
            briefingDao.deleteAllIssues()
            briefingDao.deleteAllTasks()
        }
    }

    /**
     * In-memory search over decrypted issues so sensitive headlines/articles
     * are never indexed in plaintext SQLite tables.
     */
    fun filterIssues(
        issues: List<BriefingIssue>,
        query: String,
        restModeFilter: RestMode? = null,
        yearMonthFilter: String? = null,
        dateIsoFilter: String? = null,
        bookmarkedOnly: Boolean = false,
        hideQuietIssues: Boolean = false
    ): List<BriefingIssue> {
        val q = query.trim()
        return issues.filter { issue ->
            if (restModeFilter != null && issue.restMode != restModeFilter) return@filter false
            if (!yearMonthFilter.isNullOrBlank() && issue.yearMonth != yearMonthFilter) return@filter false
            if (!dateIsoFilter.isNullOrBlank() && issue.publicationDateIso != dateIsoFilter) return@filter false
            if (bookmarkedOnly && !issue.isBookmarked) return@filter false
            if (hideQuietIssues && issue.content.isQuietEdition && !issue.content.guardNote.hasCoverageGaps) return@filter false
            if (q.isBlank()) return@filter true

            val c = issue.content
            c.headline.contains(q, ignoreCase = true) ||
                c.introduction.contains(q, ignoreCase = true) ||
                c.leadArticles.any { it.matchesQuery(q) } ||
                c.sections.any { s -> s.title.contains(q, ignoreCase = true) || s.articles.any { it.matchesQuery(q) } } ||
                c.shortNews.any { it.source.contains(q, ignoreCase = true) || it.summary.contains(q, ignoreCase = true) } ||
                c.todos.any { it.title.contains(q, ignoreCase = true) || it.sourceLabel.contains(q, ignoreCase = true) }
        }
    }

    private fun com.letmesleep.app.domain.briefing.BriefingArticle.matchesQuery(q: String): Boolean {
        return title.contains(q, ignoreCase = true) ||
            (subtitle?.contains(q, ignoreCase = true) == true) ||
            sourceLabel.contains(q, ignoreCase = true) ||
            category.contains(q, ignoreCase = true) ||
            paragraphs.any { it.contains(q, ignoreCase = true) }
    }

    private fun toDomainIssue(entity: BriefingIssueEntity): BriefingIssue? {
        val cached = parsedContentCache[entity.sessionId]
        val content = if (cached != null && cached.first == entity.contentEncrypted) {
            cached.second
        } else {
            val plain = cipher.decryptResult(entity.contentEncrypted).getOrNull() ?: return null
            val parsed = runCatching { json.decodeFromString<BriefingContent>(plain) }.getOrNull() ?: return null
            parsedContentCache[entity.sessionId] = entity.contentEncrypted to parsed
            parsed
        }
        return BriefingIssue(
            sessionId = entity.sessionId,
            issueNumber = entity.issueNumber,
            publicationDateIso = entity.publicationDateIso,
            yearMonth = entity.yearMonth,
            restMode = runCatching { RestMode.valueOf(entity.restMode) }.getOrDefault(RestMode.NIGHT),
            editionLabel = entity.editionLabel,
            greetingText = entity.greetingText,
            restStartAtMillis = entity.restStartAtMillis,
            restEndAtMillis = entity.restEndAtMillis,
            generatedAtMillis = entity.generatedAtMillis,
            generationState = runCatching { BriefingGenerationState.valueOf(entity.generationState) }
                .getOrDefault(BriefingGenerationState.LOCAL_READY),
            generationSource = runCatching { BriefingGenerationSource.valueOf(entity.generationSource) }
                .getOrDefault(BriefingGenerationSource.LOCAL),
            content = content,
            isBookmarked = entity.isBookmarked,
            isRead = entity.isRead,
            autoPresentedAtMillis = entity.autoPresentedAtMillis,
            scrollAnchorIndex = entity.scrollAnchorIndex,
            generationRevision = entity.generationRevision,
            lastError = entity.lastError,
            updatedAtMillis = entity.updatedAtMillis
        )
    }

    companion object {
        const val TASK_STATE_QUEUED = "QUEUED"
        const val TASK_STATE_LOCAL_DONE = "LOCAL_DONE"
        const val TASK_STATE_AI_RUNNING = "AI_RUNNING"
        const val TASK_STATE_COMPLETED = "COMPLETED"
        const val TASK_STATE_FAILED = "FAILED"
        const val TASK_STATE_DELETED = "DELETED"
    }
}
