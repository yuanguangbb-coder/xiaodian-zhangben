package com.yuanguangbb.ledger.ui.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuanguangbb.ledger.LedgerApplication
import com.yuanguangbb.ledger.data.update.ApkDownloader
import com.yuanguangbb.ledger.domain.update.ReleaseInfo
import com.yuanguangbb.ledger.domain.update.UpdatePolicy

/** 当前安装的版本名（versionName），取不到给空串 */
fun Context.appVersionName(): String = runCatching {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0)
    }
    info.versionName ?: ""
}.getOrDefault("")

/**
 * 更新提醒宿主：观察 UpdateViewModel，该弹时弹对话框，并接管
 * 「立即更新」后的下载完成回调 → 拉起系统安装器。
 * 放在主界面和设置页各一份（各自的 ViewModel 实例互不干扰）。
 */
@Composable
fun UpdatePromptHost(viewModel: UpdateViewModel) {
    val context = LocalContext.current
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()

    var pendingDownloadId by remember { mutableStateOf<Long?>(null) }
    var pendingRelease by remember { mutableStateOf<ReleaseInfo?>(null) }

    // 监听 DownloadManager 的完成广播（成功→装，失败→提示+浏览器兜底）
    DisposableEffect(pendingDownloadId) {
        val downloadId = pendingDownloadId
        if (downloadId == null) return@DisposableEffect onDispose { }
        val app = context.applicationContext as LedgerApplication
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != downloadId) return
                val release = pendingRelease
                val status = app.apkDownloader.status(downloadId)
                val uri = if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    app.apkDownloader.uriFor(downloadId)
                } else {
                    null
                }
                if (uri != null) {
                    launchInstaller(receiverContext, uri)
                } else if (release != null) {
                    Toast.makeText(receiverContext, "下载失败，改用浏览器下载", Toast.LENGTH_LONG).show()
                    openInBrowser(receiverContext, release.apkUrl)
                }
                pendingDownloadId = null
                pendingRelease = null
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    val release = prompt ?: return
    AlertDialog(
        onDismissRequest = { viewModel.onLater() },
        title = { Text("发现新版本 v${release.version}") },
        text = {
            val summary = UpdatePolicy.notesSummary(release.notes)
            Text(if (summary.isBlank()) "小店账本有新版本了，要现在更新吗？" else summary)
        },
        confirmButton = {
            TextButton(onClick = {
                val started = startDownload(context, release) { id ->
                    pendingDownloadId = id
                    pendingRelease = release
                }
                // 被引导去开安装权限时不关弹窗：用户开完回来，弹窗还在，再点一次即可
                if (started) viewModel.onUpdateNow()
            }) { Text("立即更新") }
        },
        dismissButton = {
            // 三个选择都要明着给用户：稍后（24 小时后再提醒）/ 忽略此版本（永不再弹这个版本）
            Row {
                TextButton(onClick = { viewModel.onLater() }) { Text("稍后") }
                TextButton(onClick = { viewModel.onIgnore() }) { Text("忽略此版本") }
            }
        },
    )
}

/**
 * 点「立即更新」：先查安装权限，再交给 DownloadManager 下载（通知栏看进度）。
 * 返回 true 表示流程已启动（或已用浏览器兜底），可以关弹窗；
 * 返回 false 表示被引导去系统设置开安装权限，弹窗先留着。
 */
private fun startDownload(context: Context, release: ReleaseInfo, onStarted: (Long) -> Unit): Boolean {
    if (!context.packageManager.canRequestPackageInstalls()) {
        Toast.makeText(context, "请先允许小店账本安装应用，回来再点一次更新", Toast.LENGTH_LONG).show()
        openInstallPermissionSettings(context)
        return false
    }
    val app = context.applicationContext as LedgerApplication
    val id = app.apkDownloader.enqueue(release)
    if (id == null) {
        Toast.makeText(context, "下载没启动起来，改用浏览器下载", Toast.LENGTH_LONG).show()
        openInBrowser(context, release.apkUrl)
        return true
    }
    Toast.makeText(context, "开始下载新版本，可在通知栏看进度", Toast.LENGTH_SHORT).show()
    onStarted(id)
    return true
}

private fun launchInstaller(context: Context, apkUri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(apkUri, ApkDownloader.APK_MIME)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "安装器打不开，请到下载目录手动安装", Toast.LENGTH_LONG).show() }
}

private fun openInstallPermissionSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun openInBrowser(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
