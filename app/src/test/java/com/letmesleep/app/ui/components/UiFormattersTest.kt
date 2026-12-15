package com.letmesleep.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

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
}
