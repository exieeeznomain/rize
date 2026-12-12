package app.votify.mobile.ui.components

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import app.votify.mobile.ui.theme.VotifyColors
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class BackgroundMediaKind {
    IMAGE,
    GIF,
    VIDEO,
}

private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mov", "webm", "mkv", "3gp", "avi")
private val GIF_EXTENSIONS = setOf("gif", "webp")

/** Classifies a background URL or local path as [IMAGE], [GIF], or [VIDEO]. */
fun classifyBackgroundMedia(url: String): BackgroundMediaKind {
    val clean = url.trim().lowercase()
    if (clean.isBlank()) return BackgroundMediaKind.IMAGE
    if (clean.contains("#video")) return BackgroundMediaKind.VIDEO
    val withoutFragment = clean.substringBefore('#')
    val pathOnly = withoutFragment.substringBefore('?')
    val ext = pathOnly.substringAfterLast('.', "")
    return when {
        ext in VIDEO_EXTENSIONS -> BackgroundMediaKind.VIDEO
        ext in GIF_EXTENSIONS -> BackgroundMediaKind.GIF
        clean.contains("mime=video") -> BackgroundMediaKind.VIDEO
        else -> BackgroundMediaKind.IMAGE
    }
}

fun isVideoBackground(url: String): Boolean = classifyBackgroundMedia(url) == BackgroundMediaKind.VIDEO

/** Resolves a clean filename extension from a ContentResolver MIME type or Uri path. */
fun resolveBackgroundExtension(mimeType: String?, uri: Uri?): String {
    val mime = mimeType?.trim()?.lowercase().orEmpty()
    return when (mime) {
        "video/mp4", "video/m4v" -> "mp4"
        "video/quicktime" -> "mov"
        "video/webm" -> "webm"
        "video/x-matroska" -> "mkv"
        "video/3gpp" -> "3gp"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/png" -> "png"
        "image/jpeg", "image/jpg" -> "jpg"
        else -> when {
            mime.startsWith("video/") -> "mp4"
            else -> uri?.lastPathSegment?.substringAfterLast('.', "")
                ?.lowercase()
                ?.takeIf { it in VIDEO_EXTENSIONS || it in GIF_EXTENSIONS || it in setOf("jpg", "jpeg", "png") }
                ?: "jpg"
        }
    }
}

internal data class CenterCropScale(val scaleX: Float, val scaleY: Float)

/** Computes TextureView X/Y scale factors to center-crop video without distortion or black bars. */
internal fun computeCenterCropScale(
    viewWidth: Float,
    viewHeight: Float,
    videoWidth: Float,
    videoHeight: Float,
): CenterCropScale {
    if (viewWidth <= 0f || viewHeight <= 0f || videoWidth <= 0f || videoHeight <= 0f) {
        return CenterCropScale(1f, 1f)
    }
    val viewAspect = viewWidth / viewHeight
    val videoAspect = videoWidth / videoHeight
    return if (videoAspect > viewAspect) {
        CenterCropScale(scaleX = videoAspect / viewAspect, scaleY = 1f)
    } else {
        CenterCropScale(scaleX = 1f, scaleY = viewAspect / videoAspect)
    }
}

private val videoThumbCache = object : LruCache<String, Bitmap>(24) {}

internal suspend fun loadVideoThumbnailBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
    videoThumbCache.get(url)?.let { return@withContext it }
    runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            if (url.startsWith("/")) {
                retriever.setDataSource(url)
            } else {
                retriever.setDataSource(url, emptyMap())
            }
            val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    500_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    420,
                    420,
                ) ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } else {
                retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            if (bmp != null) {
                videoThumbCache.put(url, bmp)
            }
            bmp
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()
}

/** Lightweight square frame thumbnail for video items inside the gallery grid. */
@Composable
fun VideoThumbnailImage(
    url: String,
    modifier: Modifier = Modifier,
) {
    var bitmap by remember(url) { mutableStateOf(videoThumbCache.get(url)) }
    LaunchedEffect(url) {
        if (bitmap == null) {
            bitmap = loadVideoThumbnailBitmap(url)
        }
    }
    val currentBmp = bitmap
    if (currentBmp != null) {
        Image(
            bitmap = currentBmp.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(VotifyColors.SurfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Movie,
                contentDescription = null,
                tint = VotifyColors.TextMuted,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

/**
 * Hardware-accelerated, muted, looping video background rendered via TextureView so Compose
 * modifiers (`blur`, `alpha`, `clip`, navigation transitions) work smoothly with zero audio focus loss.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun BackgroundVideoView(
    url: String,
    paused: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var lifecycleResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> lifecycleResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> lifecycleResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val mediaUri = remember(url) {
        if (url.startsWith("/")) Uri.fromFile(File(url)) else Uri.parse(url.substringBefore("#video"))
    }

    val exoPlayer = remember(context) {
        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .build()
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1500, 6000, 500, 1000)
            .build()
        ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ALL
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            }
    }

    LaunchedEffect(mediaUri) {
        exoPlayer.setMediaItem(MediaItem.fromUri(mediaUri))
        exoPlayer.prepare()
    }

    val shouldPlay = !paused && lifecycleResumed
    LaunchedEffect(shouldPlay, exoPlayer) {
        exoPlayer.playWhenReady = shouldPlay
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.setVideoTextureView(null)
            exoPlayer.release()
        }
    }

    var latestVideoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }

    fun applyTransform(tv: TextureView, vs: VideoSize) {
        val vw = tv.width.toFloat()
        val vh = tv.height.toFloat()
        if (vw <= 0f || vh <= 0f || vs.width <= 0 || vs.height <= 0) return
        val effectiveW = vs.width * vs.pixelWidthHeightRatio
        val scale = computeCenterCropScale(vw, vh, effectiveW, vs.height.toFloat())
        val matrix = Matrix().apply {
            setScale(scale.scaleX, scale.scaleY, vw / 2f, vh / 2f)
        }
        tv.setTransform(matrix)
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                latestVideoSize = videoSize
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        exoPlayer.setVideoTextureView(this@apply)
                        applyTransform(this@apply, latestVideoSize)
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                        applyTransform(this@apply, latestVideoSize)
                    }

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        exoPlayer.clearVideoTextureView(this@apply)
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        },
        update = { tv ->
            if (tv.isAvailable) {
                exoPlayer.setVideoTextureView(tv)
                applyTransform(tv, latestVideoSize)
            }
        },
        modifier = modifier,
    )
}

/**
 * Unified app background layer supporting images, animated GIF/WebP, and muted looping video,
 * with smooth blur and brightness/dim overlay.
 */
@Composable
fun BackgroundMediaLayer(
    url: String,
    blurDp: Int = 0,
    dimAlpha: Float = 0.35f,
    paused: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val kind = remember(url) { classifyBackgroundMedia(url) }
    val clampedBlur = blurDp.coerceIn(0, 40)
    val clampedDim = dimAlpha.coerceIn(0f, 0.92f)

    Box(modifier = modifier) {
        when (kind) {
            BackgroundMediaKind.VIDEO -> {
                BackgroundVideoView(
                    url = url,
                    paused = paused,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (clampedBlur > 0) Modifier.blur(clampedBlur.dp) else Modifier),
                )
            }
            BackgroundMediaKind.GIF, BackgroundMediaKind.IMAGE -> {
                val model = remember(url) {
                    ImageRequest.Builder(context)
                        .data(if (url.startsWith("/")) File(url) else url)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = model,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (clampedBlur > 0) Modifier.blur(clampedBlur.dp) else Modifier),
                )
            }
        }
        if (clampedDim > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = clampedDim)),
            )
        }
    }
}
