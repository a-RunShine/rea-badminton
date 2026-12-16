package cn.edu.swun.badminton.login

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView

/**
 * 可见登录页和 17:50 隐藏重登共用的 WebView 加固项。
 *
 * 两处跑的是同一条校内登录路径，设置、console 丢弃和会话清理必须一致；
 * 任何一处漏掉都会把 token 或学号留在 WebView 存储 / logcat 里。
 */
@SuppressLint("SetJavaScriptEnabled")
fun WebView.applySchoolLoginSettings() {
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        useWideViewPort = true
        loadWithOverviewMode = true
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        allowFileAccess = false
        allowContentAccess = false
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
    }
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
}

/** 页面自己的 console 可能带 token 或学号，全部丢弃，不进 logcat。 */
fun WebView.discardConsoleMessages() {
    webChromeClient = object : WebChromeClient() {
        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true
    }
}

/** 清掉学校页面留下的 Cookie 和 localStorage；拿到 token 后立刻调用。 */
fun clearSchoolWebStorage() {
    runCatching { WebStorage.getInstance().deleteAllData() }
    runCatching { CookieManager.getInstance().removeAllCookies(null) }
    runCatching { CookieManager.getInstance().flush() }
}

/** 清掉这个 WebView 的会话、表单历史和缓存。 */
fun WebView.clearSchoolWebViewStorage() {
    clearSchoolWebStorage()
    runCatching { clearHistory() }
    runCatching { clearFormData() }
    runCatching { clearCache(true) }
}
