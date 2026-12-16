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
        assertEquals("wechat-v4", parsed.parserVersion)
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
        assertEquals("wechat-v4", parsed.parserVersion)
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
        assertEquals("qq-v3", oa.parserVersion)
    }

    @Test
    fun `wechat private message with timestamp or notice prefix stays private`() {
        val tsMsg = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mm",
                notificationKey = "w-ts",
                postedAtMillis = 1_700_000_000_000L,
                title = "[2条] 张三",
                text = "明天 14:30 记得去会议室",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        assertEquals(ConversationType.PRIVATE, tsMsg.conversationType)
        assertEquals("张三", tsMsg.conversationLabel)
        assertEquals("张三", tsMsg.senderLabel)

        val noticeMsg = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mm",
                notificationKey = "w-notice",
                postedAtMillis = 1_700_000_000_000L,
                title = "李四",
                text = "温馨提示：记得带学生证",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        assertEquals(ConversationType.PRIVATE, noticeMsg.conversationType)
        assertEquals("李四", noticeMsg.senderLabel)
    }

    @Test
    fun `wechat group message strips unread and at-me prefixes from body`() {
        val parsed = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mm",
                notificationKey = "w-at",
                postedAtMillis = 1_700_000_000_000L,
                title = "实验室大群",
                text = "[3条][有人@我] 导师: 明早九点开组会",
                subText = null,
                bigText = null,
                conversationTitle = "实验室大群",
                isGroupConversation = true
            )
        )
        assertEquals(ConversationType.GROUP, parsed.conversationType)
        assertEquals("实验室大群", parsed.conversationLabel)
        assertEquals("导师", parsed.senderLabel)
        assertEquals("明早九点开组会", parsed.content)
    }

    @Test
    fun `qq unread suffix strips cleanly for stable conversationKey`() {
        val m1 = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mobileqq",
                notificationKey = "q1",
                postedAtMillis = 1_700_000_000_000L,
                title = "计算机一班(3条新消息)",
                text = "班长: 提交材料",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = true
            )
        )
        val m2 = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mobileqq",
                notificationKey = "q2",
                postedAtMillis = 1_700_000_005_000L,
                title = "计算机一班(4条新消息)",
                text = "团支书: 收到",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = true
            )
        )
        assertEquals("计算机一班", m1.conversationLabel)
        assertEquals(m1.conversationKey, m2.conversationKey)
        assertEquals("班长", m1.senderLabel)
        assertEquals("团支书", m2.senderLabel)
    }

    @Test
    fun `qq generic title resolves group and private cleanly`() {
        val priv = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mobileqq",
                notificationKey = "q-gen-priv",
                postedAtMillis = 1_700_000_000_000L,
                title = "QQ",
                text = "王五: 在吗？",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        assertEquals(ConversationType.PRIVATE, priv.conversationType)
        assertEquals("王五", priv.conversationLabel)
        assertEquals("王五", priv.senderLabel)
        assertEquals("在吗？", priv.content)

        val grp = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mobileqq",
                notificationKey = "q-gen-grp",
                postedAtMillis = 1_700_000_000_000L,
                title = "QQ",
                text = "班级群(班长): 明天8点集合",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        assertEquals(ConversationType.GROUP, grp.conversationType)
        assertEquals("班级群", grp.conversationLabel)
        assertEquals("班长", grp.senderLabel)
        assertEquals("明天8点集合", grp.content)
    }

    @Test
    fun `body mentioning mini program or official account stays private without marker in title`() {
        val wc = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mm",
                notificationKey = "w-body-kw",
                postedAtMillis = 1_700_000_000_000L,
                title = "老同学",
                text = "帮我看下那个小程序和公众号，微信支付转我10元",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        assertEquals(ConversationType.PRIVATE, wc.conversationType)
        assertEquals("老同学", wc.conversationLabel)
        assertEquals("老同学", wc.senderLabel)

        val qq = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mobileqq",
                notificationKey = "q-body-kw",
                postedAtMillis = 1_700_000_000_000L,
                title = "室友",
                text = "服务通知链接点不开，腾讯新闻发了个文章",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        assertEquals(ConversationType.PRIVATE, qq.conversationType)
        assertEquals("室友", qq.conversationLabel)
    }

    @Test
    fun `private chat with short colon prefix stays private without splitting sender`() {
        val wc = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mm",
                notificationKey = "w-colon-priv",
                postedAtMillis = 1_700_000_000_000L,
                title = "张三",
                text = "老师：明天上午交实验报告",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        assertEquals(ConversationType.PRIVATE, wc.conversationType)
        assertEquals("张三", wc.conversationLabel)
        assertEquals("张三", wc.senderLabel)
        assertEquals("老师：明天上午交实验报告", wc.content)
    }

    @Test
    fun `dedup fingerprint avoids 2s bucket collisions and matches exact redelivery timestamp`() {
        val rapid1 = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mm",
                notificationKey = "w-rapid",
                postedAtMillis = 1_700_000_000_100L,
                title = "李四",
                text = "好的",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        val rapid2 = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mm",
                notificationKey = "w-rapid",
                postedAtMillis = 1_700_000_000_400L,
                title = "李四",
                text = "好的",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        val redelivered = registry.parse(
            NotificationSnapshot(
                packageName = "com.tencent.mm",
                notificationKey = "w-rapid",
                postedAtMillis = 1_700_000_000_100L,
                title = "李四",
                text = "好的",
                subText = null,
                bigText = null,
                conversationTitle = null,
                isGroupConversation = false
            )
        )
        org.junit.Assert.assertNotEquals(rapid1.fingerprint, rapid2.fingerprint)
        assertEquals(rapid1.fingerprint, redelivered.fingerprint)
    }
}
