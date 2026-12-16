package cn.edu.swun.badminton.duty

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 把当天日志交给系统分享面板，或复制到剪贴板。
 * 文件从 FileProvider 暴露，不把应用私有目录直接给出去。
 */
object DutyLogExporter {
    private val fileDate = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** 分享当天文件；成功返回 null，失败返回一句给用户看的原因。 */
    fun shareDay(context: Context, repository: DutyLogRepository, date: LocalDate): String? {
        val file = repository.exportFile(date) ?: return "这一天的日志文件不存在"
        return if (shareFile(context, file, date)) null else "没有能分享日志的应用"
    }

    /** 复制当天全文；成功返回「已复制全文」，失败返回原因。 */
    fun copyDay(context: Context, repository: DutyLogRepository, date: LocalDate): String? {
        val text = repository.exportText(date)
        if (text.isBlank()) return "这一天的日志是空的"
        return if (copyText(context, text)) "已复制全文" else "复制日志失败"
    }

    fun shareFile(context: Context, file: File, date: LocalDate): Boolean {
        val uri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
        }.getOrNull() ?: return false

        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "值守日志 ${fileDate.format(date)}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(send, "分享运行日志"))
        }.isSuccess
    }

    fun copyText(context: Context, text: String): Boolean {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("值守日志", text))
        return true
    }
}
