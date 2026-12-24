package com.shadow.channelsurfer

import android.content.Context
import android.net.Uri
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.VideoSize
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.common.Player as Media3Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)
@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("cs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var url by remember { mutableStateOf(prefs.getString("url", "https://iptv-org.github.io/iptv/languages/eng.m3u")!!) }
    var channels by remember { mutableStateOf(emptyList<Channel>()) }
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("") }
    var favOnly by remember { mutableStateOf(false) }
    var hideDead by remember { mutableStateOf(prefs.getBoolean("hide", true)) }
    var favs by remember { mutableStateOf(prefs.getStringSet("favs2", emptySet())!!.toSet()) }
    var dead by remember { mutableStateOf(prefs.getStringSet("dead", emptySet())!!.toSet()) }
    var removed by remember { mutableStateOf(prefs.getStringSet("removed_channels", emptySet())!!.toSet()) }
    var removeTarget by remember { mutableStateOf<Channel?>(null) }
    var current by remember { mutableStateOf<Channel?>(null) }
    var fullScreen by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Load a playlist, then tap a channel.") }
    var reconnectAttempts by remember { mutableIntStateOf(0) }
    var reconnectScheduled by remember { mutableStateOf(false) }
    var lastDisplayedPictures by remember { mutableIntStateOf(-1) }
    var lastVideoProgressAt by remember { mutableLongStateOf(0L) }
    var nextStallRecoveryAt by remember { mutableLongStateOf(0L) }
    var stallRecoveryScheduled by remember { mutableStateOf(false) }
    var useMedia3 by remember { mutableStateOf(false) }
    var vlcPreferredChannels by remember { mutableStateOf(prefs.getStringSet("vlc_audio_channels", emptySet())!!.toSet()) }
    var media3RetryAttempt by remember { mutableIntStateOf(0) }
    var media3RetryScheduled by remember { mutableStateOf(false) }
    var networkAvailable by remember { mutableStateOf(hasValidatedInternet(ctx)) }
    var media3BufferingSince by remember { mutableLongStateOf(0L) }
    var media3StallRecoveryAt by remember { mutableLongStateOf(0L) }
    var videoResolution by remember { mutableStateOf("Unknown") }
    var estimatedBitrate by remember { mutableLongStateOf(0L) }
    var diagnosticsOpen by remember { mutableStateOf(false) }
    var vlcTrackDialog by remember { mutableStateOf("") }
    var volume by remember { mutableStateOf(prefs.getFloat("vol", 1f)) }
    var autoSkip by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var presetMenu by remember { mutableStateOf(false) }
    var updaterOpen by remember { mutableStateOf(false) }
    var catalogOpen by remember { mutableStateOf(false) }
    var customDialogOpen by remember { mutableStateOf(false) }
    var deadChannelsOpen by remember { mutableStateOf(false) }
    var testingDeadUrl by remember { mutableStateOf<String?>(null) }
    var testedDeadUrl by remember { mutableStateOf<String?>(null) }
    var customPlaylists by remember { mutableStateOf(decodeSavedPlaylists(prefs.getString("custom_playlists", "[]") ?: "[]")) }
    var preferredCountry by remember { mutableStateOf(prefs.getString("preferred_country", "") ?: "") }
    var preferredLanguage by remember { mutableStateOf(prefs.getString("preferred_language", "") ?: "") }
    var preferredVideoQuality by remember { mutableStateOf(prefs.getString("preferred_video_quality", "AUTO") ?: "AUTO") }
    var videoQualityPickerOpen by remember { mutableStateOf(false) }
    var countryFilter by remember { mutableStateOf("") }
    var countryMenu by remember { mutableStateOf(false) }
    var countryPickerOpen by remember { mutableStateOf(false) }
    var countrySearch by remember { mutableStateOf("") }
    var languageFilter by remember { mutableStateOf("") }
    var languageMenu by remember { mutableStateOf(false) }
    var languagePickerOpen by remember { mutableStateOf(false) }
    var languageSearch by remember { mutableStateOf("") }
    var epgUrls by remember { mutableStateOf(emptyList<String>()) }
    var guidePrograms by remember { mutableStateOf(emptyList<TvProgram>()) }
    var guideLoading by remember { mutableStateOf(false) }
    var guideOpen by remember { mutableStateOf(false) }
    var epgCacheKey by remember { mutableStateOf("") }

    val libVLC = remember { LibVLC(ctx, arrayListOf("--network-caching=3000", "--http-reconnect")) }
    val player = remember { MediaPlayer(libVLC) }
    // Keep the selector outside the player remember block so the global quality
    // preference can update track constraints while playback is active.
    val trackSelector = remember {
        DefaultTrackSelector(ctx).apply {
            // Prefer stereo-compatible HLS audio when a station provides both
            // stereo and multichannel (for example, English 5.1) renditions.
            val parameters = buildUponParameters().setMaxAudioChannelCount(2)
            when (preferredVideoQuality) {
                "1080P" -> parameters.setMaxVideoSize(1920, 1080)
                "720P" -> parameters.setMaxVideoSize(1280, 720)
                "480P" -> parameters.setMaxVideoSize(854, 480)
                "360P" -> parameters.setMaxVideoSize(640, 360)
                else -> parameters.clearVideoSizeConstraints()
            }
            setParameters(parameters)
        }
    }
    val media3Player = remember {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(20000, 60000, 3000, 7000)
            .build()
        val renderersFactory = DefaultRenderersFactory(ctx)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(ctx)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
    }

    val visible = remember(channels, group, favOnly, query, hideDead, dead, removed, favs, current, preferredCountry, preferredLanguage, countryFilter, languageFilter) {
        channels.filter { c ->
            (group.isEmpty() || c.group == group) &&
                (!favOnly || c.id in favs) &&
                (query.isBlank() || c.name.contains(query, ignoreCase = true)) &&
                (countryFilter.isEmpty() || (countryFilter == "UNKNOWN" && c.country.isBlank()) || countryFilter in c.country.split(';')) &&
                (languageFilter.isEmpty() || (languageFilter == "UNKNOWN" && c.language.isBlank()) || languageFilter in c.language.split(';')) &&
                !(hideDead && !favOnly && c.url in dead && c != current) &&
                c.url !in removed
        }.sortedBy { c ->
            val matchesCountry = preferredCountry.isNotBlank() && preferredCountry in c.country.split(';')
            val matchesLanguage = preferredLanguage.isNotBlank() && preferredLanguage in c.language.split(';')
            when {
                matchesCountry && matchesLanguage -> 0
                matchesCountry -> 1
                matchesLanguage -> 2
                c.country.isBlank() -> 4
                else -> 3
            }
        }
    }
    val groups = remember(channels) { channels.map { it.group }.distinct().sorted() }
    val availableCountries = remember(channels) { channels.flatMap { it.country.split(';') }.filter { it.isNotBlank() }.distinct().sortedBy { countryName(it) } }
    val countryOptions = remember { Locale.getISOCountries().map { it to Locale("", it).displayCountry }.filter { it.second.isNotBlank() }.sortedBy { it.second } }
    val shownCountryOptions = remember(countryOptions, countrySearch) { countryOptions.filter { it.second.contains(countrySearch, ignoreCase = true) || it.first.contains(countrySearch, ignoreCase = true) } }
    val availableLanguages = remember(channels) { channels.flatMap { it.language.split(';') }.filter { it.isNotBlank() }.distinct().sortedBy { languageName(it) } }
    val preferredLanguageOptions = remember { Locale.getISOLanguages().distinct().map { it to languageName(it) }.filter { it.second.isNotBlank() }.sortedBy { it.second } }
    val shownLanguageOptions = remember(preferredLanguageOptions, languageSearch) { preferredLanguageOptions.filter { it.second.contains(languageSearch, ignoreCase = true) || it.first.contains(languageSearch, ignoreCase = true) } }
    val deadChannels = remember(channels, dead) { channels.filter { it.url in dead } }

    fun applyVideoQuality(value: String) {
        val parameters = trackSelector.buildUponParameters()
        when (value) {
            "1080P" -> parameters.setMaxVideoSize(1920, 1080)
            "720P" -> parameters.setMaxVideoSize(1280, 720)
            "480P" -> parameters.setMaxVideoSize(854, 480)
            "360P" -> parameters.setMaxVideoSize(640, 360)
            else -> parameters.clearVideoSizeConstraints()
        }
        trackSelector.setParameters(parameters)
    }

    fun play(c: Channel, isReconnect: Boolean = false) {
        if (!isReconnect) {
            reconnectAttempts = 0
            reconnectScheduled = false
            lastDisplayedPictures = -1
            lastVideoProgressAt = 0L
            nextStallRecoveryAt = 0L
            stallRecoveryScheduled = false
            media3RetryAttempt = 0
            media3RetryScheduled = false
        }
        current = c
        val playbackEngine = selectPlaybackEngine(
            url = c.url,
            savedVlcPreference = c.url in vlcPreferredChannels,
            volume = volume
        )
        val hls = isHlsStream(c.url)
        val forceVlcForAudio = hls && c.url in vlcPreferredChannels
        val forceVlcForBoost = hls && volume > 1f && !forceVlcForAudio
        useMedia3 = playbackEngine == PlaybackEngine.MEDIA3
        status = when {
            forceVlcForAudio -> "Using VLC automatically for this channel\u2019s surround audio..."
            forceVlcForBoost -> "Using VLC to apply volume boost..."
            isReconnect -> "Reconnecting to ${c.name}..."
            else -> "Connecting..."
        }
        if (useMedia3) {
            player.detachViews()
            player.stop()
            val item = MediaItem.Builder()
                .setUri(c.url)
                .setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(5000)
                        .setMinPlaybackSpeed(0.97f)
                        .setMaxPlaybackSpeed(1.03f)
                        .build()
                )
                .build()
            media3Player.volume = volume
            media3Player.setMediaItem(item)
            media3Player.prepare()
            media3Player.playWhenReady = true
        } else {
            media3Player.stop()
            val m = Media(libVLC, Uri.parse(c.url))
            player.media = m
            m.release()
            player.volume = (volume * 100).toInt()
            player.play()
        }
    }

    // Switch the selected channel to VLC. Remember this choice for HLS channels
    // so returning to the channel (or reopening the app) starts VLC automatically.
    fun playWithVlc(c: Channel, rememberChoice: Boolean = true) {
        val hls = c.url.contains(".m3u8", ignoreCase = true) ||
            c.url.contains("format=m3u8", ignoreCase = true) ||
            c.url.contains("type=hls", ignoreCase = true)
        if (hls && rememberChoice) {
            vlcPreferredChannels = vlcPreferredChannels + c.url
            prefs.edit().putStringSet("vlc_audio_channels", vlcPreferredChannels).apply()
        }
        useMedia3 = false
        media3Player.stop()
        player.detachViews()
        val media = Media(libVLC, Uri.parse(c.url))
        player.media = media
        media.release()
        player.volume = (volume * 100).toInt().coerceIn(0, 200)
        player.play()
        status = when {
            hls && rememberChoice -> "Using VLC for " + c.name + ". This choice is saved for next time."
            hls -> "Using VLC to boost volume for " + c.name + "."
            else -> "Trying " + c.name + " with VLC..."
        }
    }

    fun testDeadChannel(channel: Channel) {
        testingDeadUrl = channel.url
        testedDeadUrl = null
        deadChannelsOpen = false
        play(channel)
        status = "Testing " + channel.name + "... It will stay marked dead unless you restore it."
    }

    fun restoreDeadChannel(channel: Channel) {
        dead = dead - channel.url
        prefs.edit().putStringSet("dead", dead).apply()
        testingDeadUrl = null
        testedDeadUrl = null
        status = channel.name + " restored to the channel list."
    }

    fun step(d: Int) {
        if (visible.isEmpty()) return
        var i = visible.indexOf(current)
        if (i < 0 && d < 0) i = 0
        repeat(visible.size) {
            i = (i + d + visible.size) % visible.size
            if (visible[i].url !in dead) {
                play(visible[i])
                return
            }
        }
    }

    val onFail = rememberUpdatedState<() -> Unit>({
        current?.let { c ->
            if (!networkAvailable) {
                status = "Internet connection unavailable. Waiting to reconnect..."
                return@let
            }
            if (!reconnectScheduled && reconnectAttempts < 3) {
                reconnectAttempts += 1
                reconnectScheduled = true
                val attempt = reconnectAttempts
                status = "Stream interrupted. Reconnecting to ${c.name} (attempt $attempt of 3)..."
                scope.launch {
                    delay(2000L * attempt)
                    if (current?.url == c.url) {
                        reconnectScheduled = false
                        play(c, isReconnect = true)
                    }
                }
            } else if (!reconnectScheduled) {
                dead = dead + c.url
                prefs.edit().putStringSet("dead", dead).apply()
                if (testingDeadUrl == c.url) {
                    testingDeadUrl = null
                    testedDeadUrl = null
                }
                status = "${c.name} could not reconnect after 3 attempts." + if (autoSkip) " Trying the next one..." else ""
                val alt = channels.firstOrNull { it.id == c.id && it.url !in dead }
                if (autoSkip) scope.launch { delay(1000); if (alt != null) play(alt) else step(1) }
            }
        }
    })

    fun load(target: String = url) {
        scope.launch {
            status = "Loading playlist..."
            url = target
            try {
                val text = withContext(Dispatchers.IO) {
                    val conn = URL(target.trim()).openConnection() as HttpURLConnection
                    conn.connectTimeout = 15000
                    conn.readTimeout = 30000
                    conn.inputStream.bufferedReader().use { it.readText() }
                }
                val loadedChannels = M3u.parse(text)
                val loadedEpgUrls = extractEpgUrls(text)
                channels = loadedChannels
                epgUrls = loadedEpgUrls
                epgCacheKey = if (loadedEpgUrls.isEmpty()) "" else "epg_cache_${loadedEpgUrls.joinToString("|").hashCode()}"
                val channelIds = loadedChannels.map { it.id }.toSet()
                guidePrograms = if (epgCacheKey.isBlank()) emptyList() else
                    decodeGuideCache(prefs.getString(epgCacheKey, "[]") ?: "[]").filter { it.channelId in channelIds }
                group = ""
                countryFilter = ""
                languageFilter = ""
                prefs.edit().putString("url", target.trim()).apply()
                val oldFavs = prefs.getStringSet("favs", null)
                if (oldFavs != null) {
                    favs = favs + channels.filter { it.url in oldFavs }.map { it.id }
                    prefs.edit().putStringSet("favs2", favs).remove("favs").apply()
                }
                status = "${channels.size} channels loaded."
            } catch (e: Exception) {
                status = "Could not load playlist: ${e.message}"
            }
        }
    }

    DisposableEffect(player, media3Player) {
        val connectivity = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun resumeAfterNetworkRecovery() {
            val channel = current
            networkAvailable = true
            if (channel != null) {
                status = "Internet restored. Reconnecting to ${channel.name}..."
                scope.launch {
                    delay(1200L)
                    if (networkAvailable && current?.url == channel.url) {
                        reconnectAttempts = 0
                        reconnectScheduled = false
                        media3RetryAttempt = 0
                        media3RetryScheduled = false
                        play(channel, isReconnect = true)
                    }
                }
            }
        }
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                if (!hasValidatedInternet(ctx)) {
                    networkAvailable = false
                    status = "Internet connection lost. Waiting for your connection..."
                }
            }
            override fun onAvailable(network: Network) {
                if (hasValidatedInternet(ctx) && !networkAvailable) resumeAfterNetworkRecovery()
            }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (validated && !networkAvailable) resumeAfterNetworkRecovery()
                else if (!validated) networkAvailable = false
            }
        }
        connectivity.registerDefaultNetworkCallback(networkCallback)
        val analyticsListener = object : AnalyticsListener {
            override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                estimatedBitrate = bitrateEstimate
            }
        }
        media3Player.addAnalyticsListener(analyticsListener)
        media3Player.addListener(object : Media3Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                val channel = current ?: return
                if (!useMedia3 || !channel.url.contains(".m3u8", ignoreCase = true) &&
                    !channel.url.contains("format=m3u8", ignoreCase = true) &&
                    !channel.url.contains("type=hls", ignoreCase = true)) return

                // Detect the selected AC-3/E-AC-3 5.1 audio track. This is the
                // format confirmed to play in VLC but not audibly in Media3 on
                // the target device. Remember only channels that match it.
                val hasSelectedSurroundAc3 = tracks.groups.any { group ->
                    group.type == C.TRACK_TYPE_AUDIO && (0 until group.length).any { index ->
                        if (!group.isTrackSelected(index)) return@any false
                        val format = group.getTrackFormat(index)
                        val mime = format.sampleMimeType.orEmpty().lowercase()
                        val codecs = format.codecs.orEmpty().lowercase()
                        val ac3 = mime.contains("ac3") || mime.contains("eac3") ||
                            codecs.contains("ac-3") || codecs.contains("ac3") ||
                            codecs.contains("ec-3") || codecs.contains("e-ac-3")
                        ac3 && format.channelCount >= 6
                    }
                }
                if (hasSelectedSurroundAc3) {
                    vlcPreferredChannels = vlcPreferredChannels + channel.url
                    prefs.edit().putStringSet("vlc_audio_channels", vlcPreferredChannels).apply()
                    playWithVlc(channel)
                    status = "Detected AC-3 5.1 audio. VLC will be used automatically for ${channel.name} from now on."
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoResolution = if (videoSize.width > 0 && videoSize.height > 0) "${videoSize.width} × ${videoSize.height}" else "Unknown"
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Media3Player.STATE_READY && useMedia3) {
                    media3BufferingSince = 0L
                    media3RetryAttempt = 0
                    media3RetryScheduled = false
                    val playingChannel = current
                    if (playingChannel != null && testingDeadUrl == playingChannel.url) {
                        testedDeadUrl = playingChannel.url
                        status = "Test successful: " + playingChannel.name + ". Open Dead channels and tap Restore to bring it back."
                    } else {
                        status = "Playing ${playingChannel?.name ?: ""}"
                    }
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val channel = current ?: return
                if (!useMedia3 || media3RetryScheduled) return
                // Route codec/decoder failures to VLC; keep network errors on Media3 retries.
                val errorDetails = generateSequence<Throwable>(error) { it.cause }
                    .joinToString(" ") { it.message.orEmpty() }
                    .lowercase()
                val audioCodecFailure = listOf(
                    "decoder", "audio", "renderer", "unsupported", "e-ac3", "ac-3", "ac3"
                ).any { it in errorDetails }
                if (audioCodecFailure) {
                    status = "Media3 could not decode this stream. Trying VLC..."
                    playWithVlc(channel)
                    return
                }
                if (!networkAvailable) {
                    status = "Internet connection unavailable. Waiting to reconnect..."
                    return
                }
                if (media3RetryAttempt < 3) {
                    media3RetryAttempt += 1
                    media3RetryScheduled = true
                    val waitMs = (1000L shl (media3RetryAttempt - 1)).coerceAtMost(30000L)
                    status = "HLS interrupted. Reconnecting to ${channel.name} (attempt ${media3RetryAttempt} of 3)..."
                    scope.launch {
                        delay(waitMs)
                        if (useMedia3 && current?.url == channel.url) {
                            val item = media3Player.currentMediaItem
                            if (item != null) {
                                media3Player.stop()
                                media3Player.setMediaItem(item)
                                media3Player.prepare()
                                media3Player.playWhenReady = true
                            }
                        }
                        media3RetryScheduled = false
                    }
                } else {
                    dead = dead + channel.url
                    prefs.edit().putStringSet("dead", dead).apply()
                    media3RetryScheduled = false
                    if (testingDeadUrl == channel.url) {
                        testingDeadUrl = null
                        testedDeadUrl = null
                    }
                    status = "${channel.name} could not reconnect after 3 attempts." +
                        if (autoSkip) " Trying the next one..." else ""
                    val alt = channels.firstOrNull { it.id == channel.id && it.url !in dead }
                    if (autoSkip) {
                        scope.launch {
                            delay(1000L)
                            if (current?.url == channel.url) {
                                if (alt != null) play(alt) else step(1)
                            }
                        }
                    }
                }
            }
        })
        player.setEventListener { e ->
            when (e.type) {
                MediaPlayer.Event.Playing -> {
                    reconnectAttempts = 0
                    reconnectScheduled = false
                    val playingChannel = current
                    if (playingChannel != null && testingDeadUrl == playingChannel.url) {
                        testedDeadUrl = playingChannel.url
                        status = "Test successful: " + playingChannel.name + ". Open Dead channels and tap Restore to bring it back."
                    } else {
                        status = "Playing ${playingChannel?.name ?: ""}"
                    }
                }
                MediaPlayer.Event.EncounteredError, MediaPlayer.Event.EndReached -> onFail.value()
            }
        }
        onDispose {
            connectivity.unregisterNetworkCallback(networkCallback)
            media3Player.removeAnalyticsListener(analyticsListener)
            player.setEventListener(null)
            player.stop()
            player.detachViews()
            media3Player.release()
            player.release()
            libVLC.release()
        }
    }
    LaunchedEffect(Unit) {
        // Built-in presets take precedence over manually saved copies. Remove only
        // exact URL matches, preserving every unrelated custom playlist.
        val builtInUrls = presets.map { it.second.trim() }
        val keptCustomPlaylists = customPlaylists.filterNot { saved ->
            builtInUrls.any { builtInUrl -> saved.url.trim() == builtInUrl }
        }
        if (keptCustomPlaylists.size != customPlaylists.size) {
            val removedCount = customPlaylists.size - keptCustomPlaylists.size
            customPlaylists = keptCustomPlaylists
            prefs.edit().putString("custom_playlists", encodeSavedPlaylists(keptCustomPlaylists)).apply()
            status = "Updated built-in playlists. Removed $removedCount duplicate saved entries."
        }
        load()
    }

    // Guide data refreshes independently of playback. Cached listings remain
    // visible while a refresh runs; unavailable feeds never affect channel loading.
    LaunchedEffect(epgUrls, epgCacheKey, channels.map { it.id }.toSet()) {
        val sourceUrls = epgUrls
        val cacheKey = epgCacheKey
        val channelIds = channels.map { it.id }.toSet()
        if (sourceUrls.isEmpty() || channelIds.isEmpty() || cacheKey.isBlank()) {
            guideLoading = false
            return@LaunchedEffect
        }
        while (epgUrls == sourceUrls && epgCacheKey == cacheKey) {
            guideLoading = true
            val refreshed = withContext(Dispatchers.IO) { downloadXmlTv(sourceUrls, channelIds) }
            if (epgUrls != sourceUrls || epgCacheKey != cacheKey) break
            if (refreshed.isNotEmpty()) {
                guidePrograms = refreshed
                prefs.edit().putString(cacheKey, encodeGuideCache(refreshed)).apply()
            }
            guideLoading = false
            delay(6L * 60L * 60L * 1000L)
        }
        guideLoading = false
    }

    // Recover long HLS buffering stalls without marking the channel dead.
    LaunchedEffect(media3Player, current?.url, useMedia3) {
        if (!useMedia3) return@LaunchedEffect
        val watchedUrl = current?.url ?: return@LaunchedEffect
        while (useMedia3 && current?.url == watchedUrl) {
            delay(5000L)
            if (!networkAvailable) continue
            if (media3Player.playbackState == Media3Player.STATE_BUFFERING) {
                val now = System.currentTimeMillis()
                if (media3BufferingSince == 0L) media3BufferingSince = now
                else if (now - media3BufferingSince >= 25000L && now >= media3StallRecoveryAt && !media3RetryScheduled) {
                    val channel = current ?: break
                    media3StallRecoveryAt = now + 60000L
                    media3RetryScheduled = true
                    status = "Still buffering. Refreshing the live stream..."
                    delay(1200L)
                    if (useMedia3 && current?.url == watchedUrl) {
                        val item = media3Player.currentMediaItem
                        if (item != null) {
                            media3Player.stop()
                            media3Player.setMediaItem(item)
                            media3Player.prepare()
                            media3Player.playWhenReady = true
                        }
                    }
                    media3RetryScheduled = false
                    media3BufferingSince = 0L
                }
            } else {
                media3BufferingSince = 0L
            }
        }
    }

    // Watch actual video output, not just VLC's playback clock. TimeChanged can
    // continue firing while the displayed picture is frozen.
    LaunchedEffect(player, current?.url, useMedia3) {
        if (useMedia3) return@LaunchedEffect
        val watchedUrl = current?.url ?: return@LaunchedEffect
        while (current?.url == watchedUrl) {
            delay(5000L)
            if (current?.url != watchedUrl || !player.isPlaying || stallRecoveryScheduled) continue

            val activeMedia = player.media ?: continue
            val stats = try {
                activeMedia.getStats()
            } catch (_: Exception) {
                null
            } finally {
                activeMedia.release()
            } ?: continue

            val now = System.currentTimeMillis()
            val displayed = stats.displayedPictures

            // Wait until VLC has produced video at least once. Audio-only streams
            // and streams that have not opened video are not treated as frozen.
            if (lastDisplayedPictures < 0) {
                lastDisplayedPictures = displayed
                if (stats.decodedVideo > 0 || displayed > 0) lastVideoProgressAt = now
                continue
            }

            if (displayed > lastDisplayedPictures) {
                lastDisplayedPictures = displayed
                lastVideoProgressAt = now
                continue
            }

            if (displayed < lastDisplayedPictures) {
                // VLC may reset counters when it changes an internal stream/track.
                lastDisplayedPictures = displayed
                lastVideoProgressAt = now
                continue
            }

            if (lastVideoProgressAt == 0L && stats.decodedVideo > 0) {
                lastVideoProgressAt = now
                continue
            }

            // A 30-second grace period avoids reacting to brief buffering or
            // normal HLS segment/ad transitions. Retry the same channel, then
            // wait at least 90 seconds before considering another recovery.
            if (lastVideoProgressAt > 0L &&
                now - lastVideoProgressAt >= 30000L &&
                now >= nextStallRecoveryAt &&
                !reconnectScheduled
            ) {
                val channel = current ?: break
                stallRecoveryScheduled = true
                nextStallRecoveryAt = now + 90000L
                status = "Video appears frozen. Reconnecting to ${channel.name}..."
                delay(1500L)
                if (current?.url == watchedUrl) {
                    lastDisplayedPictures = -1
                    lastVideoProgressAt = 0L
                    stallRecoveryScheduled = false
                    play(channel, isReconnect = true)
                } else {
                    stallRecoveryScheduled = false
                }
            }
        }
    }

    BackHandler(enabled = fullScreen) { fullScreen = false }

    Row(Modifier.fillMaxSize()) {
        // Left: video and controls
        Column(Modifier.weight(if (fullScreen) 1f else 1.6f).fillMaxHeight()) {
            Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                if (useMedia3) {
                    AndroidView(
                        factory = { c -> PlayerView(c).apply {
                            useController = false
                            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                            this.player = media3Player
                        } },
                        update = { it.player = media3Player },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AndroidView(
                        factory = { c -> VLCVideoLayout(c).also { player.attachViews(it, null, false, false) } },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                TextButton(
                    onClick = { fullScreen = !fullScreen },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                ) { Text(if (fullScreen) "Exit full screen" else "Full screen") }
            }
            if (!fullScreen) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    current?.name ?: "Pick a channel",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                current?.let { channel ->
                    val isHls = channel.url.contains(".m3u8", ignoreCase = true) ||
                        channel.url.contains("format=m3u8", ignoreCase = true) ||
                        channel.url.contains("type=hls", ignoreCase = true)
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            if (isHls) "HLS" else "Direct",
                            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { step(-1) }) { Text("Prev") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { step(1) }) { Text("Next") }
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = autoSkip, onClick = { autoSkip = !autoSkip }, label = { Text("Auto-skip") })
                Spacer(Modifier.width(12.dp))
                Text("Vol ${(volume * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = volume.coerceIn(0f, 2f),
                    onValueChange = {
                        volume = it
                        player.volume = (it * 100).toInt().coerceIn(0, 200)
                        media3Player.volume = it.coerceAtMost(1f)
                        if (it > 1f && useMedia3) current?.let { channel -> playWithVlc(channel, rememberChoice = false) }
                    },
                    onValueChangeFinished = { prefs.edit().putFloat("vol", volume).apply() },
                    valueRange = 0f..2f,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (useMedia3 && current?.let { it.url.contains(".m3u8", true) || it.url.contains("format=m3u8", true) || it.url.contains("type=hls", true) } == true) {
                    TextButton(onClick = { current?.let { playWithVlc(it) } }) { Text("Play with VLC") }
                }
                TextButton(onClick = {
                    if (useMedia3) TrackSelectionDialogBuilder(ctx, "Video quality", media3Player, C.TRACK_TYPE_VIDEO).build().show()
                    else status = "This direct stream controls its own quality."
                }) { Text("Quality") }
                TextButton(onClick = {
                    if (useMedia3) TrackSelectionDialogBuilder(ctx, "Audio track", media3Player, C.TRACK_TYPE_AUDIO).build().show()
                    else vlcTrackDialog = "audio"
                }) { Text("Audio") }
                TextButton(onClick = {
                    if (useMedia3) TrackSelectionDialogBuilder(ctx, "Subtitles", media3Player, C.TRACK_TYPE_TEXT).build().show()
                    else vlcTrackDialog = "subtitles"
                }) { Text("Subtitles") }
                TextButton(onClick = { diagnosticsOpen = true }) { Text("Info") }
                TextButton(onClick = { guideOpen = true }, enabled = current != null) { Text("Guide") }
            }
            Text(status, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        // Right: playlist, filters, channel list
        if (!fullScreen) Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = { catalogOpen = true }) { Text("Browse all", maxLines = 1, softWrap = false) }
                OutlinedButton(onClick = { updaterOpen = true }) { Text("App updates", maxLines = 1, softWrap = false) }
                Box {
                    OutlinedButton(onClick = { presetMenu = true }) { Text("Playlists ▾", maxLines = 1, softWrap = false) }
                    DropdownMenu(expanded = presetMenu, onDismissRequest = { presetMenu = false }) {
                        presets.forEach { (n, u) ->
                            DropdownMenuItem(text = { Text(n) }, onClick = { presetMenu = false; load(u) })
                        }
                        customPlaylists.forEach { saved ->
                            DropdownMenuItem(text = { Text(saved.name) }, onClick = { presetMenu = false; load(saved.url) })
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Add / manage my playlists...") }, onClick = {
                            presetMenu = false
                            customDialogOpen = true
                        })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(url, { url = it }, Modifier.weight(1f), singleLine = true, label = { Text("Playlist URL") })
                Spacer(Modifier.width(8.dp))
                Button(onClick = { load() }) { Text("Load", maxLines = 1, softWrap = false) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, label = { Text("Search") })
                Spacer(Modifier.width(8.dp))
                Box {
                    OutlinedButton(onClick = { menu = true }) { Text(if (group.isEmpty()) "All groups" else group, maxLines = 1, softWrap = false) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("All groups") }, onClick = { group = ""; menu = false })
                        groups.forEach { g -> DropdownMenuItem(text = { Text(g) }, onClick = { group = g; menu = false }) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { countryPickerOpen = true }, modifier = Modifier.weight(1f)) {
                    Text(if (preferredCountry.isBlank()) "Set preferred country" else "Prefer: ${countryFlag(preferredCountry)} ${countryName(preferredCountry)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.weight(1f)) {
                    OutlinedButton(onClick = { countryMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (countryFilter.isBlank()) "All countries" else if (countryFilter == "UNKNOWN") "Unknown country" else "${countryFlag(countryFilter)} ${countryName(countryFilter)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = countryMenu, onDismissRequest = { countryMenu = false }) {
                        DropdownMenuItem(text = { Text("All countries") }, onClick = { countryFilter = ""; countryMenu = false })
                        availableCountries.forEach { code -> DropdownMenuItem(text = { Text("${countryFlag(code)} ${countryName(code)}") }, onClick = { countryFilter = code; countryMenu = false }) }
                        if (channels.any { it.country.isBlank() }) DropdownMenuItem(text = { Text("🌐 Unknown country") }, onClick = { countryFilter = "UNKNOWN"; countryMenu = false })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { languagePickerOpen = true }, modifier = Modifier.weight(1f)) {
                    Text(if (preferredLanguage.isBlank()) "Set preferred language" else "Prefer: ${languageName(preferredLanguage)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.weight(1f)) {
                    OutlinedButton(onClick = { languageMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (languageFilter.isBlank()) "All languages" else if (languageFilter == "UNKNOWN") "Unknown language" else languageName(languageFilter), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                        DropdownMenuItem(text = { Text("All languages") }, onClick = { languageFilter = ""; languageMenu = false })
                        availableLanguages.forEach { code -> DropdownMenuItem(text = { Text(languageName(code)) }, onClick = { languageFilter = code; languageMenu = false }) }
                        if (channels.any { it.language.isBlank() }) DropdownMenuItem(text = { Text("Unknown language") }, onClick = { languageFilter = "UNKNOWN"; languageMenu = false })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { videoQualityPickerOpen = true }, modifier = Modifier.fillMaxWidth()) {
                    val qualityLabel = when (preferredVideoQuality) {
                        "1080P" -> "1080p"
                        "720P" -> "720p"
                        "480P" -> "480p"
                        "360P" -> "360p"
                        else -> "Auto"
                    }
                    Text("Video quality: $qualityLabel", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = favOnly, onClick = { favOnly = !favOnly }, label = { Text("Favorites", maxLines = 1, softWrap = false) })
                FilterChip(selected = hideDead, onClick = { hideDead = !hideDead; prefs.edit().putBoolean("hide", hideDead).apply() }, label = { Text("Hide dead", maxLines = 1, softWrap = false) })
                Box {
                    TextButton(onClick = { moreMenu = true }) { Text("More ▾", maxLines = 1, softWrap = false) }
                    DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Dead channels (${deadChannels.size})") },
                            onClick = { deadChannelsOpen = true; moreMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text("Reset dead") },
                            onClick = {
                                dead = emptySet()
                                prefs.edit().putStringSet("dead", dead).apply()
                                testingDeadUrl = null
                                testedDeadUrl = null
                                moreMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Restore removed") },
                            onClick = {
                                removed = emptySet()
                                prefs.edit().putStringSet("removed_channels", removed).apply()
                                moreMenu = false
                            }
                        )
                    }
                }
            }
            Text("${visible.size} channels", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.weight(1f)) {
                items(visible) { c ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { play(c) }
                            .background(if (c == current) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(model = c.logo.ifBlank { null }, contentDescription = null, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(c.group, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            favs = if (c.id in favs) favs - c.id else favs + c.id
                            prefs.edit().putStringSet("favs2", favs).apply()
                        }) { Text(if (c.id in favs) "★" else "☆") }
                        TextButton(onClick = { removeTarget = c }) { Text("Remove") }
                    }
                }
            }
        }
    }
    if (guideOpen) {
        val selected = current
        val now = System.currentTimeMillis()
        val channelSchedule = selected?.let { channel -> guidePrograms.filter { it.channelId == channel.id }.sortedBy { it.startMillis } }.orEmpty()
        val nowProgram = channelSchedule.firstOrNull { it.startMillis <= now && it.endMillis > now }
        val nextProgram = channelSchedule.firstOrNull { it.startMillis > now }
        AlertDialog(
            onDismissRequest = { guideOpen = false },
            title = { Text("TV Guide — ${selected?.name ?: "Channel"}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        selected == null -> Text("Choose a channel to view its guide.")
                        epgUrls.isEmpty() -> Text("This playlist does not include an XMLTV guide address. Channels will continue playing normally.")
                        channelSchedule.isEmpty() && guideLoading -> Text("Loading programme information…")
                        channelSchedule.isEmpty() -> Text("No programme listings were found for this channel. The station may not provide guide data or its tvg-id may not match.")
                        else -> {
                            Text("NOW", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(nowProgram?.let { "${formatGuideTime(it.startMillis)}–${formatGuideTime(it.endMillis)}  ${it.title}" } ?: "No current programme listing")
                            nowProgram?.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            Text("NEXT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(nextProgram?.let { "${formatGuideTime(it.startMillis)}  ${it.title}" } ?: "No upcoming programme listing")
                            HorizontalDivider()
                            Text("Full schedule", style = MaterialTheme.typography.titleSmall)
                            LazyColumn(Modifier.heightIn(max = 260.dp)) {
                                items(channelSchedule) { program ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        Text("${formatGuideTime(program.startMillis)}–${formatGuideTime(program.endMillis)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                        Text(program.title, style = MaterialTheme.typography.bodyMedium)
                                        if (program.description.isNotBlank()) Text(program.description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    if (guideLoading && channelSchedule.isNotEmpty()) Text("Updating guide…", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = { TextButton(onClick = { guideOpen = false }) { Text("Close") } }
        )
    }
    if (videoQualityPickerOpen) AlertDialog(
        onDismissRequest = { videoQualityPickerOpen = false },
        title = { Text("Video quality") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Applies to all channels. A channel must provide multiple adaptive video qualities for this setting to change its resolution. Auto lets the stream choose.",
                    style = MaterialTheme.typography.bodySmall
                )
                listOf("AUTO" to "Auto", "1080P" to "1080p", "720P" to "720p", "480P" to "480p", "360P" to "360p").forEach { (value, label) ->
                    TextButton(
                        onClick = {
                            preferredVideoQuality = value
                            prefs.edit().putString("preferred_video_quality", value).apply()
                            applyVideoQuality(value)
                            status = if (value == "AUTO") "Video quality set to Auto." else "Video quality preference set to $label where the stream supports it."
                            videoQualityPickerOpen = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (preferredVideoQuality == value) "✓  $label" else label, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { videoQualityPickerOpen = false }) { Text("Close") } }
    )
    if (diagnosticsOpen) AlertDialog(
        onDismissRequest = { diagnosticsOpen = false },
        title = { Text("Playback information") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Channel: ${current?.name ?: "None"}")
                Text("Player: ${if (useMedia3) "Media3 / HLS" else "VLC / Direct"}")
                Text("Video: $videoResolution")
                Text("Estimated network bitrate: ${if (estimatedBitrate > 0) "${estimatedBitrate / 1000} kbps" else "Measuring..."}")
                Text("Playback: ${when (if (useMedia3) media3Player.playbackState else -1) { Media3Player.STATE_BUFFERING -> "Buffering"; Media3Player.STATE_READY -> "Ready"; Media3Player.STATE_ENDED -> "Ended"; else -> if (player.isPlaying) "Playing" else "Waiting" }}")
                Text("Connection: ${if (networkAvailable) "Online" else "Offline / reconnecting"}")
                Text("HLS quality selection is limited to variants provided by the station. The global preference caps Media3 HLS playback; VLC or fixed-quality streams may not expose selectable resolutions.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { diagnosticsOpen = false }) { Text("Close") } }
    )
    if (vlcTrackDialog.isNotBlank()) {
        val audioMode = vlcTrackDialog == "audio"
        val tracks = if (audioMode) player.audioTracks?.toList().orEmpty() else player.spuTracks?.toList().orEmpty()
        AlertDialog(
            onDismissRequest = { vlcTrackDialog = "" },
            title = { Text(if (audioMode) "Audio track" else "Subtitles") },
            text = {
                Column {
                    if (!audioMode) TextButton(onClick = { player.setSpuTrack(-1); vlcTrackDialog = "" }) { Text("Off") }
                    if (tracks.isEmpty()) Text(if (audioMode) "No alternate audio tracks are provided by this stream." else "No subtitles are provided by this stream.")
                    tracks.forEach { track ->
                        TextButton(onClick = {
                            if (audioMode) player.setAudioTrack(track.id) else player.setSpuTrack(track.id)
                            vlcTrackDialog = ""
                        }, modifier = Modifier.fillMaxWidth()) { Text(track.name, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vlcTrackDialog = "" }) { Text("Close") } }
        )
    }
    if (countryPickerOpen) AlertDialog(
        onDismissRequest = { countryPickerOpen = false; countrySearch = "" },
        title = { Text("Preferred country") },
        text = {
            Column {
                Text("Channels from this country will appear first. Other countries and unknown-country channels remain available.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(countrySearch, { countrySearch = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Search countries") })
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(shownCountryOptions, key = { it.first }) { (code, name) ->
                        TextButton(onClick = {
                            preferredCountry = code
                            prefs.edit().putString("preferred_country", code).apply()
                            countryPickerOpen = false
                            countrySearch = ""
                            status = "$name channels will be sorted first."
                        }, modifier = Modifier.fillMaxWidth()) { Text("${countryFlag(code)}  $name", modifier = Modifier.fillMaxWidth()) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { countryPickerOpen = false; countrySearch = "" }) { Text("Close") } },
        dismissButton = { TextButton(onClick = { preferredCountry = ""; prefs.edit().remove("preferred_country").apply(); countryPickerOpen = false; countrySearch = "" }) { Text("Clear preference") } }
    )
    if (languagePickerOpen) AlertDialog(
        onDismissRequest = { languagePickerOpen = false; languageSearch = "" },
        title = { Text("Preferred language") },
        text = {
            Column {
                Text("Channels in this language will appear first. Other languages and channels with unknown language remain available.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(languageSearch, { languageSearch = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Search languages") })
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(shownLanguageOptions, key = { it.first }) { (code, name) ->
                        TextButton(onClick = {
                            preferredLanguage = code
                            prefs.edit().putString("preferred_language", code).apply()
                            languagePickerOpen = false
                            languageSearch = ""
                            status = "$name channels will be prioritized."
                        }, modifier = Modifier.fillMaxWidth()) { Text(name, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { languagePickerOpen = false; languageSearch = "" }) { Text("Close") } },
        dismissButton = { TextButton(onClick = { preferredLanguage = ""; prefs.edit().remove("preferred_language").apply(); languagePickerOpen = false; languageSearch = "" }) { Text("Clear preference") } }
    )
    if (updaterOpen) UpdaterDialog(onDismiss = { updaterOpen = false })
    if (catalogOpen) PlaylistCatalogDialog(
        onChoose = { _, selectedUrl -> catalogOpen = false; load(selectedUrl) },
        onDismiss = { catalogOpen = false }
    )
    if (removeTarget != null) {
        val target = removeTarget!!
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Remove channel?") },
            text = { Text("Remove ${target.name} from this playlist view? It will stay removed when this playlist is loaded again. You can restore removed channels with the Restore removed button.") },
            confirmButton = {
                TextButton(onClick = {
                    removed = removed + target.url
                    prefs.edit().putStringSet("removed_channels", removed).apply()
                    status = "${target.name} removed from the channel list."
                    removeTarget = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removeTarget = null }) { Text("Cancel") } }
        )
    }
    if (deadChannelsOpen) {
        AlertDialog(
            onDismissRequest = { deadChannelsOpen = false },
            title = { Text("Dead channels") },
            text = {
                if (deadChannels.isEmpty()) {
                    Text("There are no dead channels from this playlist.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(deadChannels) { channel ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (testedDeadUrl == channel.url) "Test successful — ready to restore" else "Marked dead",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (testedDeadUrl == channel.url) {
                                    TextButton(onClick = { restoreDeadChannel(channel) }) { Text("Restore") }
                                } else {
                                    TextButton(onClick = { testDeadChannel(channel) }) { Text("Test") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { deadChannelsOpen = false }) { Text("Close") } }
        )
    }
    if (customDialogOpen) CustomPlaylistDialog(
        saved = customPlaylists,
        onSave = { name, savedUrl ->
            if (customPlaylists.any { it.url.equals(savedUrl, true) }) {
                status = "That playlist URL is already saved. Your existing playlist was left unchanged."
            } else {
                val sameNameCount = customPlaylists.count { it.name.equals(name, true) }
                val safeName = if (sameNameCount == 0) name else "$name (${sameNameCount + 1})"
                customPlaylists = customPlaylists + SavedPlaylist(safeName, savedUrl)
                prefs.edit().putString("custom_playlists", encodeSavedPlaylists(customPlaylists)).apply()
                status = "$safeName saved."
            }
        },
        onRemove = { item ->
            customPlaylists = customPlaylists - item
            prefs.edit().putString("custom_playlists", encodeSavedPlaylists(customPlaylists)).apply()
        },
        onRename = { item, newName ->
            val sameNameCount = customPlaylists.count { it.url != item.url && it.name.equals(newName, true) }
            val safeName = if (sameNameCount == 0) newName else "$newName (${sameNameCount + 1})"
            customPlaylists = customPlaylists.map { if (it.url == item.url) it.copy(name = safeName) else it }
            prefs.edit().putString("custom_playlists", encodeSavedPlaylists(customPlaylists)).apply()
            status = "Playlist renamed to $safeName."
        },
        onDismiss = { customDialogOpen = false }
    )
}

// ---- Playlist parser ----
data class Channel(val name: String, val url: String, val logo: String, val group: String, val id: String, val country: String = "", val language: String = "")

private fun countryName(code: String): String = Locale("", code).displayCountry.ifBlank { code }

private fun languageName(code: String): String = Locale(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code }

private fun countryFlag(code: String): String {
    if (code.length != 2) return "🌐"
    return buildString { code.uppercase().forEach { ch -> append(String(Character.toChars(0x1F1E6 + ch.code - 'A'.code))) } }
}

private fun normalizeLanguage(raw: String): String {
    return raw.split(',', ';').mapNotNull { part ->
        val value = part.trim().replace('_', '-')
        if (value.isBlank()) null else {
            val primary = value.substringBefore('-').lowercase()
            Locale.getISOLanguages().firstOrNull { it.equals(primary, ignoreCase = true) }
        }
    }.distinct().joinToString(";")
}

private fun normalizeCountry(raw: String): String {
    return raw.split(',', ';').mapNotNull { part ->
        val value = part.trim()
        when {
            value.isBlank() -> null
            value.length == 2 && value.all { it.isLetter() } -> value.uppercase()
            else -> Locale.getISOCountries().firstOrNull { Locale("", it).displayCountry.equals(value, ignoreCase = true) }
        }
    }.distinct().joinToString(";")
}

object M3u {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(text: String): List<Channel> {
        val out = ArrayList<Channel>()
        var name = ""
        var logo = ""
        var group = ""
        var id = ""
        var country = ""
        var language = ""
        var have = false
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("#EXTINF")) {
                val a = attr.findAll(l).associate { it.groupValues[1] to it.groupValues[2] }
                logo = a["tvg-logo"] ?: ""
                group = (a["group-title"] ?: "").split(';').first().ifBlank { "Other" }
                name = l.substringAfterLast(',').trim()
                id = (a["tvg-id"] ?: "").ifBlank { name }
                country = normalizeCountry(a["tvg-country"] ?: a["country"] ?: "")
                language = normalizeLanguage(a["tvg-language"] ?: a["language"] ?: "")
                have = true
            } else if (have && l.isNotEmpty() && !l.startsWith("#")) {
                out.add(Channel(name, l, logo, group, id, country, language))
                have = false
            }
        }
        return out
    }
}

// ---- Playlist presets (from the iptv-org PLAYLISTS page) ----
private const val BASE = "https://iptv-org.github.io/iptv/"
private val categoryNames = listOf(
    "Animation", "Auto", "Business", "Classic", "Comedy", "Cooking", "Culture", "Documentary",
    "Education", "Entertainment", "Family", "General", "Kids", "Legislative", "Lifestyle", "Movies",
    "Music", "News", "Outdoor", "Public", "Relax", "Religious", "Science", "Series", "Shop",
    "Sports", "Travel", "Weather"
)
val presets: List<Pair<String, String>> =
    listOf(
        "English" to BASE + "languages/eng.m3u",
        "Spanish" to BASE + "languages/spa.m3u",
        "United States" to BASE + "countries/us.m3u",
        "Canada" to BASE + "countries/ca.m3u",
        "Mexico" to BASE + "countries/mx.m3u",
        "Australia" to BASE + "countries/au.m3u",
        "All channels, by category" to BASE + "index.category.m3u",
        "All channels, by country" to BASE + "index.country.m3u",
        "All channels, by language" to BASE + "index.language.m3u",
        // Additional public playlist sources. These are optional presets; loading
        // one does not replace or merge any of the user's saved playlist entries.
        "Free-TV (global)" to "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
        "Dearbulut (working streams)" to "https://dearbulut.github.io/iptv/playlists/online.m3u",
        "Nexonic (verified streams)" to "https://nexonic-technologies.github.io/nexonic-iptv/playlists/verified.m3u",
        "Legal Free IPTV (live TV)" to "https://biskyt.github.io/legalFreeIPTVplaylist/live.m3u"
    ) + categoryNames.map { "Category: $it" to BASE + "categories/" + it.lowercase() + ".m3u" }

private fun hasValidatedInternet(context: Context): Boolean {
    val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = connectivity.activeNetwork ?: return false
    val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
