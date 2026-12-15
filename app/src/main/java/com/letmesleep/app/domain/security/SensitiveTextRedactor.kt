package com.letmesleep.app.domain.security

/**
 * Local best-effort redactor applied before sending notification text to cloud AI providers.
 */
object SensitiveTextRedactor {

    private val ID_CARD_REGEX = Regex("""(?<!\d)([1-9]\d{2})\d{13}(\d[\dXx])(?!\d)""")
    private val BANK_CARD_REGEX = Regex("""(?<!\d)\d{16,19}(?!\d)""")
    private val PHONE_REGEX = Regex("""(?<!\d)1[3-9]\d{9}(?!\d)""")
    private val OTP_CONTEXT_REGEX = Regex(
        """((?:验证码|动态码|校验码|登录码|安全码|短信码|取件码|code|otp|pin)[^\dA-Za-z]{0,8})(\d{4,8})(?!\d)""",
        RegexOption.IGNORE_CASE
    )

    fun redact(raw: String): String {
        if (raw.isBlank()) return raw
        var out = raw
        out = ID_CARD_REGEX.replace(out) { m -> "${m.groupValues[1]}[身份证已脱敏]${m.groupValues[2]}" }
        out = BANK_CARD_REGEX.replace(out, "[银行卡号已脱敏]")
        out = PHONE_REGEX.replace(out, "[手机号已脱敏]")
        out = OTP_CONTEXT_REGEX.replace(out) { m -> "${m.groupValues[1]}[验证码已脱敏]" }
        return out
    }
}
