package com.shadow.channelsurfer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class PlaylistEntry(val name: String, val url: String, val kind: String)

@Composable
fun PlaylistCatalogDialog(onChoose: (String, String) -> Unit, onDismiss: () -> Unit) {
    var entries by remember { mutableStateOf<List<PlaylistEntry>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var message by remember { mutableStateOf("Loading the latest playlist directory...") }

    LaunchedEffect(Unit) {
        try {
            entries = withContext(Dispatchers.IO) { fetchPlaylistCatalog() }
            message = if (entries.isEmpty()) "No playlist entries were found." else entries.size.toString() + " playlists available."
        } catch (e: Exception) {
            message = "Could not refresh the directory: " + (e.message ?: "network error")
        }
    }

    val shown = remember(entries, search, filter) {
        entries.filter {
            (filter == "All" || it.kind == filter) &&
                (search.isBlank() || it.name.contains(search, true) || it.url.contains(search, true))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Channel playlist directory") },
        text = {
            Column {
                Text(message, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = search, onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Find country, language or category") })
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(listOf("All", "Countries", "Regions", "Subdivisions", "Cities", "Languages", "Categories")) { kind ->
                        FilterChip(selected = filter == kind, onClick = { filter = kind }, label = { Text(kind) })
                    }
                }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(shown, key = { it.url }) { item ->
                        Column(Modifier.fillMaxWidth().clickable { onChoose(item.name, item.url) }.padding(vertical = 7.dp)) {
                            Text(item.name, style = MaterialTheme.typography.bodyLarge)
                            Text(item.kind, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

private fun fetchPlaylistCatalog(): List<PlaylistEntry> {
    val connection = (URL("https://raw.githubusercontent.com/iptv-org/iptv/master/PLAYLISTS.md").openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 30000
        setRequestProperty("User-Agent", "ChannelSurfer-Android")
    }
    val markdown = try {
        connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
    val pattern = Regex("""https://iptv-org\.github\.io/iptv/(countries|languages|categories|regions|subdivisions|cities)/([a-z0-9-]+)\.m3u""", RegexOption.IGNORE_CASE)
    val found = LinkedHashMap<String, PlaylistEntry>()
    markdown.lineSequence().forEach { line ->
        val match = pattern.find(line) ?: return@forEach
        val kind = when (match.groupValues[1].lowercase()) {
            "countries" -> "Countries"
            "regions" -> "Regions"
            "subdivisions" -> "Subdivisions"
            "cities" -> "Cities"
            "languages" -> "Languages"
            else -> "Categories"
        }
        val before = line.substring(0, match.range.first)
        val name = if (before.contains("|")) {
            before.split("|").map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        } else {
            before.removePrefix("-").trim()
        }.ifBlank { match.groupValues[2].replace('-', ' ').replaceFirstChar { it.uppercase() } }
        val url = match.value
        if (name.isNotBlank()) found[url] = PlaylistEntry(name, url, kind)
    }
    val masters = listOf(
        PlaylistEntry("All channels — global", "https://iptv-org.github.io/iptv/index.m3u", "All"),
        PlaylistEntry("All channels — grouped by country", "https://iptv-org.github.io/iptv/index.country.m3u", "All"),
        PlaylistEntry("All channels — grouped by language", "https://iptv-org.github.io/iptv/index.language.m3u", "All"),
        PlaylistEntry("All channels — grouped by category", "https://iptv-org.github.io/iptv/index.category.m3u", "All")
    )
    return masters + found.values.sortedWith(compareBy<PlaylistEntry> { it.kind }.thenBy { it.name })
}
