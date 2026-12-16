package com.letmesleep.app.domain.policy

import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.SourceApp
import org.junit.Assert.assertEquals
import org.junit.Test

class PolicyResolverTest {
    private val resolver = PolicyResolver()

    @Test
    fun `conversation rule overrides app and global rules`() {
        val rules = listOf(
            SourcePolicyRule("1", PolicyScopeType.GLOBAL, "global", PolicyModeScope.ALL, PolicyStrategy.LOW_ATTENTION, true),
            SourcePolicyRule("2", PolicyScopeType.APP, SourceApp.WECHAT.name, PolicyModeScope.ALL, PolicyStrategy.SMART, true),
            SourcePolicyRule("3", PolicyScopeType.CONVERSATION, "conv-1", PolicyModeScope.ALL, PolicyStrategy.ALWAYS_WAKE, true)
        )
        val source = MessageSource(SourceApp.WECHAT, "conv-1", null, IdentityConfidence.UNKNOWN, false)
        val resolved = resolver.resolve(source, RestMode.NIGHT, rules)
        assertEquals(PolicyStrategy.ALWAYS_WAKE, resolved.strategy)
    }

    @Test
    fun `mode specific rule overrides ALL at same scope`() {
        val rules = listOf(
            SourcePolicyRule("1", PolicyScopeType.APP, SourceApp.QQ.name, PolicyModeScope.ALL, PolicyStrategy.LOW_ATTENTION, true),
            SourcePolicyRule("2", PolicyScopeType.APP, SourceApp.QQ.name, PolicyModeScope.NAP, PolicyStrategy.ALWAYS_WAKE, true)
        )
        val source = MessageSource(SourceApp.QQ, "conv-2", null, IdentityConfidence.UNKNOWN, false)
        assertEquals(PolicyStrategy.ALWAYS_WAKE, resolver.resolve(source, RestMode.NAP, rules).strategy)
        assertEquals(PolicyStrategy.LOW_ATTENTION, resolver.resolve(source, RestMode.NIGHT, rules).strategy)
    }

    @Test
    fun `unknown sender identity cannot hit personal level NEVER_WAKE`() {
        val rules = listOf(
            SourcePolicyRule("1", PolicyScopeType.CONVERSATION_SENDER, "conv-1:sender-1", PolicyModeScope.ALL, PolicyStrategy.NEVER_WAKE, true),
            SourcePolicyRule("2", PolicyScopeType.APP, SourceApp.WECHAT.name, PolicyModeScope.ALL, PolicyStrategy.SMART, true)
        )
        val source = MessageSource(SourceApp.WECHAT, "conv-1", "sender-1", IdentityConfidence.UNKNOWN, false)
        val resolved = resolver.resolve(source, RestMode.NIGHT, rules)
        assertEquals(PolicyStrategy.SMART, resolved.strategy)
    }

    @Test
    fun `inferred unconfirmed sender cannot hit personal level NEVER_WAKE while confirmed sender can`() {
        val rules = listOf(
            SourcePolicyRule("1", PolicyScopeType.CONVERSATION_SENDER, "conv-1:sender-1", PolicyModeScope.ALL, PolicyStrategy.NEVER_WAKE, true),
            SourcePolicyRule("2", PolicyScopeType.CONVERSATION, "conv-1", PolicyModeScope.ALL, PolicyStrategy.SMART, true)
        )
        val unconfirmedInferred = MessageSource(SourceApp.WECHAT, "conv-1", "sender-1", IdentityConfidence.INFERRED, false)
        val blocked = resolver.resolve(unconfirmedInferred, RestMode.NIGHT, rules)
        assertEquals(PolicyStrategy.SMART, blocked.strategy)

        val confirmed = MessageSource(SourceApp.WECHAT, "conv-1", "sender-1", IdentityConfidence.CONFIRMED, true)
        val allowed = resolver.resolve(confirmed, RestMode.NIGHT, rules)
        assertEquals(PolicyStrategy.NEVER_WAKE, allowed.strategy)
    }
}
