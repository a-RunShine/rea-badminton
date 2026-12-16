package cn.edu.swun.badminton.security

import android.util.Log

/** 唯一的日志入口：写进去之前先过 Redactor，不直接调用 Log。 */
object SafeLog {
    fun d(tag: String, message: String) {
        Log.d(tag, Redactor.redact(message))
    }

    fun i(tag: String, message: String) {
        Log.i(tag, Redactor.redact(message))
    }

    fun w(tag: String, message: String) {
        Log.w(tag, Redactor.redact(message))
    }

    /**
     * 异常只记 redact 后的说明和异常类型，不把原始 [Throwable] 交给 Log。
     * 原始异常（尤其 message/cause）可能带请求体、token 或学号，会绕过 Redactor。
     */
    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val kind = throwable?.let { " (${it.javaClass.simpleName})" }.orEmpty()
        Log.e(tag, Redactor.redact(message) + kind)
    }
}
