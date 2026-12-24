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
}
