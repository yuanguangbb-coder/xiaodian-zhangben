package com.yuanguangbb.ledger.data.update

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.yuanguangbb.ledger.domain.update.ReleaseInfo
import java.io.File

/**
 * 用系统 DownloadManager 下载新版 APK：通知栏能看进度，下完由调用方拉起系统安装器。
 * 文件落在 App 专属下载目录，不需要存储权限。
 */
class ApkDownloader(context: Context) {

    private val appContext = context.applicationContext
    private val downloadManager =
        appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    /** 开始下载，返回 DownloadManager 的任务 id；起不来返回 null */
    fun enqueue(release: ReleaseInfo): Long? = runCatching {
        // 同名旧包先删掉，DownloadManager 遇到已存在文件会直接失败
        targetFile(release)?.delete()
        val request = DownloadManager.Request(Uri.parse(release.apkUrl))
            .setTitle("小店账本 v${release.version}")
            .setDescription("正在下载新版本")
            .setMimeType(APK_MIME)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(appContext, Environment.DIRECTORY_DOWNLOADS, release.apkName)
        downloadManager.enqueue(request)
    }.getOrNull()

    /** 任务状态：DownloadManager.STATUS_* ；查不到返回 null */
    fun status(downloadId: Long): Int? {
        val cursor = downloadManager.query(DownloadManager.Query().setFilterById(downloadId))
            ?: return null
        return cursor.use {
            if (!it.moveToFirst()) null
            else it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
        }
    }

    /** 下载完成后的 APK Uri（content://），交给系统安装器 */
    fun uriFor(downloadId: Long): Uri? =
        runCatching { downloadManager.getUriForDownloadedFile(downloadId) }.getOrNull()

    private fun targetFile(release: ReleaseInfo): File? =
        appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?.let { File(it, release.apkName) }

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
    }
}
