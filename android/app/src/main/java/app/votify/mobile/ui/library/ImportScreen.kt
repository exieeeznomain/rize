package app.votify.mobile.ui.library

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.R
import app.votify.mobile.data.Track
import app.votify.mobile.data.YandexMusicParser
import app.votify.mobile.ui.components.Artwork
import app.votify.mobile.ui.components.pluralTracks
import app.votify.mobile.ui.components.rememberVotifyHaptic
import app.votify.mobile.ui.theme.LocalVotifyPalette
import app.votify.mobile.ui.theme.VotifyColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PREVIEW_LIMIT = 30
private val ImportCrimson = Color(0xFFFF2438)

private enum class OrbitService(val brandColor: Color) {
    SPOTIFY(Color(0xFF1DB954)),
    YANDEX(Color(0xFFFFCC00)),
    SOUNDCLOUD(Color(0xFFFF5500)),
    DEEZER(Color(0xFFA238FF)),
    YOUTUBE(Color(0xFFFF0033)),
    APPLE(Color(0xFFFA243C)),
}

@Composable
fun ImportScreen(
    viewModel: ImportViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = rememberVotifyHaptic()

    val isDark = LocalVotifyPalette.current.isDark
    val bg = if (isDark) Color(0xFF000000) else VotifyColors.SurfaceBase
    val cardBg = if (isDark) Color(0xFF101015) else VotifyColors.SurfaceContainerLow
    val cardElevated = if (isDark) Color(0xFF181820) else VotifyColors.SurfaceContainer
    val textPrimary = if (isDark) Color.White else VotifyColors.TextPrimary
    val textMuted = if (isDark) Color(0xFF8E8E98) else VotifyColors.TextMuted

    val localFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (!uris.isNullOrEmpty()) {
            viewModel.importLocalTracks(uris, context)
        }
    }

    val activeService = remember(state.url) {
        val u = state.url.lowercase().trim()
        when {
            u.isBlank() -> null
            YandexMusicParser.isYandexMusicUrl(u) -> OrbitService.YANDEX
            "spotify" in u -> OrbitService.SPOTIFY
            "soundcloud" in u -> OrbitService.SOUNDCLOUD
            "deezer" in u -> OrbitService.DEEZER
            "youtube" in u || "youtu.be" in u -> OrbitService.YOUTUBE
            "music.apple" in u -> OrbitService.APPLE
            else -> null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        if (isDark) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to (activeService?.brandColor ?: ImportCrimson).copy(alpha = 0.12f),
                                0.65f to bg.copy(alpha = 0.6f),
                                1.0f to bg,
                            ),
                        ),
                    ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(bottom = contentPadding.calculateBottomPadding() + 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Minimal Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.nav_back),
                        tint = textPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    text = "Импорт",
                    style = MaterialTheme.typography.titleLarge,
                    color = textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                )
            }

            Spacer(Modifier.height(10.dp))

            // Orbital Ring of Real Streaming Brand Icons
            StreamingServicesOrbit(
                activeService = activeService,
                isDark = isDark,
                centerBg = cardBg,
                centerIconTint = textPrimary,
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = "Перенесите музыку",
                style = MaterialTheme.typography.headlineSmall,
                color = textPrimary,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 23.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )

            Spacer(Modifier.height(22.dp))

            // Single Minimal URL Input Field
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cardBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(54.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Link,
                        contentDescription = null,
                        tint = activeService?.brandColor ?: textMuted,
                        modifier = Modifier.size(19.dp),
                    )
                    BasicTextField(
                        value = state.url,
                        onValueChange = viewModel::onUrlChange,
                        singleLine = true,
                        cursorBrush = SolidColor(textPrimary),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.5.sp,
                            color = textPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                        decorationBox = { innerTextField ->
                            if (state.url.isEmpty()) {
                                Text(
                                    text = "Вставьте ссылку на плейлист или трек",
                                    color = textMuted.copy(alpha = 0.78f),
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        },
                    )
                    if (state.url.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.onUrlChange("") },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Очистить",
                                tint = textMuted,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    } else {
                        IconButton(
                            onClick = {
                                val clipMgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val clipText = clipMgr?.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                                if (!clipText.isNullOrBlank()) {
                                    haptic()
                                    viewModel.onUrlChange(clipText)
                                }
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentPaste,
                                contentDescription = "Вставить",
                                tint = textMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Primary Import CTA
            val canSubmit = state.url.isNotBlank() && !state.loading
            Surface(
                onClick = {
                    if (canSubmit) {
                        haptic()
                        viewModel.import()
                    }
                },
                shape = RoundedCornerShape(18.dp),
                color = if (canSubmit) ImportCrimson else cardBg,
                contentColor = if (canSubmit) Color.White else textMuted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(50.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (state.loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = textPrimary,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Загрузка…",
                            color = textPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        Text(
                            text = "Импортировать",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (state.error != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = state.error.orEmpty(),
                    color = if (isDark) Color(0xFFFF7A85) else Color(0xFFC81E2E),
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                )
            }

            Spacer(Modifier.height(14.dp))

            // Minimal Local Audio Files Button
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = cardBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable {
                        haptic()
                        localFilePicker.launch(arrayOf("audio/*", "application/ogg"))
                    },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = textPrimary,
                            modifier = Modifier.size(19.dp),
                        )
                        Text(
                            text = "Локальные файлы",
                            color = textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                        )
                    }
                    Text(
                        text = "MP3 · FLAC · WAV",
                        color = textMuted,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            // Minimal Preview & Save Results
            if (state.tracks.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Найдено",
                            style = MaterialTheme.typography.titleMedium,
                            color = textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                        )
                        Text(
                            text = pluralTracks(state.tracks.size),
                            color = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = cardBg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = cardElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    BasicTextField(
                                        value = state.name,
                                        onValueChange = viewModel::onNameChange,
                                        singleLine = true,
                                        cursorBrush = SolidColor(textPrimary),
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 14.sp,
                                            color = textPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }

                            Spacer(Modifier.height(12.dp))

                            state.tracks.take(PREVIEW_LIMIT).forEach { track ->
                                PreviewTrackRow(
                                    track = track,
                                    textPrimary = textPrimary,
                                    textMuted = textMuted,
                                )
                            }

                            if (state.tracks.size > PREVIEW_LIMIT) {
                                Text(
                                    text = "и ещё ${state.tracks.size - PREVIEW_LIMIT}",
                                    color = textMuted,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    textAlign = TextAlign.Center,
                                )
                            }

                            Spacer(Modifier.height(12.dp))

                            Surface(
                                onClick = {
                                    haptic()
                                    viewModel.saveToLibrary()
                                },
                                enabled = !state.saving,
                                shape = RoundedCornerShape(18.dp),
                                color = ImportCrimson,
                                contentColor = Color.White,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    if (state.saving) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = Color.White,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Сохранение…",
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Сохранить в медиатеку",
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingServicesOrbit(
    activeService: OrbitService?,
    isDark: Boolean,
    centerBg: Color,
    centerIconTint: Color,
) {
    val transition = rememberInfiniteTransition(label = "orbit")
    val orbitDeg by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 36000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbitDeg",
    )

    val containerSize = 212.dp
    val orbitRadius = 74.dp
    val iconSize = 44.dp
    val density = LocalDensity.current
    val radiusPx = with(density) { orbitRadius.toPx() }
    val ringColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)

    Box(
        modifier = Modifier.size(containerSize),
        contentAlignment = Alignment.Center,
    ) {
        // Hairline orbit circle + subtle center hub
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = ringColor,
                radius = radiusPx,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = ringColor.copy(alpha = 0.04f),
                radius = radiusPx * 0.56f,
                style = Stroke(width = 0.8.dp.toPx()),
            )
        }

        // Center hub badge
        Surface(
            shape = CircleShape,
            color = centerBg,
            modifier = Modifier.size(54.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Link,
                    contentDescription = null,
                    tint = activeService?.brandColor ?: centerIconTint.copy(alpha = 0.85f),
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        // 6 streaming services positioned evenly around the orbit circle
        OrbitService.entries.forEachIndexed { idx, service ->
            val angleRad = ((orbitDeg + idx * 60f - 90f) * (PI / 180.0))
            val dx = (cos(angleRad) * radiusPx).roundToInt()
            val dy = (sin(angleRad) * radiusPx).roundToInt()
            val isHighlighted = activeService == service
            val scale by animateFloatAsState(
                targetValue = when {
                    activeService == null -> 1f
                    isHighlighted -> 1.18f
                    else -> 0.88f
                },
                animationSpec = tween(260),
                label = "svcScale_${service.name}",
            )
            val iconAlpha by animateFloatAsState(
                targetValue = if (activeService == null || isHighlighted) 1f else 0.45f,
                animationSpec = tween(260),
                label = "svcAlpha_${service.name}",
            )

            Box(
                modifier = Modifier
                    .offset { IntOffset(dx, dy) }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        alpha = iconAlpha
                    },
                contentAlignment = Alignment.Center,
            ) {
                StreamingBrandBadge(
                    service = service,
                    size = iconSize,
                    highlighted = isHighlighted,
                )
            }
        }
    }
}

@Composable
private fun StreamingBrandBadge(
    service: OrbitService,
    size: Dp,
    highlighted: Boolean,
) {
    Canvas(
        modifier = Modifier
            .size(size)
            .clip(CircleShape),
    ) {
        val w = this.size.width
        val h = this.size.height
        val c = Offset(w / 2f, h / 2f)
        val r = w / 2f

        if (highlighted) {
            drawCircle(
                color = service.brandColor.copy(alpha = 0.30f),
                radius = r,
            )
        }

        when (service) {
            OrbitService.SPOTIFY -> {
                drawCircle(Color(0xFF1DB954), radius = r)
                val sw = w * 0.085f
                for (i in 0..2) {
                    val yOff = h * (0.37f + i * 0.145f)
                    val span = w * (0.29f - i * 0.045f)
                    val bend = h * (0.085f - i * 0.015f)
                    val path = Path().apply {
                        moveTo(c.x - span, yOff)
                        quadraticTo(c.x + w * 0.02f, yOff - bend, c.x + span, yOff + h * 0.025f)
                    }
                    drawPath(
                        path = path,
                        color = Color.White,
                        style = Stroke(width = sw, cap = StrokeCap.Round),
                    )
                }
            }

            OrbitService.YANDEX -> {
                drawCircle(Color(0xFFFFCC00), radius = r)
                val ink = Color(0xFF111114)
                // Stylized Yandex Music note + pulse wave
                drawCircle(
                    color = ink,
                    radius = w * 0.115f,
                    center = Offset(w * 0.42f, h * 0.65f),
                )
                val stem = Path().apply {
                    moveTo(w * 0.495f, h * 0.64f)
                    lineTo(w * 0.495f, h * 0.28f)
                    cubicTo(w * 0.495f, h * 0.25f, w * 0.67f, h * 0.29f, w * 0.69f, h * 0.41f)
                }
                drawPath(
                    path = stem,
                    color = ink,
                    style = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }

            OrbitService.SOUNDCLOUD -> {
                drawCircle(Color(0xFFFF5500), radius = r)
                // Left equalizer bars + right cloud
                val barX = listOf(0.24f, 0.31f, 0.38f, 0.45f)
                val barTop = listOf(0.55f, 0.46f, 0.50f, 0.39f)
                for (i in barX.indices) {
                    drawLine(
                        color = Color.White,
                        start = Offset(w * barX[i], h * 0.64f),
                        end = Offset(w * barX[i], h * barTop[i]),
                        strokeWidth = w * 0.042f,
                        cap = StrokeCap.Round,
                    )
                }
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.50f, h * 0.49f),
                    size = Size(w * 0.31f, h * 0.17f),
                    cornerRadius = CornerRadius(w * 0.085f, w * 0.085f),
                )
                drawCircle(
                    color = Color.White,
                    radius = w * 0.125f,
                    center = Offset(w * 0.61f, h * 0.47f),
                )
            }

            OrbitService.DEEZER -> {
                drawCircle(Color(0xFFA238FF), radius = r)
                // Modern Deezer equalizer heart
                val colsX = listOf(0.29f, 0.395f, 0.50f, 0.605f, 0.71f)
                val topY = listOf(0.38f, 0.31f, 0.42f, 0.31f, 0.38f)
                val botY = listOf(0.54f, 0.63f, 0.71f, 0.63f, 0.54f)
                for (i in colsX.indices) {
                    drawLine(
                        color = Color.White,
                        start = Offset(w * colsX[i], h * topY[i]),
                        end = Offset(w * colsX[i], h * botY[i]),
                        strokeWidth = w * 0.068f,
                        cap = StrokeCap.Round,
                    )
                }
            }

            OrbitService.YOUTUBE -> {
                drawCircle(Color(0xFFFF0033), radius = r)
                drawCircle(
                    color = Color.White,
                    radius = w * 0.29f,
                    style = Stroke(width = w * 0.065f),
                )
                val play = Path().apply {
                    moveTo(w * 0.43f, h * 0.37f)
                    lineTo(w * 0.64f, h * 0.50f)
                    lineTo(w * 0.43f, h * 0.63f)
                    close()
                }
                drawPath(play, color = Color.White)
            }

            OrbitService.APPLE -> {
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFFFA243C), Color(0xFFFB5C74)),
                    ),
                    radius = r,
                )
                // Double eighth note ♫
                drawCircle(color = Color.White, radius = w * 0.095f, center = Offset(w * 0.36f, h * 0.66f))
                drawCircle(color = Color.White, radius = w * 0.095f, center = Offset(w * 0.63f, h * 0.61f))
                val notes = Path().apply {
                    moveTo(w * 0.425f, h * 0.65f)
                    lineTo(w * 0.425f, h * 0.32f)
                    lineTo(w * 0.695f, h * 0.27f)
                    lineTo(w * 0.695f, h * 0.60f)
                }
                drawPath(
                    path = notes,
                    color = Color.White,
                    style = Stroke(width = w * 0.07f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawLine(
                    color = Color.White,
                    start = Offset(w * 0.425f, h * 0.34f),
                    end = Offset(w * 0.695f, h * 0.29f),
                    strokeWidth = w * 0.11f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun PreviewTrackRow(
    track: Track,
    textPrimary: Color,
    textMuted: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Artwork(
            url = track.cover,
            size = 42.dp,
            shape = RoundedCornerShape(10.dp),
            contentDescription = track.title,
            modifier = Modifier.size(42.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist.ifBlank { "Неизвестный исполнитель" },
                color = textMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
