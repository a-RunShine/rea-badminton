package cn.edu.swun.badminton.cardkey

/**
 * 本机激活记录。只保存安装标识和激活结果，不保存明文卡密。
 *
 * 卸载重装、清除应用数据后 SharedPreferences 一起清掉，等于第一次打开，
 * 需要重新输入卡密。旧版升级没有这份记录，也当成第一次打开。
 */
data class CardKeyState(
    val installId: String,
    val activated: Boolean = false,
    val serial: String? = null,
)

/** 激活记录的读写接缝；生产用 SharedPreferences，单测用内存假实现。 */
interface CardKeyStore {
    fun load(): CardKeyState

    fun save(state: CardKeyState)
}
