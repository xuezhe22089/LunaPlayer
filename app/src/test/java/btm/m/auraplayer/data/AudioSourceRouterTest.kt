// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import btm.m.auraplayer.playback.StreamInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AudioSourceRouterTest {
    private fun stream(
        url: String,
        channel: ResolvedAudioChannel,
        name: String,
        isTrial: Boolean = false,
        level: String = "exhigh",
    ) = ResolvedAudioStream(
        url = url,
        channel = channel,
        sourceName = name,
        streamInfo = StreamInfo(level = level, codec = "MP3", bitrate = 320_000, sampleRate = 44_100, isTrial = isTrial),
        headers = mapOf("User-Agent" to "Test"),
        isTrial = isTrial,
    )

    @Test
    fun officialFirstHitsOfficialWhenFullStreamReturned() {
        var privateCalled = false
        val logs = mutableListOf<String>()
        val result = AudioSourceRoutingEngine.route(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            trackLabel = "netease:123",
            officialAttempt = { stream("https://official.example/full.mp3", ResolvedAudioChannel.OFFICIAL, "网易云官方") },
            privateAttempt = {
                privateCalled = true
                stream("https://private.example/full.mp3", ResolvedAudioChannel.PRIVATE, "私有源")
            },
            onLog = logs::add,
        )
        assertEquals(ResolvedAudioChannel.OFFICIAL, result.channel)
        assertEquals("https://official.example/full.mp3", result.url)
        assertFalse(privateCalled)
        assertTrue(logs.any { it.contains("网易云官方") })
    }

    @Test
    fun officialFirstFallsBackToPrivateOnTrialStream() {
        val logs = mutableListOf<String>()
        val result = AudioSourceRoutingEngine.route(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            trackLabel = "netease:vip",
            officialAttempt = {
                stream("https://official.example/trial30s.mp3", ResolvedAudioChannel.OFFICIAL, "网易云官方", isTrial = true)
            },
            privateAttempt = {
                stream("https://private.example/full.flac", ResolvedAudioChannel.PRIVATE, "星海音乐源")
            },
            onLog = logs::add,
        )
        assertEquals(ResolvedAudioChannel.PRIVATE, result.channel)
        assertEquals("星海音乐源", result.sourceName)
        assertTrue(result.fallbackReason.contains("试听"))
        assertTrue(logs.any { it.contains("星海音乐源") })
    }

    @Test
    fun officialFirstKeepsTrialWhenPrivateAlsoFails() {
        val result = AudioSourceRoutingEngine.route(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            trackLabel = "netease:vip",
            officialAttempt = {
                stream("https://official.example/trial30s.mp3", ResolvedAudioChannel.OFFICIAL, "网易云官方", isTrial = true)
            },
            privateAttempt = { throw LxException("未启用私有音源") },
        )
        assertEquals(ResolvedAudioChannel.OFFICIAL, result.channel)
        assertTrue(result.isTrial)
    }

    @Test
    fun officialFirstFallsBackToPrivateOnErrorOrBlankUrl() {
        val result = AudioSourceRoutingEngine.route(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            trackLabel = "qq:001",
            officialAttempt = { throw IOException("HTTP 403") },
            privateAttempt = { stream("https://private.example/qq.mp3", ResolvedAudioChannel.PRIVATE, "安妮音源") },
        )
        assertEquals(ResolvedAudioChannel.PRIVATE, result.channel)
        assertEquals("安妮音源", result.sourceName)
        assertTrue(result.fallbackReason.contains("HTTP 403"))
    }

    @Test(expected = IOException::class)
    fun officialOnlyNeverFallsBackToPrivate() {
        var privateCalled = false
        try {
            AudioSourceRoutingEngine.route(
                mode = AudioSourceRoutingMode.OFFICIAL_ONLY,
                trackLabel = "netease:404",
                officialAttempt = { null },
                privateAttempt = {
                    privateCalled = true
                    stream("https://private.example/a.mp3", ResolvedAudioChannel.PRIVATE, "私有源")
                },
            )
        } finally {
            assertFalse(privateCalled)
        }
    }

    @Test
    fun privateFirstHitsPrivateWithoutCallingOfficial() {
        var officialCalled = false
        val result = AudioSourceRoutingEngine.route(
            mode = AudioSourceRoutingMode.PRIVATE_FIRST_FALLBACK_OFFICIAL,
            trackLabel = "netease:999",
            officialAttempt = {
                officialCalled = true
                stream("https://official.example/a.mp3", ResolvedAudioChannel.OFFICIAL, "官方")
            },
            privateAttempt = { stream("https://private.example/hi.flac", ResolvedAudioChannel.PRIVATE, "星海") },
        )
        assertEquals(ResolvedAudioChannel.PRIVATE, result.channel)
        assertFalse(officialCalled)
    }

    @Test
    fun privateFirstFallsBackToOfficialWhenPrivateFails() {
        val result = AudioSourceRoutingEngine.route(
            mode = AudioSourceRoutingMode.PRIVATE_FIRST_FALLBACK_OFFICIAL,
            trackLabel = "qq:888",
            officialAttempt = { stream("https://official.example/ok.m4a", ResolvedAudioChannel.OFFICIAL, "QQ音乐官方") },
            privateAttempt = { throw LxException("脚本超时") },
        )
        assertEquals(ResolvedAudioChannel.OFFICIAL, result.channel)
        assertEquals("QQ音乐官方", result.sourceName)
        assertTrue(result.fallbackReason.contains("脚本超时"))
    }

    @Test(expected = IOException::class)
    fun privateOnlyNeverCallsOfficial() {
        var officialCalled = false
        try {
            AudioSourceRoutingEngine.route(
                mode = AudioSourceRoutingMode.PRIVATE_ONLY,
                trackLabel = "qq:002",
                officialAttempt = {
                    officialCalled = true
                    stream("https://official.example/a.mp3", ResolvedAudioChannel.OFFICIAL, "官方")
                },
                privateAttempt = { throw LxException("解析失败") },
            )
        } finally {
            assertFalse(officialCalled)
        }
    }

    @Test
    fun routingModeKeyRoundTrips() {
        AudioSourceRoutingMode.entries.forEach { mode ->
            assertEquals(mode, AudioSourceRoutingMode.fromKey(mode.key))
        }
        assertEquals(AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE, AudioSourceRoutingMode.fromKey("unknown"))
    }

    @Test
    fun racePrefersPreferredChannelWhenItMeetsExpectedQuality() {
        val result = AudioSourceRoutingEngine.race(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            expectedLevel = "lossless",
            trackLabel = "netease:1",
            officialAttempt = { stream("https://official.example/a.flac", ResolvedAudioChannel.OFFICIAL, "网易云官方", level = "lossless") },
            privateAttempt = { stream("https://private.example/a.flac", ResolvedAudioChannel.PRIVATE, "私有源", level = "hires") },
            graceMs = 60,
            maxWaitMs = 400,
        )
        assertEquals(ResolvedAudioChannel.OFFICIAL, result.channel)
        assertEquals("https://official.example/a.flac", result.url)
    }

    @Test
    fun raceReturnsSecondaryWhenPreferredIsTooSlow() {
        val start = System.currentTimeMillis()
        val result = AudioSourceRoutingEngine.race(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            expectedLevel = "lossless",
            trackLabel = "netease:2",
            officialAttempt = {
                Thread.sleep(300)
                stream("https://official.example/slow.flac", ResolvedAudioChannel.OFFICIAL, "网易云官方", level = "lossless")
            },
            privateAttempt = { stream("https://private.example/fast.flac", ResolvedAudioChannel.PRIVATE, "私有源", level = "lossless") },
            graceMs = 60,
            maxWaitMs = 800,
        )
        val elapsed = System.currentTimeMillis() - start
        assertEquals(ResolvedAudioChannel.PRIVATE, result.channel)
        assertTrue("elapsed=$elapsed", elapsed < 280)
    }

    @Test
    fun raceUsesSecondaryWhenPreferredOnlyReturnsTrial() {
        val result = AudioSourceRoutingEngine.race(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            expectedLevel = "exhigh",
            trackLabel = "netease:vip",
            officialAttempt = {
                stream("https://official.example/trial.mp3", ResolvedAudioChannel.OFFICIAL, "网易云官方", isTrial = true)
            },
            privateAttempt = { stream("https://private.example/full.flac", ResolvedAudioChannel.PRIVATE, "私有源", level = "exhigh") },
            graceMs = 60,
            maxWaitMs = 400,
        )
        assertEquals(ResolvedAudioChannel.PRIVATE, result.channel)
        assertFalse(result.isTrial)
    }

    @Test
    fun racePicksHighestActualQualityWhenNobodyMeetsExpected() {
        val result = AudioSourceRoutingEngine.race(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            expectedLevel = "hires",
            trackLabel = "netease:3",
            officialAttempt = { stream("https://official.example/320.mp3", ResolvedAudioChannel.OFFICIAL, "网易云官方", level = "exhigh") },
            privateAttempt = { stream("https://private.example/flac.flac", ResolvedAudioChannel.PRIVATE, "私有源", level = "lossless") },
            graceMs = 60,
            maxWaitMs = 400,
        )
        assertEquals(ResolvedAudioChannel.PRIVATE, result.channel)
        assertEquals("lossless", result.streamInfo.level)
    }

    @Test
    fun raceKeepsTrialAsFallbackWhenOtherChannelFails() {
        val result = AudioSourceRoutingEngine.race(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            expectedLevel = "exhigh",
            trackLabel = "netease:4",
            officialAttempt = {
                stream("https://official.example/trial.mp3", ResolvedAudioChannel.OFFICIAL, "网易云官方", isTrial = true)
            },
            privateAttempt = { throw LxException("未启用私有音源") },
            graceMs = 60,
            maxWaitMs = 400,
        )
        assertTrue(result.isTrial)
        assertEquals(ResolvedAudioChannel.OFFICIAL, result.channel)
    }

    @Test(expected = IOException::class)
    fun raceThrowsWhenBothChannelsFail() {
        AudioSourceRoutingEngine.race(
            mode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
            expectedLevel = "exhigh",
            trackLabel = "netease:5",
            officialAttempt = { throw IOException("HTTP 403") },
            privateAttempt = { throw LxException("脚本超时") },
            graceMs = 60,
            maxWaitMs = 400,
        )
    }

    @Test
    fun qualityRankMapsOfficialAndLxLevels() {
        assertEquals(0, AudioSourceRoutingEngine.qualityRankOf("standard"))
        assertEquals(2, AudioSourceRoutingEngine.qualityRankOf("exhigh"))
        assertEquals(3, AudioSourceRoutingEngine.qualityRankOf("lossless"))
        assertEquals(3, AudioSourceRoutingEngine.qualityRankOf("flac"))
        assertEquals(4, AudioSourceRoutingEngine.qualityRankOf("flac24bit"))
        assertEquals(4, AudioSourceRoutingEngine.qualityRankOf("hires"))
        assertEquals(-1, AudioSourceRoutingEngine.qualityRankOf(""))
    }
}
