// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LxSourcesTest {
    private val sampleScript = """
        /**
         * @name 测试音源
         * @description 单元测试用
         * @version 1.2.3
         * @author Tester
         * @homepage https://example.com
         */
        const { on, send } = globalThis.lx
    """.trimIndent()

    private class FakeEngine(
        private val platforms: List<LxPlatformInfo> = listOf(
            LxPlatformInfo(LxPlatforms.NETEASE, "网易云音乐", listOf("musicUrl"), listOf("128k", "320k", "flac")),
            LxPlatformInfo(LxPlatforms.KUWO, "酷我音乐", listOf("musicUrl"), listOf("128k", "320k")),
        ),
        private val responseUrl: String = "https://cdn.example.com/song.mp3",
    ) : LxScriptEngine {
        override val console = LxConsole()
        override var lastPlatforms: List<LxPlatformInfo> = emptyList()
            private set

        override fun load(source: LxSource) {
            lastPlatforms = platforms
        }

        override fun call(source: String, action: String, info: JSONObject, timeoutMs: Long): String {
            return JSONObject().put("url", responseUrl).toString()
        }

        override fun close() = Unit
    }

    @Test
    fun parsesMetadataHeaderWithBomAndMultiDescription() {
        val raw = "\uFEFF/*!\r\n * @name 星海音乐源\r\n * @version v3.2.23\r\n * @description 主说明\r\n * @description 补充说明\r\n * @author Star\r\n */\r\nconsole.log(1);"
        val meta = LxScriptMeta.parse(raw)
        assertEquals("星海音乐源", meta["name"])
        assertEquals("v3.2.23", meta["version"])
        assertEquals("主说明 · 补充说明", meta["description"])
        assertEquals("Star", meta["author"])
    }

    @Test
    fun enforcesFiveMegabyteScriptLimit() {
        // 合法 1 MB 脚本可通过大小校验
        val valid = "/* @name ok */\n" + "a".repeat(1024 * 1024)
        LxScriptMeta.validateSizeBytes(valid)

        // 超过 5 MB 必须抛出 LxException
        val oversized = "/* @name big */\n" + "a".repeat(MAX_LX_SCRIPT_BYTES + 64)
        var thrown = false
        try {
            LxScriptMeta.validateSizeBytes(oversized)
        } catch (e: LxException) {
            thrown = true
            assertTrue(e.message.orEmpty().contains("5 MB"))
        }
        assertTrue(thrown)
    }

    @Test
    fun persistsScriptsToDiskAndReloadsCleanly() {
        val dir = Files.createTempDirectory("aura_custom_sources_test").toFile()
        try {
            val manager = LxSourceManager(storageDir = dir, runtimeFactory = { FakeEngine() })
            val imported = manager.importBlocking(sampleScript, url = "https://example.com/test.js")

            assertEquals("测试音源", imported.name)
            assertEquals("v1.2.3", imported.displayVersion)
            assertEquals(2, imported.platforms.size)
            assertTrue(File(dir, "index.json").isFile)
            assertTrue(File(dir, imported.scriptFileName).isFile)
            // index.json 不内联大脚本文本，脚本正文独立存盘
            val indexText = File(dir, "index.json").readText(Charsets.UTF_8)
            assertFalse(indexText.contains("const { on, send }"))

            // 重建管理器验证从 filesDir/custom_sources 重新加载
            val reloaded = LxSourceManager(storageDir = dir, runtimeFactory = { FakeEngine() })
            assertEquals(1, reloaded.all().size)
            assertEquals("测试音源", reloaded.all().first().name)
            assertEquals(sampleScript, reloaded.all().first().script)

            // 删除后同时移除本地脚本文件
            reloaded.remove(imported.id)
            assertTrue(reloaded.all().isEmpty())
            assertFalse(File(dir, imported.scriptFileName).exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun priorityPinAndMoveReorderEnabledPrimarySource() {
        val dir = Files.createTempDirectory("aura_priority_test").toFile()
        try {
            val manager = LxSourceManager(storageDir = dir, runtimeFactory = { FakeEngine() })
            val first = manager.importBlocking("/* @name 源A */\n1;")
            val second = manager.importBlocking("/* @name 源B */\n2;")
            assertEquals(first.id, manager.primaryEnabled()?.id)

            manager.pinToTop(second.id)
            assertEquals(second.id, manager.primaryEnabled()?.id)

            manager.moveDown(second.id)
            assertEquals(first.id, manager.primaryEnabled()?.id)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun encodesAndDecodesSource() {
        val source = LxSource(
            id = "id-1", name = "测试音源", version = "1.2.3", script = sampleScript, enabled = true,
            platforms = listOf(LxPlatformInfo(LxPlatforms.NETEASE, "网易云音乐", listOf("musicUrl"), listOf("128k", "320k"))),
        )
        val decoded = LxSource.decode(JSONObject(source.encode().toString()))
        assertEquals(source.id, decoded.id)
        assertEquals(source.name, decoded.name)
        assertEquals(sampleScript, decoded.script)
        assertEquals(listOf("128k", "320k"), decoded.platforms.first().qualitys)
    }
}
