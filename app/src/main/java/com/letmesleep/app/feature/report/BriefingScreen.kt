package com.letmesleep.app.feature.report

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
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
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("晨间 / 小憩简报", style = MaterialTheme.typography.headlineSmall)
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (latestSession == null) {
                        Text("尚无休息会话记录。", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        val s = latestSession!!
                        Text("最近会话: ${s.mode} (${s.guardMode}) · 状态=${s.state}", style = MaterialTheme.typography.titleMedium)
                        Text("开始: ${timeFmt.format(Date(s.startAtMillis))}", style = MaterialTheme.typography.bodySmall)
                        s.actualEndAtMillis?.let {
                            Text("结束: ${timeFmt.format(Date(it))}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        if (gaps.isNotEmpty()) {
            item {
                Text("未覆盖与降级提示 (${gaps.size})", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            }
            items(gaps.take(5), key = { it.id }) { gap ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(gap.cause, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(timeFmt.format(Date(gap.startAtMillis)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }

        item {
            Text("事件与待处理事项 (${events.size})", style = MaterialTheme.typography.titleMedium)
        }

        if (events.isEmpty()) {
            item {
                Text("暂无事件记录。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(events, key = { it.id }) { ev ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${ev.title} [rev=${ev.revision}]", style = MaterialTheme.typography.titleSmall)
                        Text("风险=${ev.risk} | 紧迫度=${ev.urgency} | 需本人=${ev.requiresUser} | 状态=${ev.status}", style = MaterialTheme.typography.bodySmall)
                        ev.completionDeadlineAtIso?.let {
                            Text("完成截止: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Text("依据: ${ev.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            Text("决策与唤醒历史 (${decisions.size})", style = MaterialTheme.typography.titleMedium)
        }

        items(decisions.take(20), key = { it.id }) { log ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("${log.action} (${log.validationStatus}) · rev=${log.eventRevision}", style = MaterialTheme.typography.titleSmall)
                    Text(log.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${log.model} · ${timeFmt.format(Date(log.createdAtMillis))}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
