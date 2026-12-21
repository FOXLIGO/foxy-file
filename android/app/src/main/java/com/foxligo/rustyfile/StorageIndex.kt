package com.foxligo.rustyfile

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class StorageKind { INTERNAL, SD_CARD, USB_DRIVE }

data class StorageVolumeInfo(
    val name: String,
    val path: File,
    val kind: StorageKind,
    val usedBytes: Long,
    val totalBytes: Long
)

data class CategorySummary(
    val count: Int,
    val totalBytes: Long
)

data class IndexedFile(
    val name: String,
    val path: String,
    val folderName: String,
    val size: Long,
    val modifiedSec: Long,
    val contentUri: Uri?
)

data class FolderGroup(
    val folderName: String,
    val folderPath: String,
    val files: List<IndexedFile>,
    val totalBytes: Long
)

data class InstalledAppInfo(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val apkPath: String,
    val apkSize: Long,
    val isSystem: Boolean
)

data class AnalyzedEntry(
    val file: File,
    val name: String,
    val isDir: Boolean,
    val sizeBytes: Long
)

data class FilePropertiesInfo(
    val title: String,
    val fileCount: Int,
    val folderCount: Int,
    val totalBytes: Long,
    val location: String,
    val modifiedMs: Long
)

data class HomeStats(
    val volumes: List<StorageVolumeInfo>,
    val downloads: CategorySummary,
    val images: CategorySummary,
    val audio: CategorySummary,
    val videos: CategorySummary,
    val documents: CategorySummary,
    val userAppsCount: Int,
    val totalAppsBytes: Long,
    val newFiles24h: CategorySummary
)

object StorageIndex {

    private val docExtensions = setOf(
        "pdf", "html", "htm", "xlsx", "xls", "doc", "docx",
        "ppt", "pptx", "txt", "csv", "rtf", "odt", "ods", "odp", "epub", "md"
    )

    fun formatSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.ENGLISH, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.ENGLISH, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.ENGLISH, "%.1f GB", gb)
    }

    fun formatDate(ms: Long): String {
        return SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(Date(ms))
    }

    fun volumeUsedPercent(dir: File): Int {
        val (used, total) = statBytes(dir)
        return ((used * 100) / total).toInt().coerceIn(0, 100)
    }

    fun countDirItems(dir: File, showHidden: Boolean): Int {
        val list = dir.listFiles() ?: return 0
        return if (showHidden) list.size else list.count { !it.name.startsWith(".") }
    }

    fun getStorageVolumes(ctx: Context): List<StorageVolumeInfo> {
        val list = mutableListOf<StorageVolumeInfo>()
        val mainDir = Environment.getExternalStorageDirectory()
        val mainStat = statBytes(mainDir)
        list.add(
            StorageVolumeInfo(
                name = "Main storage",
                path = mainDir,
                kind = StorageKind.INTERNAL,
                usedBytes = mainStat.first,
                totalBytes = mainStat.second
            )
        )

        try {
            val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            if (sm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                for (vol in sm.storageVolumes) {
                    if (vol.isPrimary || vol.state != Environment.MEDIA_MOUNTED) continue
                    val dir = vol.directory ?: continue
                    if (dir.absolutePath == mainDir.absolutePath) continue
                    val desc = vol.getDescription(ctx) ?: dir.name
                    val isUsb = desc.contains("USB", ignoreCase = true) ||
                        dir.absolutePath.contains("usb", ignoreCase = true)
                    val st = statBytes(dir)
                    list.add(
                        StorageVolumeInfo(
                            name = desc,
                            path = dir,
                            kind = if (isUsb) StorageKind.USB_DRIVE else StorageKind.SD_CARD,
                            usedBytes = st.first,
                            totalBytes = st.second
                        )
                    )
                }
            } else {
                val dirs = ctx.getExternalFilesDirs(null)
                for (d in dirs) {
                    val root = d?.absolutePath?.substringBefore("/Android/data")?.let { File(it) } ?: continue
                    if (root.absolutePath == mainDir.absolutePath || !root.exists()) continue
                    val isUsb = root.name.contains("usb", ignoreCase = true)
                    val st = statBytes(root)
                    list.add(
                        StorageVolumeInfo(
                            name = if (isUsb) "USB (${root.name})" else "SD Card (${root.name})",
                            path = root,
                            kind = if (isUsb) StorageKind.USB_DRIVE else StorageKind.SD_CARD,
                            usedBytes = st.first,
                            totalBytes = st.second
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        return list
    }

    private fun statBytes(dir: File): Pair<Long, Long> {
        return try {
            val sf = StatFs(dir.absolutePath)
            val total = sf.totalBytes
            val avail = sf.availableBytes
            (total - avail).coerceAtLeast(0L) to total.coerceAtLeast(1L)
        } catch (_: Exception) {
            0L to 1L
        }
    }

    fun getDownloadsSummary(): CategorySummary {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val files = dir.listFiles() ?: return CategorySummary(0, 0L)
        var size = 0L
        var count = 0
        for (f in files) {
            if (!f.name.startsWith(".")) {
                count++
                if (f.isFile) size += f.length()
            }
        }
        return CategorySummary(count, size)
    }

    fun queryMediaSummary(ctx: Context, uri: Uri): CategorySummary {
        var count = 0
        var total = 0L
        val proj = arrayOf(MediaStore.MediaColumns.SIZE)
        try {
            ctx.contentResolver.query(uri, proj, null, null, null)?.use { c ->
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                while (c.moveToNext()) {
                    count++
                    total += c.getLong(sizeCol).coerceAtLeast(0L)
                }
            }
        } catch (_: Exception) {}
        return CategorySummary(count, total)
    }

    fun queryFolderGroups(ctx: Context, uri: Uri): List<FolderGroup> {
        val map = LinkedHashMap<String, MutableList<IndexedFile>>()
        val proj = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        try {
            ctx.contentResolver.query(
                uri, proj, null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val modCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                while (c.moveToNext()) {
                    val path = c.getString(dataCol) ?: continue
                    val file = File(path)
                    val parent = file.parentFile
                    val folderPath = parent?.absolutePath ?: "/"
                    val folderName = parent?.name ?: "Root"
                    val name = c.getString(nameCol) ?: file.name
                    val size = c.getLong(sizeCol).coerceAtLeast(0L)
                    val mod = c.getLong(modCol)
                    val itemUri = Uri.withAppendedPath(uri, c.getLong(idCol).toString())
                    map.getOrPut(folderPath) { mutableListOf() }
                        .add(IndexedFile(name, path, folderName, size, mod, itemUri))
                }
            }
        } catch (_: Exception) {}

        return map.entries.map { (folderPath, files) ->
            FolderGroup(
                folderName = files.firstOrNull()?.folderName ?: "Folder",
                folderPath = folderPath,
                files = files,
                totalBytes = files.sumOf { it.size }
            )
        }.sortedByDescending { it.files.size }
    }

    fun queryDocumentGroups(ctx: Context): List<FolderGroup> {
        val map = LinkedHashMap<String, MutableList<IndexedFile>>()
        val uri = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        try {
            ctx.contentResolver.query(
                uri, proj, "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ${MediaStore.Files.FileColumns.MEDIA_TYPE_NONE}",
                null, "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val modCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                while (c.moveToNext()) {
                    val path = c.getString(dataCol) ?: continue
                    val ext = path.substringAfterLast('.', "").lowercase()
                    if (ext !in docExtensions) continue
                    val file = File(path)
                    val parent = file.parentFile
                    val folderPath = parent?.absolutePath ?: "/"
                    val folderName = parent?.name ?: "Root"
                    val name = c.getString(nameCol) ?: file.name
                    val size = c.getLong(sizeCol).coerceAtLeast(0L)
                    val mod = c.getLong(modCol)
                    val itemUri = Uri.withAppendedPath(uri, c.getLong(idCol).toString())
                    map.getOrPut(folderPath) { mutableListOf() }
                        .add(IndexedFile(name, path, folderName, size, mod, itemUri))
                }
            }
        } catch (_: Exception) {}

        return map.entries.map { (folderPath, files) ->
            FolderGroup(
                folderName = files.firstOrNull()?.folderName ?: "Folder",
                folderPath = folderPath,
                files = files,
                totalBytes = files.sumOf { it.size }
            )
        }.sortedByDescending { it.files.size }
    }

    fun queryNewFiles24h(ctx: Context): List<IndexedFile> {
        val out = mutableListOf<IndexedFile>()
        val cutoffSec = (System.currentTimeMillis() / 1000L) - 86400L
        val uri = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        try {
            ctx.contentResolver.query(
                uri,
                proj,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ? AND ${MediaStore.Files.FileColumns.SIZE} > 0",
                arrayOf(cutoffSec.toString()),
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val modCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                while (c.moveToNext() && out.size < 300) {
                    val path = c.getString(dataCol) ?: continue
                    val file = File(path)
                    if (!file.isFile || file.name.startsWith(".")) continue
                    val name = c.getString(nameCol) ?: file.name
                    val folderName = file.parentFile?.name ?: "Storage"
                    out.add(
                        IndexedFile(
                            name = name,
                            path = path,
                            folderName = folderName,
                            size = c.getLong(sizeCol).coerceAtLeast(0L),
                            modifiedSec = c.getLong(modCol),
                            contentUri = Uri.withAppendedPath(uri, c.getLong(idCol).toString())
                        )
                    )
                }
            }
        } catch (_: Exception) {}
        return out
    }

    fun queryInstalledApps(ctx: Context): List<InstalledAppInfo> {
        val pm = ctx.packageManager
        val pkgs = pm.getInstalledPackages(PackageManager.GET_META_DATA)
        val out = ArrayList<InstalledAppInfo>(pkgs.size)
        for (p in pkgs) {
            val ai = p.applicationInfo ?: continue
            val isSys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val label = ai.loadLabel(pm).toString()
            val apkFile = File(ai.sourceDir)
            out.add(
                InstalledAppInfo(
                    appName = label,
                    packageName = p.packageName,
                    versionName = p.versionName ?: "",
                    apkPath = ai.sourceDir,
                    apkSize = if (apkFile.exists()) apkFile.length() else 0L,
                    isSystem = isSys
                )
            )
        }
        return out.sortedBy { it.appName.lowercase() }
    }

    fun loadHomeStats(ctx: Context): HomeStats {
        val vols = getStorageVolumes(ctx)
        val downloads = getDownloadsSummary()
        val images = queryMediaSummary(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        val audio = queryMediaSummary(ctx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        val videos = queryMediaSummary(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        val docs = queryDocumentGroups(ctx).let { groups ->
            CategorySummary(groups.sumOf { it.files.size }, groups.sumOf { it.totalBytes })
        }
        val apps = queryInstalledApps(ctx)
        val userApps = apps.filter { !it.isSystem }
        val new24 = queryNewFiles24h(ctx).let { list ->
            CategorySummary(list.size, list.sumOf { it.size })
        }
        return HomeStats(
            volumes = vols,
            downloads = downloads,
            images = images,
            audio = audio,
            videos = videos,
            documents = docs,
            userAppsCount = userApps.size,
            totalAppsBytes = userApps.sumOf { it.apkSize },
            newFiles24h = new24
        )
    }

    fun analyzeFolderSizes(root: File): List<AnalyzedEntry> {
        val children = root.listFiles() ?: return emptyList()
        return children.map { f ->
            val sz = if (f.isFile) f.length() else quickDirSize(f, 0)
            AnalyzedEntry(file = f, name = f.name, isDir = f.isDirectory, sizeBytes = sz)
        }.sortedByDescending { it.sizeBytes }
    }

    private fun quickDirSize(f: File, depth: Int): Long {
        if (f.isFile) return f.length()
        if (depth >= 6) return 0L
        var sum = 0L
        val list = f.listFiles() ?: return 0L
        for (child in list) {
            sum += if (child.isFile) child.length() else quickDirSize(child, depth + 1)
        }
        return sum
    }

    fun computeProperties(files: List<File>): FilePropertiesInfo {
        var fileCount = 0
        var folderCount = 0
        var totalBytes = 0L
        var latestMod = 0L

        fun walk(f: File, depth: Int) {
            if (f.lastModified() > latestMod) latestMod = f.lastModified()
            if (f.isFile) {
                fileCount++
                totalBytes += f.length()
            } else if (f.isDirectory) {
                folderCount++
                if (depth < 8) {
                    f.listFiles()?.forEach { walk(it, depth + 1) }
                }
            }
        }
        for (f in files) walk(f, 0)
        val title = if (files.size == 1) files[0].name else "${files.size} items selected"
        val loc = if (files.size == 1) files[0].absolutePath else (files.firstOrNull()?.parentFile?.absolutePath ?: "")
        return FilePropertiesInfo(title, fileCount, folderCount, totalBytes, loc, latestMod)
    }

    fun compressToZip(sources: List<File>, destZip: File) {
        val buf = ByteArray(256 * 1024)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(destZip), 256 * 1024)).use { zos ->
            fun addEntry(file: File, basePath: String) {
                val entryName = if (basePath.isEmpty()) file.name else "$basePath/${file.name}"
                if (file.isDirectory) {
                    val children = file.listFiles()
                    if (children.isNullOrEmpty()) {
                        zos.putNextEntry(ZipEntry("$entryName/"))
                        zos.closeEntry()
                    } else {
                        for (c in children) addEntry(c, entryName)
                    }
                } else if (file.isFile) {
                    zos.putNextEntry(ZipEntry(entryName))
                    BufferedInputStream(FileInputStream(file), 256 * 1024).use { fis ->
                        while (true) {
                            val n = fis.read(buf)
                            if (n <= 0) break
                            zos.write(buf, 0, n)
                        }
                    }
                    zos.closeEntry()
                }
            }
            for (src in sources) {
                addEntry(src, "")
            }
        }
    }
}
