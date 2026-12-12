package app.votify.mobile.ui.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.R
import app.votify.mobile.ui.components.BackgroundMediaKind
import app.votify.mobile.ui.components.BackgroundMediaLayer
import app.votify.mobile.ui.components.LocalHasAppBackground
import app.votify.mobile.ui.components.VideoThumbnailImage
import app.votify.mobile.ui.components.VotifyTextField
import app.votify.mobile.ui.components.classifyBackgroundMedia
import app.votify.mobile.ui.components.rememberVotifyHaptic
import app.votify.mobile.ui.theme.VotifyColors
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.io.File

internal enum class BackgroundFilter(val label: String) {
    ALL("Все"),
    PHOTOS("Фото"),
    MOTION("GIF и видео"),
}

internal enum class BackgroundSortMode {
    RECENT,
    TYPE_AND_NAME,
}

internal fun filterAndSortBackgrounds(
    items: List<String>,
    filter: BackgroundFilter,
    sortMode: BackgroundSortMode,
    reversed: Boolean,
): List<String> {
    val filtered = items.filter { url ->
        val kind = classifyBackgroundMedia(url)
        when (filter) {
            BackgroundFilter.ALL -> true
            BackgroundFilter.PHOTOS -> kind == BackgroundMediaKind.IMAGE
            BackgroundFilter.MOTION -> kind == BackgroundMediaKind.GIF || kind == BackgroundMediaKind.VIDEO
        }
    }
    val sorted = when (sortMode) {
        BackgroundSortMode.RECENT -> filtered
        BackgroundSortMode.TYPE_AND_NAME -> filtered.sortedWith(
            compareBy<String>(
                {
                    when (classifyBackgroundMedia(it)) {
                        BackgroundMediaKind.VIDEO -> 0
                        BackgroundMediaKind.GIF -> 1
                        BackgroundMediaKind.IMAGE -> 2
                    }
                },
                { it.substringAfterLast('/').lowercase() },
            ),
        )
    }
    return if (reversed) sorted.reversed() else sorted
}

/** Галерея фонов: верхняя панель как в Медиатеке, квадратная сетка, GIF/видео и настройка яркости/размытия. */
@Composable
fun BackgroundsScreen(
    viewModel: SettingsViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeBg = settings.backgroundUrl
    val hasAppBg = LocalHasAppBackground.current
    val haptic = rememberVotifyHaptic()

    var urlDialog by remember { mutableStateOf(false) }
    var addMenuExpanded by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(BackgroundFilter.ALL) }
    var sortMode by rememberSaveable { mutableStateOf(BackgroundSortMode.RECENT) }
    var sortReversed by rememberSaveable { mutableStateOf(false) }
    var tuningTarget by rememberSaveable { mutableStateOf<String?>(null) }

    val allBackgrounds = remember(prefs.backgrounds, activeBg) {
        val list = prefs.backgrounds.toMutableList()
        if (activeBg.isNotBlank() && !list.contains(activeBg)) {
            list.add(0, activeBg)
        }
        list
    }

    val visibleBackgrounds = remember(allBackgrounds, filter, sortMode, sortReversed) {
        filterAndSortBackgrounds(allBackgrounds, filter, sortMode, sortReversed)
    }

    LaunchedEffect(activeBg) {
        if (activeBg.isNotBlank() && activeBg !in prefs.backgrounds) {
            viewModel.addBackground(activeBg)
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { picked ->
            viewModel.importBackgroundFile(picked) { savedPath ->
                tuningTarget = savedPath
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(if (hasAppBg) Color.Transparent else VotifyColors.SurfaceBase),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // Top bar matching LibraryScreen: back + title + sort pill + '+' dropdown menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        onClick = {
                            haptic()
                            onBack()
                        },
                        shape = CircleShape,
                        color = VotifyColors.SurfaceContainerHigh,
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.nav_back),
                                tint = VotifyColors.TextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_backgrounds),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = VotifyColors.TextPrimary,
                        fontSize = 22.sp,
                        maxLines = 1,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Sort & Reverse pill like LibraryScreen
                    Row(
                        modifier = Modifier
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(VotifyColors.SurfaceContainerHigh)
                            .padding(horizontal = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptic()
                                    sortMode = if (sortMode == BackgroundSortMode.RECENT) {
                                        BackgroundSortMode.TYPE_AND_NAME
                                    } else {
                                        BackgroundSortMode.RECENT
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = "Сортировка",
                                tint = if (sortMode != BackgroundSortMode.RECENT) VotifyColors.Primary else VotifyColors.TextPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptic()
                                    sortReversed = !sortReversed
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapVert,
                                contentDescription = "Порядок",
                                tint = if (sortReversed) VotifyColors.Primary else VotifyColors.TextPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }

                    // '+' circle button with Gallery (Photo/GIF/Video) & URL import
                    Box {
                        Surface(
                            onClick = {
                                haptic()
                                addMenuExpanded = true
                            },
                            shape = CircleShape,
                            color = VotifyColors.SurfaceContainerHigh,
                            modifier = Modifier.size(42.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Добавить фон",
                                    tint = VotifyColors.TextPrimary,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }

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
                                    Column {
                                        Text(
                                            "Добавить из галереи",
                                            color = VotifyColors.TextPrimary,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            "Фото, GIF или видео без звука",
                                            color = VotifyColors.TextMuted,
                                            fontSize = 11.sp,
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.PhotoLibrary,
                                        contentDescription = null,
                                        tint = VotifyColors.TextPrimary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = {
                                    addMenuExpanded = false
                                    mediaPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            "Импорт по URL",
                                            color = VotifyColors.TextPrimary,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            "Ссылка на картинку, GIF или видео",
                                            color = VotifyColors.TextMuted,
                                            fontSize = 11.sp,
                                        )
                                    }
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
                                    urlDialog = true
                                },
                            )
                            if (activeBg.isNotBlank()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "Убрать текущий фон",
                                            color = Color(0xFFE4574C),
                                            fontWeight = FontWeight.Medium,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.HideImage,
                                            contentDescription = null,
                                            tint = Color(0xFFE4574C),
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    onClick = {
                                        addMenuExpanded = false
                                        viewModel.applyBackground("")
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Filter tabs row matching LibraryScreen
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackgroundFilter.entries.forEach { tab ->
                    val selected = filter == tab
                    Surface(
                        onClick = {
                            haptic()
                            filter = tab
                        },
                        shape = CircleShape,
                        color = if (selected) VotifyColors.Primary else VotifyColors.SurfaceContainerHigh,
                    ) {
                        Text(
                            text = tab.label,
                            color = if (selected) Color.Black else VotifyColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            if (visibleBackgrounds.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 24.dp, vertical = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Outlined.PhotoLibrary,
                            contentDescription = null,
                            tint = VotifyColors.TextMuted,
                            modifier = Modifier.size(46.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.backgrounds_empty),
                            style = MaterialTheme.typography.titleSmall,
                            color = VotifyColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Нажмите + сверху, чтобы добавить фото, GIF или видео с галереи либо по ссылке",
                            style = MaterialTheme.typography.bodySmall,
                            color = VotifyColors.TextMuted,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = contentPadding.calculateBottomPadding() + 24.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visibleBackgrounds, key = { it }) { bg ->
                        BackgroundTile(
                            url = bg,
                            isSelected = bg == activeBg,
                            onClick = {
                                haptic()
                                tuningTarget = bg
                            },
                            onDelete = {
                                haptic()
                                viewModel.deleteBackground(bg)
                            },
                        )
                    }
                }
            }
        }

        // Fullscreen tuning overlay with square/tall live preview + Brightness/Blur sliders + bottom Apply button
        val selectedUrl = tuningTarget
        if (selectedUrl != null) {
            BackgroundTuneOverlay(
                url = selectedUrl,
                isAlreadyActive = selectedUrl == activeBg,
                initialBrightnessPct = (100 - prefs.bgDim).coerceIn(8, 100),
                initialBlurDp = prefs.bgBlur.coerceIn(0, 40),
                bottomPadding = contentPadding.calculateBottomPadding(),
                onApply = { dim, blur ->
                    viewModel.applyBackgroundWithTuning(selectedUrl, dim, blur)
                    tuningTarget = null
                },
                onClearActive = {
                    viewModel.applyBackground("")
                    tuningTarget = null
                },
                onDelete = {
                    viewModel.deleteBackground(selectedUrl)
                    tuningTarget = null
                },
                onClose = { tuningTarget = null },
            )
        }
    }

    if (urlDialog) {
        var draft by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { urlDialog = false },
            containerColor = VotifyColors.SurfaceContainerHigh,
            titleContentColor = VotifyColors.TextPrimary,
            textContentColor = VotifyColors.TextSecondary,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Импорт по URL") },
            text = {
                Column {
                    Text(
                        "Вставьте прямую ссылку на картинку, GIF/WebP или MP4/WebM видео",
                        style = MaterialTheme.typography.bodySmall,
                        color = VotifyColors.TextMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                    VotifyTextField(draft, { draft = it }, "https://... (.jpg, .gif, .mp4)")
                }
            },
            confirmButton = {
                Text(
                    stringResource(R.string.action_add),
                    color = VotifyColors.Primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable {
                            viewModel.importBackgroundUrl(draft) { imported ->
                                tuningTarget = imported
                            }
                            urlDialog = false
                        }
                        .padding(8.dp),
                )
            },
            dismissButton = {
                Text(
                    stringResource(R.string.action_cancel),
                    color = VotifyColors.TextMuted,
                    modifier = Modifier
                        .clickable { urlDialog = false }
                        .padding(8.dp),
                )
            },
        )
    }
}

@Composable
private fun BackgroundTile(
    url: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val kind = remember(url) { classifyBackgroundMedia(url) }
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .background(VotifyColors.SurfaceContainerHigh)
            .then(
                if (isSelected) {
                    Modifier.border(2.dp, VotifyColors.Primary, RoundedCornerShape(18.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick),
    ) {
        if (kind == BackgroundMediaKind.VIDEO) {
            VideoThumbnailImage(
                url = url,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val context = LocalContext.current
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
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (isSelected) {
            Surface(
                shape = CircleShape,
                color = VotifyColors.Primary,
                contentColor = Color.Black,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .size(26.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Check, null, modifier = Modifier.size(16.dp))
                }
            }
        } else if (kind != BackgroundMediaKind.IMAGE) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            ) {
                Text(
                    text = if (kind == BackgroundMediaKind.VIDEO) "VIDEO" else "GIF",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }

        Surface(
            onClick = onDelete,
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.6f),
            contentColor = Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(28.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Close, null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun BackgroundTuneOverlay(
    url: String,
    isAlreadyActive: Boolean,
    initialBrightnessPct: Int,
    initialBlurDp: Int,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onApply: (dim: Int, blur: Int) -> Unit,
    onClearActive: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val haptic = rememberVotifyHaptic()
    var brightnessPct by remember(url) { mutableIntStateOf(initialBrightnessPct.coerceIn(8, 100)) }
    var blurDp by remember(url) { mutableIntStateOf(initialBlurDp.coerceIn(0, 40)) }
    val dimAlpha = (100 - brightnessPct).coerceIn(0, 92) / 100f

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xF509090B)),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = bottomPadding + 6.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        onClick = onClose,
                        shape = CircleShape,
                        color = VotifyColors.SurfaceContainerHigh,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.nav_back),
                                tint = VotifyColors.TextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_bg_tune),
                        style = MaterialTheme.typography.titleMedium,
                        color = VotifyColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                }

                if (isAlreadyActive) {
                    Surface(
                        onClick = onClearActive,
                        shape = CircleShape,
                        color = VotifyColors.SurfaceContainerHigh,
                    ) {
                        Text(
                            text = "Сбросить",
                            color = VotifyColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                // Live preview card (image, animated GIF, or muted video loop) with subtle UI card mockup
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(VotifyColors.SurfaceContainerHigh),
                ) {
                    BackgroundMediaLayer(
                        url = url,
                        blurDp = blurDp,
                        dimAlpha = dimAlpha,
                        paused = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = VotifyColors.SurfaceContainerHigh.copy(alpha = 0.78f),
                        ) {
                            Text(
                                text = "Предпросмотр под интерфейсом",
                                color = VotifyColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = VotifyColors.SurfaceContainer.copy(alpha = 0.84f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(VotifyColors.Primary.copy(alpha = 0.35f)),
                                )
                                Column(Modifier.weight(1f)) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth(0.55f)
                                            .height(10.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.75f)),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Box(
                                        Modifier
                                            .fillMaxWidth(0.35f)
                                            .height(8.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.4f)),
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = VotifyColors.SurfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "Яркость и размытие",
                            style = MaterialTheme.typography.titleSmall,
                            color = VotifyColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(10.dp))

                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Яркость",
                                style = MaterialTheme.typography.bodyMedium,
                                color = VotifyColors.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "$brightnessPct%",
                                style = MaterialTheme.typography.bodySmall,
                                color = VotifyColors.TextMuted,
                            )
                        }
                        Slider(
                            value = brightnessPct.toFloat(),
                            onValueChange = { brightnessPct = it.toInt().coerceIn(8, 100) },
                            valueRange = 8f..100f,
                            colors = SliderDefaults.colors(
                                thumbColor = VotifyColors.Primary,
                                activeTrackColor = VotifyColors.Primary,
                                inactiveTrackColor = VotifyColors.SurfaceBase,
                            ),
                        )

                        Spacer(Modifier.height(6.dp))

                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.settings_bg_blur),
                                style = MaterialTheme.typography.bodyMedium,
                                color = VotifyColors.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "$blurDp dp",
                                style = MaterialTheme.typography.bodySmall,
                                color = VotifyColors.TextMuted,
                            )
                        }
                        Slider(
                            value = blurDp.toFloat(),
                            onValueChange = { blurDp = it.toInt().coerceIn(0, 40) },
                            valueRange = 0f..40f,
                            colors = SliderDefaults.colors(
                                thumbColor = VotifyColors.Primary,
                                activeTrackColor = VotifyColors.Primary,
                                inactiveTrackColor = VotifyColors.SurfaceBase,
                            ),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
            }

            // Bottom Apply bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = {
                        haptic()
                        onDelete()
                    },
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFFE4574C).copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Color(0xFFE4574C).copy(alpha = 0.35f)),
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.backgrounds_delete),
                            tint = Color(0xFFE4574C),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Surface(
                    onClick = {
                        haptic()
                        onApply(100 - brightnessPct, blurDp)
                    },
                    shape = RoundedCornerShape(18.dp),
                    color = VotifyColors.Primary,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Применить",
                            color = Color.Black,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
