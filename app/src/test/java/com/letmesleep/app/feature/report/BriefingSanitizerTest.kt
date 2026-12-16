package com.letmesleep.app.feature.report

import com.letmesleep.app.ui.components.UiFormatters
import org.junit.Assert.assertEquals
import org.junit.Test

class BriefingSanitizerTest {

    @Test
    fun `strips fallback exception strings from briefing prose`() {
        assertEquals(
            "",
            sanitizeLegacyTechnicalParagraph("本地兜底分析（AI 请求异常：JsonDecodingException）")
        )
        assertEquals(
            "需要你本人查看或作出回应。",
            sanitizeLegacyTechnicalParagraph(
                "需要你本人查看或作出回应。\n本地兜底分析（AI 请求异常：JsonDecodingException）"
            )
        )
        assertEquals(
            listOf("需要你本人查看或作出回应。"),
            sanitizeArticleParagraphs(
                listOf(
                    "需要你本人查看或作出回应。",
                    "本地兜底分析（AI 请求异常：JsonDecodingException）"
                )
            )
        )
        assertEquals(
            listOf("该事件已由本地规则整理，详情可查看下方原始消息。"),
            sanitizeArticleParagraphs(
                listOf("本地兜底分析（AI 请求异常：SocketTimeoutException）")
            )
        )
    }

    @Test
    fun `strips session ids from coverage gap causes`() {
        assertEquals(
            "通知监听服务断开，已自动退出本应用勿扰规则",
            UiFormatters.sanitizeGapCause(
                "通知监听服务断开，已自动退出本应用勿扰规则 (session=00d430a2-18c0-4a6a-9db2-e06e2bba00e1)"
            )
        )
        assertEquals(
            "服务被系统杀后台",
            UiFormatters.sanitizeGapCause("服务被系统杀后台 session=s-gap")
        )
    }
}
