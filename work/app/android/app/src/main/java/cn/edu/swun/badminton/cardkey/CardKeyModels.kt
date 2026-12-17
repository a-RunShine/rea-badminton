package cn.edu.swun.badminton.cardkey

/**
 * 卡密输入规范化：去掉所有空白和连字符、转大写。
 * 服务端 `store.normalize_card_key` 用同一条规则，App 本地判断保持一致。
 */
object CardKeyNormalizer {
    private val separators = Regex("[\\s\\-]+")

    fun normalize(raw: String): String = raw.replace(separators, "").uppercase()
}

/**
 * 测试专用卡密的判断接缝。
 *
 * 实现只在测试版（trial）源集里，由测试版 Application 挂进来；正式版（prod）
 * 里 [TestCardKeys.policy] 一直是 null，正式包根本不包含测试卡密的字符串。
 */
interface TestCardKeyPolicy {
    /** 测试专用卡密的展示形式，只在测试版界面/文档里出现。 */
    val display: String

    /** 入参应已规范化（见 [CardKeyNormalizer]）。 */
    fun matchesNormalized(normalized: String): Boolean
}

object TestCardKeys {
    @Volatile
    var policy: TestCardKeyPolicy? = null

    fun matches(normalized: String): Boolean = policy?.matchesNormalized(normalized) == true
}

/** 卡密校验的最终结果，界面据此给提示，不暴露内部传输细节。 */
sealed interface CardKeyOutcome {
    /** 服务端确认有效（或测试版识别测试专用卡密）；[serial] 是卡密序号，可空。 */
    data class Valid(val serial: String?) : CardKeyOutcome

    /** 卡密不存在或格式不对。 */
    data object Invalid : CardKeyOutcome

    /** 卡密已停用。 */
    data object Disabled : CardKeyOutcome

    /** 卡密已在另一台手机上激活（激活接口的 `bound`）。 */
    data object Bound : CardKeyOutcome

    /** 本机绑定已失效（复查接口的 `revoked`）。 */
    data object Revoked : CardKeyOutcome

    /** 网络出错、服务非 200 或响应不合法：暂时无法验证，不算卡密错误。 */
    data object Unreachable : CardKeyOutcome
}

/** 机型名称清洗：去掉换行等控制字符，去掉首尾空白，截断到 100 字符；空串当作拿不到。 */
object CardKeyDeviceName {
    private const val MAX_LENGTH = 100

    fun sanitize(raw: String?): String? {
        val cleaned = raw.orEmpty()
            .filterNot { it < ' ' || it == '\u007f' }
            .trim()
            .take(MAX_LENGTH)
        return cleaned.ifBlank { null }
    }
}
