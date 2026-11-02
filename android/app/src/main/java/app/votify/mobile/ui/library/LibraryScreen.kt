package app.votify.mobile.ui.library

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.R
import app.votify.mobile.data.Track
import app.votify.mobile.data.local.PlaylistSummary
import app.votify.mobile.ui.components.Artwork
import app.votify.mobile.ui.components.CircleIconButton
import app.votify.mobile.ui.components.PillChip
import app.votify.mobile.ui.components.PlaylistNameDialog
import app.votify.mobile.ui.components.SectionHeader
import app.votify.mobile.ui.components.TrackRow
import app.votify.mobile.ui.components.VotifyCard
import app.votify.mobile.ui.components.pluralTracks
import app.votify.mobile.ui.theme.VotifyColors

private enum class LibraryFilter(val title: String) {
    All("Все"),
    Playlists("Плейлисты"),
    History("История"),
    Tracks("Треки"),
    Artists("Артисты"),
}

/**
 * «Моя Медиатека»: Favourites hero (live count + play), playlists grid with "new playlist",
 * recent history preview. All data comes from Room via [LibraryViewModel].
 */
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    currentTrackId: String?,
    contentPadding: PaddingValues,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onImport: () -> Unit,
) {
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedIds.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()

    var filter by rememberSaveable { mutableStateOf(LibraryFilter.All) }
    var creating by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp,
        ),
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Моя медиатека",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp,
                    ),
                    color = Color.White,
                )
                Surface(
                    onClick = onOpenSettings,
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.nav_settings),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }

        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
            ) {
                items(LibraryFilter.entries) { f ->
                    val isSelected = f == filter
                    Surface(
                        onClick = { filter = f },
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) Color.White.copy(alpha = 0.20f) else Color.Transparent,
                        border = if (isSelected) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier.height(40.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        ) {
                            Text(
                                text = f.title,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                ),
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.65f),
                            )
                        }
                    }
                }
            }
        }

        if (filter == LibraryFilter.All) {
            item {
                FavoritesHero(
                    favorites = favorites,
                    onOpen = onOpenFavorites,
                    onPlay = { if (favorites.isNotEmpty()) onPlay(favorites, 0) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(12.dp))
                ImportServiceCard(onImport = onImport, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(16.dp))
            }
        }

        if (filter == LibraryFilter.All) {
            item {
                SectionHeader(
                    title = stringResource(R.string.library_playlists),
                    action = stringResource(R.string.library_new_playlist),
                    onAction = { creating = true },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            if (playlists.isEmpty()) {
                item {
                    EmptyHint(
                        text = stringResource(R.string.library_playlists_empty),
                        icon = Icons.Outlined.QueueMusic,
                        actionLabel = stringResource(R.string.action_create),
                        onAction = { creating = true },
                    )
                }
            } else {
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        items(playlists, key = { it.id }) { p ->
                            PlaylistCard(p, onClick = { onOpenPlaylist(p.id) })
                        }
                        item {
                            NewPlaylistCard(onClick = { creating = true })
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }

        if (filter == LibraryFilter.Playlists) {
            item {
                SectionHeader(
                    title = stringResource(R.string.library_playlists),
                    action = stringResource(R.string.library_new_playlist),
                    onAction = { creating = true },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            if (playlists.isEmpty()) {
                item {
                    EmptyHint(
                        text = stringResource(R.string.library_playlists_empty),
                        icon = Icons.Outlined.QueueMusic,
                        actionLabel = stringResource(R.string.action_create),
                        onAction = { creating = true },
                    )
                }
            } else {
                val gridItems: List<LibraryPlaylistItem> = listOf(LibraryPlaylistItem.Create) + playlists.map { LibraryPlaylistItem.Playlist(it) }
                items(gridItems.chunked(2)) { rowItems ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowItems.forEach { item ->
                            when (item) {
                                is LibraryPlaylistItem.Create -> {
                                    NewPlaylistGridCard(
                                        onClick = { creating = true },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                is LibraryPlaylistItem.Playlist -> {
                                    PlaylistGridCard(
                                        p = item.summary,
                                        onClick = { onOpenPlaylist(item.summary.id) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        if (rowItems.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }

        if (filter == LibraryFilter.All || filter == LibraryFilter.History) {
            item {
                SectionHeader(
                    title = stringResource(R.string.library_history),
                    action = if (recent.isNotEmpty()) stringResource(R.string.action_more) else null,
                    onAction = onOpenHistory,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            if (recent.isEmpty()) {
                item { EmptyHint(text = stringResource(R.string.library_history_empty), icon = Icons.Outlined.History) }
            } else {
                val shown = if (filter == LibraryFilter.History) recent else recent.take(6)
                items(shown, key = { it.id }) { t ->
                    TrackRow(
                        track = t,
                        isCurrent = t.id == currentTrackId,
                        onClick = { onPlay(shown, shown.indexOf(t)) },
                        onMore = { viewModel.openMenu(t) },
                        modifier = Modifier.padding(horizontal = 4.dp),
                        downloaded = t.id in downloadedIds,
                        downloadFraction = downloadProgress[t.id]?.fraction,
                    )
                }
            }
        }
    }

    if (creating) {
        PlaylistNameDialog(
            title = stringResource(R.string.library_new_playlist),
            confirm = stringResource(R.string.action_create),
            onDismiss = { creating = false },
            onConfirm = { name ->
                creating = false
                viewModel.createPlaylist(name)
            },
        )
    }
}

/** «Импортировать из сервиса» card: opens the import screen. */
@Composable
private fun ImportServiceCard(onImport: () -> Unit, modifier: Modifier = Modifier) {
    val cardBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val iconCircleBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    val iconTint = MaterialTheme.colorScheme.primary
    val titleColor = MaterialTheme.colorScheme.onSurface
    val subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(cardBg)
            .clickable(onClick = onImport)
            .padding(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(iconCircleBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Download,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Импортировать из сервиса",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Spotify, YouTube, SoundCloud",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                    ),
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "›",
                fontSize = 24.sp,
                color = subtitleColor,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
    }
}

@Composable
private fun FavoritesHero(favorites: List<Track>, onOpen: () -> Unit, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.White.copy(alpha = 0.08f),
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.12f)),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Любимые",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = Color.White,
                )
                Text(
                    text = pluralTracks(favorites.size),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                    ),
                    color = Color.White.copy(alpha = 0.65f),
                )
            }
            IconButton(
                onClick = onPlay,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.player_play),
                    tint = accent,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
    }
}

private sealed interface LibraryPlaylistItem {
    data object Create : LibraryPlaylistItem
    data class Playlist(val summary: PlaylistSummary) : LibraryPlaylistItem
}

@Composable
private fun PlaylistGridCard(
    p: PlaylistSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Artwork(
            url = p.cover,
            size = 150.dp,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        )
        Text(
            text = p.name,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = pluralTracks(p.trackCount),
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
            ),
            color = Color.White.copy(alpha = 0.65f),
        )
    }
}

@Composable
private fun NewPlaylistGridCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Add,
                null,
                tint = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.size(36.dp),
            )
        }
        Text(
            text = "Новый",
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = "Создать",
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
            ),
            color = Color.White.copy(alpha = 0.65f),
        )
    }
}

@Composable
private fun PlaylistCard(p: PlaylistSummary, onClick: () -> Unit) {
    Column(
        Modifier
            .width(150.dp)
            .clickable(onClick = onClick),
    ) {
        Artwork(
            url = p.cover,
            size = 150.dp,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.size(150.dp),
        )
        Text(
            text = p.name,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = pluralTracks(p.trackCount),
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
            ),
            color = Color.White.copy(alpha = 0.65f),
        )
    }
}

@Composable
private fun NewPlaylistCard(onClick: () -> Unit) {
    Column(
        Modifier
            .width(150.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .size(150.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Add, null, tint = Color.White.copy(alpha = 0.65f), modifier = Modifier.size(36.dp))
        }
        Text(
            text = "Новый",
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = "Создать",
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
            ),
            color = Color.White.copy(alpha = 0.65f),
        )
    }
}

@Composable
private fun EmptyHint(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    VotifyCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = VotifyColors.TextMuted, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(8.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = VotifyColors.TextMuted, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(12.dp))
                PillChip(text = actionLabel, selected = true, onClick = onAction)
            }
        }
    }
}
