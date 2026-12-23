package com.example.grafana_native.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.grafana_native.data.remote.GrafanaApiClient
import com.example.grafana_native.data.remote.closeAsync
import com.example.grafana_native.data.storage.InstanceRepository
import com.example.grafana_native.data.storage.StoredInstance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstancesUiState(
    val instances: List<StoredInstance> = emptyList(),
    val defaultId: String? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

class InstancesViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = InstanceRepository(application)
    var state by mutableStateOf(InstancesUiState())
        private set

    var formName by mutableStateOf("")
        private set
    var formUrl by mutableStateOf("")
        private set
    var formToken by mutableStateOf("")
        private set
    var formNamespace by mutableStateOf("default")
        private set
    var formDashboardUid by mutableStateOf("")
        private set
    var formTesting by mutableStateOf(false)
        private set
    var formMessage by mutableStateOf<String?>(null)
        private set

    private var formJob: Job? = null

    init {
        viewModelScope.launch {
            combine(repository.instances, repository.defaultInstanceId) { instances, defaultId ->
                InstancesUiState(instances = instances, defaultId = defaultId, loading = false)
            }.catch { exception ->
                state = InstancesUiState(loading = false, error = friendlyError(exception))
            }.collect { state = it }
        }
    }

    fun loadForm(id: String?) {
        formJob?.cancel()
        formJob = viewModelScope.launch {
            val existing = id?.let { repository.getInstance(it) }
            formName = existing?.name.orEmpty()
            formUrl = existing?.baseUrl.orEmpty()
            formToken = ""
            formNamespace = existing?.namespace ?: "default"
            formDashboardUid = existing?.defaultDashboardUid.orEmpty()
            formMessage = null
            formTesting = false
        }
    }

    fun updateFormName(value: String) { formName = value }
    fun updateFormUrl(value: String) {
        if (value != formUrl) formToken = ""
        formUrl = value
    }
    fun updateFormToken(value: String) { formToken = value }
    fun updateFormNamespace(value: String) { formNamespace = value }
    fun updateFormDashboardUid(value: String) { formDashboardUid = value }

    fun testAndSave(id: String?, onSaved: () -> Unit) {
        if (formTesting) return
        formJob?.cancel()
        formJob = viewModelScope.launch {
            formTesting = true
            formMessage = null
            val httpClient = GrafanaApiClient.defaultHttpClient()
            try {
                val normalizedUrl = GrafanaApiClient.normalizeBaseUrl(formUrl)
                val submittedToken = formToken
                val submittedName = formName
                val submittedNamespace = formNamespace
                val submittedDashboardUid = formDashboardUid
                val existing = id?.let { repository.getInstance(it) }
                val effectiveToken = if (submittedToken.isBlank() && existing?.baseUrl == normalizedUrl) {
                    repository.credentials(requireNotNull(id)).token
                } else {
                    submittedToken
                }
                require(effectiveToken.isNotBlank()) { "新实例或变更地址后必须重新输入 Token" }
                val api = GrafanaApiClient(normalizedUrl, effectiveToken, httpClient)
                val version = withContext(Dispatchers.IO) {
                    api.checkAuthentication()
                    api.getServerInfo().version
                }
                repository.saveInstance(
                    id = id,
                    name = submittedName,
                    baseUrl = normalizedUrl,
                    namespace = submittedNamespace,
                    defaultDashboardUid = submittedDashboardUid,
                    token = submittedToken,
                )
                formMessage = "连接成功，Grafana $version"
                formToken = ""
                formTesting = false
                onSaved()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                formTesting = false
                formMessage = friendlyError(exception)
            } finally {
                httpClient.closeAsync()
            }
        }
    }

    fun cancelForm() {
        formToken = ""
        formJob?.cancel()
        formTesting = false
    }

    fun setDefault(id: String) {
        viewModelScope.launch { repository.setDefault(id) }
    }

    fun delete(id: String) {
        viewModelScope.launch { repository.delete(id) }
    }

    override fun onCleared() {
        formToken = ""
        formJob?.cancel()
    }
}
