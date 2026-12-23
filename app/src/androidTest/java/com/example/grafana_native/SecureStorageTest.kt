package com.example.grafana_native

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.grafana_native.data.storage.CredentialException
import com.example.grafana_native.data.storage.InstanceRepository
import com.example.grafana_native.data.storage.TokenCipher
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SecureStorageTest {
    @Test
    fun keyLossRequiresNewCredentials() {
        val cipher = TokenCipher("test_${UUID.randomUUID()}")
        try {
            val encrypted = cipher.encrypt("synthetic-token")
            cipher.deleteKey()
            val failure = assertThrows(CredentialException::class.java) { cipher.decrypt(encrypted) }
            assertFalse(failure.message.orEmpty().contains("synthetic-token"))
            assertEquals("replacement", cipher.decrypt(cipher.encrypt("replacement")))
        } finally {
            cipher.deleteKey()
        }
    }

    @Test
    fun installedAppDisablesBackupAndCleartext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(0, context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP)
        assertFalse(android.security.NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted)
    }

    @Test
    fun keystoreRoundTripAndTamperDetection() {
        val cipher = TokenCipher("test_${UUID.randomUUID()}")
        try {
            val encrypted = cipher.encrypt("synthetic-token")
            assertEquals("synthetic-token", cipher.decrypt(encrypted))
            encrypted.ciphertext[0] = (encrypted.ciphertext[0].toInt() xor 1).toByte()
            assertThrows(CredentialException::class.java) { cipher.decrypt(encrypted) }
        } finally {
            cipher.deleteKey()
        }
    }

    @Test
    fun repositoryProtectsCredentialsAndDeletesAssociatedState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val suffix = UUID.randomUUID().toString()
        val file = File(context.cacheDir, "instances-$suffix.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val cipher = TokenCipher("test_$suffix")
        val repository = InstanceRepository(
            PreferenceDataStoreFactory.create(scope = scope) { file },
            cipher,
        )
        try {
            runBlocking {
                val first = repository.saveInstance(
                    null, "First", "https://one.example.com/grafana", "default", "", "synthetic-token",
                )
                assertFalse(first.encryptedToken.contains("synthetic-token"))
                assertFalse(repository.credentials(first.id).toString().contains("synthetic-token"))
                assertFalse(file.readBytes().decodeToString().contains("synthetic-token"))
                assertEquals("synthetic-token", repository.credentials(first.id).token)
                assertEquals("https://one.example.com/grafana", first.baseUrl)

                val retained = repository.saveInstance(
                    first.id, "Renamed", first.baseUrl, "default", "", "",
                )
                assertEquals(first.encryptedToken, retained.encryptedToken)
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking {
                        repository.saveInstance(
                            first.id, "Renamed", "https://two.example.com", "default", "", "",
                        )
                    }
                }

                repository.toggleFavorite(first.id, "dash-a")
                repository.markRecent(first.id, "dash-a")
                repository.markRecent(first.id, "dash-b")
                val second = repository.saveInstance(
                    null, "Second", "https://two.example.com", "default", "", "second-synthetic-token",
                )
                repository.setDefault(second.id)
                repository.delete(second.id)
                assertNull(repository.getInstance(second.id))
                assertEquals("synthetic-token", repository.credentials(first.id).token)
                repository.delete(first.id)
                assertNull(repository.getInstance(first.id))
            }
        } finally {
            scope.cancel()
            cipher.deleteKey()
            file.delete()
        }
    }
}
