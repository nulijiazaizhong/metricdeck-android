package com.example.grafana_native.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.VariableDefinition
import com.example.grafana_native.domain.VariableKind
import com.example.grafana_native.domain.VariableSelection

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VariableControls(viewModel: DashboardViewModel) {
    val state = viewModel.state
    val definitions = state.detail?.variables.orEmpty().filter { it.hide == 0 }
    if (definitions.isEmpty()) return
    var visible by rememberSaveable(state.instanceId, state.selectedUid) { mutableStateOf(false) }
    val errors = definitions.count { it.name in state.variableErrors }
    val changed = definitions.count { field ->
        val selected = state.variableSelections[field.name]
        selected != null && (selected.allSelected != field.allSelected || !selected.allSelected && selected.values != field.currentValues)
    }
    val label = when {
        errors > 0 -> "变量 · $errors 项异常"
        changed > 0 -> "变量 · 已改 $changed"
        else -> "变量 · ${definitions.size}"
    }
    Tool(label, Mark.Filter, changed > 0 || errors > 0) { visible = true }
    if (!visible) return
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val field = definitions.find { it.name == selected }
    val colors = MaterialTheme.colorScheme
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val dismiss: () -> Unit = {
        scope.launch {
            sheet.hide()
            if (!sheet.isVisible) visible = false
        }
    }
    ModalBottomSheet(onDismissRequest = { visible = false }, sheetState = sheet, containerColor = colors.surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.82f).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (field != null) Action(Mark.Back, "返回变量列表") { selected = null }
                Text(field?.label ?: "看板变量", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                if (field != null) TextButton(onClick = { viewModel.restoreVariableDefault(field.name); selected = null }) { Text("恢复默认") }
                Action(Mark.Close, "关闭变量", onClick = dismiss)
            }
            Reveal(selected, if (field == null) 0 else 1, Modifier.weight(1f)) {
                Column(Modifier.fillMaxSize()) {
                    if (field == null) {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(horizontal = 20.dp)) {
                            items(definitions, key = { it.name }) { definition ->
                                val name = definition.name
                                val error = state.variableErrors[name]
                                Row(Modifier.fillMaxWidth().clickable { selected = name }.heightIn(min = 64.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(definition.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    if (name in state.variablesLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    else Text(error ?: selectionSummary(state.variableSelections[name]), Modifier.weight(1.2f, fill = false),
                                        color = if (error == null) colors.primary else colors.error,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                    Spacer(Modifier.width(8.dp))
                                    Glyph(Mark.Right, colors.onSurfaceVariant, 16)
                                }
                                HorizontalDivider(color = colors.outlineVariant)
                            }
                        }
                        Button(onClick = dismiss, shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.padding(16.dp).fillMaxWidth().heightIn(min = 48.dp)) { Text("查看看板") }
                    } else key(field.name) {
                        VariableEditor(field, viewModel) { selected = null }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.VariableEditor(field: VariableDefinition, vm: DashboardViewModel, done: () -> Unit) {
    val state = vm.state
    val name = field.name
    val current = state.variableSelections[name] ?: VariableSelection(emptyList())
    val colors = MaterialTheme.colorScheme
    val inset = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
    Text("当前：${selectionSummary(current)}", inset, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (name in state.variablesLoading) {
        LinearProgressIndicator(inset)
        return
    }
    state.variableErrors[name]?.let {
        Text(it, inset, color = colors.error)
        TextButton(onClick = { vm.retryVariable(name) }, modifier = inset) { Text("重试此项") }
        return
    }
    if (field.kind == VariableKind.TEXTBOX) {
        var draft by rememberSaveable { mutableStateOf(current.values.firstOrNull().orEmpty()) }
        OutlinedTextField(draft, { draft = it }, inset, label = { Text("文本值") }, singleLine = true)
        Button(onClick = { vm.selectTextVariable(name, draft); done() }, modifier = inset, shape = MaterialTheme.shapes.medium) { Text("应用") }
        return
    }
    if (field.kind != VariableKind.CUSTOM && field.kind != VariableKind.QUERY) {
        Text("该变量由看板定义提供", inset, color = colors.onSurfaceVariant)
        return
    }
    var search by rememberSaveable { mutableStateOf("") }
    var all by rememberSaveable { mutableStateOf(current.allSelected) }
    var draft by rememberSaveable { mutableStateOf(if (all) emptyList() else current.values) }
    val options = state.variableOptions[name].orEmpty()
    val filtered = options.filter { it.text.contains(search, ignoreCase = true) }
    OutlinedTextField(search, { search = it }, inset, singleLine = true, shape = MaterialTheme.shapes.medium,
        leadingIcon = { Glyph(Mark.Search) }, placeholder = { Text("搜索选项") })
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp)) {
        if (field.includeAll) item {
            Choice("All", all, field.multi) {
                if (field.multi) { all = !all; draft = emptyList() }
                else { vm.selectAll(name, true); done() }
            }
        }
        items(filtered) { option ->
            val checked = !all && option.value in draft
            Choice(option.text, checked, field.multi) {
                if (field.multi) {
                    all = false
                    draft = if (checked) draft - option.value else draft + option.value
                } else {
                    vm.selectVariable(name, listOf(option.value)); done()
                }
            }
        }
        if (filtered.isEmpty()) item {
            Text(when {
                search.isNotEmpty() -> "没有匹配的选项"
                field.hasCustomAll(current) -> "当前使用看板配置的 All"
                else -> "无可用选项"
            }, color = colors.onSurfaceVariant)
        }
    }
    if (field.multi) Button(onClick = {
        if (all) vm.selectAll(name, true) else vm.selectVariable(name, draft)
        done()
    }, modifier = inset.heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) {
        Text(if (all) "应用全部" else "应用多选（${draft.size}）")
    }
}

@Composable
private fun Choice(label: String, checked: Boolean, multi: Boolean, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(checked, role = if (multi) Role.Checkbox else Role.RadioButton, onClick = choose).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (multi) Checkbox(checked, onCheckedChange = null) else RadioButton(checked, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun selectionSummary(selection: VariableSelection?): String = when {
    selection == null -> "未选择"
    selection.allSelected -> "All"
    selection.texts.isNotEmpty() -> selection.texts.joinToString(", ")
    selection.values.isNotEmpty() -> selection.values.joinToString(", ")
    else -> "未选择"
}
