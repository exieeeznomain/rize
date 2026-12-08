package app.votify.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.votify.mobile.R
import app.votify.mobile.data.PlayerDesign
import app.votify.mobile.player.PlayerUiState
import app.votify.mobile.ui.components.rememberGlassSpec
import app.votify.mobile.ui.components.votifyGlass
import app.votify.mobile.ui.theme.VotifyColors

/** Visual style of the mini-player (Плеер → Мини-плеер settings). */
data class MiniStyle(
    val pillShape: Boolean = true,
    val cornerRadiusDp: Dp? = null,
    val roundCover: Boolean = false,
    val ringProgress: Boolean = false,
    val barProgress: Boolean = true,
    val showLike: Boolean = true,
    val filledPlay: Boolean = true,
    val artworkTint: Boolean = false,
)

private enum class MiniDragDirection { NONE, HORIZONTAL, VERTICAL_DOWN, VERTICAL_UP }

private class MiniSwipeState(
    val offsetX: Animatable<Float, *>,
    val offsetY: Animatable<Float, *>,
)

@Composable
private fun rememberMiniSwipeState(trackId: String): MiniSwipeState {
    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    LaunchedEffect(trackId) {
        offsetY.snapTo(0f)
    }
    return remember(offsetX, offsetY) { MiniSwipeState(offsetX, offsetY) }
}

private fun Modifier.miniPlayerSwipeGesture(
    state: MiniSwipeState,
    scope: kotlinx.coroutines.CoroutineScope,
    swipeThresholdPx: Float,
    dismissThresholdPx: Float,
    onClick: () -> Unit,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    onDismiss: () -> Unit,
): Modifier = this.pointerInput(onSwipeLeft, onSwipeRight, onDismiss, onClick) {
    var totalX = 0f
    var totalY = 0f
    var direction = MiniDragDirection.NONE

    detectDragGestures(
        onDragStart = {
            totalX = 0f
            totalY = 0f
            direction = MiniDragDirection.NONE
        },
        onDragEnd = {
            when (direction) {
                MiniDragDirection.NONE -> onClick()
                MiniDragDirection.VERTICAL_DOWN -> {
                    if (totalY > dismissThresholdPx) {
                        scope.launch {
                            state.offsetY.animateTo(220f, tween(140, easing = FastOutLinearInEasing))
                            onDismiss()
                        }
                    } else {
                        scope.launch {
                            state.offsetY.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 460f))
                        }
                    }
                }
                MiniDragDirection.VERTICAL_UP -> {
                    scope.launch {
                        state.offsetY.animateTo(0f, tween(120, easing = FastOutSlowInEasing))
                        if (totalY < -24f) onClick()
                    }
                }
                MiniDragDirection.HORIZONTAL -> {
                    when {
                        totalX < -swipeThresholdPx -> {
                            scope.launch {
                                state.offsetX.animateTo(-360f, tween(130, easing = FastOutLinearInEasing))
                                onSwipeLeft()
                                state.offsetX.snapTo(240f)
                                state.offsetX.animateTo(0f, spring(dampingRatio = 0.80f, stiffness = 420f))
                            }
                        }
                        totalX > swipeThresholdPx -> {
                            scope.launch {
                                state.offsetX.animateTo(360f, tween(130, easing = FastOutLinearInEasing))
                                onSwipeRight()
                                state.offsetX.snapTo(-240f)
                                state.offsetX.animateTo(0f, spring(dampingRatio = 0.80f, stiffness = 420f))
                            }
                        }
                        else -> {
                            scope.launch {
                                state.offsetX.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 480f))
                            }
                        }
                    }
                }
            }
        },
        onDragCancel = {
            scope.launch {
                state.offsetX.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 480f))
                state.offsetY.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 460f))
            }
        },
        onDrag = { change, dragAmount ->
            change.consume()
            totalX += dragAmount.x
            totalY += dragAmount.y

            if (direction == MiniDragDirection.NONE && (abs(totalX) > 10f || abs(totalY) > 10f)) {
                direction = when {
                    abs(totalX) > abs(totalY) * 1.15f -> MiniDragDirection.HORIZONTAL
                    totalY > 0 -> MiniDragDirection.VERTICAL_DOWN
                    else -> MiniDragDirection.VERTICAL_UP
                }
            }

            when (direction) {
                MiniDragDirection.HORIZONTAL -> {
                    scope.launch {
                        state.offsetX.snapTo((totalX * 0.85f).coerceIn(-260f, 260f))
                    }
                }
                MiniDragDirection.VERTICAL_DOWN -> {
                    scope.launch {
                        state.offsetY.snapTo(totalY.coerceAtLeast(0f))
                    }
                }
                MiniDragDirection.VERTICAL_UP -> {
                    scope.launch {
                        state.offsetY.snapTo((totalY * 0.45f).coerceIn(-40f, 0f))
                    }
                }
                MiniDragDirection.NONE -> Unit
            }
        },
    )
}

/**
 * Docked mini-player from the design: 64dp tall, 8dp side margins, #1E1E1E @ 90% with a
 * #383838 hairline, 44dp artwork, title/artist, ♥ and a 36dp white play/pause disc,
 * 2px progress track along the bottom edge.
 */
@Composable
fun MiniPlayer(
    state: PlayerUiState,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onPlayPause: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSwipeLeft: () -> Unit = {},
    onSwipeRight: () -> Unit = {},
    onDismiss: () -> Unit = {},
    style: MiniStyle = MiniStyle(),
    playerDesign: PlayerDesign = PlayerDesign.Rize,
    /** Источник размытия: по умолчанию фон; передаётся состояние контента, как у панели. */
    hazeState: dev.chrisbanes.haze.HazeState? = null,
    modifier: Modifier = Modifier,
) {
    val track = state.current ?: return
    if (playerDesign == PlayerDesign.Pixel) {
        PixelMiniPlayer(
            state = state,
            isFavorite = isFavorite,
            onClick = onClick,
            onPlayPause = onPlayPause,
            onToggleFavorite = onToggleFavorite,
            onSwipeLeft = onSwipeLeft,
            onSwipeRight = onSwipeRight,
            onDismiss = onDismiss,
            modifier = modifier,
        )
        return
    }
    val shape = if (style.cornerRadiusDp != null) RoundedCornerShape(style.cornerRadiusDp) else RoundedCornerShape(999.dp)
    val tint = if (style.artworkTint) rememberDominantTint(track.cover) else null

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val swipeState = rememberMiniSwipeState(track.id)
    val dismissThresholdPx = with(density) { 32.dp.toPx() }
    val swipeThresholdPx = with(density) { 46.dp.toPx() }

    val coverScale = remember { Animatable(1f) }
    LaunchedEffect(track.id, state.isPlaying) {
        if (state.isPlaying) {
            coverScale.snapTo(0.88f)
            coverScale.animateTo(1f, spring(dampingRatio = 0.52f, stiffness = 420f))
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "miniCoverSpin")
    val coverRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "miniCoverRotation",
    )

    val playScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.92f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 500f),
        label = "miniPlayScale",
    )

    // Единая формула стекла: та же, что у нижней панели.
    val spec = rememberGlassSpec()
    val isGlass = spec.enabled
    val isTransparent = isGlass
    val alphaFraction = if (isTransparent) spec.alphaFraction else 0.92f

    val isDark = app.votify.mobile.ui.theme.LocalVotifyPalette.current.isDark
    val baseBg = tint ?: if (isDark) VotifyColors.SurfaceContainer else VotifyColors.SurfaceContainerLowest
    val borderModifier = if (isDark) {
        if (isTransparent || alphaFraction < 1f) {
            Modifier.border(
                width = 0.5.dp,
                color = Color.White.copy(alpha = spec.borderAlpha),
                shape = shape,
            )
        } else {
            Modifier.border(0.5.dp, VotifyColors.SurfaceContainerHighest.copy(alpha = 0.4f), shape)
        }
    } else {
        Modifier.border(0.5.dp, VotifyColors.BorderSubtle, shape)
    }

    Box(
        modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
            .height(68.dp)
            .graphicsLayer {
                translationX = swipeState.offsetX.value
                translationY = swipeState.offsetY.value
                val alphaY = 1f - (swipeState.offsetY.value / 180f)
                val alphaX = 1f - (abs(swipeState.offsetX.value) / 380f)
                alpha = minOf(alphaY, alphaX).coerceIn(0.15f, 1f)
            }
            .clip(shape)
            // Настоящее матовое стекло — та же формула, что у нижней панели.
            .votifyGlass(
                shape = shape,
                baseColor = baseBg,
                spec = spec,
                hazeState = hazeState ?: LocalHazeState.current,
            )
            .then(borderModifier)
            .clickable(onClick = onClick)
            .miniPlayerSwipeGesture(
                state = swipeState,
                scope = scope,
                swipeThresholdPx = swipeThresholdPx,
                dismissThresholdPx = dismissThresholdPx,
                onClick = onClick,
                onSwipeLeft = onSwipeLeft,
                onSwipeRight = onSwipeRight,
                onDismiss = onDismiss,
            ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(start = 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 52x52 circular cover with slow spin animation when playing (matching rize(3).html)
            Artwork(
                url = track.cover,
                size = 52.dp,
                shape = CircleShape,
                modifier = Modifier
                    .clip(CircleShape)
                    .graphicsLayer {
                        scaleX = coverScale.value
                        scaleY = coverScale.value
                        rotationZ = if (state.isPlaying) coverRotation else 0f
                    },
            )

            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = VotifyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = VotifyColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(8.dp))

            // Action buttons on right: Like button + Clean Play Button
            if (style.showLike) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(R.string.player_favorite),
                        tint = if (isFavorite) Color(0xFFFF3B5C) else VotifyColors.TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
            }

            // Clean Play Button: simple triangle/pause icon matching theme
            IconButton(
                onClick = onPlayPause,
                modifier = Modifier
                    .size(38.dp)
                    .graphicsLayer {
                        scaleX = playScale
                        scaleY = playScale
                    },
            ) {
                if (state.isBuffering && !state.isPlaying) {
                    CircularProgressIndicator(
                        color = VotifyColors.TextPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(if (state.isPlaying) R.string.player_pause else R.string.player_play),
                        tint = VotifyColors.TextPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        // 2px progress line along the bottom edge
        if (style.barProgress) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(VotifyColors.SurfaceContainerHigh),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(state.progress)
                        .fillMaxHeight()
                        .background(VotifyColors.Primary),
                )
            }
        }
    }
}

/** Dominant cover color for the tinted mini-player background. */
@Composable
private fun rememberDominantTint(cover: String?): Color? {
    if (cover.isNullOrBlank()) return null
    val context = androidx.compose.ui.platform.LocalContext.current
    var tint by androidx.compose.runtime.remember(cover) { androidx.compose.runtime.mutableStateOf<Color?>(null) }
    androidx.compose.runtime.LaunchedEffect(cover) {
        runCatching {
            val loader = coil.Coil.imageLoader(context)
            val request = coil.request.ImageRequest.Builder(context).data(cover).size(64).allowHardware(false).build()
            val bitmap = loader.execute(request).drawable?.let { d ->
                (d as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: d.toBitmap()
            }
            tint = bitmap?.let {
                androidx.palette.graphics.Palette.from(it).clearFilters().generate()
                    .dominantSwatch?.let { sw -> Color(sw.rgb).copy(alpha = 0.45f) }
            }
        }
    }
    return tint
}

private data class M3MiniPalette(
    val container: Color = Color(0xFF4A3714),
    val surfaceDark: Color = Color(0xFF59431B),
    val accent: Color = Color(0xFFEDDAB5),
    val onAccent: Color = Color(0xFF3D2B0D),
    val textPrimary: Color = Color(0xFFFFF8EB),
    val textSecondary: Color = Color(0xFFE2D0AE),
    val likeBg: Color = Color(0xFFA9D6BD),
    val likeFg: Color = Color(0xFF1D4230),
)

@Composable
private fun rememberM3MiniPalette(cover: String?): M3MiniPalette {
    val context = androidx.compose.ui.platform.LocalContext.current
    var target by remember(cover) { androidx.compose.runtime.mutableStateOf(M3MiniPalette()) }
    LaunchedEffect(cover) {
        if (cover.isNullOrBlank()) return@LaunchedEffect
        runCatching {
            val loader = coil.Coil.imageLoader(context)
            val request = coil.request.ImageRequest.Builder(context).data(cover).size(48).allowHardware(false).build()
            val bitmap = loader.execute(request).drawable?.let { d ->
                (d as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: d.toBitmap()
            } ?: return@LaunchedEffect
            val p = androidx.palette.graphics.Palette.from(bitmap).clearFilters().generate()
            val rgb = p.vibrantSwatch?.rgb ?: p.mutedSwatch?.rgb ?: p.dominantSwatch?.rgb ?: return@LaunchedEffect
            val hsl = FloatArray(3)
            androidx.core.graphics.ColorUtils.colorToHSL(rgb, hsl)
            val h = hsl[0]
            val baseS = (hsl[1] * 0.85f).coerceIn(0.18f, 0.54f)
            val accS = (hsl[1] * 0.90f).coerceIn(0.28f, 0.66f)
            target = M3MiniPalette(
                container = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, baseS, 0.19f))),
                surfaceDark = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, baseS, 0.25f))),
                accent = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, accS, 0.84f))),
                onAccent = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, baseS, 0.14f))),
                textPrimary = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, baseS.coerceAtMost(0.30f), 0.96f))),
                textSecondary = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, baseS.coerceAtMost(0.35f), 0.78f))),
            )
        }
    }
    return M3MiniPalette(
        container = animateColorAsState(target.container, tween(450), label = "m3Bg").value,
        surfaceDark = animateColorAsState(target.surfaceDark, tween(450), label = "m3Surf").value,
        accent = animateColorAsState(target.accent, tween(450), label = "m3Acc").value,
        onAccent = animateColorAsState(target.onAccent, tween(450), label = "m3OnAcc").value,
        textPrimary = animateColorAsState(target.textPrimary, tween(450), label = "m3Txt").value,
        textSecondary = animateColorAsState(target.textSecondary, tween(450), label = "m3Sub").value,
    )
}

/**
 * Material You 3 Expressive (MU3) MiniPlayer shown automatically when Pixel player style is selected.
 * Features dynamic Material You cover colors, morphing squircle Play/Pause button, mint favorite pill,
 * and an animated M3 wavy progress bar.
 */
@Composable
private fun PixelMiniPlayer(
    state: PlayerUiState,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onPlayPause: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.current ?: return
    val m3 = rememberM3MiniPalette(track.cover)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val swipeState = rememberMiniSwipeState(track.id)
    val dismissThresholdPx = with(density) { 32.dp.toPx() }
    val swipeThresholdPx = with(density) { 46.dp.toPx() }
    val shape = RoundedCornerShape(24.dp)

    val playCorner by animateDpAsState(
        targetValue = if (state.isPlaying) 13.dp else 21.dp,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 420f),
        label = "m3PlayMorph",
    )

    val waveAnim = rememberInfiniteTransition(label = "m3MiniWave")
    val wavePhase by waveAnim.animateFloat(
        initialValue = 0f,
        targetValue = (2f * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "m3MiniWavePhase",
    )
    val waveAmp by animateFloatAsState(
        targetValue = if (state.isPlaying) 2.4f else 0f,
        animationSpec = tween(260),
        label = "m3MiniWaveAmp",
    )

    Box(
        modifier = modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
            .height(72.dp)
            .graphicsLayer {
                translationX = swipeState.offsetX.value
                translationY = swipeState.offsetY.value
                val alphaY = 1f - (swipeState.offsetY.value / 180f)
                val alphaX = 1f - (abs(swipeState.offsetX.value) / 380f)
                alpha = minOf(alphaY, alphaX).coerceIn(0.15f, 1f)
            }
            .clip(shape)
            .background(m3.container)
            .clickable(onClick = onClick)
            .miniPlayerSwipeGesture(
                state = swipeState,
                scope = scope,
                swipeThresholdPx = swipeThresholdPx,
                dismissThresholdPx = dismissThresholdPx,
                onClick = onClick,
                onSwipeLeft = onSwipeLeft,
                onSwipeRight = onSwipeRight,
                onDismiss = onDismiss,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(start = 10.dp, end = 12.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(
                url = track.cover,
                size = 48.dp,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.clip(RoundedCornerShape(14.dp)),
            )

            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                    color = m3.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = m3.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(8.dp))

            // M3 Expressive Favorite Pill
            Surface(
                onClick = onToggleFavorite,
                shape = RoundedCornerShape(16.dp),
                color = if (isFavorite) m3.likeBg else m3.surfaceDark,
                modifier = Modifier.size(width = 38.dp, height = 38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(R.string.player_favorite),
                        tint = if (isFavorite) m3.likeFg else m3.accent,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            // M3 Morphing Squircle Play/Pause Button
            Surface(
                onClick = onPlayPause,
                shape = RoundedCornerShape(playCorner),
                color = m3.accent,
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (state.isBuffering && !state.isPlaying) {
                        CircularProgressIndicator(
                            color = m3.onAccent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(if (state.isPlaying) R.string.player_pause else R.string.player_play),
                            tint = m3.onAccent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }

        // Animated M3 Wavy Progress Bar along bottom edge
        Canvas(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(8.dp)
                .padding(horizontal = 16.dp),
        ) {
            val cy = size.height / 2f
            val progressX = size.width * state.progress.coerceIn(0f, 1f)
            drawLine(
                color = m3.accent.copy(alpha = 0.24f),
                start = Offset(progressX, cy),
                end = Offset(size.width, cy),
                strokeWidth = 4f,
                cap = StrokeCap.Round,
            )
            if (progressX > 2f) {
                val path = Path()
                val steps = 48
                for (i in 0..steps) {
                    val x = progressX * (i.toFloat() / steps)
                    val y = cy + kotlin.math.sin((x / 12f) - wavePhase).toFloat() * waveAmp
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = m3.accent, style = Stroke(width = 4.5f, cap = StrokeCap.Round))
            }
        }
    }
}

