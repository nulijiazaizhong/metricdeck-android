package com.example.grafana_native.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.grafana_native.data.storage.StoredInstance

@Composable
fun InstancesScreen(viewModel: InstancesViewModel, onAdd: () -> Unit, onOpen: (String) -> Unit, onEdit: (String) -> Unit) {
    var deleteCandidate by remember { mutableStateOf<StoredInstance?>(null) }
    val state = viewModel.state
    val colors = MaterialTheme.colorScheme
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, top = 24.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(androidx.compose.ui.res.stringResource(com.example.grafana_native.R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                    Text("${state.instances.size} 个连接", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                ThemeMenu()
            }
            LazyColumn(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 760.dp).fillMaxWidth(), contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                state.error?.let { item { Text(it, color = colors.error) } }
                if (!state.loading && state.instances.isEmpty()) item {
                    Column(Modifier.padding(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Glyph(Mark.Server, colors.primary, 40)
                        Text("连接你的第一个实例", style = MaterialTheme.typography.headlineSmall)
                        Text("准备好 Grafana 地址和只读服务账号的 Token，即可查看服务器指标和日志。", color = colors.onSurfaceVariant)
                    }
                }
                items(state.instances.sortedByDescending { it.id == state.defaultId }, key = { it.id }) { instance ->
                    val primary = instance.id == state.defaultId
                    var menu by remember { mutableStateOf(false) }
                    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                        color = if (primary) androidx.compose.ui.graphics.Color(0xFF143447) else colors.surface,
                        contentColor = if (primary) androidx.compose.ui.graphics.Color.White else colors.onSurface) {
                        val secondary = if (primary) androidx.compose.ui.graphics.Color(0xFFBED2DE) else colors.onSurfaceVariant
                        val accent = if (primary) androidx.compose.ui.graphics.Color(0xFF75EDD2) else colors.primary
                        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "查看看板") { onOpen(instance.id) }.padding(20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(color = if (primary) colors.primaryContainer else colors.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Glyph(Mark.Server, size = 24) }
                                }
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(instance.name + if (primary) " · 默认" else "", style = MaterialTheme.typography.titleMedium)
                                    Text(instance.baseUrl.removePrefix("https://"), color = secondary,
                                        style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Box {
                                    Action(Mark.More, "实例操作") { menu = true }
                                    DropdownMenu(menu, { menu = false }) {
                                        DropdownMenuItem(text = { Text("编辑") }, onClick = { menu = false; onEdit(instance.id) })
                                        if (!primary) DropdownMenuItem(text = { Text("设为默认") }, onClick = { menu = false; viewModel.setDefault(instance.id) })
                                        DropdownMenuItem(text = { Text("删除", color = colors.error) }, onClick = { menu = false; deleteCandidate = instance })
                                    }
                                }
                            }
                            Spacer(Modifier.height(28.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("收藏" to instance.favoriteDashboardUids.size, "最近访问" to instance.recentDashboardUids.size).forEach { (label, count) ->
                                    Column(Modifier.weight(1f)) {
                                        Text(count.toString(), style = MaterialTheme.typography.headlineSmall)
                                        Text(label, style = MaterialTheme.typography.bodySmall, color = secondary)
                                    }
                                }
                                Text("查看看板", style = MaterialTheme.typography.labelLarge, color = accent)
                                Glyph(Mark.Right, accent, 16)
                            }
                        }
                    }
                }
                item {
                    OutlinedButton(onClick = onAdd, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Glyph(Mark.Add); Spacer(Modifier.width(8.dp)); Text("添加实例")
                    }
                }
            }
        }
    }
    deleteCandidate?.let { instance ->
        AlertDialog(onDismissRequest = { deleteCandidate = null }, title = { Text("删除实例") },
            text = { Text("将删除 ${instance.name} 的加密凭据、收藏和最近访问记录。") },
            confirmButton = { TextButton(onClick = { viewModel.delete(instance.id); deleteCandidate = null }) { Text("删除", color = colors.error) } },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("取消") } })
    }
}

@Composable
fun InstanceFormScreen(instanceId: String?, viewModel: InstancesViewModel, onBack: () -> Unit) {
    LaunchedEffect(instanceId) { viewModel.loadForm(instanceId) }
    var advanced by rememberSaveable(instanceId) { mutableStateOf(false) }
    val enabled = !viewModel.formTesting
    Scaffold(containerColor = MaterialTheme.colorScheme.surface) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Header(if (instanceId == null) "添加实例" else "编辑实例", back = onBack)
            Column(Modifier.widthIn(max = 580.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(viewModel.formName, viewModel::updateFormName, Modifier.fillMaxWidth(), enabled = enabled,
                    label = { Text("实例名称") }, singleLine = true, shape = MaterialTheme.shapes.medium)
                OutlinedTextField(viewModel.formUrl, viewModel::updateFormUrl, Modifier.fillMaxWidth(), enabled = enabled,
                    label = { Text("Grafana 地址") }, placeholder = { Text("https://grafana.example.com") }, singleLine = true,
                    shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(viewModel.formToken, viewModel::updateFormToken, Modifier.fillMaxWidth(), enabled = enabled,
                    label = { Text("Service Account Token") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                    supportingText = { Text(if (instanceId == null) "Token 使用 Android Keystore 加密保存" else "留空保留原凭据。更改地址后需重新输入。") },
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                Row(Modifier.fillMaxWidth().clickable { advanced = !advanced }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("高级设置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Glyph(if (advanced) Mark.Down else Mark.Right)
                }
                AnimatedVisibility(advanced) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedTextField(viewModel.formNamespace, viewModel::updateFormNamespace, Modifier.fillMaxWidth(), enabled = enabled,
                            label = { Text("命名空间") }, singleLine = true, shape = MaterialTheme.shapes.medium)
                        OutlinedTextField(viewModel.formDashboardUid, viewModel::updateFormDashboardUid, Modifier.fillMaxWidth(), enabled = enabled,
                            label = { Text("默认看板 UID（可选）") }, singleLine = true, shape = MaterialTheme.shapes.medium)
                    }
                }
                viewModel.formMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = { viewModel.testAndSave(instanceId, onBack) }, enabled = enabled, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (enabled) "测试并保存" else "正在测试…") }
            }
        }
    }
}
