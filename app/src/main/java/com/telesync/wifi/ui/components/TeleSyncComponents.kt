package com.telesync.wifi.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import com.telesync.wifi.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.telesync.wifi.ui.formatCount
import com.telesync.wifi.ui.formatDurationMs
import com.telesync.wifi.ui.theme.TeleSyncRadius
import com.telesync.wifi.ui.theme.TeleSyncThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val videoDecodeSemaphore = Semaphore(3)
private val imageDecodeSemaphore = Semaphore(6)

private data class CachedMediaThumb(
    val bitmap: ImageBitmap?,
    val durationMs: Long = 0L
)

private object ThumbnailCache {
    private val cache = object : LruCache<String, CachedMediaThumb>(140) {}

    fun get(key: String): CachedMediaThumb? = cache.get(key)
    fun put(key: String, value: CachedMediaThumb) {
        cache.put(key, value)
    }
}

private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.preScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.preScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}

private fun decodeSampledBitmapWithExif(path: String, reqSize: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, opts)
    if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
    var sample = 1
    while (opts.outWidth / sample > reqSize * 2 || opts.outHeight / sample > reqSize * 2) {
        sample *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    val raw = BitmapFactory.decodeFile(path, decodeOpts) ?: return null
    val orientation = runCatching {
        ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    return applyExifOrientation(raw, orientation)
}

private suspend fun loadThumbnailData(
    context: Context,
    uriString: String,
    mimeType: String,
    sizePx: Int
): CachedMediaThumb = withContext(Dispatchers.IO) {
    if (!mimeType.startsWith("image/") && !mimeType.startsWith("video/")) {
        return@withContext CachedMediaThumb(null, 0L)
    }
    val cacheKey = "$uriString@$sizePx"
    ThumbnailCache.get(cacheKey)?.let { return@withContext it }

    val uri = Uri.parse(uriString)
    var durationMs = 0L
    val bmp: Bitmap? = runCatching {
        when {
            uri.scheme == "file" -> {
                val path = uri.path ?: return@runCatching null
                val file = File(path)
                if (!file.exists()) return@runCatching null
                if (mimeType.startsWith("image/")) {
                    imageDecodeSemaphore.withPermit {
                        decodeSampledBitmapWithExif(path, sizePx)
                    }
                } else {
                    videoDecodeSemaphore.withPermit {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(path)
                            durationMs = retriever
                                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                ?.toLongOrNull() ?: 0L
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                retriever.getScaledFrameAtTime(
                                    -1,
                                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                    sizePx,
                                    sizePx
                                )
                            } else {
                                retriever.frameAtTime
                            }
                        } finally {
                            runCatching { retriever.release() }
                        }
                    }
                }
            }
            mimeType.startsWith("video/") -> {
                videoDecodeSemaphore.withPermit {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        durationMs = retriever
                            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            retriever.getScaledFrameAtTime(
                                -1,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                sizePx,
                                sizePx
                            )
                        } else {
                            retriever.frameAtTime
                        }
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                imageDecodeSemaphore.withPermit {
                    context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
                }
            }
            else -> {
                imageDecodeSemaphore.withPermit {
                    val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    } ?: return@withPermit null
                    val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                    } ?: ExifInterface.ORIENTATION_NORMAL
                    applyExifOrientation(raw, orientation)
                }
            }
        }
    }.getOrNull()

    val result = CachedMediaThumb(bmp?.asImageBitmap(), durationMs)
    ThumbnailCache.put(cacheKey, result)
    result
}

@Composable
fun MediaThumbnail(
    uriString: String,
    fileName: String,
    mimeType: String,
    modifier: Modifier = Modifier,
    size: Dp? = 42.dp,
    cornerRadius: Dp = TeleSyncRadius.Thumb,
    showDurationOverlay: Boolean = false
) {
    val context = LocalContext.current
    val c = TeleSyncThemeTokens.colors
    val isVideo = mimeType.startsWith("video/")
    val isImage = mimeType.startsWith("image/")
    val ext = remember(fileName) {
        fileName.substringAfterLast('.', "").uppercase(Locale.US).take(4)
    }
    val isPdf = ext == "PDF" || mimeType.contains("pdf", ignoreCase = true)
    val isArchive = ext in setOf("ZIP", "RAR", "7Z", "TAR", "GZ") || mimeType.contains("zip", ignoreCase = true)

    val sizePx = if (size == null || size > 64.dp) 360 else 160
    val cacheKey = remember(uriString, sizePx) { "$uriString@$sizePx" }
    val cachedThumb = remember(cacheKey) { ThumbnailCache.get(cacheKey) }
    val thumbData by produceState(
        initialValue = cachedThumb ?: CachedMediaThumb(null),
        cacheKey,
        mimeType
    ) {
        if (cachedThumb == null) {
            value = loadThumbnailData(context, uriString, mimeType, sizePx = sizePx)
        }
    }

    val (bgColor, borderColor, iconTint, fallbackIcon) = when {
        isPdf -> Quad(c.statusErrorTint, c.statusErrorBorder, c.statusError, Icons.Rounded.Description)
        isArchive -> Quad(c.bgSubtle, c.borderHairline, c.textSecondary, Icons.Rounded.Archive)
        isImage -> Quad(c.brandTint, c.brandBorder, c.brandPrimary, Icons.Rounded.Image)
        isVideo -> Quad(c.brandTint, c.brandBorder, c.brandPrimary, Icons.Rounded.Videocam)
        else -> Quad(c.bgSubtle, c.borderHairline, c.textSecondary, Icons.Rounded.Description)
    }

    val sizeModifier = if (size != null) modifier.size(size) else modifier
    val showBorder = thumbData.bitmap == null

    Box(
        modifier = sizeModifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(bgColor)
            .then(
                if (showBorder) {
                    Modifier.border(1.dp, borderColor, RoundedCornerShape(cornerRadius))
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(
            targetState = thumbData.bitmap,
            animationSpec = tween(220),
            label = "thumbFade"
        ) { bmp ->
            if (bmp != null) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        bitmap = bmp,
                        contentDescription = fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isVideo) {
                        val durLabel = formatDurationMs(thumbData.durationMs)
                        if (showDurationOverlay && durLabel.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xBF0B0F14),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = durLabel,
                                        style = TeleSyncThemeTokens.typography.monoCompact.copy(fontSize = 9.5.sp),
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = Color(0x990B0F14),
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(20.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = fallbackIcon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(if (size != null && size <= 46.dp) 16.dp else 22.dp)
                    )
                    if (ext.isNotBlank() && !isImage && !isVideo) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = ext,
                            style = TeleSyncThemeTokens.typography.monoCompact.copy(
                                fontSize = if (size != null && size <= 46.dp) 9.sp else 11.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = iconTint,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MediaPreview16x9(
    uriString: String,
    fileName: String,
    mimeType: String,
    modifier: Modifier = Modifier
) {
    MediaThumbnail(
        uriString = uriString,
        fileName = fileName,
        mimeType = mimeType,
        size = null,
        cornerRadius = TeleSyncRadius.LG,
        showDurationOverlay = true,
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
    )
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
fun TeleSyncBrandMark(modifier: Modifier = Modifier) {
    val c = TeleSyncThemeTokens.colors
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color.White)
            .border(1.dp, c.borderHairline, RoundedCornerShape(9.dp)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_launcher_foreground),
            contentDescription = "Tele Cloud",
            modifier = Modifier
                .size(34.dp)
                .graphicsLayer {
                    scaleX = 1.18f
                    scaleY = 1.18f
                }
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    textColor: Color,
    backgroundColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    isPulsing: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(TeleSyncRadius.Pill),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (dotColor != null) {
                PulsingDot(color = dotColor, isActive = isPulsing, size = 6.dp)
            }
            Text(
                text = label,
                style = TeleSyncThemeTokens.typography.labelPill,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false
            )
        }
    }
}

@Composable
fun CompactBadge(
    label: String,
    textColor: Color,
    backgroundColor: Color,
    borderColor: Color? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(TeleSyncRadius.Pill),
        color = backgroundColor,
        border = borderColor?.let { BorderStroke(1.dp, it) }
    ) {
        Text(
            text = label,
            style = TeleSyncThemeTokens.typography.labelPill.copy(fontSize = 10.5.sp),
            color = textColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun TrustDestinationPill(
    channelTitle: String,
    isVerified: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TeleSyncThemeTokens.colors
    val label = if (channelTitle.isNotBlank()) "→ Private: $channelTitle" else "→ Pick channel"
    Surface(
        modifier = modifier.bouncyClickable(onClick = onClick),
        shape = RoundedCornerShape(TeleSyncRadius.Pill),
        color = c.bgSurface,
        border = BorderStroke(1.dp, c.borderHairline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = null,
                tint = c.brandPrimary,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = TeleSyncThemeTokens.typography.labelPill,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (isVerified) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = "Verified destination",
                    tint = c.statusSuccess,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
fun HairlineGroupSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = TeleSyncRadius.LG,
    backgroundColor: Color = TeleSyncThemeTokens.colors.bgSurface,
    borderColor: Color = TeleSyncThemeTokens.colors.borderHairline,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = TeleSyncThemeTokens.colors.borderHairline
    )
}

@Composable
fun SegmentedTabTrack(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    highlightColorAtIndex: ((Int) -> Color?)? = null
) {
    val c = TeleSyncThemeTokens.colors
    val haptic = LocalHapticFeedback.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TeleSyncRadius.MD),
        color = c.bgSubtle,
        border = BorderStroke(1.dp, c.borderHairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val customTint = highlightColorAtIndex?.invoke(index)
                val textColor = when {
                    selected && customTint != null -> customTint
                    selected -> c.textPrimary
                    customTint != null -> customTint
                    else -> c.textSecondary
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable {
                            if (!selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(index)
                            }
                        },
                    shape = RoundedCornerShape(9.dp),
                    color = if (selected) c.bgSurface else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, c.borderHairline) else null
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = TeleSyncThemeTokens.typography.labelPill.copy(fontSize = 11.5.sp),
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VaultToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val c = TeleSyncThemeTokens.colors
    val haptic = LocalHapticFeedback.current
    val trackColor by animateColorAsState(
        targetValue = if (checked) c.brandPrimary else c.borderStrong,
        animationSpec = tween(180),
        label = "toggleTrack"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.75f),
        label = "toggleThumb"
    )

    Box(
        modifier = modifier
            .size(width = 44.dp, height = 26.dp)
            .clip(RoundedCornerShape(TeleSyncRadius.Pill))
            .background(if (enabled) trackColor else trackColor.copy(alpha = 0.45f))
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

@Composable
fun HeroSyncRing(
    progress: Float,
    isIndeterminate: Boolean,
    indicatorColor: Color,
    haloColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 118.dp,
    strokeWidth: Dp = 7.dp,
    centerContent: @Composable () -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(550, easing = FastOutSlowInEasing),
        label = "heroRingProgress"
    )
    // Only run an infinite transition when actually indeterminate (saves 120Hz redraws during page swipes)
    val spinAngle = if (isIndeterminate) {
        val infinite = rememberInfiniteTransition(label = "heroRingSpin")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "heroSpinAngle"
        ).value
    } else 0f

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        // Soft ambient radial halo
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        haloColor.copy(alpha = if (c.isDark) 0.20f else 0.14f),
                        haloColor.copy(alpha = 0f)
                    )
                )
            )
        }
        // Concentric ring arc
        Canvas(
            modifier = Modifier
                .size(size - 14.dp)
                .padding(strokeWidth / 2)
        ) {
            val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = c.ringTrack,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke
            )
            if (isIndeterminate) {
                drawArc(
                    color = indicatorColor,
                    startAngle = spinAngle - 90f,
                    sweepAngle = 100f,
                    useCenter = false,
                    style = stroke
                )
            } else if (animatedProgress > 0.005f) {
                drawArc(
                    color = indicatorColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    style = stroke
                )
            }
        }
        centerContent()
    }
}

@Composable
fun SheetDragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 4.dp)
                .clip(RoundedCornerShape(TeleSyncRadius.Pill))
                .background(TeleSyncThemeTokens.colors.borderStrong)
        )
    }
}

fun Modifier.bouncyClickable(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.68f),
        label = "pressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

@Composable
fun PulsingDot(
    color: Color,
    isActive: Boolean,
    size: Dp = 7.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.size(size * 1.6f),
        contentAlignment = Alignment.Center
    ) {
        if (isActive) {
            val transition = rememberInfiniteTransition(label = "pulse")
            val pulseScale by transition.animateFloat(
                initialValue = 0.9f,
                targetValue = 1.85f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1200, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "pulseScale"
            )
            val pulseAlpha by transition.animateFloat(
                initialValue = 0.45f,
                targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1200, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "pulseAlpha"
            )
            Box(
                modifier = Modifier
                    .size(size)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                        alpha = pulseAlpha
                    }
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
fun AnimatedStatNumber(
    target: Int,
    style: TextStyle,
    color: Color = TeleSyncThemeTokens.colors.textPrimary
) {
    val animated by animateIntAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "statNumber"
    )
    Text(
        text = formatCount(animated),
        style = style.copy(fontFeatureSettings = "tnum"),
        color = color,
        maxLines = 1,
        softWrap = false
    )
}
