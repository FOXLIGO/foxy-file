package com.foxligo.rustyfile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread

enum class SortField { NAME, SIZE, DATE }

data class FileClipboard(
    val files: List<File>,
    val isMove: Boolean
)

sealed class Screen {
    data object Home : Screen()
    data class DirBrowser(
        val title: String,
        val root: File,
        val kind: StorageKind,
        val current: File = root
    ) : Screen()
    data class CategoryFolders(val title: String, val groups: List<FolderGroup>, val selected: FolderGroup? = null) : Screen()
    data object Apps : Screen()
    data object NewFiles : Screen()
    data class Analyzer(val target: File, val title: String) : Screen()
    data object Remote : Screen()
    data object LanShare : Screen()
}

data class HomeTile(
    val title: String,
    val subtitle: String,
    val icon: TileIconKind,
    val onClick: () -> Unit
)

private val SelectionBarTeal = Color(0xFF004D61)
private val SelectedRowTeal = Color(0xFF64B5AC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LanShareEngine.init(this)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF212121),
                    surface = Color(0xFFFFFFFF),
                    background = Color(0xFFFFFFFF)
                )
            ) {
                FoxyFileApp()
            }
        }
    }
}

fun openFileWithSystem(ctx: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val ext = file.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Open with"))
    } catch (e: Exception) {
        Toast.makeText(ctx, "Cannot open: ${e.message}", Toast.LENGTH_SHORT).show()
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

    // DirBrowser view state
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortField by remember { mutableStateOf(SortField.NAME) }
    var sortAsc by remember { mutableStateOf(true) }
    var showHidden by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var clipboard by remember { mutableStateOf<FileClipboard?>(null) }

    // Multi-select state across DirBrowser, Images, Music, Videos, Documents, New files
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var visibleSelectablePaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSelectionMore by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var compressTargets by remember { mutableStateOf<List<File>?>(null) }
    var propertiesInfo by remember { mutableStateOf<FilePropertiesInfo?>(null) }

    // Connected LAN peer session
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

    val isSelecting = selectedPaths.isNotEmpty()

    fun toggleSelect(path: String) {
        selectedPaths = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
    }

    fun startSelect(path: String) {
        selectedPaths = selectedPaths + path
    }

    BackHandler(enabled = isSelecting || screen != Screen.Home) {
        if (isSelecting) {
            selectedPaths = emptySet()
            return@BackHandler
        }
        showSearch = false
        searchQuery = ""
        screen = when (val s = screen) {
            is Screen.DirBrowser -> {
                if (s.current.absolutePath != s.root.absolutePath) {
                    s.copy(current = s.current.parentFile ?: s.root)
                } else Screen.Home
            }
            is Screen.CategoryFolders -> if (s.selected != null) s.copy(selected = null) else Screen.Home
            else -> Screen.Home
        }
    }

    val needsAllFiles = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()
    val headerTitle = when (val s = screen) {
        Screen.Home -> "Foxy File"
        is Screen.DirBrowser -> if (s.current.absolutePath == s.root.absolutePath) s.title else s.current.name
        is Screen.CategoryFolders -> s.selected?.folderName ?: s.title
        Screen.Apps -> "Apps"
        Screen.NewFiles -> "New files (24h)"
        is Screen.Analyzer -> "Analyze: ${s.title}"
        Screen.Remote -> "Remote"
        Screen.LanShare -> "Access from other devices"
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            if (isSelecting) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = SelectionBarTeal,
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White
                    ),
                    navigationIcon = {
                        IconButton(onClick = { selectedPaths = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear selection")
                        }
                    },
                    title = {
                        Text(
                            "${selectedPaths.size}/${visibleSelectablePaths.size.coerceAtLeast(selectedPaths.size)}",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            selectedPaths = if (selectedPaths.size >= visibleSelectablePaths.size && visibleSelectablePaths.isNotEmpty()) {
                                emptySet()
                            } else {
                                visibleSelectablePaths.toSet()
                            }
                        }) {
                            SelectAllIcon()
                        }
                        IconButton(onClick = {
                            val indices = visibleSelectablePaths.mapIndexedNotNull { idx, p -> if (p in selectedPaths) idx else null }
                            if (indices.size >= 2) {
                                val minI = indices.first()
                                val maxI = indices.last()
                                selectedPaths = selectedPaths + visibleSelectablePaths.subList(minI, maxI + 1)
                            } else {
                                selectedPaths = visibleSelectablePaths.filter { it !in selectedPaths }.toSet()
                            }
                        }) {
                            RangeSelectIcon()
                        }
                    }
                )
            } else {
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
                                showSearch = false
                                searchQuery = ""
                                selectedPaths = emptySet()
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
                    title = {
                        if (showSearch && screen is Screen.DirBrowser) {
                            TextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search folder...", color = Color(0xFFB0B0B0)) },
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    cursorColor = Color.White,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(headerTitle, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    actions = {
                        if (needsAllFiles) {
                            TextButton(onClick = {
                                val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                                ctx.startActivity(i)
                            }) { Text("Allow", color = Color(0xFFFFC107)) }
                        }
                        if (screen is Screen.DirBrowser) {
                            IconButton(onClick = {
                                showSearch = !showSearch
                                if (!showSearch) searchQuery = ""
                            }) {
                                Icon(if (showSearch) Icons.Default.Close else Icons.Default.Search, contentDescription = "Search")
                            }
                            IconButton(onClick = { showSortDialog = true }) {
                                SortSlidersIcon()
                            }
                            Box {
                                IconButton(onClick = { showOverflowMenu = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "More")
                                }
                                DropdownMenu(expanded = showOverflowMenu, onDismissRequest = { showOverflowMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Analyze (by size)") },
                                        onClick = {
                                            showOverflowMenu = false
                                            val s = screen as? Screen.DirBrowser ?: return@DropdownMenuItem
                                            val label = if (s.current.absolutePath == s.root.absolutePath) s.title else s.current.name
                                            screen = Screen.Analyzer(s.current, label)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("New folder") },
                                        onClick = {
                                            showOverflowMenu = false
                                            showNewFolderDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Refresh") },
                                        onClick = {
                                            showOverflowMenu = false
                                            refreshTick++
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (isSelecting) {
                Surface(color = SelectionBarTeal, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SelectionBottomButton(label = "Copy", icon = { ActionCopyIcon() }) {
                            val files = selectedPaths.map { File(it) }
                            clipboard = FileClipboard(files, isMove = false)
                            selectedPaths = emptySet()
                            Toast.makeText(ctx, "${files.size} item(s) copied", Toast.LENGTH_SHORT).show()
                        }
                        SelectionBottomButton(label = "Move", icon = { ActionMoveIcon() }) {
                            val files = selectedPaths.map { File(it) }
                            clipboard = FileClipboard(files, isMove = true)
                            selectedPaths = emptySet()
                            Toast.makeText(ctx, "${files.size} item(s) ready to move", Toast.LENGTH_SHORT).show()
                        }
                        SelectionBottomButton(label = "Rename", icon = { ActionRenameIcon() }) {
                            if (selectedPaths.size == 1) {
                                renameTarget = File(selectedPaths.first())
                            } else {
                                Toast.makeText(ctx, "Select 1 item to rename", Toast.LENGTH_SHORT).show()
                            }
                        }
                        SelectionBottomButton(label = "Delete", icon = {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color.White, modifier = Modifier.size(22.dp))
                        }) {
                            showDeleteConfirm = true
                        }
                        Box {
                            SelectionBottomButton(label = "More", icon = {
                                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = Color.White, modifier = Modifier.size(22.dp))
                            }) {
                                showSelectionMore = true
                            }
                            DropdownMenu(
                                expanded = showSelectionMore,
                                onDismissRequest = { showSelectionMore = false },
                                modifier = Modifier.background(Color(0xFF2B2B2B))
                            ) {
                                DropdownMenuItem(
                                    leadingIcon = { MenuCompressIcon() },
                                    text = { Text("Compress", color = Color.White, fontSize = 15.sp) },
                                    onClick = {
                                        showSelectionMore = false
                                        compressTargets = selectedPaths.map { File(it) }
                                    }
                                )
                                DropdownMenuItem(
                                    leadingIcon = { MenuPropertiesIcon() },
                                    text = { Text("Properties", color = Color.White, fontSize = 15.sp) },
                                    onClick = {
                                        showSelectionMore = false
                                        val files = selectedPaths.map { File(it) }
                                        thread {
                                            val info = StorageIndex.computeProperties(files)
                                            (ctx as? ComponentActivity)?.runOnUiThread { propertiesInfo = info }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (val s = screen) {
                Screen.Home -> {
                    LaunchedEffect(Unit) { visibleSelectablePaths = emptyList() }
                    HomeGridScreen(
                        stats = homeStats,
                        onOpenDir = { title, dir, kind ->
                            showSearch = false
                            searchQuery = ""
                            selectedPaths = emptySet()
                            screen = Screen.DirBrowser(title, dir, kind)
                        },
                        onOpenMedia = { title, uri ->
                            selectedPaths = emptySet()
                            thread {
                                val groups = StorageIndex.queryFolderGroups(ctx, uri)
                                (ctx as? ComponentActivity)?.runOnUiThread {
                                    screen = Screen.CategoryFolders(title, groups)
                                }
                            }
                        },
                        onOpenDocs = {
                            selectedPaths = emptySet()
                            thread {
                                val groups = StorageIndex.queryDocumentGroups(ctx)
                                (ctx as? ComponentActivity)?.runOnUiThread {
                                    screen = Screen.CategoryFolders("Documents", groups)
                                }
                            }
                        },
                        onOpenApps = { screen = Screen.Apps },
                        onOpenNewFiles = {
                            selectedPaths = emptySet()
                            screen = Screen.NewFiles
                        },
                        onOpenAnalyzer = {
                            screen = Screen.Analyzer(Environment.getExternalStorageDirectory(), "Main storage")
                        },
                        onOpenRemote = { screen = Screen.Remote },
                        onOpenLanShare = { screen = Screen.LanShare }
                    )
                }
                is Screen.DirBrowser -> DirectoryBrowserScreen(
                    state = s,
                    searchQuery = searchQuery,
                    sortField = sortField,
                    sortAsc = sortAsc,
                    showHidden = showHidden,
                    refreshTick = refreshTick,
                    clipboard = clipboard,
                    selectedPaths = selectedPaths,
                    onUpdateVisiblePaths = { visibleSelectablePaths = it },
                    onStartSelect = ::startSelect,
                    onToggleSelect = ::toggleSelect,
                    onGoHome = {
                        selectedPaths = emptySet()
                        screen = Screen.Home
                    },
                    onNavigateTo = { next ->
                        selectedPaths = emptySet()
                        screen = s.copy(current = next)
                    },
                    onAnalyzeHere = {
                        selectedPaths = emptySet()
                        val label = if (s.current.absolutePath == s.root.absolutePath) s.title else s.current.name
                        screen = Screen.Analyzer(s.current, label)
                    },
                    onClearClipboard = { clipboard = null },
                    onRefresh = { refreshTick++ }
                )
                is Screen.CategoryFolders -> CategoryFoldersScreen(
                    state = s,
                    refreshTick = refreshTick,
                    selectedPaths = selectedPaths,
                    onUpdateVisiblePaths = { visibleSelectablePaths = it },
                    onStartSelect = ::startSelect,
                    onToggleSelect = ::toggleSelect,
                    connectedPeer = activePeer,
                    connectedToken = activeToken,
                    remotePath = remotePath,
                    onSelectGroup = { grp ->
                        selectedPaths = emptySet()
                        screen = s.copy(selected = grp)
                    }
                )
                Screen.Apps -> AppsScreen()
                Screen.NewFiles -> NewFiles24hScreen(
                    refreshTick = refreshTick,
                    selectedPaths = selectedPaths,
                    onUpdateVisiblePaths = { visibleSelectablePaths = it },
                    onStartSelect = ::startSelect,
                    onToggleSelect = ::toggleSelect,
                    connectedPeer = activePeer,
                    connectedToken = activeToken,
                    remotePath = remotePath
                )
                is Screen.Analyzer -> AnalyzerScreen(
                    targetDir = s.target,
                    onDrillDown = { sub -> screen = Screen.Analyzer(sub, sub.name) }
                )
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

    if (showDeleteConfirm && selectedPaths.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete") },
            text = { Text("Delete ${selectedPaths.size} selected item(s)?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)),
                    onClick = {
                        val targets = selectedPaths.map { File(it) }
                        showDeleteConfirm = false
                        selectedPaths = emptySet()
                        thread {
                            for (f in targets) f.deleteRecursively()
                            (ctx as? ComponentActivity)?.runOnUiThread { refreshTick++ }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        var newName by remember(target) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    if (newName.isNotBlank()) {
                        target.renameTo(File(target.parentFile, newName.trim()))
                        selectedPaths = emptySet()
                        refreshTick++
                    }
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    compressTargets?.let { targets ->
        val defaultZip = if (targets.size == 1) "${targets[0].name}.zip" else "Archive.zip"
        var zipName by remember(targets) { mutableStateOf(defaultZip) }
        AlertDialog(
            onDismissRequest = { compressTargets = null },
            title = { Text("Compress to ZIP") },
            text = {
                OutlinedTextField(
                    value = zipName,
                    onValueChange = { zipName = it },
                    label = { Text("Archive name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    val outDir = (screen as? Screen.DirBrowser)?.current ?: targets.firstOrNull()?.parentFile ?: Environment.getExternalStorageDirectory()
                    val cleanName = zipName.trim().let { if (it.endsWith(".zip", true)) it else "$it.zip" }
                    val destZip = File(outDir, cleanName)
                    compressTargets = null
                    selectedPaths = emptySet()
                    Toast.makeText(ctx, "Compressing...", Toast.LENGTH_SHORT).show()
                    thread {
                        try {
                            StorageIndex.compressToZip(targets, destZip)
                            (ctx as? ComponentActivity)?.runOnUiThread {
                                refreshTick++
                                Toast.makeText(ctx, "Created ${destZip.name}", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            (ctx as? ComponentActivity)?.runOnUiThread {
                                Toast.makeText(ctx, "Compress error: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }) { Text("Compress") }
            },
            dismissButton = {
                TextButton(onClick = { compressTargets = null }) { Text("Cancel") }
            }
        )
    }

    propertiesInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { propertiesInfo = null },
            title = { Text("Properties", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${info.title}")
                    Text("Contains: ${info.fileCount} files, ${info.folderCount} folders")
                    Text("Size: ${StorageIndex.formatSize(info.totalBytes)} (${info.totalBytes} B)")
                    Text("Location: ${info.location}", fontSize = 12.sp, color = Color(0xFF5F6368))
                    if (info.modifiedMs > 0) {
                        Text("Modified: ${StorageIndex.formatDate(info.modifiedMs)}")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { propertiesInfo = null }) { Text("OK") }
            }
        )
    }

    if (showSortDialog) {
        AlertDialog(
            onDismissRequest = { showSortDialog = false },
            title = { Text("Sort & View") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { sortField = SortField.NAME }) {
                        RadioButton(selected = sortField == SortField.NAME, onClick = { sortField = SortField.NAME })
                        Text("Name")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { sortField = SortField.SIZE }) {
                        RadioButton(selected = sortField == SortField.SIZE, onClick = { sortField = SortField.SIZE })
                        Text("Size")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { sortField = SortField.DATE }) {
                        RadioButton(selected = sortField == SortField.DATE, onClick = { sortField = SortField.DATE })
                        Text("Date")
                    }
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Ascending order", modifier = Modifier.weight(1f))
                        Switch(checked = sortAsc, onCheckedChange = { sortAsc = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Show hidden files", modifier = Modifier.weight(1f))
                        Switch(checked = showHidden, onCheckedChange = { showHidden = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSortDialog = false }) { Text("Done") }
            }
        )
    }

    if (showNewFolderDialog && screen is Screen.DirBrowser) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("New folder") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Folder name") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    val dir = (screen as Screen.DirBrowser).current
                    if (name.isNotBlank()) {
                        File(dir, name.trim()).mkdirs()
                        refreshTick++
                    }
                    showNewFolderDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun SelectionBottomButton(label: String, icon: @Composable () -> Unit, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        icon()
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color.White, fontSize = 11.sp)
    }
}

@Composable
fun HomeGridScreen(
    stats: HomeStats?,
    onOpenDir: (String, File, StorageKind) -> Unit,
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
        for (vol in vols) {
            val icon = when (vol.kind) {
                StorageKind.INTERNAL -> TileIconKind.MAIN_STORAGE
                StorageKind.SD_CARD -> TileIconKind.SD_CARD
                StorageKind.USB_DRIVE -> TileIconKind.USB_DRIVE
            }
            val sub = "${StorageIndex.formatSize(vol.usedBytes)} / ${StorageIndex.formatSize(vol.totalBytes)}"
            add(HomeTile(vol.name, sub, icon) { onOpenDir(vol.name, vol.path, vol.kind) })
        }
        val dl = stats?.downloads
        add(
            HomeTile(
                "Downloads",
                if (dl != null) "${StorageIndex.formatSize(dl.totalBytes)} (${dl.count})" else "...",
                TileIconKind.DOWNLOADS
            ) { onOpenDir("Downloads", dlDir, StorageKind.INTERNAL) }
        )
        val mainVol = vols.firstOrNull()
        val pct = if (mainVol != null && mainVol.totalBytes > 0) ((mainVol.usedBytes * 100) / mainVol.totalBytes).toInt() else 0
        add(HomeTile("Storage Analyzer", "$pct% used", TileIconKind.ANALYZER, onOpenAnalyzer))
        val img = stats?.images
        add(
            HomeTile(
                "Images",
                if (img != null) "${StorageIndex.formatSize(img.totalBytes)} (${img.count})" else "...",
                TileIconKind.IMAGES
            ) { onOpenMedia("Images", MediaStore.Images.Media.EXTERNAL_CONTENT_URI) }
        )
        val aud = stats?.audio
        add(
            HomeTile(
                "Music",
                if (aud != null) "${StorageIndex.formatSize(aud.totalBytes)} (${aud.count})" else "...",
                TileIconKind.MUSIC
            ) { onOpenMedia("Music", MediaStore.Audio.Media.EXTERNAL_CONTENT_URI) }
        )
        val vid = stats?.videos
        add(
            HomeTile(
                "Videos",
                if (vid != null) "${StorageIndex.formatSize(vid.totalBytes)} (${vid.count})" else "...",
                TileIconKind.VIDEOS
            ) { onOpenMedia("Videos", MediaStore.Video.Media.EXTERNAL_CONTENT_URI) }
        )
        val doc = stats?.documents
        add(
            HomeTile(
                "Documents",
                if (doc != null) "${StorageIndex.formatSize(doc.totalBytes)} (${doc.count})" else "...",
                TileIconKind.DOCUMENTS,
                onOpenDocs
            )
        )
        add(
            HomeTile(
                "Apps",
                if (stats != null) "${StorageIndex.formatSize(stats.totalAppsBytes)} (${stats.userAppsCount})" else "...",
                TileIconKind.APPS,
                onOpenApps
            )
        )
        val nw = stats?.newFiles24h
        add(
            HomeTile(
                "New files",
                if (nw != null) "${StorageIndex.formatSize(nw.totalBytes)} (${nw.count})" else "...",
                TileIconKind.NEW_FILES,
                onOpenNewFiles
            )
        )
        add(HomeTile("Remote", "LAN / FTP / SMB", TileIconKind.REMOTE, onOpenRemote))
        add(HomeTile("Access from other devices", "WiFi Share", TileIconKind.ACCESS_DEVICES, onOpenLanShare))
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize().background(Color(0xFFF9F9FB))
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DirectoryBrowserScreen(
    state: Screen.DirBrowser,
    searchQuery: String,
    sortField: SortField,
    sortAsc: Boolean,
    showHidden: Boolean,
    refreshTick: Int,
    clipboard: FileClipboard?,
    selectedPaths: Set<String>,
    onUpdateVisiblePaths: (List<String>) -> Unit,
    onStartSelect: (String) -> Unit,
    onToggleSelect: (String) -> Unit,
    onGoHome: () -> Unit,
    onNavigateTo: (File) -> Unit,
    onAnalyzeHere: () -> Unit,
    onClearClipboard: () -> Unit,
    onRefresh: () -> Unit
) {
    val ctx = LocalContext.current
    val usedPct = remember(state.root, refreshTick) { StorageIndex.volumeUsedPercent(state.root) }

    val files = remember(state.current, searchQuery, sortField, sortAsc, showHidden, refreshTick) {
        val raw = state.current.listFiles()?.toList() ?: emptyList()
        val filtered = raw.filter { f ->
            (showHidden || !f.name.startsWith(".")) &&
                (searchQuery.isBlank() || f.name.contains(searchQuery, ignoreCase = true))
        }
        val cmp = Comparator<File> { a, b ->
            val dirCmp = b.isDirectory.compareTo(a.isDirectory)
            if (dirCmp != 0) return@Comparator dirCmp
            val base = when (sortField) {
                SortField.NAME -> a.name.lowercase().compareTo(b.name.lowercase())
                SortField.SIZE -> a.length().compareTo(b.length())
                SortField.DATE -> a.lastModified().compareTo(b.lastModified())
            }
            if (sortAsc) base else -base
        }
        filtered.sortedWith(cmp)
    }

    LaunchedEffect(files) {
        onUpdateVisiblePaths(files.map { it.absolutePath })
    }

    val breadcrumbs = remember(state.root, state.current) {
        val list = mutableListOf<Pair<String, File>>()
        val rootPath = state.root.absolutePath
        val curPath = state.current.absolutePath
        if (curPath.startsWith(rootPath) && curPath.length > rootPath.length) {
            val rel = curPath.substring(rootPath.length).trimStart(File.separatorChar)
            var acc = state.root
            for (seg in rel.split(File.separatorChar)) {
                if (seg.isNotEmpty()) {
                    acc = File(acc, seg)
                    list.add(seg to acc)
                }
            }
        }
        list
    }

    val isSelecting = selectedPaths.isNotEmpty()

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
            ) {
                Box(Modifier.clickable { onGoHome() }.padding(2.dp)) {
                    BreadcrumbHomeIcon()
                }
                Text("  >  ", color = Color(0xFF9AA0A6), fontSize = 14.sp)
                Box(Modifier.clickable { onNavigateTo(state.root) }.padding(2.dp)) {
                    BreadcrumbDriveIcon(state.kind)
                }
                for ((segName, segFile) in breadcrumbs) {
                    Text("  >  ", color = Color(0xFF9AA0A6), fontSize = 14.sp)
                    Text(
                        text = segName,
                        fontSize = 13.sp,
                        color = Color(0xFF3C4043),
                        modifier = Modifier.clickable { onNavigateTo(segFile) }.padding(horizontal = 2.dp)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, Color(0xFF9E9E9E), RoundedCornerShape(6.dp))
                    .clickable { onAnalyzeHere() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                TinyPieIcon()
                Spacer(Modifier.width(5.dp))
                Text(
                    "$usedPct% USED",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF3C4043)
                )
            }
        }
        HorizontalDivider(color = Color(0xFFE0E2E6))

        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(files, key = { it.absolutePath }) { f ->
                val isSelected = f.absolutePath in selectedPaths
                val countOrSize = remember(f, showHidden, refreshTick) {
                    if (f.isDirectory) {
                        val n = StorageIndex.countDirItems(f, showHidden)
                        if (n == 1) "1 item" else "$n items"
                    } else {
                        StorageIndex.formatSize(f.length())
                    }
                }
                val dateStr = remember(f) { StorageIndex.formatDate(f.lastModified()) }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) SelectedRowTeal else Color.White)
                        .combinedClickable(
                            onClick = {
                                if (isSelecting) {
                                    onToggleSelect(f.absolutePath)
                                } else {
                                    if (f.isDirectory) onNavigateTo(f)
                                    else openFileWithSystem(ctx, f)
                                }
                            },
                            onLongClick = { onStartSelect(f.absolutePath) }
                        )
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    if (f.isDirectory) FolderListIcon(f.name) else FileListIcon(f.name)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = f.name,
                            fontSize = 16.sp,
                            color = Color(0xFF202124),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(countOrSize, fontSize = 13.sp, color = if (isSelected) Color(0xFF1F2D2B) else Color(0xFF70757A))
                            Text(dateStr, fontSize = 13.sp, color = if (isSelected) Color(0xFF1F2D2B) else Color(0xFF70757A))
                        }
                    }
                }
                HorizontalDivider(color = Color(0xFFECEEF2), modifier = Modifier.padding(start = 72.dp))
            }
        }

        if (clipboard != null && !isSelecting) {
            Surface(tonalElevation = 4.dp, color = Color(0xFFF1F3F4)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${if (clipboard.isMove) "Move" else "Copy"} ${clipboard.files.size} item(s)",
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 13.sp
                    )
                    TextButton(onClick = onClearClipboard) { Text("Cancel") }
                    Button(onClick = {
                        thread {
                            try {
                                for (src in clipboard.files) {
                                    val dest = File(state.current, src.name)
                                    if (clipboard.isMove) {
                                        if (!src.renameTo(dest)) {
                                            src.copyRecursively(dest, overwrite = true)
                                            src.deleteRecursively()
                                        }
                                    } else {
                                        src.copyRecursively(dest, overwrite = true)
                                    }
                                }
                                (ctx as? ComponentActivity)?.runOnUiThread {
                                    onClearClipboard()
                                    onRefresh()
                                }
                            } catch (e: Exception) {
                                (ctx as? ComponentActivity)?.runOnUiThread {
                                    Toast.makeText(ctx, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }) { Text("Paste here") }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CategoryFoldersScreen(
    state: Screen.CategoryFolders,
    refreshTick: Int,
    selectedPaths: Set<String>,
    onUpdateVisiblePaths: (List<String>) -> Unit,
    onStartSelect: (String) -> Unit,
    onToggleSelect: (String) -> Unit,
    connectedPeer: DiscoveredPeer?,
    connectedToken: String?,
    remotePath: String,
    onSelectGroup: (FolderGroup) -> Unit
) {
    val ctx = LocalContext.current
    val sel = state.selected
    val isSelecting = selectedPaths.isNotEmpty()

    if (sel == null) {
        LaunchedEffect(state.groups, refreshTick) {
            onUpdateVisiblePaths(state.groups.map { it.folderPath })
        }
        if (state.groups.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No files found", color = Color.Gray)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.groups, key = { it.folderPath }) { grp ->
                    val isSelected = grp.folderPath in selectedPaths
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) SelectedRowTeal else Color.White)
                            .combinedClickable(
                                onClick = {
                                    if (isSelecting) onToggleSelect(grp.folderPath)
                                    else onSelectGroup(grp)
                                },
                                onLongClick = { onStartSelect(grp.folderPath) }
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        FolderListIcon(grp.folderName)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(grp.folderName, fontSize = 16.sp, color = Color(0xFF202124))
                            Text(
                                "${grp.files.size} items • ${StorageIndex.formatSize(grp.totalBytes)}",
                                fontSize = 13.sp,
                                color = if (isSelected) Color(0xFF1F2D2B) else Color(0xFF70757A)
                            )
                        }
                    }
                    HorizontalDivider(color = Color(0xFFECEEF2), modifier = Modifier.padding(start = 72.dp))
                }
            }
        }
    } else {
        LaunchedEffect(sel.files, refreshTick) {
            onUpdateVisiblePaths(sel.files.map { it.path })
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(sel.files, key = { it.path }) { item ->
                val f = File(item.path)
                val isSelected = item.path in selectedPaths
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) SelectedRowTeal else Color.White)
                        .combinedClickable(
                            onClick = {
                                if (isSelecting) onToggleSelect(item.path)
                                else openFileWithSystem(ctx, f)
                            },
                            onLongClick = { onStartSelect(item.path) }
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    FileListIcon(item.name)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            StorageIndex.formatSize(item.size),
                            fontSize = 12.sp,
                            color = if (isSelected) Color(0xFF1F2D2B) else Color(0xFF70757A)
                        )
                    }
                    if (!isSelecting && connectedPeer != null && connectedToken != null) {
                        TextButton(onClick = {
                            thread {
                                try {
                                    val mbps = LanShareEngine.uploadFileToRemote(connectedPeer.ip, connectedPeer.port, connectedToken, remotePath, f)
                                    (ctx as? ComponentActivity)?.runOnUiThread {
                                        Toast.makeText(ctx, "Sent (${String.format("%.1f", mbps)} MB/s)", Toast.LENGTH_SHORT).show()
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
                HorizontalDivider(color = Color(0xFFECEEF2), modifier = Modifier.padding(start = 72.dp))
            }
        }
    }
}

@Composable
fun AppsScreen() {
    val ctx = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NewFiles24hScreen(
    refreshTick: Int,
    selectedPaths: Set<String>,
    onUpdateVisiblePaths: (List<String>) -> Unit,
    onStartSelect: (String) -> Unit,
    onToggleSelect: (String) -> Unit,
    connectedPeer: DiscoveredPeer?,
    connectedToken: String?,
    remotePath: String
) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<IndexedFile>>(emptyList()) }
    LaunchedEffect(refreshTick) {
        thread {
            val loaded = StorageIndex.queryNewFiles24h(ctx)
            (ctx as? ComponentActivity)?.runOnUiThread { items = loaded }
        }
    }
    LaunchedEffect(items) {
        onUpdateVisiblePaths(items.map { it.path })
    }
    val isSelecting = selectedPaths.isNotEmpty()

    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No new files in the last 24 hours", color = Color.Gray)
        }
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            items(items, key = { it.path }) { item ->
                val f = File(item.path)
                val isSelected = item.path in selectedPaths
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) SelectedRowTeal else Color.White)
                        .combinedClickable(
                            onClick = {
                                if (isSelecting) onToggleSelect(item.path)
                                else openFileWithSystem(ctx, f)
                            },
                            onLongClick = { onStartSelect(item.path) }
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    FileListIcon(item.name)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${item.folderName} • ${StorageIndex.formatSize(item.size)}",
                            fontSize = 12.sp,
                            color = if (isSelected) Color(0xFF1F2D2B) else Color(0xFF70757A)
                        )
                    }
                    if (!isSelecting && connectedPeer != null && connectedToken != null) {
                        TextButton(onClick = {
                            thread {
                                try {
                                    val mbps = LanShareEngine.uploadFileToRemote(connectedPeer.ip, connectedPeer.port, connectedToken, remotePath, f)
                                    (ctx as? ComponentActivity)?.runOnUiThread {
                                        Toast.makeText(ctx, "Sent (${String.format("%.1f", mbps)} MB/s)", Toast.LENGTH_SHORT).show()
                                    }
                                } catch (_: Exception) {}
                            }
                        }) { Text("Send") }
                    }
                }
                HorizontalDivider(color = Color(0xFFECEEF2), modifier = Modifier.padding(start = 72.dp))
            }
        }
    }
}

@Composable
fun AnalyzerScreen(targetDir: File, onDrillDown: (File) -> Unit) {
    val ctx = LocalContext.current
    var entries by remember { mutableStateOf<List<AnalyzedEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(targetDir) {
        loading = true
        thread {
            val analyzed = StorageIndex.analyzeFolderSizes(targetDir)
            (ctx as? ComponentActivity)?.runOnUiThread {
                entries = analyzed
                loading = false
            }
        }
    }
    val total = remember(entries) { entries.sumOf { it.sizeBytes }.coerceAtLeast(1L) }

    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(
                    "${targetDir.absolutePath} • Total: ${StorageIndex.formatSize(total)}",
                    fontSize = 12.sp,
                    color = Color(0xFF5F6368)
                )
            }
            items(entries) { item ->
                val pct = (item.sizeBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                val pctInt = (pct * 100).toInt()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (item.isDir) onDrillDown(item.file)
                            else openFileWithSystem(ctx, item.file)
                        }
                ) {
                    if (item.isDir) FolderListIcon(item.name) else FileListIcon(item.name)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(item.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Text("${StorageIndex.formatSize(item.sizeBytes)} ($pctInt%)", color = Color(0xFF5F6368), fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth().height(6.dp))
                    }
                }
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
