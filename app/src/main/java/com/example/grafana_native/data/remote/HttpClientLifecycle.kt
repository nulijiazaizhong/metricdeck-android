package com.example.grafana_native.data.remote

import okhttp3.OkHttpClient

internal fun OkHttpClient.closeAsync(): Thread = Thread({
    dispatcher.cancelAll()
    dispatcher.executorService.shutdown()
    connectionPool.evictAll()
}, "grafana-http-close").apply { start() }
