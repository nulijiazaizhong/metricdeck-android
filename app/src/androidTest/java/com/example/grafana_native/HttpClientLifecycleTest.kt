package com.example.grafana_native

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.grafana_native.data.remote.closeAsync
import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HttpClientLifecycleTest {
    @Test
    fun cleanupRunsOnDedicatedThread() {
        val cleanup = OkHttpClient().closeAsync()

        cleanup.join(5_000)

        assertFalse(cleanup.isAlive)
        assertNotEquals(Thread.currentThread(), cleanup)
    }
}
