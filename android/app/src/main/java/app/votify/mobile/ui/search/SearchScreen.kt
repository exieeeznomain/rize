package app.votify.mobile.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.R
import app.votify.mobile.data.DeezerAlbum
import app.votify.mobile.data.DeezerArtist
import app.votify.mobile.data.Track
import app.votify.mobile.ui.components.rememberGlassSpec
import app.votify.mobile.ui.components.votifyGlass
import app.votify.mobile.ui.components.Artwork
import app.votify.mobile.ui.components.PillChip
import app.votify.mobile.ui.components.SectionHeader
import app.votify.mobile.ui.components.TrackRow
import app.votify.mobile.ui.theme.VotifyColors
import java.text.NumberFormat
import java.util.Locale

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    currentTrackId: String?,
    contentPadding: PaddingValues,
    onPlay: (List<Track>, Int) -> Unit,
    onMore: (Track) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenArtist: (String) -> Unit = {},
    onOpenDeezerCollection: (kind: String, id: Long, title: String, cover: String) -> Unit = { _, _, _, _ -> },
    onBack: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current

    val hasBg = app.votify.mobile.ui.components.LocalHasAppBackground.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasBg) Color.Transparent else VotifyColors.SurfaceBase)
            .statusBarsPadding(),
    ) {
        // Editorial Header matching Library & Settings
        Text(
            text = "Поиск",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = VotifyColors.TextPrimary,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        )

        // Sleek borderless tonal Search bar (with liquid glass when enabled)
        var isFocused by remember { mutableStateOf(false) }
        val glassSpec = rememberGlassSpec()
        val barShape = RoundedCornerShape(16.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(48.dp)
                .votifyGlass(
                    shape = barShape,
                    baseColor = if (isFocused) VotifyColors.SurfaceContainerHigh else VotifyColors.SurfaceContainer,
                    spec = glassSpec,
                    showBorder = false,
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = if (isFocused) MaterialTheme.colorScheme.primary else VotifyColors.TextMuted,
                modifier = Modifier.size(20.dp),
            )

            Box(modifier = Modifier.weight(1f)) {
                if (state.query.isEmpty()) {
                    Text(
                        text = "Треки, авторы, альбомы...",
                        color = VotifyColors.TextMuted,
                        fontSize = 15.sp,
                    )
                }
                BasicTextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        viewModel.submit()
                    }),
                    textStyle = TextStyle(
                        color = VotifyColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused },
                )
            }

            if (state.query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(VotifyColors.SurfaceContainerHighest)
                        .clickable { viewModel.clear() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.search_clear),
                        tint = VotifyColors.TextPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Filter chips row when searching
        AnimatedVisibility(visible = state.query.isNotEmpty() || state.searched) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                items(SearchFilter.values()) { f ->
                    PillChip(
                        text = f.label,
                        selected = state.filter == f,
                        onClick = { viewModel.setFilter(f) },
                    )
                }
            }
        }

        // Search Content / Results
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            when {
                state.isLoading -> item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = VotifyColors.Primary, strokeWidth = 2.dp)
                    }
                }

                state.error != null || state.offline -> item {
                    StatusBlock(
                        title = if (state.offline) stringResource(R.string.search_no_internet_title) else stringResource(R.string.search_error),
                        subtitle = if (state.offline) stringResource(R.string.search_no_internet_sub) else (state.error ?: ""),
                        action = stringResource(R.string.search_retry),
                        onAction = viewModel::retry,
                    )
                }

                state.query.isBlank() && !state.searched -> {
                    // 1. Recent queries / history
                    if (state.historyItems.isNotEmpty() || state.recent.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "Недавние запросы",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                        if (state.historyItems.isNotEmpty()) {
                            items(state.historyItems.take(5)) { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (item.track != null) {
                                                onPlay(listOf(item.track), 0)
                                            } else {
                                                viewModel.onQueryChange(item.query)
                                                viewModel.submit()
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (item.cover.isNotBlank()) {
                                        Artwork(
                                            url = item.cover,
                                            size = 44.dp,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(VotifyColors.SurfaceContainer),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.History,
                                                contentDescription = null,
                                                tint = VotifyColors.TextMuted,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title.ifBlank { item.query },
                                            color = VotifyColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (item.subtitle.isNotBlank()) {
                                            Text(
                                                text = item.subtitle,
                                                color = VotifyColors.TextMuted,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            items(state.recent.take(5)) { q ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.onQueryChange(q)
                                            viewModel.submit()
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.History,
                                        contentDescription = null,
                                        tint = VotifyColors.TextMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = q,
                                        color = VotifyColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(10.dp)) }
                    }

                    // 2. Deezer Editorial Playlists ("Подборки")
                    if (state.chartPlaylists.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "Подборки",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(state.chartPlaylists) { pl ->
                                    Column(
                                        modifier = Modifier
                                            .width(152.dp)
                                            .clickable {
                                                onOpenDeezerCollection("playlist", pl.id, pl.title, pl.picture)
                                            },
                                    ) {
                                        Artwork(
                                            url = pl.picture,
                                            size = 152.dp,
                                            shape = RoundedCornerShape(14.dp),
                                            contentDescription = pl.title,
                                        )
                                        Spacer(Modifier.height(7.dp))
                                        Text(
                                            text = pl.title,
                                            color = VotifyColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (pl.nbTracks > 0) {
                                            Text(
                                                text = "${pl.nbTracks} треков",
                                                color = VotifyColors.TextMuted,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                    }

                    // 3. Chart Albums ("Альбомы недели")
                    if (state.chartAlbums.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "Альбомы недели",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(state.chartAlbums) { album ->
                                    Column(
                                        modifier = Modifier
                                            .width(152.dp)
                                            .clickable {
                                                onOpenDeezerCollection(
                                                    "album",
                                                    album.id,
                                                    album.title,
                                                    album.coverBig.ifBlank { album.cover },
                                                )
                                            },
                                    ) {
                                        Artwork(
                                            url = album.coverBig.ifBlank { album.cover },
                                            size = 152.dp,
                                            shape = RoundedCornerShape(14.dp),
                                            contentDescription = album.title,
                                        )
                                        Spacer(Modifier.height(7.dp))
                                        Text(
                                            text = album.title,
                                            color = VotifyColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = album.artistName,
                                            color = VotifyColors.TextMuted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                    }

                    // 4. Fresh Editorial Releases ("Самые свежие релизы")
                    if (state.editorialReleases.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "Самые свежие релизы",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(state.editorialReleases) { rel ->
                                    Column(
                                        modifier = Modifier
                                            .width(152.dp)
                                            .clickable {
                                                onOpenDeezerCollection(
                                                    "album",
                                                    rel.id,
                                                    rel.title,
                                                    rel.coverBig.ifBlank { rel.cover },
                                                )
                                            },
                                    ) {
                                        Artwork(
                                            url = rel.coverBig.ifBlank { rel.cover },
                                            size = 152.dp,
                                            shape = RoundedCornerShape(14.dp),
                                            contentDescription = rel.title,
                                        )
                                        Spacer(Modifier.height(7.dp))
                                        Text(
                                            text = rel.title,
                                            color = VotifyColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = rel.artistName,
                                            color = VotifyColors.TextMuted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                    }

                    // 5. Today's Hits ("Сегодняшние хиты")
                    if (state.popularItems.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "Сегодняшние хиты",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(state.popularItems) { pop ->
                                    Column(
                                        modifier = Modifier
                                            .width(152.dp)
                                            .clickable {
                                                if (pop.track != null) {
                                                    onPlay(listOf(pop.track), 0)
                                                } else if (pop.artistName.isNotBlank()) {
                                                    onOpenArtist(pop.artistName)
                                                }
                                            },
                                    ) {
                                        Artwork(
                                            url = pop.cover,
                                            size = 152.dp,
                                            shape = RoundedCornerShape(14.dp),
                                            contentDescription = pop.title,
                                        )
                                        Spacer(Modifier.height(7.dp))
                                        Text(
                                            text = pop.title,
                                            color = VotifyColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = pop.subtitle,
                                            color = VotifyColors.TextMuted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                state.searched && state.results.isEmpty() && state.artistResults.isEmpty() && state.albumResults.isEmpty() -> item {
                    StatusBlock(
                        title = stringResource(R.string.search_empty),
                        subtitle = stringResource(R.string.search_empty_hint),
                    )
                }

                else -> {
                    // Лучший результат — всегда автор (если найден), иначе первый трек
                    val topArtist = if (state.filter == SearchFilter.All) state.artistResults.firstOrNull() else null
                    val showTopTrack = topArtist == null && state.results.isNotEmpty() && state.filter == SearchFilter.All
                    if (topArtist != null) {
                        item {
                            TopArtistCard(
                                artist = topArtist,
                                onClick = { onOpenArtist(topArtist.name) },
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                    } else if (showTopTrack) {
                        item {
                            TopResultCard(
                                track = state.results.first(),
                                onClick = {
                                    viewModel.addTrackToHistory(state.results.first())
                                    onPlay(state.results, 0)
                                },
                                onMore = { onMore(state.results.first()) },
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                    }

                    // Треки
                    if (state.results.isNotEmpty() && (state.filter == SearchFilter.All || state.filter == SearchFilter.Tracks)) {
                        item {
                            SectionHeader(
                                title = "Треки",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }

                        val tracks = if (showTopTrack) state.results.drop(1) else state.results
                        itemsIndexed(tracks, key = { i, t -> "$i-${t.id}" }) { i, t ->
                            TrackRow(
                                track = t,
                                isCurrent = t.id == currentTrackId,
                                onClick = {
                                    viewModel.addTrackToHistory(t)
                                    onPlay(state.results, if (showTopTrack) i + 1 else i)
                                },
                                onMore = { onMore(t) },
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                        item { Spacer(Modifier.height(12.dp)) }
                    }

                    // Артисты
                    if (state.artistResults.isNotEmpty() && (state.filter == SearchFilter.All || state.filter == SearchFilter.Artists)) {
                        item {
                            SectionHeader(
                                title = "Артисты",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(if (topArtist != null) state.artistResults.drop(1) else state.artistResults) { artist ->
                                    ArtistSearchResultCard(
                                        artist = artist,
                                        onClick = { onOpenArtist(artist.name) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }

                    // Альбомы — сеткой в две колонки
                    if (state.albumResults.isNotEmpty() && (state.filter == SearchFilter.All || state.filter == SearchFilter.Albums)) {
                        item {
                            SectionHeader(
                                title = "Альбомы",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                        items(state.albumResults.chunked(2)) { rowAlbums ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                rowAlbums.forEach { album ->
                                    AlbumSearchResultCard(
                                        album = album,
                                        onClick = {
                                            onOpenDeezerCollection(
                                                "album",
                                                album.id,
                                                album.title,
                                                album.coverBig.ifBlank { album.cover },
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowAlbums.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        item { Spacer(Modifier.height(12.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistSearchResultCard(
    artist: DeezerArtist,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(105.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(90.dp)
                .clip(CircleShape)
                .background(VotifyColors.SurfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            Artwork(
                url = artist.pictureBig.ifBlank { artist.picture },
                size = 90.dp,
                shape = CircleShape,
                contentDescription = artist.name,
            )
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = artist.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = VotifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )

        if (artist.nbFan > 0) {
            Text(
                text = "${NumberFormat.getNumberInstance(Locale.getDefault()).format(artist.nbFan)} фанов",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                color = VotifyColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Крупная карточка лучшего совпадения — как в эталонном дизайне поиска. */
@Composable
private fun TopResultCard(
    track: Track,
    onClick: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            url = track.cover,
            size = 64.dp,
            shape = RoundedCornerShape(12.dp),
            contentDescription = track.title,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = VotifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = VotifyColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onMore) {
            Icon(Icons.Outlined.MoreVert, contentDescription = null, tint = VotifyColors.TextMuted)
        }
    }
}

/** Карточка лучшего совпадения — автор (круглая аватарка), всегда в самом верху поиска. */
@Composable
private fun TopArtistCard(
    artist: DeezerArtist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            url = artist.pictureBig.ifBlank { artist.picture },
            size = 64.dp,
            shape = CircleShape,
            contentDescription = artist.name,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = artist.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = VotifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "Артист",
                style = MaterialTheme.typography.bodyMedium,
                color = VotifyColors.TextMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AlbumSearchResultCard(
    album: DeezerAlbum,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Artwork(
                url = album.coverBig.ifBlank { album.cover },
                size = maxWidth,
                shape = RoundedCornerShape(12.dp),
                contentDescription = album.title,
            )
        }

        Spacer(Modifier.height(7.dp))

        Text(
            text = album.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = VotifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        val year = album.releaseDate.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty()
        Text(
            text = listOf(album.artistName, year).filter { it.isNotBlank() }.joinToString(", "),
            style = MaterialTheme.typography.bodySmall,
            color = VotifyColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StatusBlock(
    title: String,
    subtitle: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = VotifyColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = VotifyColors.TextMuted,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            PillChip(text = action, selected = true, onClick = onAction)
        }
    }
}
