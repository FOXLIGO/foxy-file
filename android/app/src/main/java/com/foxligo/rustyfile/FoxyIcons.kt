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
                    // Silver hard-drive body + green LED
                    drawRoundRect(Color(0xFFD5D7DC), Offset(w * 0.08f, h * 0.08f), Size(w * 0.84f, h * 0.78f), CornerRadius(6f, 6f))
                    drawRoundRect(Color(0xFFB3B7C0), Offset(w * 0.08f, h * 0.72f), Size(w * 0.84f, h * 0.22f), CornerRadius(5f, 5f))
                    drawCircle(Color(0xFF66BB6A), radius = w * 0.055f, center = Offset(w * 0.2f, h * 0.83f))
                }
                TileIconKind.SD_CARD -> {
                    // SD Card silhouette with notch & gold pins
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
                    // Pendrive / USB flash stick
                    drawRoundRect(Color(0xFFB0BEC5), Offset(w * 0.3f, h * 0.08f), Size(w * 0.4f, h * 0.24f), CornerRadius(3f, 3f))
                    drawRoundRect(Color(0xFF1E88E5), Offset(w * 0.22f, h * 0.3f), Size(w * 0.56f, h * 0.62f), CornerRadius(8f, 8f))
                    drawCircle(Color.White, radius = w * 0.06f, center = Offset(w * 0.5f, h * 0.78f))
                }
                TileIconKind.DOWNLOADS -> {
                    // Warm folder with blue download circle
                    drawRoundRect(Color(0xFFD7A56B), Offset(w * 0.12f, h * 0.18f), Size(w * 0.78f, h * 0.68f), CornerRadius(8f, 8f))
                    drawCircle(Color(0xFF2B8CBE), radius = w * 0.22f, center = Offset(w * 0.36f, h * 0.58f))
                    drawLine(Color.White, Offset(w * 0.36f, h * 0.46f), Offset(w * 0.36f, h * 0.68f), strokeWidth = 4f, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(w * 0.27f, h * 0.60f), Offset(w * 0.36f, h * 0.69f), strokeWidth = 4f, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(w * 0.45f, h * 0.60f), Offset(w * 0.36f, h * 0.69f), strokeWidth = 4f, cap = StrokeCap.Round)
                }
                TileIconKind.ANALYZER -> {
                    // Pie chart
                    drawCircle(Color(0xFFD5D7DC), radius = w * 0.42f, center = Offset(w * 0.5f, h * 0.5f))
                    drawArc(Color(0xFF5D5F66), startAngle = -90f, sweepAngle = 125f, useCenter = true, topLeft = Offset(w * 0.08f, h * 0.08f), size = Size(w * 0.84f, h * 0.84f))
                }
                TileIconKind.IMAGES -> {
                    // Purple frame with mountains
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
                    // Teal double eighth-note
                    drawCircle(Color(0xFF00796B), radius = w * 0.11f, center = Offset(w * 0.26f, h * 0.75f))
                    drawCircle(Color(0xFF00796B), radius = w * 0.11f, center = Offset(w * 0.66f, h * 0.66f))
                    drawLine(Color(0xFF00796B), Offset(w * 0.35f, h * 0.74f), Offset(w * 0.35f, h * 0.20f), strokeWidth = 5.5f)
                    drawLine(Color(0xFF00796B), Offset(w * 0.75f, h * 0.65f), Offset(w * 0.75f, h * 0.14f), strokeWidth = 5.5f)
                    drawLine(Color(0xFF00796B), Offset(w * 0.35f, h * 0.20f), Offset(w * 0.75f, h * 0.14f), strokeWidth = 7f)
                }
                TileIconKind.VIDEOS -> {
                    // Red filmstrip
                    drawRoundRect(Color(0xFFA52724), Offset(w * 0.2f, h * 0.12f), Size(w * 0.6f, h * 0.76f), CornerRadius(5f, 5f), style = Stroke(width = 5f))
                    drawLine(Color(0xFFA52724), Offset(w * 0.2f, h * 0.38f), Offset(w * 0.8f, h * 0.38f), strokeWidth = 4f)
                    drawLine(Color(0xFFA52724), Offset(w * 0.2f, h * 0.62f), Offset(w * 0.8f, h * 0.62f), strokeWidth = 4f)
                }
                TileIconKind.DOCUMENTS -> {
                    // Blue document lines
                    val yOffsets = listOf(0.22f, 0.40f, 0.58f, 0.76f)
                    for ((i, yf) in yOffsets.withIndex()) {
                        val end = if (i == 3) 0.58f else 0.82f
                        drawLine(Color(0xFF1976D2), Offset(w * 0.18f, h * yf), Offset(w * end, h * yf), strokeWidth = 6f, cap = StrokeCap.Round)
                    }
                }
                TileIconKind.APPS -> {
                    // Green Android bot head & body
                    drawArc(Color(0xFF7CB342), startAngle = 180f, sweepAngle = 180f, useCenter = true, topLeft = Offset(w * 0.26f, h * 0.16f), size = Size(w * 0.48f, h * 0.36f))
                    drawRoundRect(Color(0xFF7CB342), Offset(w * 0.26f, h * 0.38f), Size(w * 0.48f, h * 0.40f), CornerRadius(4f, 4f))
                    drawLine(Color(0xFF7CB342), Offset(w * 0.16f, h * 0.40f), Offset(w * 0.16f, h * 0.68f), strokeWidth = 6f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF7CB342), Offset(w * 0.84f, h * 0.40f), Offset(w * 0.84f, h * 0.68f), strokeWidth = 6f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF7CB342), Offset(w * 0.38f, h * 0.78f), Offset(w * 0.38f, h * 0.92f), strokeWidth = 6f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF7CB342), Offset(w * 0.62f, h * 0.78f), Offset(w * 0.62f, h * 0.92f), strokeWidth = 6f, cap = StrokeCap.Round)
                }
                TileIconKind.NEW_FILES -> {
                    // Slate blue clock
                    drawCircle(Color(0xFF78909C), radius = w * 0.38f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(width = 5.5f))
                    drawLine(Color(0xFF78909C), Offset(w * 0.5f, h * 0.5f), Offset(w * 0.5f, h * 0.28f), strokeWidth = 5f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF78909C), Offset(w * 0.5f, h * 0.5f), Offset(w * 0.66f, h * 0.62f), strokeWidth = 5f, cap = StrokeCap.Round)
                }
                TileIconKind.REMOTE -> {
                    // Brown monitor
                    drawRoundRect(Color(0xFF8D5B4C), Offset(w * 0.14f, h * 0.18f), Size(w * 0.72f, h * 0.50f), CornerRadius(6f, 6f), style = Stroke(width = 5.5f))
                    drawLine(Color(0xFF8D5B4C), Offset(w * 0.35f, h * 0.84f), Offset(w * 0.65f, h * 0.84f), strokeWidth = 6f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF8D5B4C), Offset(w * 0.50f, h * 0.68f), Offset(w * 0.50f, h * 0.84f), strokeWidth = 6f)
                }
                TileIconKind.ACCESS_DEVICES -> {
                    // Monitor + Phone + transfer arrow
                    drawRoundRect(Color(0xFF455A64), Offset(w * 0.08f, h * 0.22f), Size(w * 0.54f, h * 0.42f), CornerRadius(5f, 5f), style = Stroke(width = 4.5f))
                    drawRoundRect(Color(0xFF2E7D32), Offset(w * 0.66f, h * 0.28f), Size(w * 0.26f, h * 0.52f), CornerRadius(5f, 5f), style = Stroke(width = 4.5f))
                    drawLine(Color(0xFF2E7D32), Offset(w * 0.34f, h * 0.43f), Offset(w * 0.58f, h * 0.43f), strokeWidth = 4f, cap = StrokeCap.Round)
                }
            }
        }
    }
}
