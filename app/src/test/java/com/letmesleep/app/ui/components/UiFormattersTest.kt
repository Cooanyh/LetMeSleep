package com.letmesleep.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneOffset

class UiFormattersTest {

    @Test
    fun formatsModesAndStatesInChinese() {
        assertEquals("夜间睡眠", UiFormatters.formatRestMode("NIGHT"))
        assertEquals("短时小憩", UiFormatters.formatRestMode("NAP"))
        assertEquals("真实值守", UiFormatters.formatGuardMode("REAL"))
        assertEquals("影子模式", UiFormatters.formatGuardMode("SHADOW"))
        assertEquals("值守中", UiFormatters.formatSessionState("ACTIVE"))
        assertEquals("已降级", UiFormatters.formatSessionState("DEGRADED"))
    }

    @Test
    fun formatsWakeActionsIncludingShadowPrefix() {
        assertEquals("定时安全唤醒", UiFormatters.formatWakeAction("SCHEDULE_WAKE"))
        assertEquals("影子模拟 · 定时安全唤醒", UiFormatters.formatWakeAction("SHADOW_SCHEDULE_WAKE"))
        assertEquals("影子模拟 · 立即唤醒", UiFormatters.formatWakeAction("SHADOW_WAKE_IMMEDIATE"))
        assertEquals("取消唤醒 · 转为无提醒待办", UiFormatters.formatWakeAction("DEFER_TO_SESSION_END"))
        assertEquals("仅记入摘要", UiFormatters.formatWakeAction("IGNORE_TO_SUMMARY"))
    }

    @Test
    fun formatsDurationAndClock() {
        assertEquals("< 1分钟", UiFormatters.formatDurationChinese(20_000L))
        assertEquals("45分钟", UiFormatters.formatDurationChinese(45 * 60_000L))
        assertEquals("2小时", UiFormatters.formatDurationChinese(120 * 60_000L))
        assertEquals("8小时15分", UiFormatters.formatDurationChinese((8 * 60 + 15) * 60_000L))
        assertEquals("05:09", UiFormatters.formatElapsedClock((5 * 60 + 9) * 1000L))
        assertEquals("01:02:03", UiFormatters.formatElapsedClock((3600 + 123) * 1000L))
    }

    @Test
    fun formatsGreetingByHour() {
        assertEquals("夜深了，安心入睡", UiFormatters.greetingForHour(23))
        assertEquals("夜深了，安心入睡", UiFormatters.greetingForHour(2))
        assertEquals("清晨好，准备唤醒", UiFormatters.greetingForHour(7))
        assertEquals("午后小憩片刻", UiFormatters.greetingForHour(13))
    }

    @Test
    fun parsesAndHumanizesDecisionReasonAndIsoTimestamps() {
        val zone = ZoneOffset.ofHours(8)
        val raw = "10号楼正在查卫生，你作为舍长需要处理 | 按截止时间扣除耗时上界(30m)，计划于 2026-12-15T22:00:00Z 唤醒。 | 策略:Default fallback -> SMART"
        val parsed = UiFormatters.parseDecisionParts(raw, zone)
        assertEquals("10号楼正在查卫生，你作为舍长需要处理", parsed.aiAnalysis)
        assertTrue(parsed.wakeCalculation.contains("12-16 06:00"))
        assertEquals("默认智能联合判断", parsed.policyTrace)

        val friendlyDeadline = UiFormatters.formatIsoToFriendlyLocal("2026-12-16T07:00:00+08:00", zone)
        assertEquals("12月16日 07:00", friendlyDeadline)
    }

    @Test
    fun buildsFriendlyDecisionSummaries() {
        val zone = ZoneOffset.ofHours(8)
        val wakeAt = OffsetDateTime.parse("2026-12-16T06:15:00+08:00").toInstant().toEpochMilli()
        assertEquals(
            "已为你预约 06:15 的安全唤醒闹钟",
            UiFormatters.friendlyDecisionSummary("SCHEDULE_WAKE", wakeAt, zone)
        )
        assertEquals(
            "影子演练：若开启真实值守，会在 06:15 提前叫醒你",
            UiFormatters.friendlyDecisionSummary("SHADOW_SCHEDULE_WAKE", wakeAt, zone)
        )
        assertEquals("无需打扰睡眠，仅为你记入本次休息简报", UiFormatters.friendlyDecisionSummary("IGNORE_TO_SUMMARY", null, zone))
        assertEquals("有时限", UiFormatters.formatUrgencyLabel("TIME_BOUND"))
        assertEquals("可稍后", UiFormatters.formatUrgencyLabel("CAN_WAIT"))
    }
}
