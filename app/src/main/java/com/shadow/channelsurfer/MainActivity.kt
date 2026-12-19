package com.shadow.channelsurfer

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import java.net.HttpURLConnection
import java.net.URL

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

@OptIn(ExperimentalMaterial3Api::class)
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
    var favs by remember { mutableStateOf(prefs.getStringSet("favs", emptySet())!!.toSet()) }
    var dead by remember { mutableStateOf(prefs.getStringSet("dead", emptySet())!!.toSet()) }
    var current by remember { mutableStateOf<Channel?>(null) }
    var status by remember { mutableStateOf("Load a playlist, then tap a channel.") }
    var volume by remember { mutableStateOf(prefs.getFloat("vol", 1f)) }
    var autoSkip by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }

    val libVLC = remember { LibVLC(ctx, arrayListOf("--network-caching=1500", "--http-reconnect")) }
    val player = remember { MediaPlayer(libVLC) }

    val visible = remember(channels, group, favOnly, query, hideDead, dead, favs, current) {
        channels.filter { c ->
            (group.isEmpty() || c.group == group) &&
                (!favOnly || c.url in favs) &&
                (query.isBlank() || c.name.contains(query, ignoreCase = true)) &&
                !(hideDead && c.url in dead && c != current)
        }
    }
    val groups = remember(channels) { channels.map { it.group }.distinct().sorted() }

    fun play(c: Channel) {
        current = c
        status = "Connecting..."
        val m = Media(libVLC, Uri.parse(c.url))
        player.media = m
        m.release()
        player.play()
        player.volume = (volume * 100).toInt()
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
            dead = dead + c.url
            prefs.edit().putStringSet("dead", dead).apply()
            status = "${c.name} did not play." + if (autoSkip) " Trying the next one..." else ""
            if (autoSkip) scope.launch { delay(1000); step(1) }
        }
    })

    fun load() {
        scope.launch {
            status = "Loading playlist..."
            try {
                val text = withContext(Dispatchers.IO) {
                    val conn = URL(url.trim()).openConnection() as HttpURLConnection
                    conn.connectTimeout = 15000
                    conn.readTimeout = 30000
                    conn.inputStream.bufferedReader().use { it.readText() }
                }
                channels = M3u.parse(text)
                prefs.edit().putString("url", url.trim()).apply()
                status = "${channels.size} channels loaded."
            } catch (e: Exception) {
                status = "Could not load playlist: ${e.message}"
            }
        }
    }

    DisposableEffect(player) {
        player.setEventListener { e ->
            when (e.type) {
                MediaPlayer.Event.Playing -> status = "Playing ${current?.name ?: ""}"
                MediaPlayer.Event.EncounteredError -> onFail.value()
                MediaPlayer.Event.EndReached -> status = "Stream ended: ${current?.name ?: ""}"
            }
        }
        onDispose {
            player.setEventListener(null)
            player.stop()
            player.detachViews()
            player.release()
            libVLC.release()
        }
    }
    LaunchedEffect(Unit) { load() }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1.6f).fillMaxHeight()) {
            AndroidView(
                factory = { c -> VLCVideoLayout(c).also { player.attachViews(it, null, false, false) } },
                modifier = Modifier.fillMaxWidth().weight(1f).background(Color.Black)
            )
            Text(
                current?.name ?: "Pick a channel",
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { step(-1) }) { Text("Prev") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { step(1) }) { Text("Next") }
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = autoSkip, onClick = { autoSkip = !autoSkip }, label = { Text("Auto-skip") })
                Spacer(Modifier.width(12.dp))
                Slider(
                    value = volume,
                    onValueChange = { volume = it; player.volume = (it * 100).toInt() },
                    onValueChangeFinished = { prefs.edit().putFloat("vol", volume).apply() },
                    modifier = Modifier.weight(1f)
                )
            }
            Text(status, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
        }

        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(url, { url = it }, Modifier.weight(1f), singleLine = true, label = { Text("Playlist URL") })
                Spacer(Modifier.width(8.dp))
                Button(onClick = { load() }) { Text("Load") }
            }
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, label = { Text("Search") })
                Spacer(Modifier.width(8.dp))
                Box {
                    OutlinedButton(onClick = { menu = true }) { Text(if (group.isEmpty()) "All groups" else group, maxLines = 1) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("All groups") }, onClick = { group = ""; menu = false })
                        groups.forEach { g -> DropdownMenuItem(text = { Text(g) }, onClick = { group = g; menu = false }) }
                    }
                }
            }
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = favOnly, onClick = { favOnly = !favOnly }, label = { Text("Favorites") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = hideDead, onClick = { hideDead = !hideDead; prefs.edit().putBoolean("hide", hideDead).apply() }, label = { Text("Hide dead") })
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { dead = emptySet(); prefs.edit().putStringSet("dead", dead).apply() }) { Text("Reset dead") }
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
                            favs = if (c.url in favs) favs - c.url else favs + c.url
                            prefs.edit().putStringSet("favs", favs).apply()
                        }) { Text(if (c.url in favs) "★" else "☆") }
                    }
                }
            }
        }
    }
}

data class Channel(val name: String, val url: String, val logo: String, val group: String)

object M3u {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(text: String): List<Channel> {
        val out = ArrayList<Channel>()
        var name = ""
        var logo = ""
        var group = ""
        var have = false
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("#EXTINF")) {
                val a = attr.findAll(l).associate { it.groupValues[1] to it.groupValues[2] }
                logo = a["tvg-logo"] ?: ""
                group = (a["group-title"] ?: "").split(';').first().ifBlank { "Other" }
                name = l.substringAfterLast(',').trim()
                have = true
            } else if (have && l.isNotEmpty() && !l.startsWith("#")) {
                out.add(Channel(name, l, logo, group))
                have = false
            }
        }
        return out
    }
}
