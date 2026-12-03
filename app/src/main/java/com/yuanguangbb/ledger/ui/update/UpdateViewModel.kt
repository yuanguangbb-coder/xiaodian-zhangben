package com.yuanguangbb.ledger.ui.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuanguangbb.ledger.data.settings.AppSettings
import com.yuanguangbb.ledger.data.update.UpdateChecker
import com.yuanguangbb.ledger.domain.update.ReleaseInfo
import com.yuanguangbb.ledger.domain.update.UpdateDecision
import com.yuanguangbb.ledger.domain.update.UpdatePolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 更新提醒的状态机：只负责「查 + 按 UpdatePolicy 决定弹不弹」，
 * 下载和安装交给界面层（需要 Context）。绝不自动下载、绝不强制更新。
 */
class UpdateViewModel(
    private val settings: AppSettings,
    private val checker: UpdateChecker,
) : ViewModel() {

    /** 非 null 时界面弹更新对话框，内容就是这个新版本 */
    private val _prompt = MutableStateFlow<ReleaseInfo?>(null)
    val prompt: StateFlow<ReleaseInfo?> = _prompt.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    /** 手动检查的文字反馈：「已是最新版本」/「检查失败…」，界面用 Snackbar 展示后 consume */
    private val _manualMessage = MutableStateFlow<String?>(null)
    val manualMessage: StateFlow<String?> = _manualMessage.asStateFlow()

    val autoCheckEnabled: StateFlow<Boolean> = settings.autoCheckUpdate

    private var autoCheckedThisProcess = false

    fun setAutoCheckEnabled(enabled: Boolean) = settings.setAutoCheckUpdate(enabled)

    fun consumeManualMessage() {
        _manualMessage.value = null
    }

    /**
     * 冷启动静默自动检查：每个进程只跑一次；失败、无网、没新版、被忽略、24 小时内刚提醒过，
     * 全部静默，什么都不弹。
     */
    fun autoCheck(currentVersion: String) {
        if (autoCheckedThisProcess) return
        autoCheckedThisProcess = true
        viewModelScope.launch {
            val release = checker.fetchLatest()
            val now = System.currentTimeMillis()
            settings.lastUpdateCheckAtMillis = now
            val decision = UpdatePolicy.autoDecision(
                currentVersion = currentVersion,
                release = release,
                autoEnabled = settings.autoCheckUpdate.value,
                ignoredVersion = settings.ignoredUpdateVersion,
                lastPromptAtMillis = settings.lastUpdatePromptAtMillis,
                nowMillis = now,
            )
            if (decision == UpdateDecision.SHOW && release != null) {
                settings.lastUpdatePromptAtMillis = now
                _prompt.value = release
            }
        }
    }

    /** 设置页手动检查：不受开关/忽略/24 小时限制，没新版也明确给反馈。 */
    fun manualCheck(currentVersion: String) {
        if (_checking.value) return
        viewModelScope.launch {
            _checking.value = true
            val release = checker.fetchLatest()
            settings.lastUpdateCheckAtMillis = System.currentTimeMillis()
            _checking.value = false
            if (release == null) {
                _manualMessage.value = "检查失败，请检查网络后再试"
                return@launch
            }
            if (UpdatePolicy.manualDecision(currentVersion, release) == UpdateDecision.SHOW) {
                _prompt.value = release
            } else {
                _manualMessage.value = "已是最新版本（v$currentVersion）"
            }
        }
    }

    /** 「立即更新」：界面层接管下载，弹窗先关；不记忽略、不改提醒时间 */
    fun onUpdateNow() {
        _prompt.value = null
    }

    /** 「稍后」：关弹窗；提醒时间已在弹出时记下，24 小时内不再自动弹 */
    fun onLater() {
        _prompt.value = null
    }

    /** 「忽略此版本」：这个版本以后永不再自动弹，出更高版本才弹 */
    fun onIgnore() {
        _prompt.value?.let { settings.ignoredUpdateVersion = it.version }
        _prompt.value = null
    }
}
