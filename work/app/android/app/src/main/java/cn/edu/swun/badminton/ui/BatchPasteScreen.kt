package cn.edu.swun.badminton.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.swun.badminton.domain.AccountLimits
import cn.edu.swun.badminton.login.BatchEntry
import cn.edu.swun.badminton.login.BatchLineMask
import cn.edu.swun.badminton.login.BatchLineParser
import cn.edu.swun.badminton.login.BatchParseResult
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.PrimaryButton
import cn.edu.swun.badminton.ui.components.RowDivider
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.theme.AppColors

/**
 * 批量粘贴入口：多行「学号 密码」，边输边显示能识别的行和问题行。
 * 账号总数超过软上限只提示，不阻止开始。
 */
@Composable
fun BatchPasteScreen(
    accountCount: Int,
    onBack: () -> Unit,
    onStart: (List<BatchEntry>) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val parsed: BatchParseResult = remember(text) { BatchLineParser.parse(text) }
    val limitWarning = AccountLimits.warning(accountCount, parsed.entries.size)
    val previewRows: List<Pair<String, Boolean>> = buildList {
        parsed.entries.forEach { entry ->
            add("第 ${entry.lineNumber} 行 · 学号 ${entry.studentId.takeLast(4)}" to false)
        }
        parsed.problems.forEach { problem ->
            add("第 ${problem.lineNumber} 行 · ${problem.reason}" to true)
        }
    }

    BackHandler(onBack = onBack)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            ScreenHeader(title = "批量登录", onBack = onBack)
        }

        item {
            GroupCard {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = "每行一个账号，学号和密码用空格或逗号隔开",
                        color = AppColors.Ink2,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    BatchPasteField(
                        value = text,
                        onValueChange = { text = it },
                    )
                }
            }
        }

        if (previewRows.isNotEmpty()) {
            item { Spacer(Modifier.height(16.dp)) }
            item {
                GroupCard {
                    previewRows.forEachIndexed { index, (text, alert) ->
                        if (index > 0) RowDivider()
                        ParsedRow(text = text, alert = alert)
                    }
                }
            }
        }

        if (limitWarning != null) {
            item {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = limitWarning,
                    color = AppColors.Alert,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
        item {
            PrimaryButton(
                text = "开始登录（${parsed.entries.size} 个）",
                enabled = parsed.entries.isNotEmpty(),
                onClick = { onStart(parsed.entries) },
            )
        }
        item {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "# 开头的行会忽略；页面认不出来时会停下来让你手动完成这一行。",
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun BatchPasteField(
    value: String,
    onValueChange: (String) -> Unit,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 132.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AppColors.Bg)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        textStyle = TextStyle(
            color = AppColors.Ink,
            fontSize = 15.sp,
            lineHeight = 23.sp,
        ),
        // 学号可见、密码按行遮罩；只改显示，粘贴和编辑仍然可用。
        visualTransformation = BatchPasswordMask,
        cursorBrush = SolidColor(AppColors.Green),
        decorationBox = { inner ->
            if (value.isEmpty()) {
                Text(
                    text = "1000000101 密码\n1000000102,密码\n# 这一行是说明",
                    color = AppColors.Ink3,
                    fontSize = 15.sp,
                    lineHeight = 23.sp,
                )
            }
            inner()
        },
    )
}

/** 遮罩不改变字符数，所以偏移量一一对应，光标和选区不需要换算。 */
private val BatchPasswordMask = VisualTransformation { text ->
    TransformedText(
        AnnotatedString(BatchLineMask.mask(text.text)),
        OffsetMapping.Identity,
    )
}

@Composable
private fun ParsedRow(text: String, alert: Boolean) {
    Text(
        text = text,
        color = if (alert) AppColors.Alert else AppColors.Ink,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        fontWeight = if (alert) FontWeight.Normal else FontWeight.Medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
    )
}
