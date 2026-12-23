package com.example.grafana_native.data.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.grafana_native.data.remote.GrafanaApiClient
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.instanceDataStore by preferencesDataStore("instances")

@Serializable
data class StoredInstance(
    val id: String,
    val name: String,
    val baseUrl: String,
    val namespace: String,
    val defaultDashboardUid: String,
    val encryptedToken: String,
    val tokenIv: String,
    val favoriteDashboardUids: Set<String> = emptySet(),
    val recentDashboardUids: List<String> = emptyList(),
)

data class InstanceCredentials(
    val instance: StoredInstance,
    val token: String,
) {
    override fun toString() = "InstanceCredentials([redacted])"
}

class InstanceRepository(
    private val dataStore: DataStore<Preferences>,
    private val tokenCipher: TokenCipher,
) {
    constructor(context: Context) : this(context.instanceDataStore, TokenCipher())

    private val json = Json { ignoreUnknownKeys = true }
    private val instancesKey = stringPreferencesKey("instances_json")
    private val defaultIdKey = stringPreferencesKey("default_instance_id")

    val instances: Flow<List<StoredInstance>> = dataStore.data.map { readInstances(it) }
    val defaultInstanceId: Flow<String?> = dataStore.data.map { it[defaultIdKey] }

    suspend fun getInstance(id: String): StoredInstance? = readInstances(dataStore.data.first()).find { it.id == id }

    suspend fun credentials(id: String): InstanceCredentials {
        val instance = getInstance(id) ?: throw CredentialException("实例已删除")
        val encrypted = EncryptedToken(
            ciphertext = Base64.getDecoder().decode(instance.encryptedToken),
            iv = Base64.getDecoder().decode(instance.tokenIv),
        )
        return InstanceCredentials(instance, tokenCipher.decrypt(encrypted))
    }

    suspend fun saveInstance(
        id: String?,
        name: String,
        baseUrl: String,
        namespace: String,
        defaultDashboardUid: String,
        token: String,
    ): StoredInstance {
        val normalizedUrl = GrafanaApiClient.normalizeBaseUrl(baseUrl)
        require(name.isNotBlank()) { "实例名称不能为空" }
        require(namespace.isNotBlank()) { "命名空间不能为空" }
        var saved: StoredInstance? = null
        dataStore.edit { preferences ->
            val items = readInstances(preferences)
            val existing = items.find { it.id == id }
            val encrypted = when {
                token.isNotBlank() -> tokenCipher.encrypt(GrafanaApiClient.normalizeToken(token))
                existing != null && existing.baseUrl == normalizedUrl -> EncryptedToken(
                    Base64.getDecoder().decode(existing.encryptedToken),
                    Base64.getDecoder().decode(existing.tokenIv),
                )
                else -> throw IllegalArgumentException("新实例或变更地址后必须重新输入 Token")
            }
            val item = StoredInstance(
                id = existing?.id ?: UUID.randomUUID().toString(),
                name = name.trim(),
                baseUrl = normalizedUrl,
                namespace = namespace.trim(),
                defaultDashboardUid = defaultDashboardUid.trim(),
                encryptedToken = Base64.getEncoder().encodeToString(encrypted.ciphertext),
                tokenIv = Base64.getEncoder().encodeToString(encrypted.iv),
                favoriteDashboardUids = existing?.favoriteDashboardUids ?: emptySet(),
                recentDashboardUids = existing?.recentDashboardUids ?: emptyList(),
            )
            val updated = items.filterNot { it.id == item.id } + item
            preferences[instancesKey] = json.encodeToString(StoredInstance.serializer().let { serializer ->
                kotlinx.serialization.builtins.ListSerializer(serializer)
            }, updated)
            if (preferences[defaultIdKey] == null) preferences[defaultIdKey] = item.id
            saved = item
        }
        return requireNotNull(saved)
    }

    suspend fun setDefault(id: String) {
        dataStore.edit { preferences ->
            require(readInstances(preferences).any { it.id == id }) { "实例不存在" }
            preferences[defaultIdKey] = id
        }
    }

    suspend fun delete(id: String) {
        dataStore.edit { preferences ->
            val updated = readInstances(preferences).filterNot { it.id == id }
            preferences[instancesKey] = encodeInstances(updated)
            if (preferences[defaultIdKey] == id) {
                updated.firstOrNull()?.let { preferences[defaultIdKey] = it.id }
                    ?: preferences.remove(defaultIdKey)
            }
        }
    }

    suspend fun toggleFavorite(instanceId: String, dashboardUid: String) {
        updateInstance(instanceId) { instance ->
            instance.copy(
                favoriteDashboardUids = if (dashboardUid in instance.favoriteDashboardUids) {
                    instance.favoriteDashboardUids - dashboardUid
                } else {
                    instance.favoriteDashboardUids + dashboardUid
                },
            )
        }
    }

    suspend fun markRecent(instanceId: String, dashboardUid: String) {
        updateInstance(instanceId) { instance ->
            instance.copy(
                recentDashboardUids = listOf(dashboardUid) +
                    instance.recentDashboardUids.filterNot { it == dashboardUid },
            )
        }
    }

    private suspend fun updateInstance(id: String, update: (StoredInstance) -> StoredInstance) {
        dataStore.edit { preferences ->
            val items = readInstances(preferences)
            val existing = items.find { it.id == id } ?: return@edit
            val updated = items.map { if (it.id == id) update(existing) else it }
            preferences[instancesKey] = encodeInstances(updated)
        }
    }

    private fun readInstances(preferences: Preferences): List<StoredInstance> {
        val raw = preferences[instancesKey] ?: return emptyList()
        return json.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(StoredInstance.serializer()),
            raw,
        )
    }

    private fun encodeInstances(items: List<StoredInstance>): String = json.encodeToString(
        kotlinx.serialization.builtins.ListSerializer(StoredInstance.serializer()),
        items,
    )
}
