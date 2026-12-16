package cn.edu.swun.badminton.login

import java.net.URLEncoder

/**
 * 登录 WebView 的域名边界。只有学校域名留在 WebView 内；
 * 微信授权、支付等外部链接一律交给系统浏览器。
 */
object SchoolDomains {
    const val ROOT_DOMAIN = "swun.edu.cn"
    const val LOGIN_SELECT_URL = "http://zhcgm.swun.edu.cn/pages/login/login/loginSelect"
    const val DOCKING_URL = "http://zhcgm.swun.edu.cn:8099/api/docking/getLoginUserInfo"
    private const val DOCKING_PORT = 8099

    fun isAllowedHost(host: String?): Boolean {
        val normalized = host
            ?.trim()
            ?.trimEnd('.')
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
            ?: return false
        return normalized == ROOT_DOMAIN || normalized.endsWith(".$ROOT_DOMAIN")
    }

    fun staysInWebView(scheme: String?, host: String?): Boolean {
        val isHttp = scheme.equals("http", ignoreCase = true) ||
            scheme.equals("https", ignoreCase = true)
        return isHttp && isAllowedHost(host)
    }

    /** 校内登录最终会跳到这个地址；openId 为空时也保留参数本身。 */
    fun dockingUrl(openId: String?): String =
        "$DOCKING_URL?openId=" + URLEncoder.encode(openId.orEmpty(), "UTF-8")
}
