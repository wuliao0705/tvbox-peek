package dev.yingzhou.app.diagnostics

import okhttp3.Interceptor
import okhttp3.Response

/** Logs response metadata only; never consumes a body or serializes request headers. */
class RequestLogInterceptor(private val category: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val link = if (category == "播放") SessionDiagnostics.playbackId.takeIf { it > 0 }?.let { " · 播放上下文 #$it" }.orEmpty() else ""
        val started = System.nanoTime()
        return try {
            val response = chain.proceed(request)
            AppLog.record(category, "HTTP 响应", if (response.isSuccessful) "INFO" else "WARN",
                method = request.method, url = request.url.toString(), status = response.code,
                elapsedMs = (System.nanoTime() - started) / 1_000_000,
                detail = "${response.protocol} · 响应头已接收$link")
            response
        } catch (failure: Exception) {
            AppLog.record(category, if (chain.call().isCanceled()) "请求取消" else "请求失败",
                if (chain.call().isCanceled()) "DEBUG" else "ERROR", method = request.method,
                url = request.url.toString(), elapsedMs = (System.nanoTime() - started) / 1_000_000,
                detail = failure.javaClass.simpleName + link)
            throw failure
        }
    }
}
