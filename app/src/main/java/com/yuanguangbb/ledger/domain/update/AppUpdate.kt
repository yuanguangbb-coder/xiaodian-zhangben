package com.yuanguangbb.ledger.domain.update

/** GitHub 最新 Release 里对更新有用的信息（已抽成纯数据，不依赖 Android / JSON 库）。 */
data class ReleaseInfo(
    /** 规范化版本号，如 "0.10.0"（不带 v 前缀） */
    val version: String,
    /** 原始 tag，如 "v0.10.0" */
    val tag: String,
    /** Release 说明（Markdown 原文），弹窗里展示摘要 */
    val notes: String,
    /** APK 资源文件名 */
    val apkName: String,
    /** APK 直链（browser_download_url） */
    val apkUrl: String,
)

/** 点分版本号解析与比较，如 "0.10.0"、"v0.9.0"。解析不了返回 null。 */
object VersionCompare {

    fun parse(raw: String?): List<Int>? {
        if (raw == null) return null
        val clean = raw.trim().removePrefix("v").removePrefix("V")
        if (clean.isEmpty()) return null
        val parts = clean.split(".")
        if (parts.any { it.isEmpty() || !it.all { ch -> ch.isDigit() } }) return null
        return parts.map { it.toIntOrNull() ?: return null }
    }

    /** 负数 a<b，0 相等，正数 a>b；任一解析不了时返回 null */
    fun compare(a: String?, b: String?): Int? {
        val pa = parse(a) ?: return null
        val pb = parse(b) ?: return null
        val size = maxOf(pa.size, pb.size)
        for (i in 0 until size) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /** [latest] 是否严格高于 [current]；解析不了按没有新版处理 */
    fun isNewer(latest: String?, current: String?): Boolean =
        compare(latest, current)?.let { it > 0 } ?: false
}

/** 要不要弹更新提醒的决策结果。 */
enum class UpdateDecision {
    /** 弹更新对话框 */
    SHOW,

    /** 已是最新版本 */
    UP_TO_DATE,

    /** 这个版本被用户忽略过，自动检查不再弹（手动检查不受此限） */
    IGNORED,

    /** 24 小时内刚提醒过，先不打扰（手动检查不受此限） */
    TOO_SOON,

    /** 自动检查开关关着 */
    DISABLED,
}

/**
 * 更新提醒的纯决策逻辑，和市面 App 一致：只提醒、从不强制，
 * 更不更新完全由用户在弹窗里决定（立即更新 / 稍后 / 忽略此版本）。
 */
object UpdatePolicy {

    /** 点「稍后」后，至少隔这么久才再自动提醒 */
    const val REMIND_INTERVAL_MILLIS: Long = 24L * 60 * 60 * 1000

    /**
     * 自动检查（冷启动静默触发）的决策：
     * 开关开 && 有更高版本 && 该版本没被忽略 && 距上次提醒超过 24 小时，才弹。
     */
    fun autoDecision(
        currentVersion: String,
        release: ReleaseInfo?,
        autoEnabled: Boolean,
        ignoredVersion: String?,
        lastPromptAtMillis: Long,
        nowMillis: Long,
    ): UpdateDecision {
        if (!autoEnabled) return UpdateDecision.DISABLED
        if (release == null || !VersionCompare.isNewer(release.version, currentVersion)) {
            return UpdateDecision.UP_TO_DATE
        }
        if (ignoredVersion != null && VersionCompare.compare(ignoredVersion, release.version) == 0) {
            return UpdateDecision.IGNORED
        }
        if (lastPromptAtMillis > 0 && nowMillis - lastPromptAtMillis < REMIND_INTERVAL_MILLIS) {
            return UpdateDecision.TOO_SOON
        }
        return UpdateDecision.SHOW
    }

    /**
     * 手动检查（设置页按钮）的决策：不受 24 小时和忽略限制，
     * 有更高版本就给弹，没有就明确告诉用户已是最新。
     */
    fun manualDecision(
        currentVersion: String,
        release: ReleaseInfo?,
    ): UpdateDecision {
        if (release == null || !VersionCompare.isNewer(release.version, currentVersion)) {
            return UpdateDecision.UP_TO_DATE
        }
        return UpdateDecision.SHOW
    }

    /** 弹窗正文用的说明摘要：压掉多余空行，过长截断。 */
    fun notesSummary(notes: String, maxChars: Int = 300): String {
        val cleaned = notes.trim()
            .replace(Regex("\n{3,}"), "\n\n")
            .lines().joinToString("\n") { it.trimEnd() }
        if (cleaned.length <= maxChars) return cleaned
        return cleaned.take(maxChars).trimEnd() + "…"
    }
}
