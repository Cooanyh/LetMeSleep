package com.letmesleep.app.domain.security

/**
 * Local best-effort redactor applied before sending notification text to cloud AI providers.
 */
object SensitiveTextRedactor {

    private val ID_CARD_REGEX = Regex("""(?<!\d)([1-9]\d{2})\d{13}(\d[\dXx])(?!\d)""")
    private val BANK_CARD_REGEX = Regex("""(?<!\d)(?:\d{4}[-\s]?){3,4}\d{1,4}(?!\d)""")
    private val PHONE_REGEX = Regex("""(?<!\d)(?:\+?86[-\s]?)?1[3-9]\d[-\s]?\d{4}[-\s]?\d{4}(?!\d)""")
    private val LANDLINE_REGEX = Regex("""(?<!\d)(?:0\d{2,3}[-\s]?\d{7,8}|400[-\s]?\d{3}[-\s]?\d{4})(?!\d)""")
    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val URL_SENSITIVE_REGEX = Regex("""(https?://[^\s?#]+)(?:\?[^\s#]*)?(?:#[^\s]*)?""", RegexOption.IGNORE_CASE)
    private val URL_PATH_TOKEN_REGEX = Regex("""(/(?:token|auth|session|ticket|key|invite)/)([^/\s?#]+)""", RegexOption.IGNORE_CASE)
    private val ACCOUNT_CONTEXT_REGEX = Regex(
        """((?:qq|微信|wx|wechat|账号|学号|工号)[^\dA-Za-z]{0,6})([A-Za-z0-9_-]{5,20})""",
        RegexOption.IGNORE_CASE
    )
    private val OTP_CONTEXT_REGEX = Regex(
        """((?:验证码|动态码|校验码|登录码|安全码|短信码|取件码|code|otp|pin)[^\dA-Za-z]{0,8})(\d{4,8})(?!\d)""",
        RegexOption.IGNORE_CASE
    )

    fun redact(raw: String): String {
        if (raw.isBlank()) return raw
        var out = raw
        out = ID_CARD_REGEX.replace(out) { m -> "${m.groupValues[1]}[身份证已脱敏]${m.groupValues[2]}" }
        out = BANK_CARD_REGEX.replace(out) { m ->
            val digits = m.value.count { it.isDigit() }
            if (digits in 16..19) "[银行卡号已脱敏]" else m.value
        }
        out = PHONE_REGEX.replace(out, "[手机号已脱敏]")
        out = LANDLINE_REGEX.replace(out, "[电话已脱敏]")
        out = EMAIL_REGEX.replace(out, "[邮箱已脱敏]")
        out = URL_SENSITIVE_REGEX.replace(out) { m ->
            val full = m.value
            val base = URL_PATH_TOKEN_REGEX.replace(m.groupValues[1]) { pm -> "${pm.groupValues[1]}[令牌已脱敏]" }
            when {
                full.contains('?') && full.contains('#') -> "$base?[参数已脱敏]#[片段已脱敏]"
                full.contains('?') -> "$base?[参数已脱敏]"
                full.contains('#') -> "$base#[片段已脱敏]"
                else -> base
            }
        }
        out = ACCOUNT_CONTEXT_REGEX.replace(out) { m -> "${m.groupValues[1]}[账号已脱敏]" }
        out = OTP_CONTEXT_REGEX.replace(out) { m -> "${m.groupValues[1]}[验证码已脱敏]" }
        return out
    }

    fun anonymizeLabel(
        raw: String,
        prefix: String,
        mapping: MutableMap<String, String>
    ): String {
        if (raw.isBlank()) return "$prefix-未知"
        return mapping.getOrPut(raw) {
            val idx = mapping.size + 1
            "$prefix-$idx"
        }
    }

    fun anonymizeKnownNames(
        raw: String,
        replacements: Map<String, String>
    ): String {
        if (raw.isBlank() || replacements.isEmpty()) return raw
        var out = raw
        replacements.entries
            .filter { it.key.trim().length >= 2 }
            .sortedByDescending { it.key.length }
            .forEach { (realName, placeholder) ->
                out = out.replace(realName, placeholder)
            }
        return out
    }
}
