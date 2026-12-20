package com.dn0ne.player.app.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsParsingTest {

    @Test
    fun parsesStandardCentisecondLrc() {
        val raw = "[00:12.34] Hello world\n[01:05.07]Second line"
        val parsed = raw.toSyncedLyrics()
        assertEquals(
            listOf(12_340 to "Hello world", 65_070 to "Second line"),
            parsed
        )
    }

    @Test
    fun parsesMillisecondAndMinuteVariants() {
        val raw = "[00:01.2] One digit\r\n[02:03.456] Three digits\r\n[100:00.00] Long track\r\n[00:10] No fraction"
        val parsed = raw.toSyncedLyrics()
        assertEquals(
            listOf(
                1_200 to "One digit",
                123_456 to "Three digits",
                6_000_000 to "Long track",
                10_000 to "No fraction",
            ),
            parsed
        )
    }

    @Test
    fun ignoresNonLyricMetadataTags() {
        val raw = "[ar:Artist]\n[ti:Title]\n[00:05.50] First line"
        val parsed = raw.toSyncedLyrics()
        assertEquals(listOf(5_500 to "First line"), parsed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun throwsWhenNoSyncedLinesPresent() {
        "Just plain lyrics\nWithout timestamps".toSyncedLyrics()
    }
}
