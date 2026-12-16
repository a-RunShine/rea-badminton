package cn.edu.swun.badminton.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import cn.edu.swun.badminton.login.CasAutofill
import cn.edu.swun.badminton.login.LoginDetector
import cn.edu.swun.badminton.login.LoginDraft
import cn.edu.swun.badminton.login.LoginPagePayloadParser
import cn.edu.swun.badminton.login.LoginScripts
import cn.edu.swun.badminton.login.LoginSnapshot
import cn.edu.swun.badminton.login.SchoolDomains
import cn.edu.swun.badminton.login.applySchoolLoginSettings
import cn.edu.swun.badminton.login.clearSchoolWebStorage
import cn.edu.swun.badminton.login.clearSchoolWebViewStorage
import cn.edu.swun.badminton.login.discardConsoleMessages
import cn.edu.swun.badminton.ui.components.StatusDot
import cn.edu.swun.badminton.ui.theme.AppColors
import java.net.URI
import kotlinx.coroutines.delay

/** 登录页状态文字的颜色语义。 */
enum class LoginTone { NORMAL, ALERT, SUCCESS }

/** 登录页顶部的状态行；由调用方决定文字，组件只负责颜色。 */
@Composable
fun LoginStatusLine(
    text: String,
    tone: LoginTone,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(
            when (tone) {
                LoginTone.NORMAL -> AppColors.Ink2
                LoginTone.ALERT -> AppColors.Alert
                LoginTone.SUCCESS -> AppColors.Green
            },
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            color = when (tone) {
                LoginTone.NORMAL -> AppColors.Ink2
                LoginTone.ALERT -> AppColors.Alert
                LoginTone.SUCCESS -> AppColors.Green
            },
            fontSize = 13.sp,
            lineHeight = 19.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

private const val POLL_INTERVAL_MS = 700L
private const val LOGIN_TIMEOUT_MS = 5 * 60 * 1000L
private const val MAX_CAS_FILL_ATTEMPTS = 3
private const val MAX_SCHOOL_CLICK_ATTEMPTS = 2

/**
 * 可见的校内登录 WebView，手动添加和批量登录共用。
 *
 * 安全边界：
 * - 顶层导航只允许 *.swun.edu.cn，其余交给系统浏览器；
 * - 登录完成后清掉 WebView 的 Cookie/localStorage，明文 token 不留在 WebView 存储里；
 * - 页面 console 一律丢弃，不进 logcat。
 *
 * 页面结构识别不了（验证码、页面改版）时不会判失败，只是继续等用户在学校页面上手动完成；
 * 拿到 token 后通过 [onSnapshot] 回到调用方。5 分钟没拿到就 [onTimeout]。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SchoolLoginWebView(
    draft: LoginDraft,
    modifier: Modifier = Modifier,
    onStatus: (String, LoginTone) -> Unit,
    onSnapshot: (LoginSnapshot) -> Unit,
    onTimeout: () -> Unit,
) {
    val context = LocalContext.current
    val currentDraft by rememberUpdatedState(draft)
    val currentStatus by rememberUpdatedState(onStatus)
    val currentSnapshot by rememberUpdatedState(onSnapshot)
    val currentTimeout by rememberUpdatedState(onTimeout)

    var reported by remember(draft) { mutableStateOf(false) }
    val casAutofill = remember(draft) { CasAutofill(MAX_CAS_FILL_ATTEMPTS) }
    var casFillPending by remember(draft) { mutableStateOf(false) }
    var schoolClickTries by remember(draft) { mutableStateOf(0) }

    fun setStatus(text: String, nextTone: LoginTone = LoginTone.NORMAL) {
        currentStatus(text, nextTone)
    }

    fun handleSnapshot(snapshot: LoginSnapshot) {
        if (reported || !snapshot.hasToken) return
        reported = true
        // 已经在内存里拿到凭证，先把 WebView 的 Cookie/localStorage 清掉，
        // 成功和「保存失败」都不把明文 token 留在页面存储里。
        clearSchoolWebStorage()
        setStatus("正在读取登录凭证…")
        currentSnapshot(snapshot)
    }

    fun checkPage(view: WebView) {
        val url = view.url ?: return
        val host = runCatching { URI(url).host }.getOrNull()
        if (!SchoolDomains.isAllowedHost(host)) return
        view.evaluateJavascript(LoginScripts.READ_STATE) { raw ->
            if (reported) return@evaluateJavascript
            val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            val payload = LoginPagePayloadParser.parse(raw)
            handleSnapshot(
                LoginDetector.detect(
                    url = url,
                    storageJson = payload.storageJson,
                    pageText = payload.pageText,
                    cookieHeader = cookie,
                ),
            )
        }
    }

    fun maybeAutoFill(view: WebView, url: String) {
        val pageDraft = currentDraft
        val uri = runCatching { URI(url) }.getOrNull() ?: return
        if (!uri.host.equals("authserver.swun.edu.cn", ignoreCase = true)) return
        if (pageDraft.password.isEmpty()) {
            setStatus("请在学校页面输入学号和密码")
            return
        }
        if (!casAutofill.canAttempt || casFillPending) return

        val pageKey = url.substringBefore('#')
        casFillPending = true

        view.evaluateJavascript(LoginScripts.FORM_READY) { ready ->
            if (!casAutofill.shouldAttempt(pageKey, ready == "true")) {
                casFillPending = false
                return@evaluateJavascript
            }
            view.evaluateJavascript(
                LoginScripts.fillCas(pageDraft.studentId, pageDraft.password),
            ) { raw ->
                casFillPending = false
                when (val result = raw?.trim('"')) {
                    "submitted" -> {
                        casAutofill.markFilled(pageKey)
                        setStatus("已提交学号密码，等待学校返回…")
                    }
                    "captcha-required" -> {
                        casAutofill.markFilled(pageKey)
                        setStatus("请在学校页面输入验证码并点登录")
                    }
                    "form-missing" ->
                        // 页面正在切换，下一次轮询再填，不锁页也不计次数。
                        setStatus("请在学校页面完成登录")
                    "submit-missing" -> {
                        casAutofill.markFilled(pageKey)
                        setStatus("请在学校页面手动完成登录")
                    }
                    else -> setStatus("请在学校页面完成登录")
                }
            }
        }
    }

    fun maybeClickSchoolLogin(view: WebView, url: String) {
        val uri = runCatching { URI(url) }.getOrNull() ?: return
        if (!SchoolDomains.isAllowedHost(uri.host)) return
        if (uri.path?.contains("/pages/login/login/loginSelect") != true) return
        if (schoolClickTries >= MAX_SCHOOL_CLICK_ATTEMPTS) return

        schoolClickTries += 1
        view.evaluateJavascript(LoginScripts.CLICK_SCHOOL_LOGIN) { result ->
            if (result == "true") {
                setStatus("正在打开校内登录…")
            } else if (schoolClickTries >= MAX_SCHOOL_CLICK_ATTEMPTS) {
                setStatus("正在打开校内登录…")
                view.loadUrl(SchoolDomains.dockingUrl(currentDraft.openId))
            }
        }
    }

    val webView = remember(draft) {
        WebView(context).apply {
            applySchoolLoginSettings()
            discardConsoleMessages()

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    if (view == null || request == null) return false
                    if (!request.isForMainFrame) return false
                    val uri = request.url
                    if (SchoolDomains.staysInWebView(uri.scheme, uri.host)) return false
                    if (!openExternally(context, uri)) {
                        setStatus("这个链接没有可用的应用打开", LoginTone.ALERT)
                    }
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    val host = url?.let { runCatching { URI(it).host }.getOrNull() }
                    when {
                        host.equals("authserver.swun.edu.cn", ignoreCase = true) ->
                            setStatus("请在学校页面完成登录")
                        url?.contains("/pages/login/login/loginSelect") == true &&
                            SchoolDomains.isAllowedHost(host) ->
                            setStatus("正在打开校内登录…")
                        url?.contains(":8099") == true ->
                            setStatus("正在等待学校返回登录凭证…")
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    view?.let { if (!reported) checkPage(it) }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true) {
                        setStatus("网页打不开，请检查网络后重试", LoginTone.ALERT)
                    }
                }
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            webView.clearSchoolWebViewStorage()
            webView.stopLoading()
            webView.destroy()
        }
    }

    LaunchedEffect(webView, draft) {
        reported = false
        casFillPending = false
        schoolClickTries = 0
        setStatus("正在打开学校登录页…")
        // 从一个干净的 WebView 会话开始，避免旧 token 被当成这次登录的结果。
        webView.clearSchoolWebViewStorage()
        webView.loadUrl(SchoolDomains.LOGIN_SELECT_URL)

        val deadline = System.currentTimeMillis() + LOGIN_TIMEOUT_MS
        while (!reported && System.currentTimeMillis() < deadline) {
            delay(POLL_INTERVAL_MS)
            if (reported) break
            val url = webView.url ?: continue
            checkPage(webView)
            maybeClickSchoolLogin(webView, url)
            maybeAutoFill(webView, url)
        }
        if (!reported && System.currentTimeMillis() >= deadline) {
            setStatus("登录超时，请返回重试", LoginTone.ALERT)
            currentTimeout()
        }
    }

    AndroidView(
        factory = { webView },
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White),
    )
}

private fun openExternally(context: Context, uri: Uri): Boolean = runCatching {
    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    true
}.getOrDefault(false)
