package com.letmesleep.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.AppSubpage
import com.letmesleep.app.BuildConfig
import com.letmesleep.app.feature.update.UpdateDialog
import com.letmesleep.app.data.ai.AiProviderPresets
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.DndCallAllowMode
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosLargeNavBar
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

@Composable
fun SettingsScreen(
    container: AppContainer,
    onOpenSubpage: (AppSubpage) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IosTheme.colors
    var showUpdate by remember { mutableStateOf(false) }
    if (showUpdate) UpdateDialog(container) { showUpdate = false }
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val aiStatus by container.aiProvider.status.collectAsState()
    val dndStatus by container.dndController.ruleStatus.collectAsState()

    var health by remember { mutableStateOf(SystemHealthSnapshot.placeholder()) }
    var wakeTimeSummary by remember { mutableStateOf("07:30") }

    LaunchedEffect(settings, aiStatus, dndStatus) {
        health = withContext(Dispatchers.IO) {
            container.permissionDiagnostics.inspectAndSyncVerification(
                settingsRepository = container.settingsRepository,
                settings = settings,
                appOwnedDndRuleStatus = dndStatus,
                aiProviderStatus = aiStatus
            )
        }
        if (settings.userProfileEncryptedJson.isNotBlank()) {
            val parsed = withContext(Dispatchers.IO) {
                container.cipher.decrypt(settings.userProfileEncryptedJson)
                    ?.let { runCatching { Json.decodeFromString<UserProfileContext>(it) }.getOrNull() }
            }
            if (parsed != null) {
                wakeTimeSummary = parsed.normalWakeTime
            }
        }
    }

    val sourcesSummary = buildList {
        if (settings.listenWeChat) add("微信")
        if (settings.listenQq) add("QQ")
        if (settings.listenOther) add("其他")
    }.joinToString("、").ifBlank { "未开启" }

    val presetName = remember(settings.aiBaseUrl) {
        if (settings.aiBaseUrl.isBlank()) "未配置" else AiProviderPresets.matchByBaseUrl(settings.aiBaseUrl).displayName
    }
    val isAiConfigFilled = settings.aiBaseUrl.isNotBlank() &&
        settings.aiModel.isNotBlank() &&
        settings.aiApiKeyEncrypted.isNotBlank()
    val aiSummary = when (aiStatus) {
        AiProviderStatus.CONNECTED -> "$presetName · 已验证"
        AiProviderStatus.ERROR -> "$presetName · 异常"
        AiProviderStatus.NOT_CONFIGURED -> if (isAiConfigFilled) "$presetName · 待测试" else "未配置"
    }

    val privacySummary = when (settings.privacyLevel) {
        "STRICT" -> "严格匿名化"
        "LOCAL_ONLY" -> "仅本地"
        else -> "标准脱敏"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            IosLargeNavBar(title = "设置")
        }

        item {
            IosGroupedSection(header = "核心与连接") {
                IosSettingsRow(
                    icon = Icons.Default.Shield,
                    iconTint = if (health.canStartRealGuard) colors.green else colors.orange,
                    title = "权限与响铃诊断",
                    valueText = if (health.canStartRealGuard) "已就绪" else "差 ${health.blockingReasons.size} 项",
                    valueColor = if (health.canStartRealGuard) colors.green else colors.orange,
                    showChevron = true,
                    onClick = { onOpenSubpage(AppSubpage.Diagnostics) }
                )
                IosInsetDivider()
                IosSettingsRow(
                    icon = Icons.Default.Notifications,
                    iconTint = colors.green,
                    title = "消息监听来源",
                    valueText = sourcesSummary,
                    showChevron = true,
                    onClick = { onOpenSubpage(AppSubpage.SettingsSources) }
                )
                IosInsetDivider()
                val callPolicyMode = DndCallAllowMode.fromName(settings.dndCallAllowMode)
                IosSettingsRow(
                    icon = Icons.Default.Call,
                    iconTint = if (callPolicyMode == DndCallAllowMode.NONE) colors.orange else colors.green,
                    title = "勿扰来电放行",
                    valueText = callPolicyMode.shortLabel,
                    showChevron = true,
                    onClick = { onOpenSubpage(AppSubpage.SettingsCallPolicy) }
                )
                IosInsetDivider()
                IosSettingsRow(
                    icon = Icons.Default.AutoAwesome,
                    iconTint = colors.accentBlue,
                    title = "AI 模型与接口",
                    valueText = aiSummary,
                    valueColor = when (aiStatus) {
                        AiProviderStatus.CONNECTED -> colors.green
                        AiProviderStatus.ERROR -> colors.red
                        AiProviderStatus.NOT_CONFIGURED -> colors.labelSecondary
                    },
                    showChevron = true,
                    onClick = { onOpenSubpage(AppSubpage.SettingsAi) }
                )
            }
        }

        item {
            IosGroupedSection(header = "算法与作息") {
                IosSettingsRow(
                    icon = Icons.Default.Schedule,
                    iconTint = colors.orange,
                    title = "唤醒时间与缓冲",
                    valueText = "夜间 ${settings.nightPrepMinutes}+${settings.nightBufferMinutes}分",
                    showChevron = true,
                    onClick = { onOpenSubpage(AppSubpage.SettingsBuffers) }
                )
                IosInsetDivider()
                IosSettingsRow(
                    icon = Icons.Default.Person,
                    iconTint = colors.sleepIndigo,
                    title = "个人背景与作息",
                    valueText = "起床 $wakeTimeSummary",
                    showChevron = true,
                    onClick = { onOpenSubpage(AppSubpage.SettingsProfile) }
                )
            }
        }

        item {
            IosGroupedSection(header = "隐私与数据") {
                IosSettingsRow(
                    icon = Icons.Default.Lock,
                    iconTint = colors.napTeal,
                    title = "隐私保护与数据清理",
                    valueText = privacySummary,
                    showChevron = true,
                    onClick = { onOpenSubpage(AppSubpage.SettingsPrivacy) }
                )
            }
        }

        item {
            IosGroupedSection(header = "工具与关于") {
                IosSettingsRow(
                    icon = Icons.Default.Science,
                    iconTint = colors.sleepIndigo,
                    title = "AI 模拟器与历史回放",
                    valueText = "沙盒",
                    showChevron = true,
                    onClick = { onOpenSubpage(AppSubpage.SettingsSimulator) }
                )
                IosInsetDivider()
                IosSettingsRow(icon = Icons.Default.Info, iconTint = colors.sleepIndigo, title = "检查更新", valueText = "v${BuildConfig.VERSION_NAME}", showChevron = true, onClick = { showUpdate = true })
                IosInsetDivider()
                IosSettingsRow(
                    icon = Icons.Default.Info,
                    iconTint = colors.labelSecondary,
                    title = "关于与安全声明",
                    valueText = "v${BuildConfig.VERSION_NAME}",
                    showChevron = true,
                    onClick = { onOpenSubpage(AppSubpage.SettingsAbout) }
                )
            }
        }
    }
}
