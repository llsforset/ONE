package com.lensen.one.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lensen.one.data.ApiException
import com.lensen.one.data.PresetView
import com.lensen.one.data.RecordView
import com.lensen.one.data.SessionExpiredException

/** 全屏转圈遮罩：异步操作期间给用户明确的「处理中」反馈 */
@Composable
fun LoadingOverlay(busy: Boolean, text: String = "处理中…") {
    if (!busy) return
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** 人物/渠道下拉选择框 */
@Composable
fun DropdownField(
    label: String,
    options: List<PresetView>,
    selectedId: Long?,
    onSelect: (PresetView) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.id == selectedId }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = selected?.name ?: "请选择$label",
                color = if (selected == null) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (options.isEmpty()) {
                DropdownMenuItem(text = { Text("暂无可选项") }, onClick = { expanded = false })
            }
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.name) },
                    onClick = { onSelect(option); expanded = false },
                )
            }
        }
    }
}

/** 小标签（渠道/人物等，置于卡片顶部） */
@Composable
fun TagText(text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Surface(color = color.copy(alpha = 0.10f), shape = RoundedCornerShape(6.dp)) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** 审批状态徽章（置于卡片最右） */
@Composable
fun StatusBadge(status: String?) {
    val (text, color) = when (status) {
        "PENDING" -> "待审核" to Color(0xFFEF6C00)
        "APPROVED" -> "已审核" to OnePalette.colors.billSettled
        "REJECTED" -> "已驳回" to MaterialTheme.colorScheme.error
        else -> return
    }
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(6.dp)) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** 类型徽章：账单 / 待办 */
@Composable
fun TypeBadge(type: String) {
    val one = OnePalette.colors
    val (text, color) = if (type == "TODO") "待办" to one.todo else "账单" to one.billUnsettled
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(6.dp)) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

fun formatMoney(v: Double): String {
    val cents = (v * 100).toInt()
    val yuan = cents / 100
    val rem = (cents % 100 + 100) % 100
    return "$yuan.${rem.toString().padStart(2, '0')}"
}

/** 账单卡片：标签=账单+渠道；右侧=结算徽章（已审核左边）+ 审批状态 + 金额 */
@Composable
fun RecordCard(record: RecordView, trailing: (@Composable () -> Unit)? = null) {
    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeBadge(record.type)
                    if (record.channelName.isNotBlank()) TagText(record.channelName, MaterialTheme.colorScheme.primary)
                }
                Text(
                    text = record.personName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = record.occurAt?.take(16) ?: "日期待管理员审核确定",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                record.rejectReason?.let {
                    Text("驳回原因：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SettlementBadge(record.settlement)
                    StatusBadge(record.status)
                }
                Text(
                    text = "¥${formatMoney(record.amount)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (record.imagePath != null) {
                    Text("有截图", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                trailing?.invoke()
            }
        }
    }
}

/** 待办卡片（独立模板）：名称 + 描述 + 日期，无金额与审批状态 */
@Composable
fun TodoCard(record: RecordView, trailing: (@Composable () -> Unit)? = null) {
    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeBadge(record.type)
                    if (record.isFuture) TagText("进行中/未来", OnePalette.colors.todo)
                }
                Text(
                    text = record.title ?: "待办",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                record.remark?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    text = record.occurAt?.take(16) ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (record.remindAt != null) {
                    Text("已设提醒", style = MaterialTheme.typography.labelSmall, color = OnePalette.colors.todo)
                }
                trailing?.invoke()
            }
        }
    }
}

/** 结算徽章 */
@Composable
fun SettlementBadge(settlement: String?) {
    val (text, color) = when (settlement) {
        "SETTLED" -> "已结算" to OnePalette.colors.billSettled
        "UNSETTLED" -> "未结算" to OnePalette.colors.billUnsettled
        else -> return
    }
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(6.dp)) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** 统一异步包装：转圈 + 错误提示 + 会话过期回调 */
suspend fun safeCall(
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    block: suspend () -> Unit,
) {
    setBusy(true)
    try {
        block()
    } catch (e: SessionExpiredException) {
        onSessionExpired()
    } catch (e: ApiException) {
        showMessage(e.message)
    } catch (_: Exception) {
        showMessage("网络异常，请检查网络")
    } finally {
        setBusy(false)
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}
