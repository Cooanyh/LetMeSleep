package com.letmesleep.app.feature.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.letmesleep.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
internal data class ReleaseInfo(val versionCode: Int, val versionName: String, val url: String, val sha256: String, val size: Long, val notes: String)
internal object Updates {
    private const val MANIFEST = "https://static.coren.xin/letmesleep/update.json"
    private val client = OkHttpClient.Builder().followRedirects(false).connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).build()
    fun parse(text: String): ReleaseInfo {
        val r = Json { ignoreUnknownKeys = true }.decodeFromString<ReleaseInfo>(text)
        require(r.versionCode > 0 && r.versionName.matches(Regex("[A-Za-z0-9._-]{1,40}")))
        val uri = URI(r.url)
        require(uri.scheme == "https" && uri.host == "static.coren.xin" && uri.port == -1 && uri.userInfo == null && uri.query == null && uri.fragment == null && uri.rawPath.matches(Regex("/letmesleep/releases/[A-Za-z0-9._-]+\\.apk")))
        require(r.sha256.matches(Regex("[a-f0-9]{64}")) && r.size in 1..100_000_000 && r.notes.length <= 2000)
        return r
    }
    suspend fun check(): ReleaseInfo = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(MANIFEST).header("Cache-Control", "no-cache").build()).execute().use { response ->
            check(response.isSuccessful) { "更新服务暂不可用（${response.code}）" }
            val body = response.body ?: error("更新信息为空")
            check(body.contentLength() in -1..65536) { "更新信息过大" }
            val source = body.source(); source.request(65537)
            check(source.buffer.size <= 65536) { "更新信息过大" }
            parse(source.readUtf8())
        }
    }
    @Suppress("DEPRECATION")
    suspend fun download(context: Context, release: ReleaseInfo): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "update.apk")
        try {
            client.newCall(Request.Builder().url(release.url).build()).execute().use { response ->
                check(response.isSuccessful) { "下载安装包失败（${response.code}）" }
                val body = response.body ?: error("安装包为空")
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                body.byteStream().use { input -> file.outputStream().use { output ->
                    val buffer = ByteArray(32768)
                    while (true) { val n = input.read(buffer); if (n < 0) break; total += n; check(total <= release.size); digest.update(buffer, 0, n); output.write(buffer, 0, n) }
                } }
                check(total == release.size && digest.digest().joinToString("") { "%02x".format(it) } == release.sha256) { "安装包校验失败" }
            }
            val pm = context.packageManager
            val flags = if (android.os.Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: error("安装包无效")
            val installed = pm.getPackageInfo(context.packageName, flags)
            fun certs(p: android.content.pm.PackageInfo): Set<String> {
                val signatures = if (android.os.Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures
                return signatures.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }.toSet()
            }
            val version = if (android.os.Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
            check(archive.packageName == context.packageName && version == release.versionCode.toLong() && certs(installed).isNotEmpty() && certs(archive) == certs(installed)) { "安装包签名或版本不匹配" }
            file
        } catch (e: Exception) { file.delete(); throw e }
    }
    fun install(context: Context, file: File) {
        check(context.packageManager.canRequestPackageInstalls()) { "请先允许本应用安装未知来源应用" }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    fun allowInstall(context: Context) = context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
}
