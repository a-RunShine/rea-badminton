package cn.edu.swun.badminton

import android.app.Application
import android.webkit.WebView
import cn.edu.swun.badminton.data.AppContainer
import cn.edu.swun.badminton.duty.DutyNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

open class BadmintonApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // 不让 WebView 通过远端调试暴露登录页/内存里的凭证。
        WebView.setWebContentsDebuggingEnabled(false)

        DutyNotifications.ensureChannel(this)

        // 用户强行停止后闹钟会被系统清掉；再次打开 App 时按持久化的开关补排。
        appScope.launch {
            runCatching { container.dutySwitch.sync() }
        }
    }
}
