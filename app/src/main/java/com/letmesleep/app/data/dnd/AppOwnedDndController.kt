package com.letmesleep.app.data.dnd

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import androidx.annotation.RequiresApi
import com.letmesleep.app.MainActivity
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.model.AppDndRuleStatus
import com.letmesleep.app.domain.model.DndCallAllowMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull

sealed interface DndResult {
    data class Success(val ruleId: String) : DndResult
    data class Failure(val reason: String) : DndResult
}

interface DndController {
    val ruleStatus: StateFlow<AppDndRuleStatus>
    val probeRuleStatus: StateFlow<AppDndRuleStatus>
        get() = MutableStateFlow(AppDndRuleStatus.DISABLED)
    suspend fun enableOwnRule(sessionId: String): DndResult
    suspend fun disableOwnRule(): DndResult
    suspend fun enableProbeRule(): DndResult = enableOwnRule("probe-test")
    suspend fun disableProbeRule(): DndResult = disableOwnRule()
    suspend fun refreshActiveRuleIfEnabled(): DndResult = DndResult.Success("noop")
    fun inspectStatus(): AppDndRuleStatus
    fun inspectProbeStatus(): AppDndRuleStatus = AppDndRuleStatus.DISABLED
}

class AppOwnedDndController(
    private val context: Context,
    private val settingsRepository: AppSettingsRepository? = null
) : DndController {
    private val prefs = context.getSharedPreferences("letmesleep_dnd_meta", Context.MODE_PRIVATE)

    private val _ruleStatus = MutableStateFlow(AppDndRuleStatus.DISABLED)
    override val ruleStatus: StateFlow<AppDndRuleStatus> = _ruleStatus.asStateFlow()

    private val _probeRuleStatus = MutableStateFlow(AppDndRuleStatus.DISABLED)
    override val probeRuleStatus: StateFlow<AppDndRuleStatus> = _probeRuleStatus.asStateFlow()

    override suspend fun enableOwnRule(sessionId: String): DndResult {
        return enableRuleByPrefKey(
            prefKey = KEY_RULE_ID,
            conditionUri = Uri.parse("letmesleep://dnd/session/$sessionId"),
            ruleName = "我要睡觉值守勿扰",
            activeDescription = "我要睡觉值守中",
            statusFlow = _ruleStatus
        )
    }

    override suspend fun enableProbeRule(): DndResult {
        return enableRuleByPrefKey(
            prefKey = KEY_PROBE_RULE_ID,
            conditionUri = Uri.parse("letmesleep://dnd/probe-test"),
            ruleName = "我要睡觉勿扰测试",
            activeDescription = "我要睡觉测试勿扰中",
            statusFlow = _probeRuleStatus
        )
    }

    private suspend fun enableRuleByPrefKey(
        prefKey: String,
        conditionUri: Uri,
        ruleName: String,
        activeDescription: String,
        statusFlow: MutableStateFlow<AppDndRuleStatus>
    ): DndResult {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return DndResult.Failure("NotificationManager 不可用").also { statusFlow.value = AppDndRuleStatus.ERROR }

        if (!nm.isNotificationPolicyAccessGranted) {
            statusFlow.value = AppDndRuleStatus.UNAVAILABLE
            return DndResult.Failure("未授予勿扰策略访问权限")
        }

        val (callMode, allowRepeat) = readCallPolicy()
        var newlyCreatedId: String? = null

        return runCatching {
            val existingId = prefs.getString(prefKey, null)
            val rule = buildRule(
                ruleName = ruleName,
                conditionUri = conditionUri,
                enabled = true,
                callMode = callMode,
                allowRepeatCallers = allowRepeat
            )

            val ruleId = if (existingId != null && nm.getAutomaticZenRule(existingId) != null) {
                nm.updateAutomaticZenRule(existingId, rule)
                existingId
            } else {
                val createdId = nm.addAutomaticZenRule(rule) ?: error("系统拒绝创建 AutomaticZenRule")
                newlyCreatedId = createdId
                prefs.edit().putString(prefKey, createdId).apply()
                createdId
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                nm.setAutomaticZenRuleState(
                    ruleId,
                    Condition(conditionUri, activeDescription, Condition.STATE_TRUE)
                )
            }
            statusFlow.value = AppDndRuleStatus.ENABLED
            DndResult.Success(ruleId)
        }.getOrElse { err ->
            // Compensate partial failure so no orphan active ZenRule leaks
            if (newlyCreatedId != null) {
                val removed = runCatching { nm.removeAutomaticZenRule(newlyCreatedId!!) }.getOrDefault(false)
                if (removed) {
                    prefs.edit().remove(prefKey).apply()
                }
            } else {
                val existingId = prefs.getString(prefKey, null)
                if (existingId != null) {
                    runCatching {
                        val disabled = buildRule(
                            ruleName = ruleName,
                            conditionUri = conditionUri,
                            enabled = false,
                            callMode = callMode,
                            allowRepeatCallers = allowRepeat
                        )
                        nm.updateAutomaticZenRule(existingId, disabled)
                    }
                }
            }
            statusFlow.value = AppDndRuleStatus.ERROR
            DndResult.Failure("启用应用自有勿扰规则失败: ${err.message ?: err.javaClass.simpleName}")
        }
    }

    override suspend fun refreshActiveRuleIfEnabled(): DndResult {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return DndResult.Failure("NotificationManager 不可用")
        if (!nm.isNotificationPolicyAccessGranted) {
            return DndResult.Success("not_granted")
        }
        val existingId = prefs.getString(KEY_RULE_ID, null) ?: return DndResult.Success("none")
        val existing = runCatching { nm.getAutomaticZenRule(existingId) }.getOrNull() ?: return DndResult.Success("none")
        if (!existing.isEnabled) return DndResult.Success("disabled")

        val (callMode, allowRepeat) = readCallPolicy()
        return runCatching {
            val updated = buildRule(
                ruleName = "我要睡觉值守勿扰",
                conditionUri = existing.conditionId,
                enabled = true,
                callMode = callMode,
                allowRepeatCallers = allowRepeat
            )
            nm.updateAutomaticZenRule(existingId, updated)
            DndResult.Success(existingId)
        }.getOrElse { err ->
            DndResult.Failure("更新勿扰来电策略失败: ${err.message ?: err.javaClass.simpleName}")
        }
    }

    override suspend fun disableOwnRule(): DndResult {
        return disableRuleByPrefKey(
            prefKey = KEY_RULE_ID,
            ruleName = "我要睡觉值守勿扰",
            statusFlow = _ruleStatus
        )
    }

    override suspend fun disableProbeRule(): DndResult {
        return disableRuleByPrefKey(
            prefKey = KEY_PROBE_RULE_ID,
            ruleName = "我要睡觉勿扰测试",
            statusFlow = _probeRuleStatus
        )
    }

    private suspend fun disableRuleByPrefKey(
        prefKey: String,
        ruleName: String,
        statusFlow: MutableStateFlow<AppDndRuleStatus>
    ): DndResult {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return DndResult.Failure("NotificationManager 不可用").also { statusFlow.value = AppDndRuleStatus.ERROR }
        val existingId = prefs.getString(prefKey, null)
        if (existingId == null) {
            statusFlow.value = AppDndRuleStatus.DISABLED
            return DndResult.Success("none")
        }

        if (!nm.isNotificationPolicyAccessGranted) {
            // Keep stored ruleId until DND access is restored so we do not orphan the rule
            statusFlow.value = AppDndRuleStatus.UNAVAILABLE
            return DndResult.Failure("缺少勿扰策略访问权限，无法移除已创建的勿扰规则")
        }

        return runCatching {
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
                val (callMode, allowRepeat) = readCallPolicy()
                val disabledRule = buildRule(
                    ruleName = ruleName,
                    conditionUri = existing.conditionId,
                    enabled = false,
                    callMode = callMode,
                    allowRepeatCallers = allowRepeat
                )
                nm.updateAutomaticZenRule(existingId, disabledRule)
                val removed = nm.removeAutomaticZenRule(existingId)
                if (!removed && nm.getAutomaticZenRule(existingId) != null) {
                    error("系统未移除 AutomaticZenRule")
                }
            }
            prefs.edit().remove(prefKey).apply()
            statusFlow.value = AppDndRuleStatus.DISABLED
            DndResult.Success(existingId)
        }.getOrElse { err ->
            statusFlow.value = AppDndRuleStatus.ERROR
            DndResult.Failure("关闭应用自有勿扰规则失败: ${err.message ?: err.javaClass.simpleName}")
        }
    }

    override fun inspectStatus(): AppDndRuleStatus {
        return inspectStatusByPrefKey(KEY_RULE_ID, _ruleStatus)
    }

    override fun inspectProbeStatus(): AppDndRuleStatus {
        return inspectStatusByPrefKey(KEY_PROBE_RULE_ID, _probeRuleStatus)
    }

    private fun inspectStatusByPrefKey(
        prefKey: String,
        statusFlow: MutableStateFlow<AppDndRuleStatus>
    ): AppDndRuleStatus {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return AppDndRuleStatus.ERROR.also { statusFlow.value = it }
        if (!nm.isNotificationPolicyAccessGranted) {
            return AppDndRuleStatus.UNAVAILABLE.also { statusFlow.value = it }
        }
        val existingId = prefs.getString(prefKey, null) ?: return AppDndRuleStatus.DISABLED.also { statusFlow.value = it }
        val rule = runCatching { nm.getAutomaticZenRule(existingId) }.getOrNull()
        val status = when {
            rule == null -> AppDndRuleStatus.DISABLED
            rule.isEnabled -> AppDndRuleStatus.ENABLED
            else -> AppDndRuleStatus.DISABLED
        }
        statusFlow.value = status
        return status
    }

    private suspend fun readCallPolicy(): Pair<DndCallAllowMode, Boolean> {
        val settings = settingsRepository?.settings?.firstOrNull()
        val mode = DndCallAllowMode.fromName(settings?.dndCallAllowMode)
        val repeat = settings?.dndAllowRepeatCallers ?: true
        return mode to repeat
    }

    private fun buildRule(
        ruleName: String,
        conditionUri: Uri,
        enabled: Boolean,
        callMode: DndCallAllowMode,
        allowRepeatCallers: Boolean
    ): AutomaticZenRule {
        val configComponent = ComponentName(context, MainActivity::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val zenPolicy = buildZenPolicy(callMode, allowRepeatCallers)
            AutomaticZenRule.Builder(ruleName, conditionUri)
                .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                .setZenPolicy(zenPolicy)
                .setEnabled(enabled)
                .setConfigurationActivity(configComponent)
                .setManualInvocationAllowed(false)
                .build()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val zenPolicy = buildZenPolicy(callMode, allowRepeatCallers)
            @Suppress("DEPRECATION")
            AutomaticZenRule(
                ruleName,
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
                ruleName,
                null,
                conditionUri,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                enabled
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun buildZenPolicy(callMode: DndCallAllowMode, allowRepeatCallers: Boolean): ZenPolicy {
        return ZenPolicy.Builder()
            .allowCalls(mapCallAudience(callMode))
            .allowRepeatCallers(allowRepeatCallers)
            .allowAlarms(true)
            .allowMedia(false)
            .allowSystem(false)
            .showFullScreenIntent(true)
            .showInNotificationList(true)
            .build()
    }

    companion object {
        private const val KEY_RULE_ID = "own_zen_rule_id"
        private const val KEY_PROBE_RULE_ID = "probe_zen_rule_id"

        @RequiresApi(Build.VERSION_CODES.Q)
        fun mapCallAudience(mode: DndCallAllowMode): Int = when (mode) {
            DndCallAllowMode.ANYONE -> ZenPolicy.PEOPLE_TYPE_ANYONE
            DndCallAllowMode.CONTACTS -> ZenPolicy.PEOPLE_TYPE_CONTACTS
            DndCallAllowMode.STARRED -> ZenPolicy.PEOPLE_TYPE_STARRED
            DndCallAllowMode.NONE -> ZenPolicy.PEOPLE_TYPE_NONE
        }
    }
}
