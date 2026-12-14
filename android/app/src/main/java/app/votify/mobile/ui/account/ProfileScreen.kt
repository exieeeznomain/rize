package app.votify.mobile.ui.account

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import app.votify.mobile.R
import app.votify.mobile.data.FavTrackInfo
import app.votify.mobile.ui.components.Artwork
import app.votify.mobile.ui.theme.LocalVotifyPalette
import app.votify.mobile.ui.theme.VotifyColors
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val RizeCrimson = Color(0xFFFF2438)

/** Redesigned RIZE Profile screen with atmospheric hero, listening statistics & privacy toggle (dark + light aware). */
@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenFriends: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onToast: (String) -> Unit,
    onPlayFav: (FavTrackInfo) -> Unit,
    onOpenLogin: () -> Unit,
    onLogout: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val statsPublic by viewModel.statsPublic.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    BackHandler(enabled = state.editing) {
        keyboardController?.hide()
        viewModel.cancelEdit()
    }

    DisposableEffect(viewModel) {
        onDispose {
            if (viewModel.state.value.editing) {
                viewModel.cancelEdit()
            }
        }
    }

    val isDark = LocalVotifyPalette.current.isDark
    val hasBg = app.votify.mobile.ui.components.LocalHasAppBackground.current
    // Фон и карточки берём из палитры темы (#0A0A0A / #1B1B1B в «Графите»).
    val bg = if (hasBg) Color.Transparent else VotifyColors.SurfaceBase
    val surfaceTonal = VotifyColors.SurfaceContainerLow
    val surfaceTonalHigh = VotifyColors.SurfaceContainerHigh
    val textPrimary = VotifyColors.TextPrimary
    val textSecondary = VotifyColors.TextSecondary
    val textMuted = VotifyColors.TextMuted
    val primaryPillBg = if (isDark) Color(0xFFF4F4F6) else Color(0xFF0E1015)
    val primaryPillText = if (isDark) Color(0xFF0A0A0D) else Color.White

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(viewModel::onAvatarPicked)
    }
    val bannerPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(viewModel::onBannerPicked)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { e ->
            if (e is ProfileEvent.Message) onToast(e.text)
        }
    }

    val p = state.profile
    val guest = state.isGuest
    val profName = (p?.name ?: "").takeIf { it.isNotBlank() }
        ?: if (guest) stringResource(R.string.profile_guest_name) else state.fallbackName
    val profHandle = (p?.handle ?: "").takeIf { it.isNotBlank() }
        ?: if (guest) "guest" else state.fallbackHandle

    // Общий скролл контента: баннер едет вверх вместе с аватаркой (параллакс 1:1).
    val scrollState = rememberScrollState()
    LaunchedEffect(state.editing) {
        scrollState.scrollTo(0)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // Atmospheric full-bleed banner or subtle RIZE crimson glow at the top
        if (!state.editing) {
            val bannerSrc = p?.banner.orEmpty()
            if (bannerSrc.isNotBlank()) {
                val bannerFadeMask = if (hasBg) {
                    Modifier
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.0f to Color.Black,
                                    0.32f to Color.Black,
                                    0.68f to Color.Black.copy(alpha = 0.45f),
                                    0.88f to Color.Black.copy(alpha = 0.12f),
                                    1.0f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                } else {
                    Modifier
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .graphicsLayer { translationY = -scrollState.value.toFloat() }
                        .then(bannerFadeMask),
                ) {
                    BannerBox(
                        banner = bannerSrc,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                if (hasBg) {
                                    Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to (if (isDark) Color.Black.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.12f)),
                                            0.55f to Color.Transparent,
                                            1.0f to Color.Transparent,
                                        ),
                                    )
                                } else {
                                    Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to (if (isDark) Color.Black.copy(alpha = 0.25f) else bg.copy(alpha = 0.35f)),
                                            0.55f to bg.copy(alpha = 0.76f),
                                            1.0f to bg,
                                        ),
                                    )
                                },
                            ),
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to RizeCrimson.copy(alpha = if (isDark) 0.16f else 0.08f),
                                    0.55f to (if (isDark) Color(0xFF140910).copy(alpha = 0.45f) else bg.copy(alpha = 0.65f)),
                                    1.0f to bg,
                                ),
                            ),
                        ),
                )
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(top = contentPadding.calculateTopPadding()),
        ) {
            // Top bar: plain title + plain icon buttons (no frames or circular wrappers)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (state.editing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(
                            onClick = {
                                keyboardController?.hide()
                                viewModel.cancelEdit()
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.nav_back),
                                tint = textPrimary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Text(
                            text = "Редактировать",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = textPrimary,
                            fontSize = 18.sp,
                        )
                    }
                    TextButton(
                        onClick = {
                            keyboardController?.hide()
                            viewModel.save()
                        },
                        enabled = !state.saving && !state.checkingHandle && state.handleError == null,
                    ) {
                        Text(
                            text = stringResource(R.string.profile_save),
                            color = if (!state.saving && !state.checkingHandle && state.handleError == null) {
                                RizeCrimson
                            } else {
                                textMuted
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )
                    }
                } else {
                    Text(
                        text = "Профиль",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = textPrimary,
                        fontSize = 20.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (!guest) {
                            IconButton(
                                onClick = onOpenFriends,
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.Group,
                                    contentDescription = stringResource(R.string.friends_title),
                                    tint = textPrimary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.nav_settings),
                                tint = textPrimary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }

            if (state.loading && p == null && !guest) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = RizeCrimson)
                }
            } else {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(scrollState)
                        .padding(horizontal = 18.dp)
                        .padding(bottom = contentPadding.calculateBottomPadding() + 36.dp),
                ) {
                    if (!state.editing) {
                        // ==================== HERO SECTION ====================
                        Spacer(Modifier.height(14.dp))

                        Box(
                            modifier = Modifier
                                .size(106.dp)
                                .align(Alignment.CenterHorizontally),
                        ) {
                            AvatarBox(
                                url = state.stagedAvatar ?: (p?.avatar ?: "").takeIf { it.isNotBlank() } ?: "",
                                size = 106.dp,
                                border = false,
                            )
                            if (!guest) {
                                Surface(
                                    shape = CircleShape,
                                    color = surfaceTonalHigh,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            avatarPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                            )
                                        },
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        if (state.savingAvatar) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp,
                                                color = textPrimary,
                                            )
                                        } else {
                                            Icon(
                                                Icons.Outlined.Edit,
                                                contentDescription = stringResource(R.string.profile_change_avatar),
                                                tint = textPrimary,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        // Display Name (Unbounded)
                        Text(
                            text = profName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = textPrimary,
                            textAlign = TextAlign.Center,
                            fontSize = 24.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Spacer(Modifier.height(4.dp))

                        // Clickable @handle (plain text, no frame)
                        Text(
                            text = "@$profHandle",
                            color = textMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    clipboard.setText(AnnotatedString("@$profHandle"))
                                    onToast("@$profHandle")
                                }
                                .padding(vertical = 2.dp),
                        )

                        // Bio
                        if (!p?.about.isNullOrBlank()) {
                            Text(
                                text = p?.about.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = textSecondary,
                                textAlign = TextAlign.Center,
                                fontSize = 14.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, start = 16.dp, end = 16.dp),
                            )
                        }

                        // Social integration pills
                        val hasTg = !p?.tg.isNullOrBlank()
                        val hasDs = !p?.ds.isNullOrBlank()
                        val hasSite = !p?.site.isNullOrBlank()
                        if (hasTg || hasDs || hasSite) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (hasTg) {
                                    SocialChip(
                                        icon = Icons.Outlined.Send,
                                        tint = Color(0xFF29B6F6),
                                        label = "@${p?.tg.orEmpty().removePrefix("@")}",
                                        bgColor = surfaceTonal,
                                        textColor = textPrimary,
                                        onClick = {
                                            clipboard.setText(AnnotatedString(p?.tg.orEmpty()))
                                            onToast("Telegram: ${p?.tg}")
                                        },
                                    )
                                }
                                if (hasDs) {
                                    SocialChip(
                                        icon = Icons.Outlined.Chat,
                                        tint = Color(0xFF7289DA),
                                        label = p?.ds.orEmpty(),
                                        bgColor = surfaceTonal,
                                        textColor = textPrimary,
                                        onClick = {
                                            clipboard.setText(AnnotatedString(p?.ds.orEmpty()))
                                            onToast("Discord: ${p?.ds}")
                                        },
                                    )
                                }
                                if (hasSite) {
                                    val domain = p?.site.orEmpty()
                                        .removePrefix("https://")
                                        .removePrefix("http://")
                                        .removeSuffix("/")
                                    SocialChip(
                                        icon = Icons.Outlined.Link,
                                        tint = textMuted,
                                        label = domain,
                                        bgColor = surfaceTonal,
                                        textColor = textPrimary,
                                        onClick = {
                                            clipboard.setText(AnnotatedString(p?.site.orEmpty()))
                                            onToast(p?.site.orEmpty())
                                        },
                                    )
                                }
                            }
                        }

                        // Action buttons
                        Spacer(Modifier.height(20.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (!guest) {
                                Button(
                                    onClick = viewModel::startEdit,
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = primaryPillBg,
                                        contentColor = primaryPillText,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.profile_edit),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                    )
                                }
                                Button(
                                    onClick = viewModel::publish,
                                    enabled = !state.publishing,
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = surfaceTonalHigh,
                                        contentColor = textPrimary,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                ) {
                                    if (state.publishing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(15.dp),
                                            strokeWidth = 2.dp,
                                            color = textPrimary,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = stringResource(R.string.profile_publish),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                    )
                                }
                            } else {
                                Button(
                                    onClick = onOpenLogin,
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = RizeCrimson,
                                        contentColor = Color.White,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.profile_login_btn),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                    )
                                }
                            }
                        }

                        // ==================== LISTENING STATS ====================
                        Spacer(Modifier.height(28.dp))
                        ListeningStatsSection(
                            stats = stats,
                            isOwnProfile = true,
                            statsPublic = statsPublic,
                            onTogglePublic = viewModel::setStatsPublic,
                            onPlayTrack = onPlayFav,
                        )

                        // ==================== PINNED TRACK ====================
                        Spacer(Modifier.height(28.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Закреплённый трек",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = textPrimary,
                            )
                            if (!guest) {
                                TextButton(onClick = viewModel::startEdit) {
                                    Text(
                                        text = "Изменить",
                                        color = textMuted,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))

                        val fav = p?.favTrack
                        if (fav != null) {
                            FavoriteTrackCard(
                                fav = fav,
                                onPlay = onPlayFav,
                            )
                        } else {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = surfaceTonal,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(22.dp))
                                    .then(if (!guest) Modifier.clickable(onClick = viewModel::startEdit) else Modifier),
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.MusicNote,
                                        contentDescription = null,
                                        tint = textMuted,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = "Ничего не закреплено",
                                        color = textMuted,
                                        fontSize = 14.sp,
                                    )
                                }
                            }
                        }

                        // ==================== PLAYLISTS ====================
                        Spacer(Modifier.height(28.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Плейлисты",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = textPrimary,
                            )
                            if (playlists.isNotEmpty()) {
                                Text(
                                    text = "${playlists.size}",
                                    color = textMuted,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))

                        if (playlists.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = surfaceTonal,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("Плейлистов пока нет", color = textMuted, fontSize = 14.sp)
                                }
                            }
                        } else {
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                playlists.chunked(3).forEach { rowItems ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        rowItems.forEach { pl ->
                                            Column(
                                                Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(16.dp)),
                                            ) {
                                                Artwork(
                                                    url = pl.cover ?: "",
                                                    size = 120.dp,
                                                    shape = RoundedCornerShape(16.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .aspectRatio(1f)
                                                        .clip(RoundedCornerShape(16.dp)),
                                                )
                                                Spacer(Modifier.height(8.dp))
                                                Text(
                                                    pl.name,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 13.sp,
                                                    color = textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    stringResource(R.string.profile_tracks_count, pl.trackCount),
                                                    fontSize = 12.sp,
                                                    color = textMuted,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        for (i in 0 until (3 - rowItems.size)) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // ==================== EDIT PROFILE ====================
                        Spacer(Modifier.height(8.dp))

                        // Avatar + Banner quick pickers
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .align(Alignment.CenterHorizontally),
                        ) {
                            AvatarBox(
                                url = state.stagedAvatar ?: (p?.avatar ?: "").takeIf { it.isNotBlank() } ?: "",
                                size = 116.dp,
                                border = false,
                            )
                            Surface(
                                shape = CircleShape,
                                color = surfaceTonalHigh,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        avatarPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Outlined.Edit, null, tint = textPrimary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Surface(
                                shape = RoundedCornerShape(99.dp),
                                color = surfaceTonalHigh,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .clickable {
                                        bannerPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.Image, null, tint = textPrimary, modifier = Modifier.size(16.dp))
                                    Text("Сменить баннер", color = textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Spacer(Modifier.height(22.dp))

                        EditLabeledField(
                            label = "Никнейм",
                            icon = Icons.Outlined.Person,
                            value = state.editName,
                            maxLen = 32,
                            surfaceBg = surfaceTonal,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            onValueChange = viewModel::setName,
                        )

                        Spacer(Modifier.height(14.dp))

                        EditLabeledField(
                            label = "Юзернейм",
                            icon = Icons.Outlined.AlternateEmail,
                            value = state.editHandle,
                            maxLen = 20,
                            surfaceBg = surfaceTonal,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            onValueChange = viewModel::setHandle,
                        )
                        val cleanEditHandle = app.votify.mobile.data.FirebaseRest.normalizeHandle(state.editHandle)
                        when {
                            state.checkingHandle -> {
                                Text(
                                    text = "Проверяем юзернейм...",
                                    color = textMuted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 4.dp, start = 8.dp),
                                )
                            }
                            state.handleError != null -> {
                                Text(
                                    text = state.handleError.orEmpty(),
                                    color = Color(0xFFEF4444),
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 4.dp, start = 8.dp),
                                )
                            }
                            state.handleAvailable == true && cleanEditHandle.isNotBlank() -> {
                                Text(
                                    text = if (state.handleIsOwn) "Ваш текущий юзернейм" else "@$cleanEditHandle свободен",
                                    color = if (state.handleIsOwn) textMuted else Color(0xFF22C55E),
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 4.dp, start = 8.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        EditLabeledField(
                            label = "О себе",
                            icon = Icons.Outlined.FormatQuote,
                            value = state.editAbout,
                            maxLen = 120,
                            singleLine = false,
                            placeholder = "Расскажите о себе",
                            surfaceBg = surfaceTonal,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            onValueChange = viewModel::setAbout,
                        )

                        Spacer(Modifier.height(20.dp))

                        // Stats privacy toggle inside Edit Profile
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = surfaceTonal,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = "Публичная статистика",
                                        color = textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = if (statsPublic) "Видна всем в вашем профиле" else "Видна только вам",
                                        color = textMuted,
                                        fontSize = 12.sp,
                                    )
                                }
                                Switch(
                                    checked = statsPublic,
                                    onCheckedChange = viewModel::setStatsPublic,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = RizeCrimson,
                                        uncheckedThumbColor = textMuted,
                                        uncheckedTrackColor = surfaceTonalHigh,
                                        uncheckedBorderColor = Color.Transparent,
                                    ),
                                )
                            }
                        }

                        Spacer(Modifier.height(22.dp))

                        Text(
                            text = "Интеграции",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = textPrimary,
                        )
                        Spacer(Modifier.height(10.dp))

                        IntegrationRow(
                            icon = Icons.Outlined.Send,
                            iconColor = Color(0xFF29B6F6),
                            title = "Telegram",
                            value = state.editTg,
                            placeholder = "@username",
                            surfaceBg = surfaceTonal,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            onValueChange = viewModel::setTg,
                        )

                        Spacer(Modifier.height(8.dp))

                        IntegrationRow(
                            icon = Icons.Outlined.Chat,
                            iconColor = Color(0xFF7289DA),
                            title = "Discord",
                            value = state.editDs,
                            placeholder = "username",
                            surfaceBg = surfaceTonal,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            onValueChange = viewModel::setDs,
                        )

                        Spacer(Modifier.height(8.dp))

                        IntegrationRow(
                            icon = Icons.Outlined.Link,
                            iconColor = textMuted,
                            title = "Сайт",
                            value = state.editSite,
                            placeholder = "https://...",
                            surfaceBg = surfaceTonal,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            onValueChange = viewModel::setSite,
                        )

                        Spacer(Modifier.height(22.dp))

                        Text(
                            text = "Закреп",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = textPrimary,
                        )
                        Spacer(Modifier.height(10.dp))

                        val staged = if (state.favCleared) null else (state.stagedFav ?: p?.favTrack)
                        if (staged != null) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = surfaceTonal,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Artwork(
                                        url = staged.cover,
                                        size = 52.dp,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(RoundedCornerShape(12.dp)),
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            staged.title,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            color = textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            staged.artist,
                                            fontSize = 13.sp,
                                            color = textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(onClick = viewModel::clearFavorite) {
                                        Icon(Icons.Outlined.Close, null, tint = textPrimary, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = surfaceTonal,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(22.dp))
                                    .clickable(onClick = viewModel::setFavoriteFromCurrent),
                            ) {
                                Column(
                                    Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Outlined.MusicNote, null, tint = textMuted, modifier = Modifier.size(22.dp))
                                    Text(
                                        "Поставить текущий трек в закреп",
                                        color = textMuted,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(28.dp))

                        Button(
                            onClick = {
                                keyboardController?.hide()
                                viewModel.save()
                            },
                            enabled = !state.saving && !state.checkingHandle && state.handleError == null,
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = primaryPillBg,
                                contentColor = primaryPillText,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                        ) {
                            if (state.saving) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = primaryPillText)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(stringResource(R.string.profile_save), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }

                        Spacer(Modifier.height(10.dp))

                        Button(
                            onClick = viewModel::cancelEdit,
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = surfaceTonalHigh,
                                contentColor = textPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                        ) {
                            Text(stringResource(R.string.profile_cancel), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        }

                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialChip(
    icon: ImageVector,
    tint: Color,
    label: String,
    bgColor: Color,
    textColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(99.dp),
        color = bgColor,
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(15.dp))
            Text(label, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EditLabeledField(
    label: String,
    icon: ImageVector,
    value: String,
    maxLen: Int,
    singleLine: Boolean = true,
    placeholder: String = "",
    surfaceBg: Color,
    textPrimary: Color,
    textMuted: Color,
    onValueChange: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = textPrimary)
        Spacer(Modifier.height(6.dp))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = surfaceBg,
            modifier = Modifier
                .fillMaxWidth()
                .height(if (singleLine) 54.dp else 94.dp),
        ) {
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = if (singleLine) 0.dp else 12.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(icon, null, tint = textMuted, modifier = Modifier.size(19.dp).padding(top = if (singleLine) 0.dp else 2.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(placeholder, color = textMuted, fontSize = 15.sp)
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = { if (it.length <= maxLen) onValueChange(it) },
                        singleLine = singleLine,
                        textStyle = TextStyle(color = textPrimary, fontSize = 15.sp),
                        cursorBrush = SolidColor(textPrimary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Text(
            "${value.length}/$maxLen",
            color = textMuted,
            fontSize = 11.sp,
            textAlign = TextAlign.End,
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 8.dp, top = 4.dp),
        )
    }
}

@Composable
private fun IntegrationRow(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    value: String,
    placeholder: String,
    surfaceBg: Color,
    textPrimary: Color,
    textMuted: Color,
    onValueChange: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = surfaceBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, null, tint = iconColor, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = textPrimary)
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(color = textPrimary, fontSize = 13.sp),
                    cursorBrush = SolidColor(textPrimary),
                    decorationBox = { inner ->
                        if (value.isEmpty()) {
                            Text(placeholder, color = textMuted, fontSize = 13.sp)
                        }
                        inner()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun AvatarBox(url: String, size: androidx.compose.ui.unit.Dp, border: Boolean = false) {
    val cleanUrl = url.trim()
    val isVectorFallback = cleanUrl.isBlank() || cleanUrl.startsWith("data:image/svg")
    val isDark = LocalVotifyPalette.current.isDark

    Surface(
        shape = CircleShape,
        color = VotifyColors.SurfaceContainerHigh,
        border = if (border) BorderStroke(2.dp, if (isDark) Color(0x33FFFFFF) else VotifyColors.BorderSubtle) else null,
        modifier = Modifier.size(size),
    ) {
        if (!isVectorFallback) {
            Artwork(
                url = cleanUrl,
                size = size,
                shape = CircleShape,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Outlined.Person,
                    contentDescription = null,
                    tint = if (isDark) Color(0xFFD4D4D8) else VotifyColors.TextSecondary,
                    modifier = Modifier.size(size * 0.44f),
                )
            }
        }
    }
}

val BANNER_GRADIENTS: List<List<Color>> = listOf(
    listOf(Color(0xFF7928CA), Color(0xFFFF0080), Color(0xFF11101D)),
    listOf(Color(0xFF00F2FE), Color(0xFF4FACFE), Color(0xFF050B14)),
    listOf(Color(0xFF833AB4), Color(0xFFFD1D1D), Color(0xFFFCB045)),
    listOf(Color(0xFF10B981), Color(0xFF059669), Color(0xFF022C22)),
    listOf(Color(0xFFFF416C), Color(0xFFFF4B2B), Color(0xFF1A0505)),
    listOf(Color(0xFF00C6FF), Color(0xFF0072FF), Color(0xFF030F26)),
    listOf(Color(0xFFA855F7), Color(0xFF6366F1), Color(0xFF0F172A)),
    listOf(Color(0xFFF43F5E), Color(0xFFFB7185), Color(0xFF1E050C)),
    listOf(Color(0xFF18181B), Color(0xFF09090B)),
)

@Composable
fun BannerBox(banner: String, modifier: Modifier = Modifier) {
    val cleanBanner = banner.trim()
    val isDark = LocalVotifyPalette.current.isDark
    val fadeTarget = if (isDark) Color(0xFF0E0E14) else VotifyColors.SurfaceBase
    val base64Bitmap = remember(cleanBanner) {
        if (cleanBanner.startsWith("data:image/") && cleanBanner.contains("base64,")) {
            runCatching {
                val b64 = cleanBanner.substringAfter("base64,")
                val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        } else null
    }

    Box(modifier) {
        val preset = cleanBanner.removePrefix("grad-").toIntOrNull()
        when {
            base64Bitmap != null -> {
                Image(
                    bitmap = base64Bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            cleanBanner.startsWith("http://") || cleanBanner.startsWith("https://") -> {
                AsyncImage(
                    model = cleanBanner,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            preset != null && preset in 1..BANNER_GRADIENTS.size -> Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(BANNER_GRADIENTS[preset - 1])),
            )
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            if (isDark) listOf(Color(0xFF181820), Color(0xFF0E0E14))
                            else listOf(VotifyColors.SurfaceContainer, VotifyColors.SurfaceBase),
                        ),
                    ),
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to (if (isDark) Color.Black.copy(alpha = 0.12f) else fadeTarget.copy(alpha = 0.25f)),
                            0.45f to fadeTarget.copy(alpha = 0.62f),
                            0.85f to fadeTarget.copy(alpha = 0.92f),
                            1.0f to fadeTarget,
                        ),
                    ),
                ),
        )
    }
}

@Composable
fun rememberFavTrackBrush(coverUrl: String?): Brush {
    val context = LocalContext.current
    val isDark = LocalVotifyPalette.current.isDark
    val lightFallback = VotifyColors.SurfaceContainerLow
    var dominantColor by remember(coverUrl) { mutableStateOf<Color?>(null) }

    LaunchedEffect(coverUrl) {
        val cleanUrl = coverUrl?.trim().orEmpty()
        if (cleanUrl.isBlank() || cleanUrl.startsWith("data:image/svg")) {
            dominantColor = null
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            try {
                val bitmap: Bitmap? = if (cleanUrl.startsWith("data:image/") && cleanUrl.contains("base64,")) {
                    val b64 = cleanUrl.substringAfter("base64,")
                    val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                } else {
                    val loader = context.imageLoader
                    val request = ImageRequest.Builder(context)
                        .data(cleanUrl)
                        .size(64)
                        .allowHardware(false)
                        .build()
                    loader.execute(request).drawable?.toBitmap()
                }

                if (bitmap != null) {
                    val palette = Palette.from(bitmap).maximumColorCount(16).generate()
                    val domSwatch = palette.dominantSwatch
                        ?: palette.vibrantSwatch
                        ?: palette.mutedSwatch
                    val rgb = domSwatch?.rgb
                    if (rgb != null) {
                        dominantColor = Color(rgb)
                    } else {
                        val scaled = Bitmap.createScaledBitmap(bitmap, 24, 24, false)
                        var rAcc = 0L
                        var gAcc = 0L
                        var bAcc = 0L
                        var count = 0
                        for (x in 0 until scaled.width) {
                            for (y in 0 until scaled.height) {
                                val pixel = scaled.getPixel(x, y)
                                val pr = android.graphics.Color.red(pixel)
                                val pg = android.graphics.Color.green(pixel)
                                val pb = android.graphics.Color.blue(pixel)
                                val brightness = (pr * 299 + pg * 587 + pb * 114) / 1000
                                if (brightness in 19..234) {
                                    rAcc += pr
                                    gAcc += pg
                                    bAcc += pb
                                    count++
                                }
                            }
                        }
                        if (count > 0) {
                            dominantColor = Color(
                                (rAcc / count).toInt(),
                                (gAcc / count).toInt(),
                                (bAcc / count).toInt(),
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
                // Ignore fallback to null
            }
        }
    }

    return remember(dominantColor, isDark) {
        val dom = dominantColor
        if (!isDark) {
            if (dom != null) {
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to dom.copy(alpha = 0.14f),
                        0.75f to dom.copy(alpha = 0.05f),
                        1.0f to lightFallback,
                    ),
                )
            } else {
                Brush.linearGradient(listOf(lightFallback, lightFallback))
            }
        } else if (dom != null) {
            val r = dom.red
            val g = dom.green
            val b = dom.blue
            val r1 = r * 0.52f
            val g1 = g * 0.52f
            val b1 = b * 0.52f
            val r2 = r * 0.20f
            val g2 = g * 0.20f
            val b2 = b * 0.20f

            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color(red = r1, green = g1, blue = b1, alpha = 0.72f),
                    0.75f to Color(red = r2, green = g2, blue = b2, alpha = 0.95f),
                    1.0f to Color(0xFF101015),
                ),
            )
        } else {
            Brush.linearGradient(
                listOf(Color(0xFF101015), Color(0xFF101015)),
            )
        }
    }
}

@Composable
fun FavoriteTrackCard(
    fav: FavTrackInfo,
    onPlay: (FavTrackInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalVotifyPalette.current.isDark
    val brush = rememberFavTrackBrush(fav.cover)
    val rawArtist = if (fav.artist.isNotBlank() && fav.artist != "Unknown" && fav.artist != "Неизвестный исполнитель") fav.artist else ""
    val displayTitle = fav.title
    val displayArtist = rawArtist.ifBlank { "Неизвестный исполнитель" }
    val titleColor = if (isDark) Color.White else VotifyColors.TextPrimary
    val artistColor = if (isDark) Color(0xFFC8C8D2) else VotifyColors.TextSecondary
    val labelColor = if (isDark) Color(0xFFB4B4BE) else VotifyColors.TextMuted

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color.Transparent else VotifyColors.SurfaceContainerLow)
            .background(brush)
            .clickable(onClick = { onPlay(fav) })
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp)),
            ) {
                Artwork(
                    url = fav.cover,
                    size = 64.dp,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.26f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.PlayArrow,
                        contentDescription = stringResource(R.string.profile_play),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.profile_fav_label).uppercase(),
                    color = labelColor,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = displayArtist,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = artistColor,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
