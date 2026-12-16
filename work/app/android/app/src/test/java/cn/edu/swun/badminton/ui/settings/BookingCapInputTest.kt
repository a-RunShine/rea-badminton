package cn.edu.swun.badminton.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 弹窗输入框的纯逻辑：只认 1–60 的整数，别的都不放过。 */
class BookingCapInputTest {

    @Test
    fun `accepts whole numbers from one to sixty`() {
        val valid = listOf("1", "6", "12", "59", "60")

        valid.forEach { text ->
            assertEquals("「$text」应该能保存", text.toInt(), BookingCapInput.parse(text))
        }
    }

    @Test
    fun `rejects everything outside the rule`() {
        val invalid = listOf(
            "", // 空
            "   ", // 只有空格
            " 6", // 前导空格
            "6 ", // 尾随空格
            "6 场", // 夹了文字
            "0", // 小于下限
            "61", // 大于上限
            "100", // 三位数
            "-1", // 负数
            "+6", // 带符号
            "6.0", // 小数
            "六", // 中文数字
            "０６", // 全角数字
        )

        invalid.forEach { text ->
            assertNull("「$text」不应该能保存", BookingCapInput.parse(text))
        }
    }
}
