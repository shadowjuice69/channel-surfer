package com.shadow.channelsurfer

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun UpdaterDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updater = remember { GitHubUpdater(context, BuildConfig.GITHUB_APP_CLIENT_ID) }
    var message by remember { mutableStateOf("Sign in once to check private app updates.") }
    var busy by remember { mutableStateOf(false) }
    var device by remember { mutableStateOf<GitHubUpdater.DeviceCode?>(null) }
    var asset by remember { mutableStateOf<GitHubUpdater.ReleaseAsset?>(null) }
    var signedIn by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        signedIn = withContext(Dispatchers.IO) { updater.hasSavedSignIn() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Channel Surfer updates") },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(message)
                device?.let {
                    Text("\nGitHub code: " + it.userCode)
                    Text("Open " + it.verificationUri + " and enter this code.")
                    Text("Keep this screen open while GitHub confirms sign-in.")
                }
                asset?.let {
                    Text("\nAvailable: " + it.name)
                    Text("Installed version: " + BuildConfig.VERSION_NAME)
                }
            }
        },
        confirmButton = {
            androidx.compose.foundation.layout.Row {
                if (!signedIn && device == null) {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        message = "Starting secure GitHub sign-in..."
                        scope.launch {
                            try {
                                val code = withContext(Dispatchers.IO) { updater.beginDeviceAuthorization() }
                                device = code
                                message = "Waiting for you to approve Channel Surfer in GitHub."
                                val browser = Intent(Intent.ACTION_VIEW, Uri.parse(code.verificationUri))
                                context.startActivity(browser)
                                withContext(Dispatchers.IO) { updater.finishDeviceAuthorization(code) }
                                signedIn = true
                                device = null
                                message = "GitHub is connected. You can now check for updates."
                            } catch (e: Exception) {
                                message = e.message ?: "GitHub sign-in failed."
                                device = null
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text("Sign in with GitHub") }
                } else if (signedIn && asset == null) {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        message = "Checking your private GitHub release..."
                        scope.launch {
                            try {
                                val latest = withContext(Dispatchers.IO) { updater.getLatestApk() }
                                asset = latest.second
                                message = if (latest.second.versionCode > BuildConfig.VERSION_CODE) {
                                    "A new version is available."
                                } else {
                                    "You're already using the latest version."
                                }
                            } catch (e: Exception) {
                                message = e.message ?: "Could not check for updates."
                                if (message.contains("Sign in", true) || message.contains("authorization expired", true)) signedIn = false
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text("Check for updates") }
                } else if (signedIn && asset != null) {
                    Button(enabled = !busy && asset!!.versionCode > BuildConfig.VERSION_CODE, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                message = withContext(Dispatchers.IO) { updater.downloadAndInstall(asset!!) }
                                if (message.startsWith("Allow installs")) asset = asset
                            } catch (e: Exception) {
                                message = e.message ?: "Update download failed."
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text("Download and install") }
                }
                TextButton(onClick = onDismiss, enabled = !busy) { Text("Close") }
            }
        },
        dismissButton = {
            if (signedIn && asset != null) {
                TextButton(onClick = { asset = null; message = "Ready to check again." }, enabled = !busy) { Text("Check again") }
            }
        }
    )
}
