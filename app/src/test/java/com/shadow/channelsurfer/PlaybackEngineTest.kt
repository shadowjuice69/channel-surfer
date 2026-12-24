package com.shadow.channelsurfer

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackEngineTest {
    @Test
    fun normalHlsUsesMedia3() {
        assertEquals(
            PlaybackEngine.MEDIA3,
            selectPlaybackEngine("https://example.com/live.m3u8", false, 1f)
        )
    }

    @Test
    fun boostedHlsUsesVlc() {
        assertEquals(
            PlaybackEngine.VLC,
            selectPlaybackEngine("https://example.com/live.m3u8", false, 1.5f)
        )
    }

    @Test
    fun savedVlcPreferenceUsesVlcEvenWithoutBoost() {
        assertEquals(
            PlaybackEngine.VLC,
            selectPlaybackEngine("https://example.com/live.m3u8", true, 1f)
        )
    }

    @Test
    fun savedVlcPreferenceTakesPrecedenceOverBoostRouting() {
        assertEquals(
            PlaybackEngine.VLC,
            selectPlaybackEngine("https://example.com/live.m3u8", true, 1.8f)
        )
    }

    @Test
    fun nonHlsUsesVlc() {
        assertEquals(
            PlaybackEngine.VLC,
            selectPlaybackEngine("https://example.com/live.ts", false, 1f)
        )
    }

    @Test
    fun hlsVolumeAtOneHundredPercentStaysOnMedia3() {
        assertEquals(
            PlaybackEngine.MEDIA3,
            selectPlaybackEngine("https://example.com/live.m3u8", false, 1f)
        )
    }

    @Test
    fun hlsVolumeAboveOneHundredPercentUsesVlc() {
        assertEquals(
            PlaybackEngine.VLC,
            selectPlaybackEngine("https://example.com/live.m3u8", false, 1.01f)
        )
    }

    @Test
    fun extractsGuideUrlsFromPlaylistHeader() {
        assertEquals(
            listOf("https://example.com/guide.xml", "https://example.com/extra.xml.gz"),
            extractEpgUrls("""#EXTM3U url-tvg="https://example.com/guide.xml" x-tvg-url="https://example.com/extra.xml.gz"\n#EXTINF:-1 tvg-id="news",News\nhttps://example.com/live.m3u8""")
        )
    }

    @Test
    fun ignoresNonHttpGuideAddresses() {
        assertEquals(
            emptyList<String>(),
            extractEpgUrls("""#EXTM3U url-tvg="file:///guide.xml" """)
        )
    }
}
