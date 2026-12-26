// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFormatProbeTest {
    private fun flacHeader(bits: Int, sampleRate: Int, totalSamples: Long): ByteArray {
        val out = ByteArray(64)
        "fLaC".toByteArray(Charsets.ISO_8859_1).copyInto(out, 0)
        out[4] = 0x80.toByte() // last metadata block, STREAMINFO
        out[5] = 0; out[6] = 0; out[7] = 34
        // STREAMINFO 布局：8..9 min block size，10..11 max block size，12..14 min frame size，
        // 15..17 max frame size，打包字段在绝对偏移 18。这里把 frame size 写成非零值，确保解析没有错位。
        out[8] = 0x10; out[9] = 0x00; out[10] = 0x10; out[11] = 0x00
        out[12] = 0x00; out[13] = 0x12; out[14] = 0x34
        out[15] = 0x00; out[16] = 0x56; out[17] = 0x78
        val packed = 18
        out[packed] = ((sampleRate ushr 12) and 0xFF).toByte()
        out[packed + 1] = ((sampleRate ushr 4) and 0xFF).toByte()
        val b2 = ((sampleRate and 0x0F) shl 4) or (1 shl 1) or (((bits - 1) ushr 4) and 0x01)
        out[packed + 2] = b2.toByte()
        out[packed + 3] = ((((bits - 1) and 0x0F) shl 4) or ((totalSamples ushr 32) and 0x0F).toInt()).toByte()
        for (i in 0..3) {
            out[packed + 4 + i] = ((totalSamples ushr (24 - i * 8)) and 0xFF).toByte()
        }
        return out
    }

    @Test
    fun flacStreamInfoOffsetIsSpecCompliant() {
        // 采样率 44100、16bit、总采样数 200 秒：打包字段必须从绝对偏移 18 读取，不能把 max frame size 混进来。
        val parsed = AudioFormatProbe.parseAudioHeader(flacHeader(16, 44_100, 44_100L * 200), totalLength = 35_280_016, durationMs = 200_000)
        assertTrue(parsed.valid)
        assertEquals(44_100, parsed.sampleRate)
        assertEquals(16, parsed.bits)
        // 35,280,016 字节 / 200 秒 ≈ 1411 kbps，与 16bit/44.1kHz 立体声匹配。
        assertEquals(1_411_200, parsed.bitrate)
    }

    @Test
    fun flacHeaderWithNonZeroFrameSizeDoesNotCorruptSampleRate() {
        // 回归用例：旧实现偏移为 16，会把 max frame size 末字节 0x78 当成采样率高位，得到 0x7844 之类的错误值。
        val parsed = AudioFormatProbe.parseAudioHeader(flacHeader(24, 96_000, 96_000L * 10), totalLength = 12_000_000, durationMs = 10_000)
        assertEquals(96_000, parsed.sampleRate)
        assertEquals(24, parsed.bits)
        assertEquals("hires", parsed.level)
    }

    @Test
    fun flac16BitIsLosslessAnd24BitIsHiRes() {
        val lossless = AudioFormatProbe.parseAudioHeader(flacHeader(16, 44_100, 44_100L * 200), totalLength = 6_000_000, durationMs = 200_000)
        assertTrue(lossless.valid)
        assertEquals("FLAC", lossless.codec)
        assertEquals("lossless", lossless.level)
        assertEquals(44_100, lossless.sampleRate)
        assertEquals(16, lossless.bits)
        assertFalse(lossless.trial)

        val hires = AudioFormatProbe.parseAudioHeader(flacHeader(24, 96_000, 96_000L * 200), totalLength = 60_000_000, durationMs = 200_000)
        assertEquals("hires", hires.level)
        assertEquals(24, hires.bits)
    }

    @Test
    fun mp3FrameHeaderMapsToExhigh() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0xE0.toByte(), 0x00)
        val parsed = AudioFormatProbe.parseAudioHeader(bytes)
        assertTrue(parsed.valid)
        assertEquals("MP3", parsed.codec)
        assertEquals(320_000, parsed.bitrate)
        assertEquals("exhigh", parsed.level)
        assertEquals(44_100, parsed.sampleRate)
    }

    @Test
    fun shortMp3IsMarkedAsTrial() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0xE0.toByte(), 0x00)
        val parsed = AudioFormatProbe.parseAudioHeader(bytes, totalLength = 40_000, durationMs = 10_000)
        // 40KB / 10s ≈ 32kbps，低于试听阈值。
        assertEquals("standard", parsed.level)
        assertTrue(parsed.trial)
    }

    @Test
    fun m4aAndWavAreRecognized() {
        val m4a = ByteArray(16).apply {
            "ftyp".toByteArray().copyInto(this, 4)
            "M4A ".toByteArray().copyInto(this, 8)
        }
        val m4aParsed = AudioFormatProbe.parseAudioHeader(m4a, totalLength = 8_000_000, durationMs = 200_000)
        assertTrue(m4aParsed.valid)
        assertEquals("m4a", m4aParsed.container)
        assertEquals("AAC", m4aParsed.codec)
        assertEquals("exhigh", m4aParsed.level)

        val wav = ByteArray(44).apply {
            "RIFF".toByteArray().copyInto(this, 0)
            "WAVE".toByteArray().copyInto(this, 8)
            "fmt ".toByteArray().copyInto(this, 12)
            this[16] = 16
            // channels=2
            this[22] = 2
            // sampleRate=44100
            this[24] = 0x44; this[25] = 0xAC.toByte()
            // bits=16
            this[34] = 16
        }
        val wavParsed = AudioFormatProbe.parseAudioHeader(wav)
        assertTrue(wavParsed.valid)
        assertEquals("PCM", wavParsed.codec)
        assertEquals("lossless", wavParsed.level)
        assertEquals(44_100, wavParsed.sampleRate)
        assertEquals(16, wavParsed.bits)
        assertEquals(44_100 * 2 * 16, wavParsed.bitrate)
    }

    @Test
    fun htmlErrorPageIsRejected() {
        val html = "<html><body>403 Forbidden</body></html>".toByteArray()
        val parsed = AudioFormatProbe.parseAudioHeader(html)
        assertFalse(parsed.valid)
        assertTrue(parsed.error.contains("不是可识别"))
    }
}