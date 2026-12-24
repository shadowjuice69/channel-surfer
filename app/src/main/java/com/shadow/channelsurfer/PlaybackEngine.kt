package com.shadow.channelsurfer

internal enum class PlaybackEngine {
    MEDIA3,
    VLC
}

internal fun isHlsStream(url: String): Boolean =
    url.contains(".m3u8", ignoreCase = true) ||
        url.contains("format=m3u8", ignoreCase = true) ||
        url.contains("type=hls", ignoreCase = true)

/**
 * Keeps engine selection in one testable place. The Compose video surface and
 * stream startup both follow the resulting MEDIA3/VLC selection.
 */
internal fun selectPlaybackEngine(
    url: String,
    savedVlcPreference: Boolean,
    volume: Float
): PlaybackEngine {
    val hls = isHlsStream(url)
    val forceVlcForAudio = hls && savedVlcPreference
    val forceVlcForBoost = hls && volume > 1f && !forceVlcForAudio
    return if (hls && !forceVlcForAudio && !forceVlcForBoost) {
        PlaybackEngine.MEDIA3
    } else {
        PlaybackEngine.VLC
    }
}
