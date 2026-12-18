package dev.yingzhou.app.net

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 全 App 共用的 OkHttp 底座。
 *
 * 此前 20 处各建 OkHttpClient：各自的连接池互不复用，同一图床/CMS 主机
 * 在图片、接口、播放之间反复 TLS 握手；每次新建的临时客户端（WebDAV
 * 探测、预告片）更是用完即弃、连接全冷。
 *
 * 用法：`SharedHttp.builder()` 派生，各处照旧覆盖自己的超时、拦截器、
 * CookieJar、代理与 DNS；newBuilder 共享连接池与调度器，覆盖项互不影响。
 * 同步 execute() 不受 Dispatcher 并发上限约束（上限只管异步 enqueue），
 * 播放分片与接口请求不会被图片队列饿死；图片客户端单独换大调度器。
 */
object SharedHttp {

    /** 派生入口：共享池/调度器，其余配置由调用方覆盖。 */
    fun builder(): OkHttpClient.Builder = base.newBuilder()

    /** 无特殊配置时直接用（默认超时 10/20/20s，连接失败自动重试）。 */
    val client: OkHttpClient get() = base

    private val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // 默认池 5 条/5 分钟对多源站太小：海报、接口、播放常打同一主机，
            // 10 条让跨模块请求也能命中已握手的连接。
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
            .dispatcher(Dispatcher().apply {
                maxRequests = 64
                // 默认单主机 5 并发，海报墙同图床时明显排队；提到 10。
                maxRequestsPerHost = 10
            })
            // DNS 兜底：hosts 映射→系统→DoH 多提供商（污染识别），
            // 接口导入与播放取链共用；各处自带 .dns() 覆盖的不受影响。
            .dns(DohDns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            // 网盘登录态桥接：已登录网盘 Cookie 按官方域名注入，接口网盘线免重复登录。
            .addInterceptor(dev.yingzhou.app.cloudpan.CloudPanCookieBridge)
            .build()
    }
}
