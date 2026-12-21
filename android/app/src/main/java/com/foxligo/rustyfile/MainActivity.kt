package com.foxligo.rustyfile

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.concurrent.thread

sealed class Screen {
    data object Home : Screen()
    data class DirBrowser(val title: String, val root: File, val current: File = root) : Screen()
    data class CategoryFolders(val title: String, val groups: List<FolderGroup>, val selected: FolderGroup? = null) : Screen()
    data object Apps : Screen()
    data object NewFiles : Screen()
    data object Analyzer : Screen()
    data object Remote : Screen()
    data object LanShare : Screen()
}

data class HomeTile(
    val title: String,
    val subtitle: String,
    val icon: TileIconKind,
    val onClick: () -> Unit
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LanShareEngine.init(this)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF212121),
                    surface = Color(0xFFF9F9FB),
                    background = Color(0xFFF9F9FB)
                )
            ) {
                FoxyFileApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoxyFileApp() {
    val ctx = LocalContext.current
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var homeStats by remember { mutableStateOf<HomeStats?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var lanTick by remember { mutableIntStateOf(0) }

    // Connected peer session for sending/downloading across screens
    var activePeer by remember { mutableStateOf<DiscoveredPeer?>(null) }
    var activeToken by remember { mutableStateOf<String?>(null) }
    var remotePath by remember { mutableStateOf("") }
    var remoteEntries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }

    DisposableEffect(Unit) {
        LanShareEngine.onStateChanged = { lanTick++ }
        onDispose { LanShareEngine.onStateChanged = null }
    }

    LaunchedEffect(refreshTick) {
        thread(isDaemon = true) {
            val loaded = StorageIndex.loadHomeStats(ctx)
            (ctx as? ComponentActivity)?.runOnUiThread { homeStats = loaded }
        }
    }

    BackHandler(enabled = screen != Screen.Home) {
        screen = when (val s = screen) {
            is Screen.DirBrowser -> {
                if (s.current.absolutePath != s.root.absolutePath) {
                    s.copy(current = s.current.parentFile ?: s.root)
                } else Screen.Home
            }
            is Screen.CategoryFolders -> {
                if (s.selected != null) s.copy(selected = null) else Screen.Home
            }
            else -> Screen.Home
        }
    }

    val needsAllFiles = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()
    val headerTitle = when (val s = screen) {
        Screen.Home -> "Foxy File"
        is Screen.DirBrowser -> s.current.name.ifEmpty { s.title }
        is Screen.CategoryFolders -> s.selected?.folderName ?: s.title
        Screen.Apps -> "Apps"
        Screen.NewFiles -> "New files (24h)"
        Screen.Analyzer -> "Storage Analyzer"
        Screen.Remote -> "Remote"
        Screen.LanShare -> "Access from other devices"
    }

    Scaffold(
        containerColor = Color(0xFFF9F9FB),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1F1F1F),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    if (screen == Screen.Home) {
                        IconButton(onClick = { refreshTick++ }) {
                            Icon(Icons.Default.Menu, contentDescription = "Menu")
                        }
                    } else {
                        IconButton(onClick = {
                            screen = when (val s = screen) {
                                is Screen.DirBrowser -> if (s.current.absolutePath != s.root.absolutePath) s.copy(current = s.current.parentFile ?: s.root) else Screen.Home
                                is Screen.CategoryFolders -> if (s.selected != null) s.copy(selected = null) else Screen.Home
                                else -> Screen.Home
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                title = { Text(headerTitle, fontSize = 18.sp, fontWeight = FontWeight.Medium) },
                actions = {
                    if (needsAllFiles) {
                        TextButton(onClick = {
                            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                            ctx.startActivity(i)
                        }) { Text("Allow Files", color = Color(0xFFFFC107)) }
                    }
                    IconButton(onClick = { refreshTick++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (val s = screen) {
                Screen.Home -> HomeGridScreen(
                    stats = homeStats,
                    onOpenDir = { title, dir -> screen = Screen.DirBrowser(title, dir) },
                    onOpenMedia = { title, uri ->
                        thread {
                            val groups = StorageIndex.queryFolderGroups(ctx, uri)
                            (ctx as? ComponentActivity)?.runOnUiThread {
                                screen = Screen.CategoryFolders(title, groups)
                            }
                        }
                    },
                    onOpenDocs = {
                        thread {
                            val groups = StorageIndex.queryDocumentGroups(ctx)
                            (ctx as? ComponentActivity)?.runOnUiThread {
                                screen = Screen.CategoryFolders("Documents", groups)
                            }
                        }
                    },
                    onOpenApps = { screen = Screen.Apps },
                    onOpenNewFiles = { screen = Screen.NewFiles },
                    onOpenAnalyzer = { screen = Screen.Analyzer },
                    onOpenRemote = { screen = Screen.Remote },
                    onOpenLanShare = { screen = Screen.LanShare }
                )
                is Screen.DirBrowser -> DirectoryBrowserScreen(
                    dir = s.current,
                    connectedPeer = activePeer,
                    connectedToken = activeToken,
                    remotePath = remotePath,
                    onOpenFolder = { next -> screen = s.copy(current = next) }
                )
                is Screen.CategoryFolders -> CategoryFoldersScreen(
                    state = s,
                    connectedPeer = activePeer,
                    connectedToken = activeToken,
                    remotePath = remotePath,
                    onSelectGroup = { grp -> screen = s.copy(selected = grp) }
                )
                Screen.Apps -> AppsScreen()
                Screen.NewFiles -> NewFiles24hScreen(activePeer, activeToken, remotePath)
                Screen.Analyzer -> AnalyzerScreen()
                Screen.Remote -> RemotePlaceholderScreen()
                Screen.LanShare -> LanShareScreen(
                    tick = lanTick,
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
                            (ctx as? ComponentActivity)?.runOnUiThread { remoteEntries = list }
                        }
                    },
                    onNavigateRemote = { newPath ->
                        val p = activePeer ?: return@LanShareScreen
                        val t = activeToken ?: return@LanShareScreen
                        remotePath = newPath
                        thread {
                            val list = LanShareEngine.listRemote(p.ip, p.port, t, newPath)
                            (ctx as? ComponentActivity)?.runOnUiThread { remoteEntries = list }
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
fun HomeGridScreen(
    stats: HomeStats?,
    onOpenDir: (String, File) -> Unit,
    onOpenMedia: (String, Uri) -> Unit,
    onOpenDocs: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenNewFiles: () -> Unit,
    onOpenAnalyzer: () -> Unit,
    onOpenRemote: () -> Unit,
    onOpenLanShare: () -> Unit
) {
    val mainDir = Environment.getExternalStorageDirectory()
    val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    val tiles = buildList {
        val vols = stats?.volumes ?: listOf(StorageVolumeInfo("Main storage", mainDir, StorageKind.INTERNAL, 0L, 1L))
        // 1. Main Storage + 2. Dynamic SD Card / USB Pendrive (only when mounted)
        for (vol in vols) {
            val icon = when (vol.kind) {
                StorageKind.INTERNAL -> TileIconKind.MAIN_STORAGE
                StorageKind.SD_CARD -> TileIconKind.SD_CARD
                StorageKind.USB_DRIVE -> TileIconKind.USB_DRIVE
            }
            val sub = "${StorageIndex.formatSize(vol.usedBytes)} / ${StorageIndex.formatSize(vol.totalBytes)}"
            add(HomeTile(vol.name, sub, icon) { onOpenDir(vol.name, vol.path) })
        }
        // 3. Downloads
        val dl = stats?.downloads
        add(
            HomeTile(
                "Downloads",
                if (dl != null) "${StorageIndex.formatSize(dl.totalBytes)} (${dl.count})" else "...",
                TileIconKind.DOWNLOADS
            ) { onOpenDir("Downloads", dlDir) }
        )
        // 4. Storage Analyzer
        val mainVol = vols.firstOrNull()
        val pct = if (mainVol != null && mainVol.totalBytes > 0) ((mainVol.usedBytes * 100) / mainVol.totalBytes).toInt() else 0
        add(HomeTile("Storage Analyzer", "$pct% used", TileIconKind.ANALYZER, onOpenAnalyzer))
        // 5. Images
        val img = stats?.images
        add(
            HomeTile(
                "Images",
                if (img != null) "${StorageIndex.formatSize(img.totalBytes)} (${img.count})" else "...",
                TileIconKind.IMAGES
            ) { onOpenMedia("Images", MediaStore.Images.Media.EXTERNAL_CONTENT_URI) }
        )
        // 6. Music
        val aud = stats?.audio
        add(
            HomeTile(
                "Music",
                if (aud != null) "${StorageIndex.formatSize(aud.totalBytes)} (${aud.count})" else "...",
                TileIconKind.MUSIC
            ) { onOpenMedia("Music", MediaStore.Audio.Media.EXTERNAL_CONTENT_URI) }
        )
        // 7. Videos
        val vid = stats?.videos
        add(
            HomeTile(
                "Videos",
                if (vid != null) "${StorageIndex.formatSize(vid.totalBytes)} (${vid.count})" else "...",
                TileIconKind.VIDEOS
            ) { onOpenMedia("Videos", MediaStore.Video.Media.EXTERNAL_CONTENT_URI) }
        )
        // 8. Documents
        val doc = stats?.documents
        add(
            HomeTile(
                "Documents",
                if (doc != null) "${StorageIndex.formatSize(doc.totalBytes)} (${doc.count})" else "...",
                TileIconKind.DOCUMENTS,
                onOpenDocs
            )
        )
        // 9. Apps
        add(
            HomeTile(
                "Apps",
                if (stats != null) "${StorageIndex.formatSize(stats.totalAppsBytes)} (${stats.userAppsCount})" else "...",
                TileIconKind.APPS,
                onOpenApps
            )
        )
        // 10. New files (24h)
        val nw = stats?.newFiles24h
        add(
            HomeTile(
                "New files",
                if (nw != null) "${StorageIndex.formatSize(nw.totalBytes)} (${nw.count})" else "...",
                TileIconKind.NEW_FILES,
                onOpenNewFiles
            )
        )
        // 11. Remote (Cloud removed)
        add(HomeTile("Remote", "LAN / FTP / SMB", TileIconKind.REMOTE, onOpenRemote))
        // 12. Access from other devices
        add(HomeTile("Access from other devices", "WiFi Share", TileIconKind.ACCESS_DEVICES, onOpenLanShare))
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(tiles) { tile ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { tile.onClick() }
                    .padding(vertical = 4.dp)
            ) {
                TileIconBox(tile.icon)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = tile.title,
                    fontSize = 12.sp,
                    color = Color(0xFF202124),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                if (tile.subtitle.isNotEmpty()) {
                    Text(
                        text = tile.subtitle,
                        fontSize = 10.sp,
                        color = Color(0xFF70757A),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun DirectoryBrowserScreen(
    dir: File,
    connectedPeer: DiscoveredPeer?,
    connectedToken: String?,
    remotePath: String,
    onOpenFolder: (File) -> Unit
) {
    val ctx = LocalContext.current
    val files = remember(dir) {
        dir.listFiles()?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() }) ?: emptyList()
    }
    Column(Modifier.fillMaxSize()) {
        Text(
            dir.absolutePath,
            fontSize = 11.sp,
            color = Color(0xFF5F6368),
            modifier = Modifier.fillMaxWidth().background(Color(0xFFECEEF2)).padding(horizontal = 12.dp, vertical = 6.dp)
        )
        LazyColumn(Modifier.fillMaxSize()) {
            items(files) { f ->
                ListItem(
                    headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(if (f.isDirectory) "Folder" else StorageIndex.formatSize(f.length()), fontSize = 12.sp) },
                    trailingContent = {
                        if (!f.isDirectory && connectedPeer != null && connectedToken != null) {
                            TextButton(onClick = {
                                thread {
                                    try {
                                        val mbps = LanShareEngine.uploadFileToRemote(connectedPeer.ip, connectedPeer.port, connectedToken, remotePath, f)
                                        (ctx as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(ctx, "Sent ${f.name} (${String.format("%.1f", mbps)} MB/s)", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (e: Exception) {
                                        (ctx as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(ctx, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }) { Text("Send") }
                        }
                    },
                    modifier = Modifier.clickable {
                        if (f.isDirectory) onOpenFolder(f)
                    }
                )
                HorizontalDivider(color = Color(0xFFECEEF2))
            }
        }
    }
}

@Composable
fun CategoryFoldersScreen(
    state: Screen.CategoryFolders,
    connectedPeer: DiscoveredPeer?,
    connectedToken: String?,
    remotePath: String,
    onSelectGroup: (FolderGroup) -> Unit
) {
    val ctx = LocalContext.current
    val sel = state.selected
    if (sel == null) {
        if (state.groups.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No files found", color = Color.Gray)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.groups) { grp ->
                    ListItem(
                        headlineContent = { Text(grp.folderName, fontWeight = FontWeight.Medium) },
                        supportingContent = { Text("${grp.files.size} items • ${StorageIndex.formatSize(grp.totalBytes)}", fontSize = 12.sp) },
                        modifier = Modifier.clickable { onSelectGroup(grp) }
                    )
                    HorizontalDivider(color = Color(0xFFECEEF2))
                }
            }
        }
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            items(sel.files) { item ->
                ListItem(
                    headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(StorageIndex.formatSize(item.size), fontSize = 12.sp) },
                    trailingContent = {
                        if (connectedPeer != null && connectedToken != null) {
                            TextButton(onClick = {
                                thread {
                                    try {
                                        val mbps = LanShareEngine.uploadFileToRemote(connectedPeer.ip, connectedPeer.port, connectedToken, remotePath, File(item.path))
                                        (ctx as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(ctx, "Sent ${item.name} (${String.format("%.1f", mbps)} MB/s)", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (e: Exception) {
                                        (ctx as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(ctx, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }) { Text("Send") }
                        }
                    }
                )
                HorizontalDivider(color = Color(0xFFECEEF2))
            }
        }
    }
}

@Composable
fun AppsScreen() {
    val ctx = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Downloaded, 1=System, 2=All
    var apps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    LaunchedEffect(Unit) {
        thread {
            val loaded = StorageIndex.queryInstalledApps(ctx)
            (ctx as? ComponentActivity)?.runOnUiThread { apps = loaded }
        }
    }
    val filtered = remember(apps, selectedTab) {
        when (selectedTab) {
            0 -> apps.filter { !it.isSystem }
            1 -> apps.filter { it.isSystem }
            else -> apps
        }
    }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Downloaded") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("System") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("All") })
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(filtered) { app ->
                ListItem(
                    headlineContent = { Text(app.appName, fontWeight = FontWeight.Medium) },
                    supportingContent = { Text("${app.packageName} • ${StorageIndex.formatSize(app.apkSize)}", fontSize = 11.sp) },
                    trailingContent = {
                        Row {
                            TextButton(onClick = {
                                thread {
                                    try {
                                        val outDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "FoxyFile/APKs").apply { mkdirs() }
                                        val dest = File(outDir, "${app.appName.replace("[^a-zA-Z0-9._-]".toRegex(), "_")}.apk")
                                        File(app.apkPath).copyTo(dest, overwrite = true)
                                        (ctx as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(ctx, "Saved APK to Downloads/FoxyFile/APKs", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (e: Exception) {
                                        (ctx as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(ctx, "Backup error: ${e.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }) { Text("APK") }
                            if (!app.isSystem) {
                                TextButton(onClick = {
                                    val i = Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
                                    ctx.startActivity(i)
                                }) { Text("Uninstall", color = Color(0xFFC62828)) }
                            }
                        }
                    }
                )
                HorizontalDivider(color = Color(0xFFECEEF2))
            }
        }
    }
}

@Composable
fun NewFiles24hScreen(connectedPeer: DiscoveredPeer?, connectedToken: String?, remotePath: String) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<IndexedFile>>(emptyList()) }
    LaunchedEffect(Unit) {
        thread {
            val loaded = StorageIndex.queryNewFiles24h(ctx)
            (ctx as? ComponentActivity)?.runOnUiThread { items = loaded }
        }
    }
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No new files in the last 24 hours", color = Color.Gray)
        }
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            items(items) { item ->
                ListItem(
                    headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("${item.folderName} • ${StorageIndex.formatSize(item.size)}", fontSize = 12.sp) },
                    trailingContent = {
                        if (connectedPeer != null && connectedToken != null) {
                            TextButton(onClick = {
                                thread {
                                    try {
                                        val mbps = LanShareEngine.uploadFileToRemote(connectedPeer.ip, connectedPeer.port, connectedToken, remotePath, File(item.path))
                                        (ctx as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(ctx, "Sent (${String.format("%.1f", mbps)} MB/s)", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (_: Exception) {}
                                }
                            }) { Text("Send") }
                        }
                    }
                )
                HorizontalDivider(color = Color(0xFFECEEF2))
            }
        }
    }
}

@Composable
fun AnalyzerScreen() {
    var folders by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    LaunchedEffect(Unit) {
        thread {
            val analyzed = StorageIndex.analyzeFolderSizes(Environment.getExternalStorageDirectory())
            folders = analyzed
        }
    }
    val total = remember(folders) { folders.sumOf { it.second }.coerceAtLeast(1L) }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Folder Usage (Main Storage)", fontWeight = FontWeight.Bold) }
        items(folders) { (name, sz) ->
            val pct = (sz.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(name, fontWeight = FontWeight.Medium)
                    Text(StorageIndex.formatSize(sz), color = Color(0xFF5F6368), fontSize = 13.sp)
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth().height(6.dp))
            }
        }
    }
}

@Composable
fun RemotePlaceholderScreen() {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            TileIconBox(TileIconKind.REMOTE)
            Spacer(Modifier.height(12.dp))
            Text("Remote Connections", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "LAN SMB / FTP / SFTP servers will be configured here in the next update.",
                textAlign = TextAlign.Center,
                color = Color(0xFF5F6368)
            )
        }
    }
}

@Composable
fun LanShareScreen(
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
    val transfer = remember(tick) { LanShareEngine.activeTransfer }
    var pinPromptPeer by remember { mutableStateOf<DiscoveredPeer?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Share My Phone on WiFi", fontWeight = FontWeight.Bold)
                    Text(
                        if (sharing) "IP: ${LanShareEngine.getLocalLanIp()}:${LanShareEngine.serverPort}  •  PIN: ${LanShareEngine.currentPin}"
                        else "1-click LAN Share (PIN + Approval + High-Speed WiFi)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(checked = sharing, onCheckedChange = { on ->
                    if (on) LanShareEngine.startSharing(Environment.getExternalStorageDirectory())
                    else LanShareEngine.stopSharing()
                })
            }
        }

        if (transfer != null) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("Transferring: ${transfer.fileName} (${String.format("%.1f", transfer.mbPerSec)} MB/s)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    if (transfer.totalBytes > 0) {
                        LinearProgressIndicator(
                            progress = { (transfer.bytesDone.toFloat() / transfer.totalBytes.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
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
                        onNavigateRemote(remotePath.substringBeforeLast('/', ""))
                    }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Up") }
                }
                Text("Connected: ${activePeer.name} (/$remotePath)", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDisconnect) { Text("Disconnect") }
            }
            LazyColumn(Modifier.weight(1f)) {
                items(remoteEntries) { item ->
                    ListItem(
                        headlineContent = { Text(item.name) },
                        supportingContent = { Text(if (item.isDir) "Folder" else StorageIndex.formatSize(item.size)) },
                        trailingContent = {
                            if (!item.isDir) {
                                TextButton(onClick = {
                                    val rel = if (remotePath.isEmpty()) item.name else "$remotePath/${item.name}"
                                    val dlDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "FoxyFile").apply { mkdirs() }
                                    val dest = File(dlDir, item.name)
                                    thread {
                                        try {
                                            val mbps = LanShareEngine.downloadRemoteFile(activePeer.ip, activePeer.port, activeToken, rel, dest)
                                            (ctx as? ComponentActivity)?.runOnUiThread {
                                                Toast.makeText(ctx, "Downloaded (${String.format("%.1f", mbps)} MB/s)", Toast.LENGTH_SHORT).show()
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
