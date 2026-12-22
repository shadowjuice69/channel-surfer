package com.shadow.channelsurfer

import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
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
    onRename: (SavedPlaylist, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<SavedPlaylist?>(null) }
    var renameTarget by remember { mutableStateOf<SavedPlaylist?>(null) }
    var renameValue by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("My playlists") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Save and manage your M3U playlists. Saved links stay on this device.")
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Playlist name") }
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; error = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("M3U URL") }
                )
                if (error.isNotBlank()) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Saved playlists", style = MaterialTheme.typography.titleSmall)
                    Text("${saved.size} saved", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (saved.isEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Text("No custom playlists saved yet.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 230.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(saved, key = { it.url }) { item ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 12.dp, top = 9.dp, bottom = 9.dp, end = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            item.url,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(onClick = { renameTarget = item; renameValue = item.name }) { Text("Rename") }
                                    TextButton(onClick = { deleteTarget = item }) { Text("Delete") }
                                }
                            }
                        }
                    }
                }

                Text(
                    "Deleting removes only the saved playlist entry from this device. It does not delete the online playlist.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename playlist") },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Playlist name") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    val cleanName = renameValue.trim()
                    if (cleanName.isNotBlank()) {
                        onRename(target, cleanName)
                        renameTarget = null
                    }
                }, enabled = renameValue.trim().isNotBlank()) { Text("Save name") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete \"${target.name}\"?") },
            text = {
                Text("This removes the saved playlist shortcut from Channel Surfer on this device. It will not delete the playlist online or change your other saved playlists.")
            },
            confirmButton = {
                Button(onClick = {
                    onRemove(target)
                    deleteTarget = null
                }) { Text("Delete playlist") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Keep playlist") }
            }
        )
    }
}
