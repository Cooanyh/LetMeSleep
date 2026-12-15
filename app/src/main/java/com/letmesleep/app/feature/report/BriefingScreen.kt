package com.letmesleep.app.feature.report

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.ui.components.GlassCard
import com.letmesleep.app.ui.components.PillTone
import com.letmesleep.app.ui.components.SectionHeader
import com.letmesleep.app.ui.components.StatusPill
import com.letmesleep.app.ui.theme.LetMeSleepPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BriefingScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val latestSession by container.database.restSessionDao().observeLatestSession().collectAsState(initial = null)
    val events by container.database.eventDao().observeRecentEvents().collectAsState(initial = emptyList())
    val decisions by container.database.eventDao().observeRecentDecisions().collectAsState(initial = emptyList())
    val gaps by container.database.coverageGapDao().observeRecent().collectAsState(initial = emptyList())

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "晨间 / 小憩简报",
                subtitle = "汇总待处理事件、唤醒决策依据与未覆盖提示"
            )
        }

        item {
            GlassCard(borderColor = LetMeSleepPalette.MoonlightGold.copy(alpha = 0.35f)) {
                if (latestSession == null) {
                    Text("尚无休息会话记录", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "开启一次夜间睡眠或小憩（支持影子模式），结束后将在此生成完整简报。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextSecondary
                    )
                } else {
                    val s = latestSession!!
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = "${if (s.mode == "NIGHT") "夜间睡眠" else "小憩"} · ${s.guardMode}",
                            icon = Icons.Default.NightsStay,
                            tone = PillTone.INFO
                        )
                        StatusPill(
                            text = s.state,
                            icon = if (s.state == "DEGRADED" || s.state == "FAILED") Icons.Default.Warning else Icons.Default.CheckCircle,
                            tone = if (s.state == "DEGRADED" || s.state == "FAILED") PillTone.ERROR else PillTone.HEALTHY
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "开始: ${timeFmt.format(Date(s.startAtMillis))}" +
                            (s.actualEndAtMillis?.let { "  ·  结束: ${timeFmt.format(Date(it))}" } ?: "  ·  进行中"),
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("事件 ${events.size}", style = MaterialTheme.typography.labelLarge, color = LetMeSleepPalette.MoonlightGold)
                        Text("决策 ${decisions.size}", style = MaterialTheme.typography.labelLarge, color = LetMeSleepPalette.DawnTeal)
                        Text(
                            "缺口 ${gaps.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (gaps.isEmpty()) LetMeSleepPalette.HealthyEmerald else LetMeSleepPalette.CoralError
                        )
                    }
                }
            }
        }

        if (gaps.isNotEmpty()) {
            item {
                Text(
                    text = "未覆盖与异常降级提示 (${gaps.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = LetMeSleepPalette.CoralError
                )
            }
            items(gaps.take(5), key = { it.id }) { gap ->
                GlassCard(
                    borderColor = LetMeSleepPalette.CoralError.copy(alpha = 0.45f),
                    containerColor = LetMeSleepPalette.CoralErrorSoft
                ) {
                    StatusPill(
                        text = gap.severity,
                        icon = Icons.Default.Error,
                        tone = PillTone.ERROR
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(gap.cause, style = MaterialTheme.typography.bodyMedium, color = LetMeSleepPalette.TextPrimary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(timeFmt.format(Date(gap.startAtMillis)), style = MaterialTheme.typography.labelSmall, color = LetMeSleepPalette.TextSecondary)
                }
            }
        }

        item {
            Text(
                text = "事件与待处理事项 (${events.size})",
                style = MaterialTheme.typography.titleMedium,
                color = LetMeSleepPalette.TextPrimary
            )
        }

        if (events.isEmpty()) {
            item {
                GlassCard {
                    Text(
                        "暂无事件记录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextSecondary
                    )
                }
            }
        } else {
            items(events, key = { it.id }) { ev ->
                GlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${ev.title} · rev ${ev.revision}",
                            style = MaterialTheme.typography.titleSmall,
                            color = LetMeSleepPalette.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            text = ev.risk,
                            icon = Icons.Default.Warning,
                            tone = when (ev.risk) {
                                "CRITICAL", "HIGH" -> PillTone.ERROR
                                "MEDIUM" -> PillTone.WARNING
                                else -> PillTone.NEUTRAL
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "紧迫度=${ev.urgency} · 需本人=${ev.requiresUser} · 状态=${ev.status}",
                        style = MaterialTheme.typography.labelSmall,
                        color = LetMeSleepPalette.TextMuted
                    )
                    ev.completionDeadlineAtIso?.let {
                        Spacer(modifier = Modifier.height(6.dp))
                        StatusPill(
                            text = "截止: $it",
                            icon = Icons.Default.Schedule,
                            tone = PillTone.INFO
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = ev.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextSecondary
                    )
                }
            }
        }

        item {
            Text(
                text = "决策与唤醒时间线 (${decisions.size})",
                style = MaterialTheme.typography.titleMedium,
                color = LetMeSleepPalette.TextPrimary
            )
        }

        items(decisions.take(20), key = { it.id }) { log ->
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = log.action,
                        icon = Icons.Default.Alarm,
                        tone = if (log.validationStatus == "VALID") PillTone.INFO else PillTone.WARNING
                    )
                    Text(
                        text = "rev=${log.eventRevision} · ${log.validationStatus}",
                        style = MaterialTheme.typography.labelSmall,
                        color = LetMeSleepPalette.TextMuted
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(log.reason, style = MaterialTheme.typography.bodySmall, color = LetMeSleepPalette.TextSecondary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${log.model} · ${timeFmt.format(Date(log.createdAtMillis))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = LetMeSleepPalette.TextMuted
                )
            }
        }
    }
}
