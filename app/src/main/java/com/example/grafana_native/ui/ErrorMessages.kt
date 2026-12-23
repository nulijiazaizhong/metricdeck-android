package com.example.grafana_native.ui

import com.example.grafana_native.data.remote.ApiException
import com.example.grafana_native.data.storage.CredentialException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal fun friendlyError(exception: Throwable): String = when (exception) {
    is ApiException -> exception.message
    is CredentialException -> exception.message ?: "凭据不可用，请重新输入"
    is IllegalArgumentException -> exception.message ?: "输入或响应格式无效"
    is SocketTimeoutException -> "连接或读取超时，请检查网络和实例状态"
    is UnknownHostException -> "无法解析实例主机名"
    is SSLException -> "TLS 证书或主机名校验失败"
    is IOException -> "网络连接失败，请检查地址、网络和服务状态"
    else -> "发生未预期错误：${exception.javaClass.simpleName}"
}
