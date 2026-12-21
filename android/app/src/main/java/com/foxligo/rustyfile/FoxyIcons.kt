package com.foxligo.rustyfile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

enum class TileIconKind {
    MAIN_STORAGE,
    SD_CARD,
    USB_DRIVE,
    DOWNLOADS,
    ANALYZER,
    IMAGES,
    MUSIC,
    VIDEOS,
    DOCUMENTS,
    APPS,
    NEW_FILES,
    REMOTE,
    ACCESS_DEVICES
}

@Composable
fun TileIconBox(kind: TileIconKind) {
    Box(
        modifier = Modifier
            .size(58.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(1.dp, Color(0xFFE3E5EA), RoundedCornerShape(14.dp))
            .padding(9.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            when (kind) {
                TileIconKind.MAIN_STORAGE -> {
                    drawRoundRect(Color(0xFFD5D7DC), Offset(w * 0.08f, h * 0.08f), Size(w * 0.84f, h * 0.78f), CornerRadius(6f, 6f))
                    drawRoundRect(Color(0xFFB3B7C0), Offset(w * 0.08f, h * 0.72f), Size(w * 0.84f, h * 0.22f), CornerRadius(5f, 5f))
                    drawCircle(Color(0xFF66BB6A), radius = w * 0.055f, center = Offset(w * 0.2f, h * 0.83f))
                }
                TileIconKind.SD_CARD -> {
                    val p = Path().apply {
                        moveTo(w * 0.28f, h * 0.1f)
                        lineTo(w * 0.82f, h * 0.1f)
                        lineTo(w * 0.82f, h * 0.9f)
                        lineTo(w * 0.18f, h * 0.9f)
                        lineTo(w * 0.18f, h * 0.28f)
                        close()
                    }
                    drawPath(p, Color(0xFF455A64))
                    for (i in 0..3) {
                        drawRect(Color(0xFFFFCA28), Offset(w * (0.28f + i * 0.13f), h * 0.18f), Size(w * 0.08f, h * 0.18f))
                    }
                }
                TileIconKind.USB_DRIVE -> {
                    drawRoundRect(Color(0xFFB0BEC5), Offset(w * 0.3f, h * 0.08f), Size(w * 0.4f, h * 0.24f), CornerRadius(3f, 3f))
                    drawRoundRect(Color(0xFF1E88E5), Offset(w * 0.22f, h * 0.3f), Size(w * 0.56f, h * 0.62f), CornerRadius(8f, 8f))
                    drawCircle(Color.White, radius = w * 0.06f, center = Offset(w * 0.5f, h * 0.78f))
                }
                TileIconKind.DOWNLOADS -> {
                    drawRoundRect(Color(0xFFD7A56B), Offset(w * 0.12f, h * 0.18f), Size(w * 0.78f, h * 0.68f), CornerRadius(8f, 8f))
                    drawCircle(Color(0xFF2B8CBE), radius = w * 0.22f, center = Offset(w * 0.36f, h * 0.58f))
                    drawLine(Color.White, Offset(w * 0.36f, h * 0.46f), Offset(w * 0.36f, h * 0.68f), strokeWidth = 4f, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(w * 0.27f, h * 0.60f), Offset(w * 0.36f, h * 0.69f), strokeWidth = 4f, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(w * 0.45f, h * 0.60f), Offset(w * 0.36f, h * 0.69f), strokeWidth = 4f, cap = StrokeCap.Round)
                }
                TileIconKind.ANALYZER -> {
                    drawCircle(Color(0xFFD5D7DC), radius = w * 0.42f, center = Offset(w * 0.5f, h * 0.5f))
                    drawArc(Color(0xFF5D5F66), startAngle = -90f, sweepAngle = 125f, useCenter = true, topLeft = Offset(w * 0.08f, h * 0.08f), size = Size(w * 0.84f, h * 0.84f))
                }
                TileIconKind.IMAGES -> {
                    drawRoundRect(Color(0xFF6A1B9A), Offset(w * 0.12f, h * 0.24f), Size(w * 0.76f, h * 0.60f), CornerRadius(6f, 6f), style = Stroke(width = 5f))
                    val p = Path().apply {
                        moveTo(w * 0.2f, h * 0.74f)
                        lineTo(w * 0.4f, h * 0.48f)
                        lineTo(w * 0.56f, h * 0.66f)
                        lineTo(w * 0.68f, h * 0.52f)
                        lineTo(w * 0.8f, h * 0.74f)
                        close()
                    }
                    drawPath(p, Color(0xFF6A1B9A))
                }
                TileIconKind.MUSIC -> {
                    drawCircle(Color(0xFF00796B), radius = w * 0.11f, center = Offset(w * 0.26f, h * 0.75f))
                    drawCircle(Color(0xFF00796B), radius = w * 0.11f, center = Offset(w * 0.66f, h * 0.66f))
                    drawLine(Color(0xFF00796B), Offset(w * 0.35f, h * 0.74f), Offset(w * 0.35f, h * 0.20f), strokeWidth = 5.5f)
                    drawLine(Color(0xFF00796B), Offset(w * 0.75f, h * 0.65f), Offset(w * 0.75f, h * 0.14f), strokeWidth = 5.5f)
                    drawLine(Color(0xFF00796B), Offset(w * 0.35f, h * 0.20f), Offset(w * 0.75f, h * 0.14f), strokeWidth = 7f)
                }
                TileIconKind.VIDEOS -> {
                    drawRoundRect(Color(0xFFA52724), Offset(w * 0.2f, h * 0.12f), Size(w * 0.6f, h * 0.76f), CornerRadius(5f, 5f), style = Stroke(width = 5f))
                    drawLine(Color(0xFFA52724), Offset(w * 0.2f, h * 0.38f), Offset(w * 0.8f, h * 0.38f), strokeWidth = 4f)
                    drawLine(Color(0xFFA52724), Offset(w * 0.2f, h * 0.62f), Offset(w * 0.8f, h * 0.62f), strokeWidth = 4f)
                }
                TileIconKind.DOCUMENTS -> {
                    val yOffsets = listOf(0.22f, 0.40f, 0.58f, 0.76f)
                    for ((i, yf) in yOffsets.withIndex()) {
                        val end = if (i == 3) 0.58f else 0.82f
                        drawLine(Color(0xFF1976D2), Offset(w * 0.18f, h * yf), Offset(w * end, h * yf), strokeWidth = 6f, cap = StrokeCap.Round)
                    }
                }
                TileIconKind.APPS -> {
                    drawArc(Color(0xFF7CB342), startAngle = 180f, sweepAngle = 180f, useCenter = true, topLeft = Offset(w * 0.26f, h * 0.16f), size = Size(w * 0.48f, h * 0.36f))
                    drawRoundRect(Color(0xFF7CB342), Offset(w * 0.26f, h * 0.38f), Size(w * 0.48f, h * 0.40f), CornerRadius(4f, 4f))
                    drawLine(Color(0xFF7CB342), Offset(w * 0.16f, h * 0.40f), Offset(w * 0.16f, h * 0.68f), strokeWidth = 6f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF7CB342), Offset(w * 0.84f, h * 0.40f), Offset(w * 0.84f, h * 0.68f), strokeWidth = 6f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF7CB342), Offset(w * 0.38f, h * 0.78f), Offset(w * 0.38f, h * 0.92f), strokeWidth = 6f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF7CB342), Offset(w * 0.62f, h * 0.78f), Offset(w * 0.62f, h * 0.92f), strokeWidth = 6f, cap = StrokeCap.Round)
                }
                TileIconKind.NEW_FILES -> {
                    drawCircle(Color(0xFF78909C), radius = w * 0.38f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(width = 5.5f))
                    drawLine(Color(0xFF78909C), Offset(w * 0.5f, h * 0.5f), Offset(w * 0.5f, h * 0.28f), strokeWidth = 5f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF78909C), Offset(w * 0.5f, h * 0.5f), Offset(w * 0.66f, h * 0.62f), strokeWidth = 5f, cap = StrokeCap.Round)
                }
                TileIconKind.REMOTE -> {
                    drawRoundRect(Color(0xFF8D5B4C), Offset(w * 0.14f, h * 0.18f), Size(w * 0.72f, h * 0.50f), CornerRadius(6f, 6f), style = Stroke(width = 5.5f))
                    drawLine(Color(0xFF8D5B4C), Offset(w * 0.35f, h * 0.84f), Offset(w * 0.65f, h * 0.84f), strokeWidth = 6f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF8D5B4C), Offset(w * 0.50f, h * 0.68f), Offset(w * 0.50f, h * 0.84f), strokeWidth = 6f)
                }
                TileIconKind.ACCESS_DEVICES -> {
                    drawRoundRect(Color(0xFF455A64), Offset(w * 0.08f, h * 0.22f), Size(w * 0.54f, h * 0.42f), CornerRadius(5f, 5f), style = Stroke(width = 4.5f))
                    drawRoundRect(Color(0xFF2E7D32), Offset(w * 0.66f, h * 0.28f), Size(w * 0.26f, h * 0.52f), CornerRadius(5f, 5f), style = Stroke(width = 4.5f))
                    drawLine(Color(0xFF2E7D32), Offset(w * 0.34f, h * 0.43f), Offset(w * 0.58f, h * 0.43f), strokeWidth = 4f, cap = StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
fun FolderListIcon(folderName: String) {
    val key = folderName.lowercase()
    Canvas(modifier = Modifier.size(44.dp)) {
        val w = size.width
        val h = size.height
        // Folder back tab
        drawRoundRect(Color(0xFFC08E52), Offset(w * 0.06f, h * 0.14f), Size(w * 0.38f, h * 0.20f), CornerRadius(6f, 6f))
        // Folder body
        drawRoundRect(Color(0xFFD9AA6F), Offset(w * 0.06f, h * 0.22f), Size(w * 0.88f, h * 0.66f), CornerRadius(8f, 8f))

        // Smart mini-badge for standard system folders
        val hasBadge = key in setOf("dcim", "documents", "download", "downloads", "movies", "music", "pictures")
        if (hasBadge) {
            drawRoundRect(Color.White, Offset(w * 0.14f, h * 0.40f), Size(w * 0.44f, h * 0.40f), CornerRadius(6f, 6f))
            drawRoundRect(Color(0xFFE0E2E6), Offset(w * 0.14f, h * 0.40f), Size(w * 0.44f, h * 0.40f), CornerRadius(6f, 6f), style = Stroke(width = 1.5f))
            when (key) {
                "dcim" -> {
                    drawRoundRect(Color(0xFF455A64), Offset(w * 0.20f, h * 0.50f), Size(w * 0.32f, h * 0.22f), CornerRadius(3f, 3f), style = Stroke(width = 2.5f))
                    drawCircle(Color(0xFF455A64), radius = w * 0.055f, center = Offset(w * 0.36f, h * 0.61f))
                }
                "documents" -> {
                    drawLine(Color(0xFF1976D2), Offset(w * 0.21f, h * 0.50f), Offset(w * 0.50f, h * 0.50f), strokeWidth = 2.8f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF1976D2), Offset(w * 0.21f, h * 0.59f), Offset(w * 0.50f, h * 0.59f), strokeWidth = 2.8f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF1976D2), Offset(w * 0.21f, h * 0.68f), Offset(w * 0.42f, h * 0.68f), strokeWidth = 2.8f, cap = StrokeCap.Round)
                }
                "download", "downloads" -> {
                    drawCircle(Color(0xFF2B8CBE), radius = w * 0.14f, center = Offset(w * 0.36f, h * 0.60f), style = Stroke(width = 2.5f))
                    drawLine(Color(0xFF2B8CBE), Offset(w * 0.36f, h * 0.52f), Offset(w * 0.36f, h * 0.67f), strokeWidth = 2.5f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF2B8CBE), Offset(w * 0.30f, h * 0.62f), Offset(w * 0.36f, h * 0.68f), strokeWidth = 2.5f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF2B8CBE), Offset(w * 0.42f, h * 0.62f), Offset(w * 0.36f, h * 0.68f), strokeWidth = 2.5f, cap = StrokeCap.Round)
                }
                "movies" -> {
                    drawRoundRect(Color(0xFFA52724), Offset(w * 0.24f, h * 0.46f), Size(w * 0.24f, h * 0.28f), CornerRadius(2f, 2f), style = Stroke(width = 2.2f))
                    drawLine(Color(0xFFA52724), Offset(w * 0.24f, h * 0.56f), Offset(w * 0.48f, h * 0.56f), strokeWidth = 2f)
                    drawLine(Color(0xFFA52724), Offset(w * 0.24f, h * 0.65f), Offset(w * 0.48f, h * 0.65f), strokeWidth = 2f)
                }
                "music" -> {
                    drawCircle(Color(0xFF00796B), radius = w * 0.045f, center = Offset(w * 0.27f, h * 0.68f))
                    drawCircle(Color(0xFF00796B), radius = w * 0.045f, center = Offset(w * 0.44f, h * 0.64f))
                    drawLine(Color(0xFF00796B), Offset(w * 0.30f, h * 0.67f), Offset(w * 0.30f, h * 0.49f), strokeWidth = 2.5f)
                    drawLine(Color(0xFF00796B), Offset(w * 0.47f, h * 0.63f), Offset(w * 0.47f, h * 0.46f), strokeWidth = 2.5f)
                    drawLine(Color(0xFF00796B), Offset(w * 0.30f, h * 0.49f), Offset(w * 0.47f, h * 0.46f), strokeWidth = 3f)
                }
                "pictures" -> {
                    drawRoundRect(Color(0xFF6A1B9A), Offset(w * 0.21f, h * 0.48f), Size(w * 0.30f, h * 0.23f), CornerRadius(2f, 2f), style = Stroke(width = 2.2f))
                    val mp = Path().apply {
                        moveTo(w * 0.23f, h * 0.68f)
                        lineTo(w * 0.32f, h * 0.56f)
                        lineTo(w * 0.39f, h * 0.64f)
                        lineTo(w * 0.45f, h * 0.57f)
                        lineTo(w * 0.49f, h * 0.68f)
                        close()
                    }
                    drawPath(mp, Color(0xFF6A1B9A))
                }
            }
        }
    }
}

@Composable
fun FileListIcon(fileName: String) {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    val tint = when (ext) {
        "jpg", "jpeg", "png", "webp", "gif", "heic" -> Color(0xFF6A1B9A)
        "mp3", "wav", "flac", "aac", "ogg", "m4a" -> Color(0xFF00796B)
        "mp4", "mkv", "avi", "mov", "webm" -> Color(0xFFA52724)
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "html", "md" -> Color(0xFF1976D2)
        "apk" -> Color(0xFF7CB342)
        "zip", "7z", "rar", "tar" -> Color(0xFFEF6C00)
        else -> Color(0xFF78909C)
    }
    Canvas(modifier = Modifier.size(44.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(Color.White, Offset(w * 0.16f, h * 0.08f), Size(w * 0.68f, h * 0.84f), CornerRadius(6f, 6f))
        drawRoundRect(Color(0xFFD0D4DC), Offset(w * 0.16f, h * 0.08f), Size(w * 0.68f, h * 0.84f), CornerRadius(6f, 6f), style = Stroke(width = 2f))
        drawRoundRect(tint, Offset(w * 0.24f, h * 0.52f), Size(w * 0.52f, h * 0.24f), CornerRadius(4f, 4f))
        drawLine(Color(0xFFB0BEC5), Offset(w * 0.26f, h * 0.24f), Offset(w * 0.72f, h * 0.24f), strokeWidth = 3f, cap = StrokeCap.Round)
        drawLine(Color(0xFFB0BEC5), Offset(w * 0.26f, h * 0.36f), Offset(w * 0.60f, h * 0.36f), strokeWidth = 3f, cap = StrokeCap.Round)
    }
}

@Composable
fun BreadcrumbHomeIcon() {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val roof = Path().apply {
            moveTo(w * 0.5f, h * 0.12f)
            lineTo(w * 0.92f, h * 0.48f)
            lineTo(w * 0.08f, h * 0.48f)
            close()
        }
        drawPath(roof, Color(0xFFE53935))
        drawRect(Color(0xFFE0E2E6), Offset(w * 0.18f, h * 0.48f), Size(w * 0.64f, h * 0.40f))
        drawRect(Color(0xFF90A4AE), Offset(w * 0.42f, h * 0.60f), Size(w * 0.16f, h * 0.28f))
    }
}

@Composable
fun BreadcrumbDriveIcon(kind: StorageKind) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        when (kind) {
            StorageKind.INTERNAL -> {
                drawRoundRect(Color(0xFFD5D7DC), Offset(w * 0.14f, h * 0.14f), Size(w * 0.72f, h * 0.72f), CornerRadius(4f, 4f))
                drawRoundRect(Color(0xFFB3B7C0), Offset(w * 0.14f, h * 0.66f), Size(w * 0.72f, h * 0.20f), CornerRadius(3f, 3f))
                drawCircle(Color(0xFF66BB6A), radius = w * 0.06f, center = Offset(w * 0.26f, h * 0.76f))
            }
            StorageKind.SD_CARD -> {
                drawRoundRect(Color(0xFF455A64), Offset(w * 0.2f, h * 0.12f), Size(w * 0.6f, h * 0.76f), CornerRadius(3f, 3f))
                drawRect(Color(0xFFFFCA28), Offset(w * 0.28f, h * 0.2f), Size(w * 0.44f, h * 0.16f))
            }
            StorageKind.USB_DRIVE -> {
                drawRoundRect(Color(0xFF1E88E5), Offset(w * 0.24f, h * 0.28f), Size(w * 0.52f, h * 0.60f), CornerRadius(4f, 4f))
                drawRect(Color(0xFFB0BEC5), Offset(w * 0.34f, h * 0.10f), Size(w * 0.32f, h * 0.20f))
            }
        }
    }
}

@Composable
fun TinyPieIcon() {
    Canvas(modifier = Modifier.size(16.dp)) {
        drawCircle(Color(0xFFB0B4BC), radius = size.minDimension * 0.45f)
        drawArc(Color(0xFF5D5F66), startAngle = -90f, sweepAngle = 125f, useCenter = true)
    }
}

@Composable
fun SortSlidersIcon() {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val ys = listOf(0.25f, 0.5f, 0.75f)
        val knobs = listOf(0.70f, 0.32f, 0.60f)
        for (i in 0..2) {
            val y = h * ys[i]
            val kx = w * knobs[i]
            drawLine(Color.White, Offset(w * 0.12f, y), Offset(w * 0.88f, y), strokeWidth = 3f, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(kx, y - h * 0.09f), Offset(kx, y + h * 0.09f), strokeWidth = 3.5f, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun SelectAllIcon() {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        // Outer dashed square + solid inner square
        drawRoundRect(
            Color.White,
            Offset(w * 0.14f, h * 0.14f),
            Size(w * 0.72f, h * 0.72f),
            CornerRadius(2f, 2f),
            style = Stroke(width = 3f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f))
        )
        drawRect(Color.White, Offset(w * 0.32f, h * 0.32f), Size(w * 0.36f, h * 0.36f))
    }
}

@Composable
fun RangeSelectIcon() {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            Color.White.copy(alpha = 0.7f),
            Offset(w * 0.14f, h * 0.14f),
            Size(w * 0.72f, h * 0.72f),
            CornerRadius(2f, 2f),
            style = Stroke(width = 2.8f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f))
        )
        // <-> arrow inside
        drawLine(Color.White, Offset(w * 0.28f, h * 0.5f), Offset(w * 0.72f, h * 0.5f), strokeWidth = 3f)
        drawLine(Color.White, Offset(w * 0.38f, h * 0.38f), Offset(w * 0.26f, h * 0.5f), strokeWidth = 3f)
        drawLine(Color.White, Offset(w * 0.38f, h * 0.62f), Offset(w * 0.26f, h * 0.5f), strokeWidth = 3f)
        drawLine(Color.White, Offset(w * 0.62f, h * 0.38f), Offset(w * 0.74f, h * 0.5f), strokeWidth = 3f)
        drawLine(Color.White, Offset(w * 0.62f, h * 0.62f), Offset(w * 0.74f, h * 0.5f), strokeWidth = 3f)
    }
}

@Composable
fun ActionCopyIcon() {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(Color.White, Offset(w * 0.16f, h * 0.12f), Size(w * 0.48f, h * 0.62f), CornerRadius(4f, 4f), style = Stroke(width = 3f))
        drawRoundRect(Color.White, Offset(w * 0.36f, h * 0.26f), Size(w * 0.48f, h * 0.62f), CornerRadius(4f, 4f), style = Stroke(width = 3f))
    }
}

@Composable
fun ActionMoveIcon() {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(Color.White, Offset(w * 0.12f, h * 0.24f), Size(w * 0.76f, h * 0.58f), CornerRadius(4f, 4f), style = Stroke(width = 3f))
        drawLine(Color.White, Offset(w * 0.32f, h * 0.53f), Offset(w * 0.66f, h * 0.53f), strokeWidth = 3f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.54f, h * 0.41f), Offset(w * 0.67f, h * 0.53f), strokeWidth = 3f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.54f, h * 0.65f), Offset(w * 0.67f, h * 0.53f), strokeWidth = 3f, cap = StrokeCap.Round)
    }
}

@Composable
fun ActionRenameIcon() {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        // Crisp "I-beam / T" cursor icon matching screenshot
        drawLine(Color.White, Offset(w * 0.28f, h * 0.18f), Offset(w * 0.72f, h * 0.18f), strokeWidth = 3.5f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.50f, h * 0.18f), Offset(w * 0.50f, h * 0.82f), strokeWidth = 3.5f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.28f, h * 0.82f), Offset(w * 0.72f, h * 0.82f), strokeWidth = 3.5f, cap = StrokeCap.Round)
    }
}

@Composable
fun MenuCompressIcon() {
    Canvas(modifier = Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(Color.White, Offset(w * 0.16f, h * 0.16f), Size(w * 0.68f, h * 0.68f), CornerRadius(4f, 4f), style = Stroke(width = 3f))
        drawLine(Color.White, Offset(w * 0.50f, h * 0.30f), Offset(w * 0.50f, h * 0.64f), strokeWidth = 3f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.36f, h * 0.52f), Offset(w * 0.50f, h * 0.66f), strokeWidth = 3f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.64f, h * 0.52f), Offset(w * 0.50f, h * 0.66f), strokeWidth = 3f, cap = StrokeCap.Round)
    }
}

@Composable
fun MenuPropertiesIcon() {
    Canvas(modifier = Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        drawCircle(Color.White, radius = w * 0.38f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(width = 3f))
        drawCircle(Color.White, radius = w * 0.055f, center = Offset(w * 0.5f, h * 0.34f))
        drawLine(Color.White, Offset(w * 0.50f, h * 0.46f), Offset(w * 0.50f, h * 0.70f), strokeWidth = 3.5f, cap = StrokeCap.Round)
    }
}
