package com.letmesleep.app.data.notification.parser

import com.letmesleep.app.domain.model.ContentVisibility
import com.letmesleep.app.domain.model.ConversationType
import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.MessagingStyleLine
import com.letmesleep.app.domain.model.NotificationSnapshot
import com.letmesleep.app.domain.model.SourceApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationParserTest {
    private val registry = NotificationParserRegistry()

    @Test
    fun `wechat private message parses full visibility`() {
        val snapshot = NotificationSnapshot(
            packageName = "com.tencent.mm",
            notificationKey = "0|com.tencent.mm|101|null|1001",
            postedAtMillis = 1_700_000_000_000L,
            title = "张三",
            text = "明早7点前把表格发我",
            subText = null,
            bigText = null,
            conversationTitle = null,
            isGroupConversation = false
        )

        val parsed = registry.parse(snapshot)
        assertEquals(SourceApp.WECHAT, parsed.sourceApp)
        assertEquals(ConversationType.PRIVATE, parsed.conversationType)
        assertEquals("张三", parsed.conversationLabel)
        assertEquals("张三", parsed.senderLabel)
        assertEquals("明早7点前把表格发我", parsed.content)
        assertEquals(ContentVisibility.FULL, parsed.contentVisibility)
    }

    @Test
    fun `wechat group message extracts group and sender`() {
        val snapshot = NotificationSnapshot(
            packageName = "com.tencent.mm",
            notificationKey = "0|com.tencent.mm|102|null|1001",
            postedAtMillis = 1_700_000_000_000L,
            title = "[3条] 班级通知群",
            text = "班长: 今晚11点前提交实习表",
            subText = null,
            bigText = null,
            conversationTitle = null,
            isGroupConversation = false
        )

        val parsed = registry.parse(snapshot)
        assertEquals(SourceApp.WECHAT, parsed.sourceApp)
        assertEquals(ConversationType.GROUP, parsed.conversationType)
        assertEquals("班级通知群", parsed.conversationLabel)
        assertEquals("班长", parsed.senderLabel)
        assertEquals("今晚11点前提交实习表", parsed.content)
        assertEquals(ContentVisibility.FULL, parsed.contentVisibility)
        assertNotNull(parsed.senderKey)
    }

    @Test
    fun `wechat hidden notification marks partial and unknown sender`() {
        val snapshot = NotificationSnapshot(
            packageName = "com.tencent.mm",
            notificationKey = "0|com.tencent.mm|103|null|1001",
            postedAtMillis = 1_700_000_000_000L,
            title = "微信",
            text = "你收到了一条微信消息",
            subText = null,
            bigText = null,
            conversationTitle = null,
            isGroupConversation = false
        )

        val parsed = registry.parse(snapshot)
        assertEquals(ContentVisibility.PARTIAL, parsed.contentVisibility)
    }

    @Test
    fun `qq group message with MessagingStyle parses sender`() {
        val snapshot = NotificationSnapshot(
            packageName = "com.tencent.mobileqq",
            notificationKey = "0|com.tencent.mobileqq|201|null|1001",
            postedAtMillis = 1_700_000_000_000L,
            title = "项目开发群",
            text = "李四: 服务器告警了",
            subText = null,
            bigText = null,
            conversationTitle = "项目开发群",
            isGroupConversation = true,
            messagingStyleMessages = listOf(
                MessagingStyleLine(sender = "李四", text = "服务器告警了", timestampMillis = 1_700_000_000_000L)
            )
        )

        val parsed = registry.parse(snapshot)
        assertEquals(SourceApp.QQ, parsed.sourceApp)
        assertEquals(ConversationType.GROUP, parsed.conversationType)
        assertEquals("项目开发群", parsed.conversationLabel)
        assertEquals("李四", parsed.senderLabel)
        assertEquals("服务器告警了", parsed.content)
        assertEquals(ContentVisibility.FULL, parsed.contentVisibility)
    }

    @Test
    fun `generic fallback marks unknown sender`() {
        val snapshot = NotificationSnapshot(
            packageName = "com.example.chat",
            notificationKey = "k1",
            postedAtMillis = 1_700_000_000_000L,
            title = "通知",
            text = "测试内容",
            subText = null,
            bigText = null,
            conversationTitle = null,
            isGroupConversation = false
        )

        val parsed = registry.parse(snapshot)
        assertEquals(SourceApp.OTHER, parsed.sourceApp)
        assertEquals(IdentityConfidence.UNKNOWN, parsed.senderConfidence)
        assertNull(parsed.senderKey)
    }

    @Test
    fun `wechat single unfolded group message with sender colon classifies as group`() {
        val snapshot = NotificationSnapshot(
            packageName = "com.tencent.mm",
            notificationKey = "0|com.tencent.mm|104|null|1001",
            postedAtMillis = 1_700_000_000_000L,
            title = "社团干事群",
            text = "副社长: 请A组和社长明天10点前确认场地",
            subText = null,
            bigText = null,
            conversationTitle = null,
            isGroupConversation = false
        )

        val parsed = registry.parse(snapshot)
        assertEquals(SourceApp.WECHAT, parsed.sourceApp)
        assertEquals(ConversationType.GROUP, parsed.conversationType)
        assertEquals("社团干事群", parsed.conversationLabel)
        assertEquals("副社长", parsed.senderLabel)
        assertEquals("请A组和社长明天10点前确认场地", parsed.content)
        assertEquals("wechat-v3", parsed.parserVersion)
    }

    @Test
    fun `wechat private message with url is not misclassified as group`() {
        val snapshot = NotificationSnapshot(
            packageName = "com.tencent.mm",
            notificationKey = "0|com.tencent.mm|105|null|1001",
            postedAtMillis = 1_700_000_000_000L,
            title = "李四",
            text = "https://example.com/form",
            subText = null,
            bigText = null,
            conversationTitle = null,
            isGroupConversation = false
        )

        val parsed = registry.parse(snapshot)
        assertEquals(ConversationType.PRIVATE, parsed.conversationType)
        assertEquals("李四", parsed.senderLabel)
    }

    @Test
    fun `wechat mini program service notification classifies as MINI_PROGRAM`() {
        val snapshot = NotificationSnapshot(
            packageName = "com.tencent.mm",
            notificationKey = "0|com.tencent.mm|106|null|1001",
            postedAtMillis = 1_700_000_000_000L,
            title = "服务通知",
            text = "取餐提醒: 请于20:30前取餐",
            subText = null,
            bigText = null,
            conversationTitle = null,
            isGroupConversation = false
        )

        val parsed = registry.parse(snapshot)
        assertEquals(ConversationType.MINI_PROGRAM, parsed.conversationType)
        assertEquals("wechat-v3", parsed.parserVersion)
    }

    @Test
    fun `wechat official account classifies as OFFICIAL_ACCOUNT`() {
        val snapshot = NotificationSnapshot(
            packageName = "com.tencent.mm",
            notificationKey = "0|com.tencent.mm|107|null|1001",
            postedAtMillis = 1_700_000_000_000L,
            title = "订阅号消息",
            text = "校团委: 明早活动通知",
            subText = null,
            bigText = null,
            conversationTitle = null,
            isGroupConversation = false
        )

        val parsed = registry.parse(snapshot)
        assertEquals(ConversationType.OFFICIAL_ACCOUNT, parsed.conversationType)
    }

    @Test
    fun `qq mini program and official account classify accurately`() {
        val mp = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mobileqq",
                notificationKey = "q-mp",
                postedAtMillis = 1_700_000_000_000L,
                title = "QQ邮箱提醒",
                text = "您有一封新邮件",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        assertEquals(ConversationType.MINI_PROGRAM, mp.conversationType)

        val oa = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mobileqq",
                notificationKey = "q-oa",
                postedAtMillis = 1_700_000_000_000L,
                title = "腾讯新闻",
                text = "晚间要闻推送",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        assertEquals(ConversationType.OFFICIAL_ACCOUNT, oa.conversationType)
    }
}
