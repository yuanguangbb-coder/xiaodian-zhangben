package com.yuanguangbb.ledger.data.update

import com.yuanguangbb.ledger.domain.update.ReleaseInfo
import com.yuanguangbb.ledger.domain.update.ReleaseJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 向 GitHub Releases 查最新版本。
 *
 * 隐私：只发一个普通的 GET 请求读公开的版本信息，
 * 不带任何账本数据、设备标识或账号信息。查不到（无网/超时/解析失败）返回 null，调用方静默处理。
 */
class UpdateChecker {

    suspend fun fetchLatest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "XiaodianZhangben-Android")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                ReleaseJson.parseLatest(body)
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    companion object {
        const val LATEST_RELEASE_URL =
            "https://api.github.com/repos/yuanguangbb-coder/xiaodian-zhangben/releases/latest"
        const val RELEASES_PAGE_URL =
            "https://github.com/yuanguangbb-coder/xiaodian-zhangben/releases/latest"
        private const val TIMEOUT_MILLIS = 8_000
    }
}
