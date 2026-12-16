package cn.edu.swun.badminton.login

/**
 * CAS 表单什么时候该填：页面已就绪、同一个页面只填一次、总共最多填几次。
 *
 * 可见登录页和隐藏重登共用一个判定，避免两边行为不一致：一边重复提交、
 * 另一边只填一次。这里只管“要不要填”，真正注入脚本仍是 [LoginScripts.fillCas]。
 */
class CasAutofill(private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS) {
    private var filledPage: String? = null
    private var attempts = 0

    /** 已经到次数上限，调用方不必再去问页面准备好了没有。 */
    val canAttempt: Boolean
        get() = attempts < maxAttempts

    /**
     * @param pageKey 去掉 fragment 的页面地址，用来识别是不是同一个页面
     * @param formReady 页面上的学号/密码框是否已经出现
     * @return true 表示这次应该注入填表脚本
     */
    fun shouldAttempt(pageKey: String, formReady: Boolean): Boolean {
        if (!formReady || !canAttempt) return false
        return filledPage != pageKey
    }

    /**
     * 填表真正落到页面上之后才锁住这一页。页面在「检查就绪」和「注入填表」之间
     * 被替换掉时会返回 form-missing，这种情况不锁页、不计次数，下一次轮询重试。
     */
    fun markFilled(pageKey: String) {
        filledPage = pageKey
        attempts += 1
    }

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 3
    }
}
