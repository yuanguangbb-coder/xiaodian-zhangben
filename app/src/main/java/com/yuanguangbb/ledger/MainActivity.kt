package com.yuanguangbb.ledger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yuanguangbb.ledger.navigation.LedgerNavHost
import com.yuanguangbb.ledger.ui.AppViewModelProvider
import com.yuanguangbb.ledger.ui.lock.LockScreen
import com.yuanguangbb.ledger.ui.theme.LedgerTheme
import com.yuanguangbb.ledger.ui.update.UpdatePromptHost
import com.yuanguangbb.ledger.ui.update.UpdateViewModel
import com.yuanguangbb.ledger.ui.update.appVersionName

class MainActivity : ComponentActivity() {

    /** 退到后台超过这个时间，回来就要重新输密码 */
    private val relockAfterMillis = 30_000L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as LedgerApplication
        setContent {
            LedgerTheme {
                val pinSet = remember { app.settings.isPinSet }
                var unlocked by rememberSaveable { mutableStateOf(!pinSet) }
                var backgroundedAt by remember { mutableLongStateOf(0L) }

                // 切到后台记一下时间（拍单据、选文件也会触发，30 秒内回来不锁）
                LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                    backgroundedAt = System.currentTimeMillis()
                }
                LifecycleEventEffect(Lifecycle.Event.ON_START) {
                    if (pinSet && backgroundedAt > 0 &&
                        System.currentTimeMillis() - backgroundedAt > relockAfterMillis
                    ) {
                        unlocked = false
                    }
                    backgroundedAt = 0
                }

                if (unlocked) {
                    Box(Modifier.fillMaxSize()) {
                        LedgerNavHost()
                        // 市面 App 那种更新提醒：冷启动静默查一次，有新版才弹窗，
                        // 更不更新由用户决定（立即更新 / 稍后 / 忽略此版本），从不强制。
                        val updateViewModel: UpdateViewModel =
                            viewModel(factory = AppViewModelProvider.Factory)
                        val currentVersion = remember { appVersionName(app) }
                        LaunchedEffect(Unit) { updateViewModel.autoCheck(currentVersion) }
                        UpdatePromptHost(updateViewModel)
                    }
                } else {
                    LockScreen(
                        verify = { pin -> app.settings.verifyPin(pin) },
                        guard = app.settings,
                        onUnlocked = { unlocked = true },
                    )
                }
            }
        }
    }
}