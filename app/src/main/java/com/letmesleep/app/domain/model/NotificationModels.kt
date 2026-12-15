package com.letmesleep.app.domain.model

enum class SourceApp(val displayName: String, val packageNames: Set<String>) {
    WECHAT("微信", setOf("com.tencent.mm")),
    QQ("QQ", setOf("com.tencent.mobileqq", "com.tencent.tim", "com.tencent.qqlite", "com.tencent.minihd.qq")),
    OTHER("其他应用", emptySet());

    companion object {
        fun fromPackage(pkg: String): SourceApp =
            entries.firstOrNull { pkg in it.packageNames } ?: OTHER
    }
}

enum class ConversationType {
    GROUP,
    PRIVATE,
    OFFICIAL_ACCOUNT,
    MINI_PROGRAM,
    UNKNOWN
}

enum class ContentVisibility {
    FULL,
    PARTIAL,
    MISSING
}

enum class IdentityConfidence {
    CONFIRMED,
    INFERRED,
    UNKNOWN
}

data class MessagingStyleLine(
    val sender: String?,
    val text: String,
    val timestampMillis: Long
)

data class NotificationSnapshot(
    val packageName: String,
    val notificationKey: String,
    val postedAtMillis: Long,
    val title: String?,
    val text: String?,
    val subText: String?,
    val bigText: String?,
    val conversationTitle: String?,
    val isGroupConversation: Boolean,
    val messagingStyleMessages: List<MessagingStyleLine> = emptyList(),
    val category: String? = null,
    val isOngoing: Boolean = false,
    val isGroupSummary: Boolean = false
)

data class ParsedNotification(
    val sourceApp: SourceApp,
    val conversationKey: String,
    val conversationType: ConversationType,
    val conversationLabel: String,
    val conversationConfidence: IdentityConfidence,
    val senderKey: String?,
    val senderLabel: String,
    val senderConfidence: IdentityConfidence,
    val content: String,
    val contentVisibility: ContentVisibility,
    val receivedAtMillis: Long,
    val parserVersion: String,
    val fingerprint: String
)

data class CapturedMessageView(
    val id: String,
    val packageName: String = "",
    val sourceApp: SourceApp,
    val conversationId: String,
    val conversationType: ConversationType,
    val conversationLabel: String,
    val senderLabel: String,
    val senderConfidence: IdentityConfidence,
    val content: String,
    val visibility: ContentVisibility,
    val receivedAtMillis: Long
)
