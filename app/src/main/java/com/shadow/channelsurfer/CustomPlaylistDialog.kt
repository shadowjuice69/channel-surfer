package com.shadow.channelsurfer

import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class SavedPlaylist(val name: String, val url: String)

fun decodeSavedPlaylists(raw: String): List<SavedPlaylist> = runCatching {
    val array = JSONArray(raw)
    (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        val name = item.optString("name").trim()
        val url = item.optString("url").trim()
        if (name.isNotBlank() && url.startsWith("http")) SavedPlaylist(name, url) else null
    }
}.getOrDefault(emptyList())

fun encodeSavedPlaylists(items: List<SavedPlaylist>): String {
    val array = JSONArray()
    items.forEach { array.put(JSONObject().put("name", it.name).put("url", it.url)) }
    return array.toString()
}

@Composable
fun CustomPlaylistDialog(
    saved: List<SavedPlaylist>,
    onSave: (String, String) -> Unit,
    onRemove: (SavedPlaylist) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("My playlists") },
        text = {
            Column {
                Text("Save any M3U playlist link here. Your saved links stay on this device.")
                OutlinedTextField(name, { name = it; error = "" }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("Playlist name") })
                OutlinedTextField(url, { url = it; error = "" }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("M3U URL") })
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(8.dp))
                Text("Saved playlists", style = MaterialTheme.typography.titleSmall)
                LazyColumn(Modifier.heightIn(max = 180.dp)) {
                    items(saved, key = { it.url }) { item ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name)
                                Text(item.url, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            TextButton(onClick = { onRemove(item) }) { Text("Remove") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val cleanName = name.trim()
                val cleanUrl = url.trim()
                if (cleanName.isBlank()) error = "Enter a playlist name."
                else if (!cleanUrl.startsWith("https://") && !cleanUrl.startsWith("http://")) error = "Enter a valid http or https M3U link."
                else onSave(cleanName, cleanUrl)
            }) { Text("Save playlist") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
