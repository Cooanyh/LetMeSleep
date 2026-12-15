package com.letmesleep.app.data.dnd

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import com.letmesleep.app.MainActivity
import com.letmesleep.app.domain.model.AppDndRuleStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface DndResult {
    data class Success(val ruleId: String) : DndResult
    data class Failure(val reason: String) : DndResult
}

interface DndController {
    val ruleStatus: StateFlow<AppDndRuleStatus>
    suspend fun enableOwnRule(sessionId: String): DndResult
    suspend fun disableOwnRule(): DndResult
    fun inspectStatus(): AppDndRuleStatus
}

class AppOwnedDndController(private val context: Context) : DndController {
    private val prefs = context.getSharedPreferences("letmesleep_dnd_meta", Context.MODE_PRIVATE)

    private val _ruleStatus = MutableStateFlow(AppDndRuleStatus.DISABLED)
    override val ruleStatus: StateFlow<AppDndRuleStatus> = _ruleStatus.asStateFlow()

    override suspend fun enableOwnRule(sessionId: String): DndResult {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return DndResult.Failure("NotificationManager 不可用").also { _ruleStatus.value = AppDndRuleStatus.ERROR }

        if (!nm.isNotificationPolicyAccessGranted) {
            _ruleStatus.value = AppDndRuleStatus.UNAVAILABLE
            return DndResult.Failure("未授予勿扰策略访问权限")
        }

        return runCatching {
            val conditionUri = Uri.parse("letmesleep://dnd/session/$sessionId")
            val existingId = prefs.getString(KEY_RULE_ID, null)
            val rule = buildRule(conditionUri, enabled = true)

            val ruleId = if (existingId != null && nm.getAutomaticZenRule(existingId) != null) {
                nm.updateAutomaticZenRule(existingId, rule)
                existingId
            } else {
                val createdId = nm.addAutomaticZenRule(rule) ?: error("系统拒绝创建 AutomaticZenRule")
                prefs.edit().putString(KEY_RULE_ID, createdId).apply()
                createdId
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                nm.setAutomaticZenRuleState(
                    ruleId,
                    Condition(conditionUri, "我要睡觉值守中", Condition.STATE_TRUE)
                )
            }
            _ruleStatus.value = AppDndRuleStatus.ENABLED
            DndResult.Success(ruleId)
        }.getOrElse { err ->
            _ruleStatus.value = AppDndRuleStatus.ERROR
            DndResult.Failure("启用应用自有勿扰规则失败: ${err.message ?: err.javaClass.simpleName}")
        }
    }

    override suspend fun disableOwnRule(): DndResult {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return DndResult.Failure("NotificationManager 不可用")
        val existingId = prefs.getString(KEY_RULE_ID, null)
        if (existingId == null) {
            _ruleStatus.value = AppDndRuleStatus.DISABLED
            return DndResult.Success("none")
        }

        return runCatching {
            if (nm.isNotificationPolicyAccessGranted) {
                val existing = nm.getAutomaticZenRule(existingId)
                if (existing != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        runCatching {
                            nm.setAutomaticZenRuleState(
                                existingId,
                                Condition(existing.conditionId, "已结束值守", Condition.STATE_FALSE)
                            )
                        }
                    }
                    val disabledRule = buildRule(existing.conditionId, enabled = false)
                    nm.updateAutomaticZenRule(existingId, disabledRule)
                    nm.removeAutomaticZenRule(existingId)
                }
            }
            prefs.edit().remove(KEY_RULE_ID).apply()
            _ruleStatus.value = AppDndRuleStatus.DISABLED
            DndResult.Success(existingId)
        }.getOrElse { err ->
            _ruleStatus.value = AppDndRuleStatus.ERROR
            DndResult.Failure("关闭应用自有勿扰规则失败: ${err.message ?: err.javaClass.simpleName}")
        }
    }

    override fun inspectStatus(): AppDndRuleStatus {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return AppDndRuleStatus.ERROR.also { _ruleStatus.value = it }
        if (!nm.isNotificationPolicyAccessGranted) {
            return AppDndRuleStatus.UNAVAILABLE.also { _ruleStatus.value = it }
        }
        val existingId = prefs.getString(KEY_RULE_ID, null) ?: return AppDndRuleStatus.DISABLED.also { _ruleStatus.value = it }
        val rule = runCatching { nm.getAutomaticZenRule(existingId) }.getOrNull()
        val status = when {
            rule == null -> AppDndRuleStatus.DISABLED
            rule.isEnabled -> AppDndRuleStatus.ENABLED
            else -> AppDndRuleStatus.DISABLED
        }
        _ruleStatus.value = status
        return status
    }

    private fun buildRule(conditionUri: Uri, enabled: Boolean): AutomaticZenRule {
        val configComponent = ComponentName(context, MainActivity::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val zenPolicy = ZenPolicy.Builder()
                .allowAlarms(true)
                .allowMedia(false)
                .allowSystem(false)
                .showFullScreenIntent(true)
                .showInNotificationList(true)
                .build()
            AutomaticZenRule.Builder("我要睡觉值守勿扰", conditionUri)
                .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                .setZenPolicy(zenPolicy)
                .setEnabled(enabled)
                .setConfigurationActivity(configComponent)
                .setManualInvocationAllowed(false)
                .build()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val zenPolicy = ZenPolicy.Builder()
                .allowAlarms(true)
                .allowMedia(false)
                .allowSystem(false)
                .showFullScreenIntent(true)
                .showInNotificationList(true)
                .build()
            @Suppress("DEPRECATION")
            AutomaticZenRule(
                "我要睡觉值守勿扰",
                null,
                configComponent,
                conditionUri,
                zenPolicy,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                enabled
            )
        } else {
            @Suppress("DEPRECATION")
            AutomaticZenRule(
                "我要睡觉值守勿扰",
                null,
                conditionUri,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                enabled
            )
        }
    }

    companion object {
        private const val KEY_RULE_ID = "own_zen_rule_id"
    }
}
