package com.letmesleep.app.domain.policy

import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.SourceApp

enum class RestMode {
    NIGHT,
    NAP
}

enum class PolicyModeScope {
    ALL,
    NIGHT,
    NAP
}

enum class PolicyScopeType(val priorityRank: Int) {
    CONVERSATION_SENDER(5),
    CONVERSATION(4),
    CONFIRMED_CONTACT(3),
    APP(2),
    GLOBAL(1)
}

enum class PolicyStrategy {
    ALWAYS_WAKE,
    HIGH_ATTENTION,
    SMART,
    LOW_ATTENTION,
    NEVER_WAKE
}

data class SourcePolicyRule(
    val id: String,
    val scopeType: PolicyScopeType,
    val scopeId: String,
    val mode: PolicyModeScope,
    val strategy: PolicyStrategy,
    val enabled: Boolean
)

data class MessageSource(
    val app: SourceApp,
    val conversationId: String,
    val senderId: String?,
    val senderConfidence: IdentityConfidence,
    val senderUserConfirmed: Boolean
)

data class ResolvedPolicy(
    val strategy: PolicyStrategy,
    val matchedRule: SourcePolicyRule?,
    val trace: List<String>
)

class PolicyResolver {

    fun resolve(
        source: MessageSource,
        mode: RestMode,
        rules: List<SourcePolicyRule>
    ): ResolvedPolicy {
        val enabledRules = rules.filter { it.enabled }
        val targetModeScope = when (mode) {
            RestMode.NIGHT -> PolicyModeScope.NIGHT
            RestMode.NAP -> PolicyModeScope.NAP
        }

        val trace = mutableListOf<String>()
        val candidates = buildCandidateScopes(source, trace)

        for ((scopeType, scopeId) in candidates) {
            // Mode-specific rule overrides ALL at the same scope
            val modeSpecific = enabledRules.firstOrNull {
                it.scopeType == scopeType && it.scopeId == scopeId && it.mode == targetModeScope
            }
            val genericMode = enabledRules.firstOrNull {
                it.scopeType == scopeType && it.scopeId == scopeId && it.mode == PolicyModeScope.ALL
            }
            val matched = modeSpecific ?: genericMode
            if (matched != null) {
                if (isBlockedUnknownPersonalSilence(source, matched)) {
                    trace.add("安全拦截: 发信人身份未由用户确认 (${source.senderConfidence.name})，禁止命中个人级 NEVER_WAKE (${matched.scopeType.name}:${matched.scopeId})")
                    continue
                }
                trace.add("命中规则: ${matched.scopeType.name}[${matched.scopeId}] (${matched.mode.name}) -> ${matched.strategy.name}")
                return ResolvedPolicy(
                    strategy = matched.strategy,
                    matchedRule = matched,
                    trace = trace
                )
            }
        }

        trace.add("无匹配规则，使用系统默认策略: SMART")
        return ResolvedPolicy(
            strategy = PolicyStrategy.SMART,
            matchedRule = null,
            trace = trace
        )
    }

    private fun buildCandidateScopes(
        source: MessageSource,
        trace: MutableList<String>
    ): List<Pair<PolicyScopeType, String>> {
        val list = mutableListOf<Pair<PolicyScopeType, String>>()
        if (source.senderId != null) {
            list.add(PolicyScopeType.CONVERSATION_SENDER to "${source.conversationId}:${source.senderId}")
        } else {
            trace.add("跳过会话内发信人规则: senderId 未知")
        }
        list.add(PolicyScopeType.CONVERSATION to source.conversationId)

        if (source.senderId != null && source.senderUserConfirmed && source.senderConfidence == IdentityConfidence.CONFIRMED) {
            list.add(PolicyScopeType.CONFIRMED_CONTACT to source.senderId)
        } else if (source.senderId != null) {
            trace.add("跳过已确认联系人规则: 身份未由用户确认 (${source.senderConfidence.name})")
        }

        list.add(PolicyScopeType.APP to source.app.name)
        list.add(PolicyScopeType.GLOBAL to GLOBAL_SCOPE_ID)
        return list
    }

    private fun isBlockedUnknownPersonalSilence(
        source: MessageSource,
        rule: SourcePolicyRule
    ): Boolean {
        val isPersonalScope = rule.scopeType == PolicyScopeType.CONVERSATION_SENDER ||
            rule.scopeType == PolicyScopeType.CONFIRMED_CONTACT
        return isPersonalScope &&
            rule.strategy == PolicyStrategy.NEVER_WAKE &&
            (!source.senderUserConfirmed || source.senderConfidence != IdentityConfidence.CONFIRMED)
    }

    companion object {
        const val GLOBAL_SCOPE_ID = "global"
    }
}
