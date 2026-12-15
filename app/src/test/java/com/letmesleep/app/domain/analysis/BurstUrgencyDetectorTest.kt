package com.letmesleep.app.domain.analysis

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BurstUrgencyDetectorTest {

    @Test
    fun `same sender sending repeated urgent nudges escalates`() {
        val msgs = listOf(
            ContextMessageSnippet("1", "妈妈", "在吗？", "2026-12-16T02:00:00+08:00"),
            ContextMessageSnippet("2", "妈妈", "醒了吗快接电话！", "2026-12-16T02:01:30+08:00")
        )
        val res = BurstUrgencyDetector.detect(msgs, isPrivateChat = true)
        assertTrue(res.escalated)
    }

    @Test
    fun `private chat 4+ rapid messages with question escalates`() {
        val msgs = listOf(
            ContextMessageSnippet("1", "同事", "门禁卡在你那吗", "2026-12-16T02:00:00+08:00"),
            ContextMessageSnippet("2", "同事", "机房门打不开", "2026-12-16T02:00:40+08:00"),
            ContextMessageSnippet("3", "同事", "密码也失效了", "2026-12-16T02:01:20+08:00"),
            ContextMessageSnippet("4", "同事", "能回一下吗？", "2026-12-16T02:02:00+08:00")
        )
        val res = BurstUrgencyDetector.detect(msgs, isPrivateChat = true)
        assertTrue(res.escalated)
    }

    @Test
    fun `multi-user group chatter does not falsely escalate`() {
        val msgs = listOf(
            ContextMessageSnippet("1", "同学A", "哈哈哈哈", "2026-12-16T02:00:00+08:00"),
            ContextMessageSnippet("2", "同学B", "我也还没睡", "2026-12-16T02:00:30+08:00"),
            ContextMessageSnippet("3", "同学C", "明天早八吗", "2026-12-16T02:01:00+08:00"),
            ContextMessageSnippet("4", "同学D", "是的吧", "2026-12-16T02:01:30+08:00")
        )
        val res = BurstUrgencyDetector.detect(msgs, isPrivateChat = false)
        assertFalse(res.escalated)
    }
}
