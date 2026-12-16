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

    @Test
    fun `redacts email, url query params, landline, account id and anonymizes labels`() {
        val raw = "联系邮箱 alice@example.com，链接 https://x.com/auth?token=secret123，座机 010-12345678，QQ: 987654321"
        val redacted = SensitiveTextRedactor.redact(raw)

        assertFalse(redacted.contains("alice@example.com"))
        assertFalse(redacted.contains("secret123"))
        assertFalse(redacted.contains("010-12345678"))
        assertFalse(redacted.contains("987654321"))
        assertTrue(redacted.contains("[邮箱已脱敏]"))
        assertTrue(redacted.contains("https://x.com/auth?[参数已脱敏]"))
        assertTrue(redacted.contains("[电话已脱敏]"))
        assertTrue(redacted.contains("[账号已脱敏]"))

        val map = mutableMapOf<String, String>()
        assertEquals("联系人-1", SensitiveTextRedactor.anonymizeLabel("张老师", "联系人", map))
        assertEquals("联系人-1", SensitiveTextRedactor.anonymizeLabel("张老师", "联系人", map))
        assertEquals("联系人-2", SensitiveTextRedactor.anonymizeLabel("李同学", "联系人", map))
    }

    @Test
    fun `redacts formatted phone, spaced bankcard, url token path and fragment, and anonymizes known names`() {
        val raw = "拨打 +86 138-0013-8000 或转账 6222 0212 3456 7890 123，打开 https://x.com/token/secretToken#hashSecret 通知张三"
        val redacted = SensitiveTextRedactor.redact(raw)

        assertFalse(redacted.contains("138-0013-8000"))
        assertFalse(redacted.contains("6222 0212 3456 7890 123"))
        assertFalse(redacted.contains("secretToken"))
        assertFalse(redacted.contains("hashSecret"))
        assertTrue(redacted.contains("[手机号已脱敏]"))
        assertTrue(redacted.contains("[银行卡号已脱敏]"))
        assertTrue(redacted.contains("https://x.com/token/[令牌已脱敏]#[片段已脱敏]"))

        val anonymized = SensitiveTextRedactor.anonymizeKnownNames(
            "张三老师和张三在实验群",
            mapOf("张三" to "联系人-1", "张三老师" to "联系人-2", "实验群" to "会话-1")
        )
        assertEquals("联系人-2和联系人-1在会话-1", anonymized)
    }
}
