package com.letmesleep.app.feature.update

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.letmesleep.app.AppContainer
import com.letmesleep.app.BuildConfig
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun UpdateDialog(container: AppContainer, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active by container.database.restSessionDao().observeActiveSession().collectAsState(initial = null)
    var busy by remember { mutableStateOf(true) }
    var release by remember { mutableStateOf<ReleaseInfo?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var message by remember { mutableStateOf("正在检查更新…") }
    LaunchedEffect(Unit) {
        try { val r = Updates.check(); release = r; message = if (r.versionCode > BuildConfig.VERSION_CODE) "发现 ${r.versionName}\n${r.notes}" else "已是最新版本" }
        catch (e: Exception) { message = "检查失败：${e.message ?: "网络错误"}" }
        finally { busy = false }
    }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("检查更新") }, text = { Text(if (active != null) "$message\n\n休息期间不能下载安装，请结束休息后再更新。" else message) },
        confirmButton = {
            val r = release
            if (!busy && r != null && r.versionCode > BuildConfig.VERSION_CODE && active == null) TextButton(onClick = {
                scope.launch {
                    busy = true
                    try {
                        if (container.database.restSessionDao().getNonTerminalSession() != null) error("请先结束休息")
                        val apk = file ?: Updates.download(context, r).also { file = it }
                        if (container.database.restSessionDao().getNonTerminalSession() != null) error("请先结束休息")
                        if (!context.packageManager.canRequestPackageInstalls()) { message = "请允许安装未知来源应用，返回后再次点击安装。"; Updates.allowInstall(context) }
                        else { Updates.install(context, apk); onClose() }
                    } catch (e: Exception) { message = "更新失败：${e.message ?: "请重试"}" }
                    finally { busy = false }
                }
            }) { Text(if (file == null) "下载并安装" else "安装") }
        }, dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("关闭") } })
}
