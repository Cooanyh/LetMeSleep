package com.letmesleep.app.data.notification.parser

import com.letmesleep.app.domain.model.ContentVisibility
import com.letmesleep.app.domain.model.ConversationType
import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.NotificationSnapshot
import com.letmesleep.app.domain.model.ParsedNotification
import com.letmesleep.app.domain.model.SourceApp
import java.security.MessageDigest

interface NotificationParser {
    val parserVersion: String
    fun supports(packageName: String): Boolean
    fun parse(snapshot: NotificationSnapshot): ParsedNotification
}

class WeChatNotificationParser : NotificationParser {
    override val parserVersion: String = "wechat-v3"

    override fun supports(packageName: String): Boolean = packageName == "com.tencent.mm"

    override fun parse(snapshot: NotificationSnapshot): ParsedNotification {
        val rawTitle = snapshot.title?.trim().orEmpty()
        val rawBody = (snapshot.bigText ?: snapshot.text)?.trim().orEmpty()
        val styleLast = snapshot.messagingStyleMessages.lastOrNull()

        val effectiveBody = when {
            styleLast != null && styleLast.text.isNotBlank() -> styleLast.text.trim()
            rawBody.isNotBlank() -> rawBody
            else -> ""
        }

        // Check hidden/folded/summary placeholders
        val isHiddenPlaceholder = effectiveBody.isBlank() ||
            HIDDEN_PATTERNS.any { it.containsMatchIn(effectiveBody) }

        val convTitle = snapshot.conversationTitle?.trim()?.takeIf { it.isNotEmpty() }
        val cleanedTitle = stripUnreadPrefix(rawTitle)

        val isMiniProgram = WECHAT_MINI_PROGRAM_MARKERS.any {
            cleanedTitle.contains(it) || effectiveBody.contains(it)
        }
        val isOfficialAccount = !isMiniProgram && WECHAT_OFFICIAL_MARKERS.any {
            cleanedTitle.contains(it) || effectiveBody.contains(it)
        }

        // Detect group vs private (supports single un-folded group message like "发信人: 内容")
        val isGroup = !isMiniProgram && !isOfficialAccount && (
            snapshot.isGroupConversation ||
                convTitle != null ||
                GROUP_PREFIX_REGEX.containsMatchIn(rawTitle) ||
                (!isHiddenPlaceholder && hasLikelySenderPrefix(effectiveBody))
            )

        val (conversationType, conversationLabel) = when {
            isMiniProgram -> ConversationType.MINI_PROGRAM to (cleanedTitle.ifEmpty { "微信服务通知/小程序" })
            isOfficialAccount -> ConversationType.OFFICIAL_ACCOUNT to (cleanedTitle.ifEmpty { "微信公众号/订阅号" })
            isGroup && convTitle != null -> ConversationType.GROUP to stripUnreadPrefix(convTitle)
            isGroup && cleanedTitle.isNotEmpty() -> ConversationType.GROUP to cleanedTitle
            cleanedTitle.isNotEmpty() -> ConversationType.PRIVATE to cleanedTitle
            else -> ConversationType.UNKNOWN to "未知微信会话"
        }

        // Extract sender in group chat: "发信人: 正文" or MessagingStyle sender
        var senderLabel = "未知发信人"
        var senderConfidence = IdentityConfidence.UNKNOWN
        var finalContent = effectiveBody

        if (styleLast?.sender?.isNotBlank() == true) {
            senderLabel = styleLast.sender.trim()
            // Display name only, never verified account ID across groups
            senderConfidence = IdentityConfidence.INFERRED
        } else if (conversationType == ConversationType.GROUP && !isHiddenPlaceholder) {
            val colonIdx = indexOfSenderColon(effectiveBody)
            if (colonIdx > 0 && colonIdx < 32) {
                senderLabel = effectiveBody.substring(0, colonIdx).trim()
                finalContent = effectiveBody.substring(colonIdx + 1).trim()
                senderConfidence = IdentityConfidence.INFERRED
            }
        } else if (conversationType in setOf(ConversationType.PRIVATE, ConversationType.OFFICIAL_ACCOUNT, ConversationType.MINI_PROGRAM) && cleanedTitle.isNotEmpty()) {
            senderLabel = cleanedTitle
            senderConfidence = IdentityConfidence.INFERRED
        }

        if (senderLabel == "未知发信人" || senderLabel.isBlank()) {
            senderLabel = "未知"
            senderConfidence = IdentityConfidence.UNKNOWN
        }

        val visibility = when {
            isHiddenPlaceholder && rawTitle.isBlank() -> ContentVisibility.MISSING
            isHiddenPlaceholder -> ContentVisibility.PARTIAL
            finalContent.isNotBlank() && conversationLabel != "未知微信会话" -> ContentVisibility.FULL
            else -> ContentVisibility.PARTIAL
        }

        val convKey = "wechat:${conversationType.name}:${conversationLabel}"
        val senderKey = if (senderConfidence == IdentityConfidence.UNKNOWN) null else "wechat_name:$senderLabel"
        val fingerprint = sha256("${snapshot.packageName}|${snapshot.notificationKey}|$convKey|$senderLabel|$finalContent|${snapshot.postedAtMillis / 2000}")

        return ParsedNotification(
            sourceApp = SourceApp.WECHAT,
            conversationKey = convKey,
            conversationType = conversationType,
            conversationLabel = conversationLabel,
            conversationConfidence = if (conversationType == ConversationType.UNKNOWN) IdentityConfidence.UNKNOWN else IdentityConfidence.INFERRED,
            senderKey = senderKey,
            senderLabel = senderLabel,
            senderConfidence = senderConfidence,
            content = finalContent,
            contentVisibility = visibility,
            receivedAtMillis = snapshot.postedAtMillis,
            parserVersion = parserVersion,
            fingerprint = fingerprint
        )
    }

    companion object {
        private val GROUP_PREFIX_REGEX = Regex("""^\[\d+条\]\s*""")
        private val WECHAT_MINI_PROGRAM_MARKERS = listOf(
            "服务通知", "[小程序]", "小程序", "微信支付", "群待办", "微信运动", "服务消息"
        )
        private val WECHAT_OFFICIAL_MARKERS = listOf(
            "订阅号消息", "订阅号", "公众号", "微信团队", "腾讯新闻"
        )
        private val HIDDEN_PATTERNS = listOf(
            Regex("""^你收到了一条微信消息$"""),
            Regex("""^\d+个联系人发来\d+条消息$"""),
            Regex("""^收到\d+条新消息$""")
        )
    }
}

class QqNotificationParser : NotificationParser {
    override val parserVersion: String = "qq-v2"

    override fun supports(packageName: String): Boolean =
        packageName == "com.tencent.mobileqq" || packageName == "com.tencent.tim"

    override fun parse(snapshot: NotificationSnapshot): ParsedNotification {
        val rawTitle = snapshot.title?.trim().orEmpty()
        val rawBody = (snapshot.bigText ?: snapshot.text)?.trim().orEmpty()
        val styleLast = snapshot.messagingStyleMessages.lastOrNull()
        val effectiveBody = styleLast?.text?.trim()?.takeIf { it.isNotEmpty() } ?: rawBody

        val isHiddenPlaceholder = effectiveBody.isBlank() ||
            HIDDEN_PATTERNS.any { it.containsMatchIn(effectiveBody) }

        val convTitle = snapshot.conversationTitle?.trim()?.takeIf { it.isNotEmpty() }
        val cleanedTitle = stripUnreadPrefix(rawTitle)

        val isMiniProgram = QQ_MINI_PROGRAM_MARKERS.any {
            cleanedTitle.contains(it) || effectiveBody.contains(it)
        }
        val isOfficialAccount = !isMiniProgram && QQ_OFFICIAL_MARKERS.any {
            cleanedTitle.contains(it) || effectiveBody.contains(it)
        }

        // QQ group notifications often format title as "群名" and text as "发信人: 消息" or title "群名(人数)"
        val isGroup = !isMiniProgram && !isOfficialAccount && (
            snapshot.isGroupConversation ||
                convTitle != null ||
                QQ_GROUP_COUNT_REGEX.containsMatchIn(cleanedTitle) ||
                (!isHiddenPlaceholder && hasLikelySenderPrefix(effectiveBody))
            )

        val (conversationType, conversationLabel) = when {
            isMiniProgram -> ConversationType.MINI_PROGRAM to (cleanedTitle.ifEmpty { "QQ小程序/服务通知" })
            isOfficialAccount -> ConversationType.OFFICIAL_ACCOUNT to (cleanedTitle.ifEmpty { "QQ公众号/服务号" })
            isGroup && convTitle != null -> ConversationType.GROUP to stripUnreadPrefix(convTitle)
            isGroup && cleanedTitle.isNotEmpty() -> ConversationType.GROUP to cleanedTitle
            cleanedTitle.isNotEmpty() -> ConversationType.PRIVATE to cleanedTitle
            else -> ConversationType.UNKNOWN to "未知QQ会话"
        }

        var senderLabel = "未知"
        var senderConfidence = IdentityConfidence.UNKNOWN
        var finalContent = effectiveBody

        if (styleLast?.sender?.isNotBlank() == true) {
            senderLabel = styleLast.sender.trim()
            senderConfidence = IdentityConfidence.INFERRED
        } else if (conversationType == ConversationType.GROUP && !isHiddenPlaceholder) {
            val colonIdx = indexOfSenderColon(effectiveBody)
            if (colonIdx > 0 && colonIdx < 32) {
                senderLabel = effectiveBody.substring(0, colonIdx).trim()
                finalContent = effectiveBody.substring(colonIdx + 1).trim()
                senderConfidence = IdentityConfidence.INFERRED
            }
        } else if (conversationType in setOf(ConversationType.PRIVATE, ConversationType.OFFICIAL_ACCOUNT, ConversationType.MINI_PROGRAM) && cleanedTitle.isNotEmpty()) {
            senderLabel = cleanedTitle
            senderConfidence = IdentityConfidence.INFERRED
        }

        if (senderLabel.isBlank() || senderLabel == "未知") {
            senderLabel = "未知"
            senderConfidence = IdentityConfidence.UNKNOWN
        }

        val visibility = when {
            isHiddenPlaceholder && rawTitle.isBlank() -> ContentVisibility.MISSING
            isHiddenPlaceholder -> ContentVisibility.PARTIAL
            finalContent.isNotBlank() && conversationLabel != "未知QQ会话" -> ContentVisibility.FULL
            else -> ContentVisibility.PARTIAL
        }

        val convKey = "qq:${conversationType.name}:$conversationLabel"
        val senderKey = if (senderConfidence == IdentityConfidence.UNKNOWN) null else "qq_name:$senderLabel"
        val fingerprint = sha256("${snapshot.packageName}|${snapshot.notificationKey}|$convKey|$senderLabel|$finalContent|${snapshot.postedAtMillis / 2000}")

        return ParsedNotification(
            sourceApp = SourceApp.QQ,
            conversationKey = convKey,
            conversationType = conversationType,
            conversationLabel = conversationLabel,
            conversationConfidence = if (conversationType == ConversationType.UNKNOWN) IdentityConfidence.UNKNOWN else IdentityConfidence.INFERRED,
            senderKey = senderKey,
            senderLabel = senderLabel,
            senderConfidence = senderConfidence,
            content = finalContent,
            contentVisibility = visibility,
            receivedAtMillis = snapshot.postedAtMillis,
            parserVersion = parserVersion,
            fingerprint = fingerprint
        )
    }

    companion object {
        private val QQ_GROUP_COUNT_REGEX = Regex("""\(\d+\)$""")
        private val QQ_MINI_PROGRAM_MARKERS = listOf(
            "QQ小程序", "[小程序]", "服务通知", "QQ钱包", "QQ邮箱提醒"
        )
        private val QQ_OFFICIAL_MARKERS = listOf(
            "订阅号", "公众号", "服务号", "腾讯新闻", "QQ看点"
        )
        private val HIDDEN_PATTERNS = listOf(
            Regex("""^你有\d+条新消息$"""),
            Regex("""^QQ收到新消息$""")
        )
    }
}

class GenericNotificationParser : NotificationParser {
    override val parserVersion: String = "generic-v1"

    override fun supports(packageName: String): Boolean = true

    override fun parse(snapshot: NotificationSnapshot): ParsedNotification {
        val title = snapshot.title?.trim().orEmpty()
        val body = (snapshot.bigText ?: snapshot.text)?.trim().orEmpty()
        val visibility = when {
            title.isNotEmpty() && body.isNotEmpty() -> ContentVisibility.FULL
            title.isNotEmpty() || body.isNotEmpty() -> ContentVisibility.PARTIAL
            else -> ContentVisibility.MISSING
        }
        val convLabel = title.ifEmpty { snapshot.packageName }
        val convKey = "other:${snapshot.packageName}:$convLabel"
        val fingerprint = sha256("${snapshot.packageName}|${snapshot.notificationKey}|$convKey|$body|${snapshot.postedAtMillis / 2000}")

        return ParsedNotification(
            sourceApp = SourceApp.fromPackage(snapshot.packageName),
            conversationKey = convKey,
            conversationType = if (snapshot.isGroupConversation) ConversationType.GROUP else ConversationType.UNKNOWN,
            conversationLabel = convLabel,
            conversationConfidence = IdentityConfidence.UNKNOWN,
            senderKey = null,
            senderLabel = "未知",
            senderConfidence = IdentityConfidence.UNKNOWN,
            content = body,
            contentVisibility = visibility,
            receivedAtMillis = snapshot.postedAtMillis,
            parserVersion = parserVersion,
            fingerprint = fingerprint
        )
    }
}

class NotificationParserRegistry(
    private val parsers: List<NotificationParser> = listOf(
        WeChatNotificationParser(),
        QqNotificationParser(),
        GenericNotificationParser()
    )
) {
    fun parse(snapshot: NotificationSnapshot): ParsedNotification {
        val parser = parsers.firstOrNull { it.supports(snapshot.packageName) }
            ?: GenericNotificationParser()
        return parser.parse(snapshot)
    }
}

private fun stripUnreadPrefix(raw: String): String =
    raw.replace(Regex("""^\[\d+条\]\s*"""), "").trim()

private fun indexOfSenderColon(text: String): Int {
    val half = text.indexOf(':')
    val full = text.indexOf('：')
    return when {
        half > 0 && full > 0 -> minOf(half, full)
        half > 0 -> half
        full > 0 -> full
        else -> -1
    }
}

private fun hasLikelySenderPrefix(body: String): Boolean {
    val colonIdx = indexOfSenderColon(body)
    if (colonIdx !in 1..31) return false
    val prefix = body.substring(0, colonIdx).trim()
    val rest = body.substring(colonIdx + 1).trim()
    if (prefix.isEmpty() || rest.isEmpty()) return false
    val lowerPrefix = prefix.lowercase()
    if (lowerPrefix in setOf("http", "https", "ftp", "mailto", "tel")) return false
    if (rest.startsWith("//")) return false
    return true
}

private fun sha256(input: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}
