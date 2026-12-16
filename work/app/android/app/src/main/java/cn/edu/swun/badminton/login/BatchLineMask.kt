package cn.edu.swun.badminton.login

/**
 * 批量粘贴框的显示遮罩：学号保持可见，密码部分逐字符换成圆点。
 *
 * 只改显示，不改输入内容；遮罩与原文长度一致，所以光标位置不用换算。
 * 这样粘贴、编辑和逐行解析都还能照常工作，同时密码不会明文留在屏幕上。
 */
object BatchLineMask {
    private val SEPARATORS = charArrayOf(' ', '\t', ',', '，')
    private const val MASK = '•'

    fun mask(text: String): String = text.split('\n').joinToString("\n", transform = ::maskLine)

    private fun maskLine(line: String): String {
        // 先剥掉行首空白，避免把学号前面的制表符/空格当成学号和密码的分隔符。
        val leading = line.takeWhile { it.isWhitespace() }
        val rest = line.substring(leading.length)

        // 说明行整行保留，方便边看边改。
        if (rest.startsWith("#")) return line

        val splitAt = rest.indexOfFirst { it in SEPARATORS }
        if (splitAt < 0) return line

        val head = rest.substring(0, splitAt + 1)
        val password = rest.substring(splitAt + 1)
        return leading + head + MASK.toString().repeat(password.length)
    }
}
