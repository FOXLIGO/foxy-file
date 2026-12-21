package com.foxligo.rustyfile

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LanShareEngine.startDiscovery()
        setContent {
            MaterialTheme {
                RustyFileApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RustyFileApp() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }

    // Connected remote session state
    var activePeer by remember { mutableStateOf<DiscoveredPeer?>(null) }
    var activeToken by remember { mutableStateOf<String?>(null) }
    var remotePath by remember { mutableStateOf("") }
    var remoteEntries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }

    DisposableEffect(Unit) {
        LanShareEngine.onStateChanged = { tick++ }
        onDispose { LanShareEngine.onStateChanged = null }
    }

    val needsAllFilesPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("RustyFile (Offline LAN)") },
                actions = {
                    if (needsAllFilesPerm) {
                        TextButton(onClick = {
                            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                            ctx.startActivity(i)
                        }) { Text("Grant Storage") }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Folder, null) },
                    label = { Text("Files") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Wifi, null) },
                    label = { Text("WiFi Share") }
                )
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> LocalFilesScreen(
                    connectedPeer = activePeer,
                    connectedToken = activeToken,
                    remotePath = remotePath
                )
                1 -> WifiShareScreen(
                    tick = tick,
                    activePeer = activePeer,
                    activeToken = activeToken,
                    remotePath = remotePath,
                    remoteEntries = remoteEntries,
                    onConnected = { peer, tok ->
                        activePeer = peer
                        activeToken = tok
                        remotePath = ""
                        thread {
                            val list = LanShareEngine.listRemote(peer.ip, peer.port, tok, "")
                            remoteEntries = list
                        }
                    },
                    onNavigateRemote = { newPath ->
                        val p = activePeer ?: return@WifiShareScreen
                        val t = activeToken ?: return@WifiShareScreen
                        remotePath = newPath
                        thread {
                            remoteEntries = LanShareEngine.listRemote(p.ip, p.port, t, newPath)
                        }
                    },
                    onDisconnect = {
                        activePeer = null
                        activeToken = null
                        remoteEntries = emptyList()
                    }
                )
            }
        }
    }
}

@Composable
fun LocalFilesScreen(
    connectedPeer: DiscoveredPeer?,
    connectedToken: String?,
    remotePath: String
) {
    val ctx = LocalContext.current
    val root = Environment.getExternalStorageDirectory()
    var currentDir by remember { mutableStateOf(root) }
    var refresh by remember { mutableIntStateOf(0) }
    val files = remember(currentDir, refresh) {
        currentDir.listFiles()?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() }) ?: emptyList()
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (currentDir != root) {
                IconButton(onClick = { currentDir = currentDir.parentFile ?: root }) {
                    Icon(Icons.Default.ArrowBack, "Up")
                }
            }
            Text(currentDir.absolutePath, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            IconButton(onClick = { refresh++ }) { Icon(Icons.Default.Refresh, "Refresh") }
        }
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            items(files) { file ->
                ListItem(
                    headlineContent = { Text(file.name) },
                    supportingContent = { Text(if (file.isDirectory) "Folder" else "${file.length() / 1024} KB") },
                    leadingContent = {
                        Icon(if (file.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile, null)
                    },
                    trailingContent = {
                        if (!file.isDirectory && connectedPeer != null && connectedToken != null) {
                            TextButton(onClick = {
                                thread {
                                    try {
                                        LanShareEngine.uploadFileToRemote(connectedPeer.ip, connectedPeer.port, connectedToken, remotePath, file)
                                        (ctx as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(ctx, "Sent ${file.name} to ${connectedPeer.name}", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (e: Exception) {
                                        (ctx as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(ctx, "Upload error: ${e.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }) { Text("Send") }
                        }
                    },
                    modifier = Modifier.clickable {
                        if (file.isDirectory) currentDir = file
                    }
                )
            }
        }
    }
}

@Composable
fun WifiShareScreen(
    tick: Int,
    activePeer: DiscoveredPeer?,
    activeToken: String?,
    remotePath: String,
    remoteEntries: List<RemoteEntry>,
    onConnected: (DiscoveredPeer, String) -> Unit,
    onNavigateRemote: (String) -> Unit,
    onDisconnect: () -> Unit
) {
    val ctx = LocalContext.current
    val sharing = remember(tick) { LanShareEngine.isSharing }
    val peers = remember(tick) { LanShareEngine.peers.values.toList() }
    val pending = remember(tick) { LanShareEngine.pending.values.toList() }
    var pinPromptPeer by remember { mutableStateOf<DiscoveredPeer?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Share My Phone on WiFi", fontWeight = FontWeight.Bold)
                        Text(
                            if (sharing) "IP: ${LanShareEngine.getLocalLanIp()}:${LanShareEngine.serverPort}  •  PIN: ${LanShareEngine.currentPin}"
                            else "1-click local WiFi share (PIN + Approval)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(checked = sharing, onCheckedChange = { on ->
                        if (on) LanShareEngine.startSharing(Environment.getExternalStorageDirectory())
                        else LanShareEngine.stopSharing()
                    })
                }
            }
        }

        pending.forEach { req ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${req.deviceName} wants to connect", fontWeight = FontWeight.SemiBold)
                        Text("IP: ${req.ip}", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { LanShareEngine.rejectDevice(req.deviceId) }) { Text("Reject") }
                    Button(onClick = { LanShareEngine.approveDevice(req.deviceId) }) { Text("Approve") }
                }
            }
        }

        statusMsg?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }

        if (activePeer != null && activeToken != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (remotePath.isNotEmpty()) {
                    IconButton(onClick = {
                        val up = remotePath.substringBeforeLast('/', "")
                        onNavigateRemote(up)
                    }) { Icon(Icons.Default.ArrowBack, "Up") }
                }
                Text("Browsing ${activePeer.name}: /$remotePath", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDisconnect) { Text("Disconnect") }
            }
            LazyColumn(Modifier.weight(1f)) {
                items(remoteEntries) { item ->
                    ListItem(
                        headlineContent = { Text(item.name) },
                        supportingContent = { Text(if (item.isDir) "Folder" else "${item.size / 1024} KB") },
                        leadingContent = { Icon(if (item.isDir) Icons.Default.Folder else Icons.Default.InsertDriveFile, null) },
                        trailingContent = {
                            if (!item.isDir) {
                                TextButton(onClick = {
                                    val rel = if (remotePath.isEmpty()) item.name else "$remotePath/${item.name}"
                                    val dlDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "RustyFile").apply { mkdirs() }
                                    val dest = File(dlDir, item.name)
                                    thread {
                                        try {
                                            LanShareEngine.downloadRemoteFile(activePeer.ip, activePeer.port, activeToken, rel, dest)
                                            (ctx as? ComponentActivity)?.runOnUiThread {
                                                Toast.makeText(ctx, "Saved to Downloads/RustyFile/${item.name}", Toast.LENGTH_SHORT).show()
                                            }
                                        } catch (e: Exception) {
                                            (ctx as? ComponentActivity)?.runOnUiThread {
                                                Toast.makeText(ctx, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }) { Text("Download") }
                            }
                        },
                        modifier = Modifier.clickable {
                            if (item.isDir) {
                                val next = if (remotePath.isEmpty()) item.name else "$remotePath/${item.name}"
                                onNavigateRemote(next)
                            }
                        }
                    )
                }
            }
        } else {
            Text("Nearby WiFi Devices (${peers.size})", fontWeight = FontWeight.Bold)
            LazyColumn(Modifier.weight(1f)) {
                items(peers) { peer ->
                    ListItem(
                        headlineContent = { Text(peer.name) },
                        supportingContent = { Text("${peer.os} • ${peer.ip}:${peer.port}") },
                        leadingContent = { Icon(if (peer.os == "windows") Icons.Default.Computer else Icons.Default.Smartphone, null) },
                        trailingContent = {
                            Button(onClick = {
                                pinInput = ""
                                pinPromptPeer = peer
                            }) { Text("Connect") }
                        }
                    )
                }
            }
        }
    }

    pinPromptPeer?.let { target ->
        AlertDialog(
            onDismissRequest = { pinPromptPeer = null },
            title = { Text("Enter 6-Digit PIN for ${target.name}") },
            text = {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 6) pinInput = it },
                    label = { Text("PIN") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    val entered = pinInput
                    pinPromptPeer = null
                    statusMsg = "Waiting for approval on ${target.name}..."
                    thread {
                        val res = LanShareEngine.pairWithPeer(target.ip, target.port, entered)
                        if (res.isFailure) {
                            (ctx as? ComponentActivity)?.runOnUiThread {
                                statusMsg = res.exceptionOrNull()?.message ?: "Pairing failed"
                            }
                            return@thread
                        }
                        repeat(30) {
                            Thread.sleep(1000)
                            val (st, tok) = LanShareEngine.pollApproval(target.ip, target.port)
                            if (st == "approved" && tok != null) {
                                (ctx as? ComponentActivity)?.runOnUiThread {
                                    statusMsg = null
                                    onConnected(target, tok)
                                }
                                return@thread
                            } else if (st == "rejected") {
                                (ctx as? ComponentActivity)?.runOnUiThread {
                                    statusMsg = "Connection rejected by ${target.name}"
                                }
                                return@thread
                            }
                        }
                        (ctx as? ComponentActivity)?.runOnUiThread { statusMsg = "Approval timed out" }
                    }
                }) { Text("Connect") }
            },
            dismissButton = {
                TextButton(onClick = { pinPromptPeer = null }) { Text("Cancel") }
            }
        )
    }
}
