package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lensen.one.data.MemberBrief
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PresetView
import com.lensen.one.data.RecordView
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/** 管理页（仅管理员）：待审批、人物预设（含可见性分配）、保留期设置 */
@Composable
fun AdminScreen(
    repo: OneRepository,
    member: MemberInfo,
    refreshTick: Int,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onChanged: () -> Unit,
) {
    var pending by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var persons by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var tenantsMembers by remember { mutableStateOf<List<MemberBrief>>(emptyList()) }
    var retention by remember { mutableIntStateOf(3) }
    var reload by remember { mutableIntStateOf(0) }

    // 审批对话框状态
    var approveTarget by remember { mutableStateOf<RecordView?>(null) }
    var approveDate by remember { mutableStateOf("") }
    var approveTime by remember { mutableStateOf("09:00") }
    var approveAmount by remember { mutableStateOf("") }
    var rejectTarget by remember { mutableStateOf<RecordView?>(null) }
    var rejectReason by remember { mutableStateOf("") }

    // 人物添加表单状态
    var newPersonName by remember { mutableStateOf("") }
    var newPersonShared by remember { mutableStateOf(true) }
    var selectedMemberIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val scope = rememberCoroutineScope()

    LaunchedEffect(refreshTick, reload) {
        try {
            pending = repo.recordsPending()
            persons = repo.persons()
            tenantsMembers = repo.members()
            retention = repo.retentionMonths()
        } catch (_: Exception) {
            showMessage("管理数据加载失败")
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { SectionTitle("待审批（${pending.size}）") }
        if (pending.isEmpty()) {
            item { EmptyHint("没有待审批的账单") }
        }
        items(pending.size) { idx ->
            val record = pending[idx]
            RecordCard(
                record = record,
                trailing = {
                    Column(horizontalAlignment = Alignment.End) {
                        TextButton(onClick = {
                            approveTarget = record
                            approveDate = DateUtil.at(DateUtil.today()).take(10)
                            approveTime = "09:00"
                            approveAmount = record.amount.toBigDecimal().stripTrailingZeros().toPlainString()
                        }) { Text("通过") }
                        TextButton(onClick = { rejectTarget = record; rejectReason = "" }) { Text("驳回", color = MaterialTheme.colorScheme.error) }
                    }
                },
            )
        }

        item { SectionTitle("人物预设（下拉数据源与可见性）") }
        item {
            Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newPersonName,
                        onValueChange = { newPersonName = it },
                        label = { Text("新增人物姓名") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = newPersonShared, onCheckedChange = { newPersonShared = it })
                        Text(
                            if (newPersonShared) "全租户共享（所有人可见）" else "仅指定成员可见",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!newPersonShared) {
                        Text("勾选可见成员：", style = MaterialTheme.typography.bodySmall)
                        tenantsMembers.forEach { m ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = m.id in selectedMemberIds,
                                    onCheckedChange = { checked ->
                                        selectedMemberIds = if (checked) selectedMemberIds + m.id
                                        else selectedMemberIds - m.id
                                    },
                                )
                                Text("${m.displayName}（${m.username}）")
                            }
                        }
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                safeCall(setBusy, showMessage, onSessionExpired) {
                                    if (newPersonName.isBlank()) throw IllegalStateException("请输入姓名")
                                    repo.addPerson(newPersonName.trim(), newPersonShared, selectedMemberIds.toList())
                                    newPersonName = ""
                                    selectedMemberIds = emptySet()
                                    newPersonShared = true
                                    showMessage("人物已添加")
                                    reload++
                                }
                            }
                        },
                        enabled = newPersonName.isNotBlank(),
                    ) { Text("添加人物") }
                }
            }
        }
        items(persons.size) { idx ->
            val p = persons[idx]
            Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        scope.launch {
                            safeCall(setBusy, showMessage, onSessionExpired) {
                                repo.deletePerson(p.id)
                                showMessage("已删除")
                                reload++
                            }
                        }
                    }) { Text("删除") }
                }
            }
        }

        item { SectionTitle("账目保留期（超期自动硬删除，待办不受影响）") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 3, 6, 12).forEach { months ->
                    FilterChip(
                        selected = retention == months,
                        onClick = {
                            scope.launch {
                                safeCall(setBusy, showMessage, onSessionExpired) {
                                    repo.setRetentionMonths(months)
                                    retention = months
                                    showMessage("保留期已设为 $months 个月")
                                }
                            }
                        },
                        label = { Text("$months 个月") },
                    )
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    approveTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { approveTarget = null },
            title = { Text("审批通过") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("提交人：${target.submittedByName} · ¥${target.amount}", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = approveDate,
                        onValueChange = { approveDate = it },
                        label = { Text("发生日期 yyyy-MM-dd（必填）") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = approveTime,
                        onValueChange = { approveTime = it },
                        label = { Text("时间 HH:mm") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = approveAmount,
                        onValueChange = { approveAmount = it },
                        label = { Text("金额（可修正）") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(approveDate.trim()))
                                throw IllegalStateException("日期格式应为 yyyy-MM-dd")
                            repo.approve(target.id, "${approveDate.trim()} ${approveTime.trim()}:00", approveAmount.trim().takeIf { it.isNotBlank() && it != target.amount.toBigDecimal().stripTrailingZeros().toPlainString() })
                            showMessage("已通过并录入 ${approveDate.trim()}")
                            approveTarget = null
                            reload++
                            onChanged()
                        }
                    }
                }) { Text("确认通过") }
            },
            dismissButton = { TextButton(onClick = { approveTarget = null }) { Text("取消") } },
        )
    }

    rejectTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { rejectTarget = null },
            title = { Text("驳回账单") },
            text = {
                OutlinedTextField(
                    value = rejectReason,
                    onValueChange = { rejectReason = it },
                    label = { Text("驳回原因（提交人可见）") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            if (rejectReason.isBlank()) throw IllegalStateException("请填写驳回原因")
                            repo.reject(target.id, rejectReason.trim())
                            showMessage("已驳回")
                            rejectTarget = null
                            reload++
                        }
                    }
                }) { Text("确认驳回") }
            },
            dismissButton = { TextButton(onClick = { rejectTarget = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}
