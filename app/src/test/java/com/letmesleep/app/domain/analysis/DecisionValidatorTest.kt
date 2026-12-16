package com.letmesleep.app.domain.analysis

import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionValidatorTest {
    private val validator = DecisionValidator()

    private fun sampleRequest() = EventAnalysisRequest(
        requestId = "req-001",
        sessionId = "s-001",
        eventId = "e-001",
        eventRevision = 1,
        currentTimeIso = "2026-12-15T23:00:00+08:00",
        zoneId = "Asia/Shanghai",
        restMode = RestMode.NIGHT,
        plannedEndTimeIso = "2026-12-16T08:00:00+08:00",
        appliedStrategy = PolicyStrategy.SMART,
        conversationLabel = "班级通知群",
        messages = listOf(
            ContextMessageSnippet("m-001", "班长", "明早七点前提交实习表", "2026-12-15T22:55:00+08:00")
        )
    )

    private fun validResponse() = AiDecisionResponse(
        schemaVersion = "1.0",
        requestId = "req-001",
        sessionId = "s-001",
        eventId = "e-001",
        eventRevision = 1,
        requiresUser = TriState.YES,
        risk = EventRisk.MEDIUM,
        urgency = EventUrgency.TIME_BOUND,
        eventStatus = EventStatus.OPEN,
        completionDeadlineAt = "2026-12-16T07:00:00+08:00",
        interventionDeadlineAt = null,
        estimatedDurationMinutes = EstimatedDurationMinutes(15, 30),
        preparationRequired = TriState.YES,
        confidence = 0.8,
        evidenceIds = listOf("m-001"),
        deadlineEvidenceIds = listOf("m-001"),
        resolutionEvidenceIds = emptyList(),
        reason = "班级通知明确要求早上七点前提交实习表。",
        uncertainty = listOf("实际处理时间需本地保守估计")
    )

    @Test
    fun `valid example passes validation`() {
        val result = validator.validate(sampleRequest(), validResponse())
        assertTrue(result is DecisionValidationResult.Valid)
    }

    @Test
    fun `hallucinated evidenceId fails validation`() {
        val bad = validResponse().copy(evidenceIds = listOf("m-999"), deadlineEvidenceIds = listOf("m-999"))
        val result = validator.validate(sampleRequest(), bad)
        assertTrue(result is DecisionValidationResult.Invalid)
    }

    @Test
    fun `deadline without deadlineEvidenceIds fails validation`() {
        val bad = validResponse().copy(deadlineEvidenceIds = emptyList())
        val result = validator.validate(sampleRequest(), bad)
        assertTrue(result is DecisionValidationResult.Invalid)
    }

    @Test
    fun `low confidence cancel on high risk event is rejected`() {
        val bad = validResponse().copy(
            eventStatus = EventStatus.CANCELLED,
            resolutionEvidenceIds = listOf("m-001"),
            confidence = 0.5
        )
        val result = validator.validate(sampleRequest(), bad, priorRisk = EventRisk.HIGH)
        assertTrue(result is DecisionValidationResult.Invalid)
    }

    @Test
    fun `requiresUser YES without evidenceIds, duplicate deadlineIds, or NaN confidence fails`() {
        val noEv = validResponse().copy(evidenceIds = emptyList(), deadlineEvidenceIds = emptyList())
        assertTrue(validator.validate(sampleRequest(), noEv) is DecisionValidationResult.Invalid)

        val nanConf = validResponse().copy(confidence = Double.NaN)
        assertTrue(validator.validate(sampleRequest(), nanConf) is DecisionValidationResult.Invalid)

        val dupDl = validResponse().copy(deadlineEvidenceIds = listOf("m-001", "m-001"))
        assertTrue(validator.validate(sampleRequest(), dupDl) is DecisionValidationResult.Invalid)
    }
}
