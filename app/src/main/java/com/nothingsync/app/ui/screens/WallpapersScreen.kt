package com.nothingsync.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nothingsync.app.data.NothingWallpaper
import com.nothingsync.app.data.WallpaperRepository
import com.nothingsync.app.data.WallpaperTarget
import com.nothingsync.app.ui.components.NothingBadge
import com.nothingsync.app.ui.components.NothingCard
import com.nothingsync.app.ui.components.NothingSectionHeader
import com.nothingsync.app.ui.theme.NothingColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun WallpapersScreen(
    wallpapers: List<NothingWallpaper>,
    isLoadingCatalog: Boolean,
    catalogError: String?,
    downloadedIds: Set<String>,
    downloadingId: String?,
    downloadProgress: Float,
    wallpaperRepository: WallpaperRepository,
    onRefreshCatalog: () -> Unit,
    onDownloadOnly: (NothingWallpaper) -> Unit,
    onApplyWallpaper: (NothingWallpaper, WallpaperTarget) -> Unit,
    onSaveToGallery: (NothingWallpaper) -> Unit
) {
    var selectedFilter by remember { mutableStateOf("ALL") }
    var previewingWallpaper by remember { mutableStateOf<NothingWallpaper?>(null) }

    val categories = remember(wallpapers) {
        val cats = wallpapers.map { it.category }.distinct()
        listOf("ALL") + cats + listOf("SAVED")
    }

    val filtered = remember(wallpapers, selectedFilter, downloadedIds) {
        when (selectedFilter) {
            "ALL" -> wallpapers
            "SAVED" -> wallpapers.filter { it.id in downloadedIds }
            else -> wallpapers.filter { it.category.equals(selectedFilter, ignoreCase = true) }
        }
    }

    previewingWallpaper?.let { item ->
        val isDownloaded = item.id in downloadedIds
        val isDownloading = downloadingId == item.id
        WallpaperPreviewDialog(
            wallpaper = item,
            isDownloaded = isDownloaded,
            isDownloading = isDownloading,
            downloadProgress = if (isDownloading) downloadProgress else 0f,
            wallpaperRepository = wallpaperRepository,
            onDismiss = { previewingWallpaper = null },
            onDownload = { onDownloadOnly(item) },
            onApply = { target -> onApplyWallpaper(item, target) },
            onSaveGallery = { onSaveToGallery(item) }
        )
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier
            .fillMaxSize()
            .background(NothingColors.Background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Banner Card
        item(span = { GridItemSpan(2) }, key = "walls_header_card") {
            NothingCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        NothingSectionHeader(title = "NOTHING CLOUD WALLPAPERS")
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Full-resolution Nothing OS wallpapers hosted on GitHub — downloaded only when you tap.",
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = NothingColors.TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        onClick = onRefreshCatalog,
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.Background,
                        border = BorderStroke(1.dp, NothingColors.BorderStrong)
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isLoadingCatalog) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = NothingColors.NothingRed
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Refresh wallpapers",
                                    tint = NothingColors.TextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Category filter chips
        item(span = { GridItemSpan(2) }, key = "walls_filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories) { cat ->
                    val selected = cat == selectedFilter
                    Surface(
                        onClick = { selectedFilter = cat },
                        shape = RoundedCornerShape(20.dp),
                        color = if (selected) NothingColors.TextPrimary else NothingColors.CardSurface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) NothingColors.TextPrimary else NothingColors.Border
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(NothingColors.NothingRed)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = cat,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 1.sp,
                                color = if (selected) NothingColors.Background else NothingColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        if (catalogError != null && wallpapers.isEmpty()) {
            item(span = { GridItemSpan(2) }, key = "walls_error") {
                NothingCard(borderColor = NothingColors.NothingRed) {
                    Text(
                        text = "COULD NOT LOAD WALLPAPER CATALOG",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = NothingColors.NothingRed
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = catalogError,
                        fontSize = 12.sp,
                        color = NothingColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        onClick = onRefreshCatalog,
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.NothingRed
                    ) {
                        Text(
                            text = "RETRY",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = NothingColors.TextPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        } else if (isLoadingCatalog && wallpapers.isEmpty()) {
            item(span = { GridItemSpan(2) }, key = "walls_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.dp,
                        color = NothingColors.NothingRed
                    )
                }
            }
        } else if (filtered.isEmpty()) {
            item(span = { GridItemSpan(2) }, key = "walls_empty") {
                NothingCard {
                    Text(
                        text = "NO WALLPAPERS IN THIS FILTER YET",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = NothingColors.TextPrimary
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { wallpaper ->
                WallpaperGridTile(
                    wallpaper = wallpaper,
                    isDownloaded = wallpaper.id in downloadedIds,
                    isDownloading = downloadingId == wallpaper.id,
                    downloadProgress = if (downloadingId == wallpaper.id) downloadProgress else 0f,
                    wallpaperRepository = wallpaperRepository,
                    onClick = { previewingWallpaper = wallpaper }
                )
            }
        }

        item(span = { GridItemSpan(2) }, key = "walls_bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun WallpaperGridTile(
    wallpaper: NothingWallpaper,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    downloadProgress: Float,
    wallpaperRepository: WallpaperRepository,
    onClick: () -> Unit
) {
    val thumbBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = wallpaper.id) {
        value = wallpaperRepository.loadThumbnailBitmap(wallpaper)?.asImageBitmap()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(14.dp))
            .background(NothingColors.CardSurface)
            .border(
                1.dp,
                if (isDownloaded) NothingColors.StatusGreen else NothingColors.Border,
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
    ) {
        val bmp = thumbBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = wallpaper.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = NothingColors.BorderStrong
                )
            }
        }

        // Top badges
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NothingBadge(
                text = wallpaper.resolution,
                textColor = NothingColors.TextPrimary,
                backgroundColor = Color(0xBB0A0A0A)
            )
            if (isDownloaded) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Downloaded",
                    tint = NothingColors.StatusGreen,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Bottom gradient label
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xE60A0A0A))
                    )
                )
                .padding(10.dp)
        ) {
            Column {
                Text(
                    text = wallpaper.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = NothingColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${wallpaper.series} • ${wallpaper.sizeKb} KB",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    color = NothingColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isDownloading) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = NothingColors.NothingRed,
                        trackColor = NothingColors.Border
                    )
                }
            }
        }
    }
}

@Composable
private fun WallpaperPreviewDialog(
    wallpaper: NothingWallpaper,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    downloadProgress: Float,
    wallpaperRepository: WallpaperRepository,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onApply: (WallpaperTarget) -> Unit,
    onSaveGallery: () -> Unit
) {
    val previewBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = wallpaper.id,
        key2 = isDownloaded
    ) {
        value = withContext(Dispatchers.IO) {
            val fullFile = wallpaperRepository.getDownloadedFile(wallpaper)
            if (isDownloaded && fullFile.exists()) {
                BitmapFactory.decodeFile(fullFile.absolutePath)?.asImageBitmap()
            } else {
                wallpaperRepository.loadThumbnailBitmap(wallpaper)?.asImageBitmap()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(NothingColors.Background)
        ) {
            val bmp = previewBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = wallpaper.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Top bar with Close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xCC0A0A0A), Color.Transparent))
                    )
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = wallpaper.title.uppercase(),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        letterSpacing = 1.4.sp,
                        color = NothingColors.TextPrimary
                    )
                    Text(
                        text = "${wallpaper.series} • ${wallpaper.resolution} • ${if (isDownloaded) "FULL-RES READY" else "${wallpaper.sizeKb} KB"}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = NothingColors.TextSecondary
                    )
                }

                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = Color(0xBB0A0A0A),
                    border = BorderStroke(1.dp, NothingColors.BorderStrong)
                ) {
                    Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close preview",
                            tint = NothingColors.TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Bottom Action Sheet
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xF20A0A0A), NothingColors.Background))
                    )
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isDownloading) {
                    LinearProgressIndicator(
                        progress = { downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = NothingColors.NothingRed,
                        trackColor = NothingColors.Border
                    )
                    Text(
                        text = "DOWNLOADING FULL RESOLUTION (${(downloadProgress * 100).toInt()}%)...",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = NothingColors.TextPrimary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = { onApply(WallpaperTarget.HOME) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.CardSurface,
                        border = BorderStroke(1.dp, NothingColors.BorderStrong)
                    ) {
                        Text(
                            text = "HOME",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = NothingColors.TextPrimary,
                            modifier = Modifier.padding(vertical = 11.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                    Surface(
                        onClick = { onApply(WallpaperTarget.LOCK) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.CardSurface,
                        border = BorderStroke(1.dp, NothingColors.BorderStrong)
                    ) {
                        Text(
                            text = "LOCK",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = NothingColors.TextPrimary,
                            modifier = Modifier.padding(vertical = 11.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                    Surface(
                        onClick = { onApply(WallpaperTarget.BOTH) },
                        modifier = Modifier.weight(1.2f),
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.NothingRed
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Wallpaper,
                                contentDescription = null,
                                tint = NothingColors.TextPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "APPLY BOTH",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = NothingColors.TextPrimary
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isDownloaded) {
                        Surface(
                            onClick = onDownload,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = NothingColors.CardElevated,
                            border = BorderStroke(1.dp, NothingColors.Border)
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = NothingColors.TextPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "DOWNLOAD FULL-RES",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    color = NothingColors.TextPrimary
                                )
                            }
                        }
                    }
                    Surface(
                        onClick = onSaveGallery,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = NothingColors.CardElevated,
                        border = BorderStroke(1.dp, NothingColors.Border)
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SaveAlt,
                                contentDescription = null,
                                tint = NothingColors.TextPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "SAVE TO GALLERY",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = NothingColors.TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}
