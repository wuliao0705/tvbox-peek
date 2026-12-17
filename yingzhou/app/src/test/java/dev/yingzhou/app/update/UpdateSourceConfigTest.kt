package dev.yingzhou.app.update

import dev.yingzhou.app.BuildConfig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** 仓库内 update.json 必须能过 schema/checksum 校验且与当前构建版本一致，防发布时版本漂移。 */
class UpdateSourceConfigTest {
    @Test
    fun checkedInConfigParsesAndMatchesBuildVersion() {
        val source = listOf(File("update.json"), File("../update.json"))
            .firstOrNull { it.isFile }
            ?: error("Missing checked-in update.json")
        val config = requireNotNull(
            RemoteConfigParser.parse(source.readText(Charsets.UTF_8), 0)
        ) { "update.json failed schema/checksum/URL validation" }
        val latest = requireNotNull(config.latest)
        assertEquals(BuildConfig.VERSION_CODE, latest.versionCode)
        assertEquals(BuildConfig.VERSION_NAME, latest.versionName)
    }
}
