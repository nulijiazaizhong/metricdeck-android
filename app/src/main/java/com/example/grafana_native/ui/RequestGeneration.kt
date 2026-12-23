package com.example.grafana_native.ui

internal class RequestGeneration {
    private var current = 0L

    fun next(): Long {
        current += 1
        return current
    }

    fun isCurrent(requestId: Long): Boolean = requestId == current
}
