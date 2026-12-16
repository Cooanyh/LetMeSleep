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
    override val parserVersion: String = "wechat-v4"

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
        val cleanedBody = stripWeChatBodyPrefixes(effectiveBody)

        val isMiniProgram = WECHAT_MINI_PROGRAM_MARKERS.any { cleanedTitle.contains(it) } ||
            cleanedBody.startsWith("[小程序]")
        val isOfficialAccount = !isMiniProgram && WECHAT_OFFICIAL_MARKERS.any {
            cleanedTitle.contains(it)
        }

        // Prioritize explicit group metadata (and narrow explicit group title suffix for ROMs dropping flag)
        val hasGroupSignal = snapshot.isGroupConversation ||
            convTitle != null ||
            styleLast?.sender?.isNotBlank() == true ||
            (GROUP_TITLE_HINT_REGEX.containsMatchIn(cleanedTitle) && !isHiddenPlaceholder && hasLikelySenderPrefix(cleanedBody))
        val isGroup = !isMiniProgram && !isOfficialAccount && hasGroupSignal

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
        var finalContent = cleanedBody

        if (styleLast?.sender?.isNotBlank() == true) {
            senderLabel = stripWeChatBodyPrefixes(styleLast.sender.trim())
            // Display name only, never verified account ID across groups
            senderConfidence = IdentityConfidence.INFERRED
        } else if (conversationType == ConversationType.GROUP && !isHiddenPlaceholder) {
            val colonIdx = indexOfSenderColon(cleanedBody)
            if (colonIdx > 0 && colonIdx < 32) {
                senderLabel = cleanedBody.substring(0, colonIdx).trim()
                finalContent = cleanedBody.substring(colonIdx + 1).trim()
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
        val effectiveTimestamp = styleLast?.timestampMillis ?: snapshot.postedAtMillis
        val fingerprint = buildDedupFingerprint(
            packageName = snapshot.packageName,
            notificationKey = snapshot.notificationKey,
            convKey = convKey,
            senderLabel = senderLabel,
            content = finalContent,
            timestampMillis = effectiveTimestamp
        )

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
    override val parserVersion: String = "qq-v3"

    override fun supports(packageName: String): Boolean =
        SourceApp.fromPackage(packageName) == SourceApp.QQ

    override fun parse(snapshot: NotificationSnapshot): ParsedNotification {
        val rawTitle = snapshot.title?.trim().orEmpty()
        val rawBody = (snapshot.bigText ?: snapshot.text)?.trim().orEmpty()
        val styleLast = snapshot.messagingStyleMessages.lastOrNull()
        val effectiveBody = styleLast?.text?.trim()?.takeIf { it.isNotEmpty() } ?: rawBody

        val isHiddenPlaceholder = effectiveBody.isBlank() ||
            HIDDEN_PATTERNS.any { it.containsMatchIn(effectiveBody) }

        val convTitle = snapshot.conversationTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { stripQqUnreadSuffix(stripUnreadPrefix(it)) }
        val cleanedTitle = stripQqUnreadSuffix(stripUnreadPrefix(rawTitle))
        val cleanedBody = stripWeChatBodyPrefixes(effectiveBody)

        val isMiniProgram = QQ_MINI_PROGRAM_MARKERS.any { cleanedTitle.contains(it) } ||
            cleanedBody.startsWith("[小程序]")
        val isOfficialAccount = !isMiniProgram && QQ_OFFICIAL_MARKERS.any {
            cleanedTitle.contains(it)
        }

        val isGenericAppTitle = cleanedTitle.equals("QQ", ignoreCase = true) ||
            cleanedTitle.equals("TIM", ignoreCase = true)
        val genericGroupMatch = if (isGenericAppTitle && convTitle == null && !isHiddenPlaceholder) {
            QQ_GENERIC_GROUP_BODY_REGEX.matchEntire(cleanedBody)
        } else {
            null
        }
        val genericPrivateHasSender = isGenericAppTitle &&
            convTitle == null &&
            genericGroupMatch == null &&
            !isHiddenPlaceholder &&
            hasLikelySenderPrefix(cleanedBody)

        val isGroup = !isMiniProgram && !isOfficialAccount && !genericPrivateHasSender && (
            snapshot.isGroupConversation ||
                convTitle != null ||
                styleLast?.sender?.isNotBlank() == true ||
                genericGroupMatch != null ||
                (GROUP_TITLE_HINT_REGEX.containsMatchIn(cleanedTitle) && !isHiddenPlaceholder && hasLikelySenderPrefix(cleanedBody))
            )

        val (conversationType, conversationLabel) = when {
            isMiniProgram -> ConversationType.MINI_PROGRAM to (cleanedTitle.ifEmpty { "QQ小程序/服务通知" })
            isOfficialAccount -> ConversationType.OFFICIAL_ACCOUNT to (cleanedTitle.ifEmpty { "QQ公众号/服务号" })
            genericGroupMatch != null -> ConversationType.GROUP to genericGroupMatch.groupValues[1].trim()
            genericPrivateHasSender -> {
                val idx = indexOfSenderColon(cleanedBody)
                ConversationType.PRIVATE to cleanedBody.substring(0, idx).trim()
            }
            isGroup && convTitle != null -> ConversationType.GROUP to convTitle
            isGroup && cleanedTitle.isNotEmpty() -> ConversationType.GROUP to cleanedTitle
            cleanedTitle.isNotEmpty() -> ConversationType.PRIVATE to cleanedTitle
            else -> ConversationType.UNKNOWN to "未知QQ会话"
        }

        var senderLabel = "未知"
        var senderConfidence = IdentityConfidence.UNKNOWN
        var finalContent = cleanedBody

        if (styleLast?.sender?.isNotBlank() == true) {
            senderLabel = styleLast.sender.trim()
            senderConfidence = IdentityConfidence.INFERRED
        } else if (genericGroupMatch != null) {
            senderLabel = genericGroupMatch.groupValues[2].trim()
            finalContent = genericGroupMatch.groupValues[3].trim()
            senderConfidence = IdentityConfidence.INFERRED
        } else if (genericPrivateHasSender) {
            val idx = indexOfSenderColon(cleanedBody)
            senderLabel = cleanedBody.substring(0, idx).trim()
            finalContent = cleanedBody.substring(idx + 1).trim()
            senderConfidence = IdentityConfidence.INFERRED
        } else if (conversationType == ConversationType.GROUP && !isHiddenPlaceholder) {
            val colonIdx = indexOfSenderColon(cleanedBody)
            if (colonIdx > 0 && colonIdx < 32) {
                senderLabel = cleanedBody.substring(0, colonIdx).trim()
                finalContent = cleanedBody.substring(colonIdx + 1).trim()
                senderConfidence = IdentityConfidence.INFERRED
            }
        } else if (conversationType in setOf(ConversationType.PRIVATE, ConversationType.OFFICIAL_ACCOUNT, ConversationType.MINI_PROGRAM) && conversationLabel.isNotEmpty()) {
            senderLabel = conversationLabel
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
        val effectiveTimestamp = styleLast?.timestampMillis ?: snapshot.postedAtMillis
        val fingerprint = buildDedupFingerprint(
            packageName = snapshot.packageName,
            notificationKey = snapshot.notificationKey,
            convKey = convKey,
            senderLabel = senderLabel,
            content = finalContent,
            timestampMillis = effectiveTimestamp
        )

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
        private val QQ_GENERIC_GROUP_BODY_REGEX = Regex("""^(.+?)[(\（]([^()（）]{1,32})[)\）][:：]\s*(.+)$""")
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
        val fingerprint = buildDedupFingerprint(
            packageName = snapshot.packageName,
            notificationKey = snapshot.notificationKey,
            convKey = convKey,
            senderLabel = "未知",
            content = body,
            timestampMillis = snapshot.postedAtMillis
        )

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

private fun stripWeChatBodyPrefixes(raw: String): String {
    var current = raw.trim()
    val prefixRegex = Regex("""^(\[\d+条\]|\[有人@我\]|\[@所有人\]|\[草稿\]|\[\d+个联系人\])\s*""")
    while (true) {
        val stripped = current.replace(prefixRegex, "").trim()
        if (stripped == current) break
        current = stripped
    }
    return current
}

private fun stripQqUnreadSuffix(raw: String): String =
    raw.replace(Regex("""\s*[(\（]\d+(?:条新消息|条消息|条)?[)\）]$"""), "").trim()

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
    if (prefix.contains('\n') || prefix.contains('\r')) return false
    if (prefix.startsWith("【") || prefix.startsWith("《")) return false
    // Reject timestamps like "14:30 开会" or "明天 9:00 交报告"
    if (prefix.last().isDigit() && rest.length >= 2 && rest[0].isDigit() && rest[1].isDigit()) {
        return false
    }
    val lowerPrefix = prefix.lowercase()
    if (lowerPrefix in NON_SENDER_PREFIXES) return false
    if (rest.startsWith("//")) return false
    return true
}

private val NON_SENDER_PREFIXES = setOf(
    "http", "https", "ftp", "mailto", "tel",
    "通知", "温馨提示", "提示", "注意", "地点", "时间", "链接", "回复",
    "re", "fw", "fwd"
)

private val GROUP_TITLE_HINT_REGEX =
    Regex("""(?:群|工作组|项目组|通知组|讨论组|委员会)(?:[（(][^()（）]{1,12}[)）])?$""")

private fun buildDedupFingerprint(
    packageName: String,
    notificationKey: String,
    convKey: String,
    senderLabel: String,
    content: String,
    timestampMillis: Long
): String = sha256("$packageName|$notificationKey|$convKey|$senderLabel|$content|$timestampMillis")

private fun sha256(input: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}
