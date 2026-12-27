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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val PREVIEW_LIMIT = 30
private val ImportCrimson = Color(0xFFFF2438)

/** Services drawn as white glyphs in the scattered collage (screenshot reference). */
private enum class CollageService(val brandColor: Color) {
    YOUTUBE(Color(0xFFFF0033)),
    SOUNDCLOUD(Color(0xFFFF5500)),
    VK(Color(0xFF0077FF)),
    YANDEX(Color(0xFFFFCC00)),
    SPOTIFY(Color(0xFF1DB954)),
    APPLE(Color(0xFFFA243C)),
    YTMUSIC(Color(0xFFFF0000)),
}

/** simple-icons glyphs (24×24 viewBox): YouTube, SoundCloud, Spotify, Apple, YT Music. */
private val GlyphYouTube = "M23.498 6.186a3.016 3.016 0 0 0-2.122-2.136C19.505 3.545 12 3.545 12 3.545s-7.505 0-9.377.505A3.017 3.017 0 0 0 .502 6.186C0 8.07 0 12 0 12s0 3.93.502 5.814a3.016 3.016 0 0 0 2.122 2.136c1.871.505 9.376.505 9.376.505s7.505 0 9.377-.505a3.015 3.015 0 0 0 2.122-2.136C24 15.93 24 12 24 12s0-3.93-.502-5.814zM9.545 15.568V8.432L15.818 12l-6.273 3.568z"

private val GlyphSoundcloud = "M1.175 12.225c-.051 0-.094.046-.101.1l-.233 2.154.233 2.105c.007.058.05.098.101.098.05 0 .09-.04.099-.098l.255-2.105-.27-2.154c0-.057-.045-.1-.09-.1m-.899.828c-.06 0-.091.037-.104.094L0 14.479l.165 1.308c0 .055.045.094.09.094s.089-.045.104-.104l.21-1.319-.21-1.334c0-.061-.044-.09-.09-.09m1.83-1.229c-.061 0-.12.045-.12.104l-.21 2.563.225 2.458c0 .06.045.12.119.12.061 0 .105-.061.121-.12l.254-2.474-.254-2.548c-.016-.06-.061-.12-.121-.12m.945-.089c-.075 0-.135.06-.15.135l-.193 2.64.21 2.544c.016.077.075.138.149.138.075 0 .135-.061.15-.15l.24-2.532-.24-2.623c0-.075-.06-.135-.135-.135l-.031-.017zm1.155.36c-.005-.09-.075-.149-.159-.149-.09 0-.158.06-.164.149l-.217 2.43.2 2.563c0 .09.075.157.159.157.074 0 .148-.068.148-.158l.227-2.563-.227-2.444.033.015zm.809-1.709c-.101 0-.18.09-.18.181l-.21 3.957.187 2.563c0 .09.08.164.18.164.094 0 .174-.09.18-.18l.209-2.563-.209-3.972c-.008-.104-.088-.18-.18-.18m.959-.914c-.105 0-.195.09-.203.194l-.18 4.872.165 2.548c0 .12.09.209.195.209.104 0 .194-.089.21-.209l.193-2.548-.192-4.856c-.016-.12-.105-.21-.21-.21m.989-.449c-.121 0-.211.089-.225.209l-.165 5.275.165 2.52c.014.119.104.225.225.225.119 0 .225-.105.225-.225l.195-2.52-.196-5.275c0-.12-.105-.225-.225-.225m1.245.045c0-.135-.105-.24-.24-.24-.119 0-.24.105-.24.24l-.149 5.441.149 2.503c.016.135.121.24.256.24s.24-.105.24-.24l.164-2.503-.164-5.456-.016.015zm.749-.134c-.135 0-.255.119-.255.254l-.15 5.322.15 2.473c0 .15.12.255.255.255s.255-.12.255-.27l.15-2.474-.165-5.307c0-.148-.12-.27-.271-.27m1.005.166c-.164 0-.284.135-.284.285l-.103 5.143.135 2.474c0 .149.119.277.284.277.149 0 .271-.12.284-.285l.121-2.443-.135-5.112c-.012-.164-.135-.285-.285-.285m1.184-.945c-.045-.029-.105-.044-.165-.044s-.119.015-.165.044c-.09.054-.149.15-.149.255v.061l-.104 6.048.115 2.449v.008c.008.06.03.135.074.18.058.061.142.104.234.104.08 0 .158-.044.209-.09.058-.06.091-.135.091-.225l.015-.24.117-2.203-.135-6.086c0-.104-.061-.193-.135-.239l-.002-.022zm1.006-.547c-.045-.045-.09-.061-.15-.061-.074 0-.149.016-.209.061-.075.061-.119.15-.119.24v.029l-.137 6.609.076 1.215.061 1.185c0 .164.148.314.328.314.181 0 .33-.15.33-.329l.15-2.414-.15-6.637c0-.12-.074-.221-.165-.277m8.934 3.777c-.405 0-.795.086-1.139.232-.24-2.654-2.46-4.736-5.188-4.736-.659 0-1.305.135-1.889.359-.225.09-.27.18-.285.359v9.368c.016.18.15.33.33.345h8.185C22.681 17.218 24 15.914 24 14.28s-1.319-2.952-2.938-2.952"

private val GlyphSpotify = "M12 0C5.4 0 0 5.4 0 12s5.4 12 12 12 12-5.4 12-12S18.66 0 12 0zm5.521 17.34c-.24.359-.66.48-1.021.24-2.82-1.74-6.36-2.101-10.561-1.141-.418.122-.779-.179-.899-.539-.12-.421.18-.78.54-.9 4.56-1.021 8.52-.6 11.64 1.32.42.18.479.659.301 1.02zm1.44-3.3c-.301.42-.841.6-1.262.3-3.239-1.98-8.159-2.58-11.939-1.38-.479.12-1.02-.12-1.14-.6-.12-.48.12-1.021.6-1.141C9.6 9.9 15 10.561 18.72 12.84c.361.181.54.78.241 1.2zm.12-3.36C15.24 8.4 8.82 8.16 5.16 9.301c-.6.179-1.2-.181-1.38-.721-.18-.601.18-1.2.72-1.381 4.26-1.26 11.28-1.02 15.721 1.621.539.3.719 1.02.419 1.56-.299.421-1.02.599-1.559.3z"

private val GlyphApple = "M12.152 6.896c-.948 0-2.415-1.078-3.96-1.04-2.04.027-3.91 1.183-4.961 3.014-2.117 3.675-.546 9.103 1.519 12.09 1.013 1.454 2.208 3.09 3.792 3.039 1.52-.065 2.09-.987 3.935-.987 1.831 0 2.35.987 3.96.948 1.637-.026 2.676-1.48 3.676-2.948 1.156-1.688 1.636-3.325 1.662-3.415-.039-.013-3.182-1.221-3.22-4.857-.026-3.04 2.48-4.494 2.597-4.559-1.429-2.09-3.623-2.324-4.39-2.376-2-.156-3.675 1.09-4.61 1.09zM15.53 3.83c.843-1.012 1.4-2.427 1.245-3.83-1.207.052-2.662.805-3.532 1.818-.78.896-1.454 2.338-1.273 3.714 1.338.104 2.715-.688 3.559-1.701"

private val GlyphYtMusic = "M12 0C5.376 0 0 5.376 0 12s5.376 12 12 12 12-5.376 12-12S18.624 0 12 0zm0 19.104c-3.924 0-7.104-3.18-7.104-7.104S8.076 4.896 12 4.896s7.104 3.18 7.104 7.104-3.18 7.104-7.104 7.104zm0-13.332c-3.432 0-6.228 2.796-6.228 6.228S8.568 18.228 12 18.228s6.228-2.796 6.228-6.228S15.432 5.772 12 5.772zM9.684 15.54V8.46L15.816 12l-6.132 3.54z"

/** Four-point sparkle standing in for the Yandex burst from the reference. */
private val GlyphYandexSparkle = "M12 2 C13 8 16 11 22 12 C16 13 13 16 12 22 C11 16 8 13 2 12 C8 11 11 8 12 2 Z"

private data class CollageItem(
    val service: CollageService?,
    val dx: Dp,
    val dy: Dp,
    val size: Dp,
    val rotation: Float,
    val floatPhase: Float,
)

@Composable
fun ImportScreen(
    viewModel: ImportViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = rememberVotifyHaptic()
    val scope = rememberCoroutineScope()
    var webLoginService by remember { mutableStateOf<app.votify.mobile.data.ExternalService?>(null) }
    var extImporting by remember { mutableStateOf(false) }
    var extStatus by remember { mutableStateOf<String?>(null) }
    var extIsError by remember { mutableStateOf(false) }
    var showListDialog by remember { mutableStateOf(false) }
    var listText by remember { mutableStateOf("") }

    if (webLoginService != null) {
        val svc = webLoginService!!
        app.votify.mobile.ui.account.ServiceWebLoginDialog(
            service = svc,
            onDismiss = { webLoginService = null },
            onImported = { imported ->
                webLoginService = null
                extImporting = true
                extStatus = null
                extIsError = false
                scope.launch {
                    runCatching {
                        app.votify.mobile.data.ServiceAccountImporter.applyImportedAccount(
                            app.votify.mobile.VotifyApp.instance,
                            imported,
                            applyProfile = true,
                        )
                    }.onSuccess { summary ->
                        extImporting = false
                        extIsError = false
                        extStatus = "Импортировано из ${summary.service.displayName}: ${summary.displayName}, плейлистов: ${summary.playlistsCount}, лайков: ${summary.likedCount}"
                    }.onFailure { e ->
                        extImporting = false
                        extIsError = true
                        extStatus = e.message ?: "Ошибка импорта аккаунта"
                    }
                }
            },
        )
    }

    val isDark = LocalVotifyPalette.current.isDark
    val bg = if (isDark) Color(0xFF000000) else VotifyColors.SurfaceBase
    val cardBg = if (isDark) Color(0xFF101015) else VotifyColors.SurfaceContainerLow
    val cardElevated = if (isDark) Color(0xFF181820) else VotifyColors.SurfaceContainer
    val textPrimary = if (isDark) Color.White else VotifyColors.TextPrimary
    val textMuted = if (isDark) Color(0xFF8E8E98) else VotifyColors.TextMuted
    val disabledBg = if (isDark) Color(0xFF1C1C22) else VotifyColors.SurfaceContainerHigh

    val localFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (!uris.isNullOrEmpty()) {
            viewModel.importLocalTracks(uris, context)
        }
    }

    val listFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (!uris.isNullOrEmpty()) {
            haptic()
            viewModel.importFromFiles(uris, context)
        }
    }

    val activeService = remember(state.url) {
        val u = state.url.lowercase().trim()
        when {
            u.isBlank() -> null
            YandexMusicParser.isYandexMusicUrl(u) -> CollageService.YANDEX
            "spotify" in u -> CollageService.SPOTIFY
            "soundcloud" in u -> CollageService.SOUNDCLOUD
            "music.apple" in u || "itunes.apple" in u -> CollageService.APPLE
            "music.youtube.com" in u -> CollageService.YTMUSIC
            "youtube" in u || "youtu.be" in u -> CollageService.YOUTUBE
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

            Spacer(Modifier.height(4.dp))

            // Scattered service-logo collage with the Votify logo in the center
            ServicesCollage(
                activeService = activeService,
                logoTint = textPrimary,
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = "Переносите музыку откуда угодно",
                style = MaterialTheme.typography.headlineSmall,
                color = textPrimary,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 21.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )

            Spacer(Modifier.height(20.dp))

            // Single Minimal URL Input Field
            Surface(
                shape = RoundedCornerShape(26.dp),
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
                                    text = "Ссылка на плейлист, альбом или трек",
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

            Spacer(Modifier.height(16.dp))

            // «Нет ссылки?» — two no-link cards: file export or a pasted list
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                Text(
                    text = "Нет ссылки?",
                    color = textMuted,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NoLinkCard(
                        icon = { iconTint ->
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        title = "Из файла",
                        subtitle = "TXT или CSV",
                        color = cardBg,
                        titleColor = textPrimary,
                        subtitleColor = textMuted,
                        modifier = Modifier.weight(1f),
                    ) {
                        haptic()
                        listFilePicker.launch(
                            arrayOf(
                                "text/*",
                                "text/plain",
                                "text/csv",
                                "text/comma-separated-values",
                                "text/tab-separated-values",
                                "application/json",
                                "application/octet-stream",
                            ),
                        )
                    }

                    NoLinkCard(
                        icon = { iconTint ->
                            Icon(
                                imageVector = Icons.Outlined.FormatListBulleted,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        title = "Списком",
                        subtitle = "Исполнитель — Название",
                        color = cardBg,
                        titleColor = textPrimary,
                        subtitleColor = textMuted,
                        modifier = Modifier.weight(1f),
                    ) {
                        haptic()
                        listText = ""
                        showListDialog = true
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Primary CTA
            val canSubmit = state.url.isNotBlank() && !state.loading
            Surface(
                onClick = {
                    if (canSubmit) {
                        haptic()
                        viewModel.import()
                    }
                },
                shape = RoundedCornerShape(26.dp),
                color = when {
                    state.loading -> cardBg
                    canSubmit -> ImportCrimson
                    else -> disabledBg
                },
                contentColor = if (canSubmit) Color.White else textMuted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(54.dp),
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
                            text = "Перенести",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.2.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Secondary: back
            Surface(
                onClick = onBack,
                shape = RoundedCornerShape(26.dp),
                color = cardBg,
                contentColor = textPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(52.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Назад",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Minimal Local Audio Files Button (existing feature)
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

            Spacer(Modifier.height(14.dp))

            // «Импортировать аккаунт из» — YouTube Music & Spotify WebView import
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                Text(
                    text = "Импортировать аккаунт из",
                    color = textMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        onClick = {
                            if (!extImporting) {
                                haptic()
                                webLoginService = app.votify.mobile.data.ExternalService.YOUTUBE_MUSIC
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = cardBg,
                        modifier = Modifier.weight(1f).height(50.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "YT",
                                color = Color(0xFFFF3B5C),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "YouTube Music",
                                color = textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            if (!extImporting) {
                                haptic()
                                webLoginService = app.votify.mobile.data.ExternalService.SPOTIFY
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = cardBg,
                        modifier = Modifier.weight(1f).height(50.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "SP",
                                color = Color(0xFF1DB954),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Spotify",
                                color = textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (extImporting) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = textPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Сохраняем профиль и плейлисты...", color = textMuted, fontSize = 12.5.sp)
                    }
                }
                if (extStatus != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = extStatus.orEmpty(),
                        color = if (extIsError) Color(0xFFFF7A85) else Color(0xFF34D399),
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Results: named batches of resolved tracks
            if (state.batches.isNotEmpty()) {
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
                            text = pluralTracks(state.batches.sumOf { it.tracks.size }),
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
                            val first = state.batches.first()

                            if (state.batches.size == 1) {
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
                            } else {
                                state.batches.forEach { batch ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = batch.name,
                                            color = textPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = pluralTracks(batch.tracks.size),
                                            color = textMuted,
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }

                            first.tracks.take(PREVIEW_LIMIT).forEach { track ->
                                PreviewTrackRow(
                                    track = track,
                                    textPrimary = textPrimary,
                                    textMuted = textMuted,
                                )
                            }

                            if (first.tracks.size > PREVIEW_LIMIT) {
                                Text(
                                    text = "и ещё ${first.tracks.size - PREVIEW_LIMIT}",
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
                                            text = if (state.batches.size > 1) "Сохранить всё в медиатеку" else "Сохранить в медиатеку",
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

    if (showListDialog) {
        AlertDialog(
            onDismissRequest = { showListDialog = false },
            containerColor = cardElevated,
            titleContentColor = textPrimary,
            textContentColor = textPrimary,
            title = {
                Text(
                    text = "Список треков",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    Text(
                        text = "Каждая строка — один трек:\nИсполнитель — Название",
                        color = textMuted,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cardBg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        BasicTextField(
                            value = listText,
                            onValueChange = { listText = it },
                            cursorBrush = SolidColor(textPrimary),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.5.sp,
                                color = textPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .padding(12.dp),
                            decorationBox = { innerTextField ->
                                if (listText.isEmpty()) {
                                    Text(
                                        text = "Deftones — Change\nКино — Группа крови",
                                        color = textMuted.copy(alpha = 0.7f),
                                        fontSize = 13.sp,
                                    )
                                }
                                innerTextField()
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showListDialog = false
                        if (listText.isNotBlank()) {
                            haptic()
                            viewModel.importFromText(listText)
                        }
                    },
                    enabled = listText.isNotBlank() && !state.loading,
                ) {
                    Text("Перенести", color = if (listText.isNotBlank()) ImportCrimson else textMuted)
                }
            },
            dismissButton = {
                TextButton(onClick = { showListDialog = false }) {
                    Text("Отмена", color = textMuted)
                }
            },
        )
    }
}

@Composable
private fun NoLinkCard(
    icon: @Composable (Color) -> Unit,
    title: String,
    subtitle: String,
    color: Color,
    titleColor: Color,
    subtitleColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = color,
        modifier = modifier.height(92.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            icon(titleColor)
            Column {
                Text(
                    text = title,
                    color = titleColor,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = subtitle,
                    color = subtitleColor,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Scattered brand-logo collage: 7 white glyphs floating around the Votify falling-man logo. */
@Composable
private fun ServicesCollage(
    activeService: CollageService?,
    logoTint: Color,
) {
    val transition = rememberInfiniteTransition(label = "collage")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "collageT",
    )

    val items = remember {
        listOf(
            CollageItem(CollageService.YOUTUBE, 2.dp, (-126).dp, 46.dp, -4f, 0.0f),
            CollageItem(CollageService.SOUNDCLOUD, (-108).dp, (-68).dp, 44.dp, 3f, 1.3f),
            CollageItem(CollageService.VK, 112.dp, (-60).dp, 42.dp, -6f, 2.6f),
            CollageItem(CollageService.YANDEX, (-140).dp, 10.dp, 36.dp, 8f, 3.9f),
            CollageItem(CollageService.SPOTIFY, 142.dp, 12.dp, 48.dp, -8f, 5.2f),
            CollageItem(CollageService.YTMUSIC, (-86).dp, 112.dp, 48.dp, 5f, 6.5f),
            CollageItem(CollageService.APPLE, 94.dp, 116.dp, 46.dp, -4f, 7.8f),
        )
    }

    Box(
        modifier = Modifier.size(340.dp, 320.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Center: a compact headphone mark instead of the old white app-icon tile.
        val centerScale by animateFloatAsState(
            targetValue = if (activeService == null) 1f else 0.92f,
            animationSpec = tween(260),
            label = "centerScale",
        )
        val centerFloatY = sin(t) * 4f
        Box(
            modifier = Modifier
                .size(96.dp)
                .offset(y = centerFloatY.dp)
                .graphicsLayer {
                    scaleX = centerScale
                    scaleY = centerScale
                    rotationZ = -10f
                }
                .clip(RoundedCornerShape(30.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            (activeService?.brandColor ?: ImportCrimson).copy(alpha = 0.96f),
                            Color(0xFF831326),
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Headphones,
                contentDescription = "Музыка",
                tint = Color.White,
                modifier = Modifier.size(54.dp),
            )
        }

        items.forEach { item ->
            val isHighlighted = activeService != null && item.service == activeService
            val scale by animateFloatAsState(
                targetValue = when {
                    activeService == null -> 1f
                    isHighlighted -> 1.18f
                    else -> 0.86f
                },
                animationSpec = tween(260),
                label = "collageScale_${item.service?.name}",
            )
            val alphaAnimated by animateFloatAsState(
                targetValue = if (activeService == null || isHighlighted) 1f else 0.4f,
                animationSpec = tween(260),
                label = "collageAlpha_${item.service?.name}",
            )
            val floatDx = (cos(t + item.floatPhase) * 3f).dp
            val floatDy = (sin(t * 1.35f + item.floatPhase) * 4f).dp

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(x = item.dx + floatDx, y = item.dy + floatDy)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        alpha = alphaAnimated
                        rotationZ = item.rotation
                    },
            ) {
                if (item.service == CollageService.VK) {
                    // VK letter mark (closer to the reference than the full glyph path)
                    Text(
                        text = "VK",
                        color = logoTint,
                        fontSize = (item.size.value * 0.42f).sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                    )
                } else {
                    BrandGlyph(
                        service = item.service,
                        size = item.size,
                        tint = logoTint,
                    )
                }
            }
        }
    }
}

/** Draws a simple-icons glyph (24×24 path data) scaled to [size], filled with [tint]. */
@Composable
private fun BrandGlyph(
    service: CollageService?,
    size: Dp,
    tint: Color,
) {
    val path = remember(service) {
        val data = when (service) {
            CollageService.YOUTUBE -> GlyphYouTube
            CollageService.SOUNDCLOUD -> GlyphSoundcloud
            CollageService.SPOTIFY -> GlyphSpotify
            CollageService.APPLE -> GlyphApple
            CollageService.YTMUSIC -> GlyphYtMusic
            CollageService.YANDEX -> GlyphYandexSparkle
            else -> ""
        }
        PathParser().parsePathString(data).toPath()
    }

    Canvas(modifier = Modifier.size(size)) {
        val s = this.size.width / 24f
        withTransform({ scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero) }) {
            drawPath(path, tint)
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
