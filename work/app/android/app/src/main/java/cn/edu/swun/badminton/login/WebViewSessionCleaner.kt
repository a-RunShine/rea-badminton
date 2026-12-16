package cn.edu.swun.badminton.login

/**
 * 删除账号或清掉全部凭证时，顺手清掉 WebView 里的学校 Cookie/localStorage。
 * 登录页自己也会清，但进程在登录中途被杀时可能留下上一次的会话。
 */
object WebViewSessionCleaner {
    fun clearAll() = clearSchoolWebStorage()
}
