package cn.edu.swun.badminton.engine

/**
 * 引擎里唯一的时间来源。真机用系统时钟，测试用可以任意拨动的假时钟。
 * 引擎不引用任何 Android 类型，所以这里只用毫秒长整数。
 */
fun interface EngineClock {
    fun nowMillis(): Long
}

object SystemEngineClock : EngineClock {
    override fun nowMillis(): Long = System.currentTimeMillis()
}

/** 账号来源：引擎只认 id 和 accessToken，不关心 Room、加密和界面。 */
fun interface AccountSource {
    suspend fun current(): List<EngineAccount>
}

data class EngineAccount(
    val id: String,
    val accessToken: String,
    /** 界面和订单上显示的账号名；引擎不关心它从哪来。 */
    val name: String = "",
)
