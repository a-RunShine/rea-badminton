package cn.edu.swun.badminton

import cn.edu.swun.badminton.cardkey.CardKeyNormalizer
import cn.edu.swun.badminton.cardkey.TestCardKeyPolicy
import cn.edu.swun.badminton.cardkey.TestCardKeys

/**
 * 测试版专属的测试专用卡密策略：只在 trial 源集里，正式包里不存在。
 * 规范化后为 `REATEST00000001`；输入时带不带空格/连字符、大小写都能识别。
 */
object TrialTestCardKeys : TestCardKeyPolicy {
    private const val DISPLAY = "REA-TEST-0000-0001"
    private val NORMALIZED = CardKeyNormalizer.normalize(DISPLAY)

    override val display: String = DISPLAY

    override fun matchesNormalized(normalized: String): Boolean = normalized == NORMALIZED
}

/** 测试版 Application 启动时挂上测试卡密策略。 */
fun installTrialTestCardKeys() {
    TestCardKeys.policy = TrialTestCardKeys
}
