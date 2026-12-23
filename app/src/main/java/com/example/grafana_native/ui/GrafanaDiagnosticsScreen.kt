package com.example.grafana_native.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun GrafanaDiagnosticsScreen(
    viewModel: GrafanaDiagnosticsViewModel = viewModel(),
) {
    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("MetricDeck 接口验证", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Token 仅保留在当前进程，修改实例地址会清空 Token。验证只读取接口，不保存凭据或响应正文。",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = viewModel.baseUrl,
                onValueChange = viewModel::updateBaseUrl,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Grafana 实例地址（HTTPS）") },
                placeholder = { Text("https://grafana.example.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(
                value = viewModel.token,
                onValueChange = viewModel::updateToken,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Service Account Token") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            OutlinedTextField(
                value = viewModel.namespace,
                onValueChange = viewModel::updateNamespace,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("命名空间") },
                singleLine = true,
            )
            OutlinedTextField(
                value = viewModel.expression,
                onValueChange = viewModel::updateExpression,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("PromQL 查询") },
            )
            OutlinedTextField(
                value = viewModel.variableLabel,
                onValueChange = viewModel::updateVariableLabel,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("变量标签") },
                singleLine = true,
            )
            Button(
                onClick = viewModel::verify,
                enabled = !viewModel.uiState.running &&
                    viewModel.baseUrl.isNotBlank() && viewModel.token.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (viewModel.uiState.running) "正在验证" else "验证 Grafana 接口")
            }
            if (viewModel.uiState.running) CircularProgressIndicator()
            viewModel.uiState.results.forEach { result ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (result.success) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "${result.name} · ${if (result.success) "成功" else "失败"}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(result.detail)
                    }
                }
            }
        }
    }
}
