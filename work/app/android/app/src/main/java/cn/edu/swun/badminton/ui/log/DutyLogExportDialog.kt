package cn.edu.swun.badminton.ui.log

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.swun.badminton.ui.components.SecondaryButton
import cn.edu.swun.badminton.ui.theme.AppColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val dialogDate = DateTimeFormatter.ofPattern("M月d日")

/** 正式版里连点版本号 7 次后弹出的导出对话框。 */
@Composable
fun DutyLogExportDialog(
    date: LocalDate,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.Surface)
                .padding(20.dp),
        ) {
            Text(
                text = "导出运行日志",
                color = AppColors.Ink,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${dialogDate.format(date)} 的完整日志。落盘前已遮掉学号、token 和密码。",
                color = AppColors.Ink2,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
            Spacer(Modifier.height(20.dp))
            SecondaryButton(
                text = "分享文件",
                onClick = onShare,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton(
                text = "复制全文",
                onClick = onCopy,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "取消",
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onDismiss)
                    .padding(vertical = 10.dp),
                color = AppColors.Ink2,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}
