package com.letmesleep.app.domain.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveTextRedactorTest {

    @Test
    fun `redacts otp code, phone, id card, and bank card`() {
        val raw = "验证码: 482910，请用手机号13800138000或身份证11010519900101123X，银行卡6222021234567890123核验"
        val redacted = SensitiveTextRedactor.redact(raw)

        assertFalse(redacted.contains("482910"))
        assertFalse(redacted.contains("13800138000"))
        assertFalse(redacted.contains("19900101"))
        assertFalse(redacted.contains("6222021234567890123"))

        assertTrue(redacted.contains("[验证码已脱敏]"))
        assertTrue(redacted.contains("[手机号已脱敏]"))
        assertTrue(redacted.contains("[身份证已脱敏]"))
        assertTrue(redacted.contains("[银行卡号已脱敏]"))
    }

    @Test
    fun `preserves normal times and durations without false redaction`() {
        val raw = "明天09:00前提交实验报告，预计需要30分钟，地点在3号楼204室"
        assertEquals(raw, SensitiveTextRedactor.redact(raw))
    }
}
