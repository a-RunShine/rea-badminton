package cn.edu.swun.badminton.duty

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import cn.edu.swun.badminton.login.CasAutofill
import cn.edu.swun.badminton.login.LoginDetector
import cn.edu.swun.badminton.login.LoginPagePayloadParser
import cn.edu.swun.badminton.login.LoginScripts
import cn.edu.swun.badminton.login.LoginSnapshot
import cn.edu.swun.badminton.login.SchoolDomains
import cn.edu.swun.badminton.login.applySchoolLoginSettings
import cn.edu.swun.badminton.login.clearSchoolWebViewStorage
import cn.edu.swun.badminton.login.discardConsoleMessages
import java.net.URI
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * 17:50 前台服务里的隐藏 WebView，走和手动登录同一条「校内登录」路径。
 *
 * 不挂到任何窗口上：服务里没有 Activity，也拿不到悬浮窗权限。DOM 和 JS 仍然可用，
 * 但布局尺寸全是 0，所以 [LoginScripts] 的定位只看稳定属性和计算样式，不看
 * offsetWidth。真实页面能否走通只能真机验收；这里任何失败都返回 null，
 * 由 [AutoLoginRefresher] 降级成「要你重登」。
 */
class WebViewAutoLoginDriver(
    context: Context,
    private val pollIntervalMillis: Long = 400L,
    private val maxWaitMillis: Long = 55_000L,
) : AutoLoginDriver {

    private val appContext = context.applicationContext

    override suspend fun login(request: AutoLoginRequest): LoginSnapshot? =
        withContext(Dispatchers.Main.immediate) {
            val view = runCatching { createWebView() }.getOrNull() ?: return@withContext null
            try {
                runLoginLoop(view, request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                null
            } finally {
                runCatching { view.clearSchoolWebViewStorage() }
                runCatching { view.stopLoading() }
                runCatching { view.destroy() }
            }
        }

    private suspend fun runLoginLoop(view: WebView, request: AutoLoginRequest): LoginSnapshot? {
        view.clearSchoolWebViewStorage()
        view.loadUrl(SchoolDomains.LOGIN_SELECT_URL)

        val deadline = SystemClock.uptimeMillis() + maxWaitMillis
        var schoolClickTries = 0
        val casAutofill = CasAutofill(MAX_FILL_ATTEMPTS)

        while (SystemClock.uptimeMillis() < deadline) {
            delay(pollIntervalMillis)
            val url = view.url ?: continue
            val host = runCatching { URI(url).host }.getOrNull()
            if (!SchoolDomains.isAllowedHost(host)) continue

            val snapshot = readSnapshot(view, url)
            if (snapshot.hasToken) return snapshot

            if (url.contains("/pages/login/login/loginSelect") &&
                schoolClickTries < MAX_SCHOOL_CLICK_TRIES
            ) {
                schoolClickTries += 1
                val clicked = evaluate(view, LoginScripts.CLICK_SCHOOL_LOGIN)
                if (clicked != "true" && schoolClickTries >= MAX_SCHOOL_CLICK_TRIES) {
                    view.loadUrl(SchoolDomains.dockingUrl(request.openId))
                }
            }

            if (host.equals(CAS_HOST, ignoreCase = true) && casAutofill.canAttempt) {
                val ready = evaluate(view, LoginScripts.FORM_READY) == "true"
                if (casAutofill.shouldAttempt(url.substringBefore('#'), ready)) {
                    evaluate(view, LoginScripts.fillCas(request.studentId, request.password))
                }
            }
        }
        return null
    }

    private suspend fun readSnapshot(view: WebView, url: String): LoginSnapshot {
        val raw = evaluate(view, LoginScripts.READ_STATE)
        val payload = LoginPagePayloadParser.parse(raw)
        val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        return LoginDetector.detect(
            url = url,
            storageJson = payload.storageJson,
            pageText = payload.pageText,
            cookieHeader = cookie,
        )
    }

    private suspend fun evaluate(view: WebView, script: String): String? =
        suspendCancellableCoroutine { continuation ->
            view.evaluateJavascript(script) { value ->
                if (continuation.isActive) continuation.resume(value)
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView = WebView(appContext).apply {
        // 和可见登录页共用同一套设置；页面按 UA 语言切中英文，这里保持默认 en-US。
        applySchoolLoginSettings()
        // 页面 console 可能带 token/学号，不能进 logcat。
        discardConsoleMessages()
        webViewClient = object : WebViewClient() {
            /** 无人值守时只走学校域名；微信授权、支付等外部链接直接拦掉。 */
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
            ): Boolean {
                if (request == null || !request.isForMainFrame) return false
                return !SchoolDomains.staysInWebView(request.url.scheme, request.url.host)
            }
        }
    }

    private companion object {
        const val CAS_HOST = "authserver.swun.edu.cn"
        const val MAX_SCHOOL_CLICK_TRIES = 2
        const val MAX_FILL_ATTEMPTS = 3
    }
}
