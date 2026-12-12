package app.votify.mobile.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.votify.mobile.ui.theme.VotifyColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.R
import app.votify.mobile.data.Track
import app.votify.mobile.ui.components.Artwork
import app.votify.mobile.ui.components.PlaylistNameDialog
import app.votify.mobile.ui.components.rememberGlassSpec
import app.votify.mobile.ui.components.rememberVotifyHaptic
import app.votify.mobile.ui.components.votifyGlass
import app.votify.mobile.ui.components.pressBounce
import androidx.compose.foundation.interaction.MutableInteractionSource

enum class LibraryTab(val label: String) {
    ALL("Все"),
    PLAYLISTS("Плейлисты"),
    ARTISTS("Авторы")
}

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    currentTrackId: String?,
    contentPadding: PaddingValues,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenDownloaded: () -> Unit = onOpenFavorites,
    onOpenHistory: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onImport: () -> Unit,
    onOpenAccount: () -> Unit = onOpenSettings,
    onOpenSearch: () -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
) {
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val downloadedTracks by viewModel.downloadedTracks.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedIds.collectAsStateWithLifecycle()
    val followedArtists by viewModel.followedArtists.collectAsStateWithLifecycle()
    val haptic = rememberVotifyHaptic()

    val favCovers = remember(favorites) {
        favorites.mapNotNull { it.cover.takeIf { c -> c.isNotBlank() } }.distinct().take(4)
    }
    val downloadedCovers = remember(downloadedTracks) {
        downloadedTracks.mapNotNull { it.cover.takeIf { c -> c.isNotBlank() } }
            .distinct()
            .take(4)
    }

    val pagerState = rememberPagerState(pageCount = { LibraryTab.entries.size })
    val coroutineScope = rememberCoroutineScope()
    val activeTab = LibraryTab.entries[pagerState.currentPage]
    var creating by rememberSaveable { mutableStateOf(false) }
    var sortAlpha by rememberSaveable { mutableStateOf(false) }
    var sortReverse by rememberSaveable { mutableStateOf(false) }
    var addMenuExpanded by remember { mutableStateOf(false) }

    val sortedPlaylists = remember(playlists, sortAlpha, sortReverse) {
        val base = if (sortAlpha) playlists.sortedBy { it.name.lowercase() } else playlists
        if (sortReverse) base.reversed() else base
    }

    val hasBg = app.votify.mobile.ui.components.LocalHasAppBackground.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasBg) Color.Transparent else VotifyColors.SurfaceBase),
    ) {
        // 1. TOP HEADER: Unified Sort/Filter pill on left, Search & Add(+) on right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val glassSpec = rememberGlassSpec()
            Row(
                modifier = Modifier
                    .height(42.dp)
                    .votifyGlass(
                        shape = CircleShape,
                        baseColor = VotifyColors.SurfaceContainerHigh,
                        spec = glassSpec,
                        showBorder = glassSpec.enabled,
                    )
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable {
                            haptic()
                            sortAlpha = !sortAlpha
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Sort,
                        contentDescription = "Сортировка",
                        tint = if (sortAlpha) MaterialTheme.colorScheme.primary else VotifyColors.TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable {
                            haptic()
                            sortReverse = !sortReverse
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = "Порядок",
                        tint = if (sortReverse) MaterialTheme.colorScheme.primary else VotifyColors.TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircleIconBtn(
                    icon = Icons.Outlined.Search,
                    desc = "Поиск",
                    onClick = {
                        haptic()
                        onOpenSearch()
                    },
                )
                Box {
                    CircleIconBtn(
                        icon = Icons.Outlined.Add,
                        desc = "Добавить",
                        onClick = {
                            haptic()
                            addMenuExpanded = true
                        },
                    )
                    DropdownMenu(
                        expanded = addMenuExpanded,
                        onDismissRequest = { addMenuExpanded = false },
                        shape = RoundedCornerShape(20.dp),
                        containerColor = VotifyColors.SurfaceContainerHigh,
                        tonalElevation = 0.dp,
                        shadowElevation = 12.dp,
                        border = BorderStroke(1.dp, VotifyColors.BorderSubtle),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Создать плейлист",
                                    color = VotifyColors.TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.Add,
                                    contentDescription = null,
                                    tint = VotifyColors.TextPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = {
                                addMenuExpanded = false
                                creating = true
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Импорт по ссылке или из файла",
                                    color = VotifyColors.TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.Link,
                                    contentDescription = null,
                                    tint = VotifyColors.TextPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = {
                                addMenuExpanded = false
                                onImport()
                            },
                        )
                    }
                }
            }
        }

        // 2. BIG EDITORIAL TABS: Все / Плейлисты / Авторы
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            LibraryTab.entries.forEachIndexed { idx, tab ->
                val selected = activeTab == tab
                Text(
                    text = tab.label,
                    color = if (selected) VotifyColors.TextPrimary else VotifyColors.TextMuted.copy(alpha = 0.6f),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.clickable {
                        haptic()
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(idx)
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        // 3. SWIPEABLE PAGER ACROSS ALL / PLAYLISTS / ARTISTS
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) { pageIndex ->
            val pageTab = LibraryTab.entries[pageIndex]
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 0.dp,
                    bottom = contentPadding.calculateBottomPadding() + 24.dp,
                ),
            ) {
                if (pageTab == LibraryTab.ALL || pageTab == LibraryTab.PLAYLISTS) {
                    val gridItems = buildList<@Composable (Modifier) -> Unit> {
                        add { mod ->
                            LibraryCard(
                                title = "Любимые",
                                sub = "${favorites.size} треков",
                                modifier = mod,
                                onClick = {
                                    haptic()
                                    onOpenFavorites()
                                },
                            ) {
                                SmartCollectionArt(
                                    covers = favCovers,
                                    emptyIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Favorite,
                                            contentDescription = null,
                                            tint = VotifyColors.TextPrimary,
                                            modifier = Modifier.size(26.dp),
                                        )
                                    },
                                )
                            }
                        }
                        add { mod ->
                            LibraryCard(
                                title = "Скачанные",
                                sub = "${downloadedTracks.size} треков",
                                modifier = mod,
                                onClick = {
                                    haptic()
                                    onOpenDownloaded()
                                },
                            ) {
                                SmartCollectionArt(
                                    covers = downloadedCovers,
                                    emptyIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.FileDownload,
                                            contentDescription = null,
                                            tint = VotifyColors.TextPrimary,
                                            modifier = Modifier.size(26.dp),
                                        )
                                    },
                                )
                            }
                        }
                        sortedPlaylists.forEach { pl ->
                            add { mod ->
                                LibraryCard(
                                    title = pl.name,
                                    sub = "${pl.trackCount} треков",
                                    modifier = mod,
                                    onClick = {
                                        haptic()
                                        onOpenPlaylist(pl.id)
                                    },
                                ) {
                                    if (!pl.cover.isNullOrBlank()) {
                                        Artwork(
                                            url = pl.cover,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.fillMaxSize(),
                                            contentDescription = pl.name,
                                        )
                                    } else {
                                        Text(
                                            text = pl.name.take(1).uppercase(),
                                            color = VotifyColors.TextPrimary,
                                            fontSize = 32.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val rows = gridItems.chunked(2)
                    items(rows.size) { rowIdx ->
                        val row = rows[rowIdx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            row[0](Modifier.weight(1f))
                            if (row.size > 1) {
                                row[1](Modifier.weight(1f))
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    item { Spacer(Modifier.height(14.dp)) }
                }

                if (pageTab == LibraryTab.ALL || pageTab == LibraryTab.ARTISTS) {
                    if (pageTab == LibraryTab.ALL && followedArtists.isNotEmpty()) {
                        item {
                            Text(
                                text = "Авторы",
                                color = VotifyColors.TextMuted,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                    }

                    if (followedArtists.isEmpty()) {
                        if (pageTab == LibraryTab.ARTISTS) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 12.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "У вас пока нет сохранённых авторов.\nНажмите на сердечко на странице автора, чтобы сохранить его в медиатеку.",
                                        color = VotifyColors.TextMuted,
                                        fontSize = 14.sp,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    } else {
                        val chunked = followedArtists.chunked(2)
                        items(chunked.size) { rowIndex ->
                            val row = chunked[rowIndex]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                row.forEach { artistItem ->
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                haptic()
                                                onOpenArtist(artistItem.name)
                                            },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.85f)
                                                .aspectRatio(1f)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (artistItem.photoUrl.isNotBlank()) {
                                                Artwork(
                                                    url = artistItem.photoUrl,
                                                    contentDescription = artistItem.name,
                                                    shape = CircleShape,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Text(
                                                    text = artistItem.name.take(1).uppercase(),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    fontSize = 28.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = artistItem.name,
                                            color = VotifyColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "Автор",
                                            color = VotifyColors.TextMuted,
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                                if (row.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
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

@Composable
private fun CircleIconBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
) {
    val glassSpec = rememberGlassSpec()
    Box(
        modifier = Modifier
            .size(42.dp)
            .votifyGlass(
                shape = CircleShape,
                baseColor = VotifyColors.SurfaceContainerHigh,
                spec = glassSpec,
                showBorder = glassSpec.enabled,
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = VotifyColors.TextPrimary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SmartCollectionArt(
    covers: List<String>,
    emptyIcon: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        when {
            covers.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp),
                ) {
                    emptyIcon()
                }
            }
            covers.size < 4 -> {
                Artwork(
                    url = covers.first(),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f)) {
                        Artwork(url = covers[0], shape = RoundedCornerShape(0.dp), modifier = Modifier.weight(1f).fillMaxHeight())
                        Artwork(url = covers[1], shape = RoundedCornerShape(0.dp), modifier = Modifier.weight(1f).fillMaxHeight())
                    }
                    Row(modifier = Modifier.weight(1f)) {
                        Artwork(url = covers[2], shape = RoundedCornerShape(0.dp), modifier = Modifier.weight(1f).fillMaxHeight())
                        Artwork(url = covers[3], shape = RoundedCornerShape(0.dp), modifier = Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryCard(
    title: String,
    sub: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .pressBounce(interactionSource, pressedScale = 0.94f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            color = VotifyColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = sub,
            color = VotifyColors.TextMuted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
