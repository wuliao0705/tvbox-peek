package io.nekohasekai.sagernet.bg.proto

import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProxyEntity

/** @param timeoutOverride 批量测速时压短超时用；null 沿用用户设置。 */
class UrlTest(timeoutOverride: Int? = null) {

    val link = DataStore.connectionTestURL
    private val timeout = timeoutOverride ?: DataStore.connectionTestTimeout

    suspend fun doTest(profile: ProxyEntity): Int {
        return TestInstance(profile, link, timeout).doTest()
    }

}
