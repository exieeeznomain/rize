package app.votify.mobile.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ViewStream
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.R
import app.votify.mobile.ui.components.GlassSpec
import app.votify.mobile.ui.components.LocalLiquidGlass
import app.votify.mobile.ui.components.rememberGlassSpec
import app.votify.mobile.ui.components.rememberVotifyHaptic
import app.votify.mobile.ui.components.toGlassSpec
import app.votify.mobile.ui.components.votifyGlass
import app.votify.mobile.ui.theme.VotifyColors
import app.votify.mobile.ui.theme.parseCustomTextColor

/**
 * Redesigned «Внешний вид» (Appearance) screen matching Screenshot 1.
 * Mode cards (System / Dark / Light), AMOLED toggle, Tab Style selector, and Transparency sliders.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterfaceSettingsScreen(
    viewModel: SettingsViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val haptic = rememberVotifyHaptic()

    val glassTypeOptions = listOf(
        "balance" to "Баланс",
        "frosted" to "Матовое",
        "vivid" to "Яркое",
        "clear" to "Чистое",
    )
    val currentGlassLabel = glassTypeOptions.firstOrNull { it.first == prefs.glassType }?.second ?: "Баланс"

    SettingsScaffold(title = "Внешний вид", contentPadding = contentPadding, onBack = onBack) {
        var draftAlpha by remember(prefs.glassAlpha) { mutableFloatStateOf(prefs.glassAlpha.coerceIn(0, 100).toFloat()) }
        var draftBlur by remember(prefs.glassBlur) { mutableFloatStateOf(prefs.glassBlur.coerceIn(0, 60).toFloat()) }
        val liveSpec = remember(prefs.glassEnabled, prefs.glassType, draftAlpha, draftBlur) {
            prefs.copy(
                glassAlpha = draftAlpha.toInt().coerceIn(0, 100),
                glassBlur = draftBlur.toInt().coerceIn(0, 60),
            ).toGlassSpec()
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Spacer(Modifier.height(8.dp))

        // 1. РЕЖИМ ТЕМЫ
        AppearanceSectionLabel(title = "Режим темы")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ThemeModeCard(
                icon = Icons.Outlined.Settings,
                title = "Системная",
                subtitle = "Следовать настройкам системы",
                selected = prefs.themeMode == "system",
                spec = liveSpec,
                onClick = {
                    haptic()
                    viewModel.updatePrefs { it.copy(themeMode = "system") }
                },
            )
            ThemeModeCard(
                icon = Icons.Outlined.DarkMode,
                title = "Тёмная",
                subtitle = "Тёмная тема интерфейса",
                selected = prefs.themeMode == "dark",
                spec = liveSpec,
                onClick = {
                    haptic()
                    viewModel.updatePrefs { it.copy(themeMode = "dark") }
                },
            )
            ThemeModeCard(
                icon = Icons.Outlined.LightMode,
                title = "Светлая",
                subtitle = "Светлая тема интерфейса (чистый белый)",
                selected = prefs.themeMode == "light",
                spec = liveSpec,
                onClick = {
                    haptic()
                    viewModel.updatePrefs { it.copy(themeMode = "light") }
                },
            )
        }

        Spacer(Modifier.height(20.dp))

        // 2. ТЕМА (AMOLED)
        AppearanceSectionLabel(title = "Тема")
        val cardShape = RoundedCornerShape(20.dp)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .votifyGlass(
                    shape = cardShape,
                    baseColor = VotifyColors.SurfaceContainer,
                    spec = liveSpec,
                    showBorder = false,
                ),
            shape = cardShape,
            color = Color.Transparent,
            tonalElevation = 0.dp,
        ) {
            val isAmoled = prefs.themeMode == "dark" && (
                prefs.themeName.equals("amoled", ignoreCase = true) ||
                    prefs.themeName.equals("trueblack", ignoreCase = true) ||
                    prefs.themeName.equals("oled", ignoreCase = true)
                )
            var localAmoled by remember(isAmoled) { mutableStateOf(isAmoled) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptic()
                        val nextChecked = !localAmoled
                        localAmoled = nextChecked
                        val next = if (nextChecked) "amoled" else "neutral"
                        viewModel.updatePrefs { it.copy(themeMode = "dark", themeName = next) }
                    }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "AMOLED",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = VotifyColors.TextPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (localAmoled) "Истинный глубокий чёрный (#000000)" else "Тёмно-графитовый фон",
                        style = MaterialTheme.typography.bodySmall,
                        color = VotifyColors.TextMuted,
                    )
                }
                Switch(
                    checked = localAmoled,
                    onCheckedChange = { checked ->
                        haptic()
                        localAmoled = checked
                        val next = if (checked) "amoled" else "neutral"
                        viewModel.updatePrefs { it.copy(themeMode = "dark", themeName = next) }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Color(0xFF4A4A50),
                        uncheckedThumbColor = Color(0xFFB0B0B6),
                        uncheckedTrackColor = Color(0xFF26262A),
                        uncheckedBorderColor = Color.Transparent,
                    ),
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        // 2.5 ЦВЕТ ШРИФТА — простой выбор: белый или чёрный
        AppearanceSectionLabel(title = "Цвет шрифта")
        val activeHex = prefs.textColorHex.trim()
        val activeLabel = when {
            activeHex.isEmpty() -> "По умолчанию"
            activeHex.equals("#FFFFFF", ignoreCase = true) -> "Белый"
            activeHex.equals("#111114", ignoreCase = true) -> "Чёрный"
            else -> activeHex
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .votifyGlass(
                    shape = cardShape,
                    baseColor = VotifyColors.SurfaceContainer,
                    spec = liveSpec,
                    showBorder = false,
                ),
            shape = cardShape,
            color = Color.Transparent,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Text(
                    text = "Цвет текста в приложении",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = activeLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    listOf("#FFFFFF" to "Белый", "#111114" to "Чёрный").forEach { (hex, label) ->
                        val isSelected = if (hex.equals("#FFFFFF", ignoreCase = true)) {
                            activeHex.isEmpty() || activeHex.equals("#FFFFFF", ignoreCase = true)
                        } else {
                            activeHex.equals(hex, ignoreCase = true)
                        }
                        val swatch = if (hex.equals("#FFFFFF", ignoreCase = true)) Color.White else Color(0xFF111114)
                        Surface(
                            onClick = {
                                haptic()
                                viewModel.updatePrefs { it.copy(textColorHex = hex) }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .weight(1f)
                                .border(
                                    width = if (isSelected) 2.dp else 0.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    shape = RoundedCornerShape(14.dp),
                                ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (isSelected) {
                                    Spacer(Modifier.weight(1f))
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // 3. ПРОЗРАЧНОСТЬ И СТЕКЛО
        AppearanceSectionLabel(title = "Прозрачность и размытие")
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .votifyGlass(
                    shape = cardShape,
                    baseColor = VotifyColors.SurfaceContainer,
                    spec = liveSpec,
                    showBorder = false,
                ),
            shape = cardShape,
            color = Color.Transparent,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                // Row 1: Тип стекла
                Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic()
                                val curIdx = glassTypeOptions.indexOfFirst { it.first == prefs.glassType }
                                val nextIdx = (if (curIdx >= 0) curIdx + 1 else 0) % glassTypeOptions.size
                                viewModel.updatePrefs { it.copy(glassType = glassTypeOptions[nextIdx].first) }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Тип стекла",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = currentGlassLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                    )

                    // Row 3: Уровень прозрачности
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Уровень прозрачности",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${draftAlpha.toInt()}%",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Slider(
                        value = draftAlpha,
                        onValueChange = { draftAlpha = it },
                        onValueChangeFinished = {
                            val v = draftAlpha.toInt()
                            viewModel.updatePrefs { it.copy(glassAlpha = v) }
                        },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.onSurface,
                            activeTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                            inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                    )

                    // Row 4: Уровень размытия (Блюр)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Уровень размытия",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${draftBlur.toInt()} dp",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Slider(
                        value = draftBlur,
                        onValueChange = { draftBlur = it },
                        onValueChangeFinished = {
                            val v = draftBlur.toInt()
                            viewModel.updatePrefs { it.copy(glassBlur = v) }
                        },
                        valueRange = 0f..60f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.onSurface,
                            activeTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                            inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
            }
        }

        Spacer(Modifier.height(20.dp))

        // 4. НИЖНИЙ ДОК (скругление, затемнение 0..100%, блюр)
        AppearanceSectionLabel(title = "Нижний док")
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .votifyGlass(
                    shape = cardShape,
                    baseColor = VotifyColors.SurfaceContainer,
                    spec = liveSpec,
                    showBorder = false,
                ),
            shape = cardShape,
            color = Color.Transparent,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                // Скругление краёв дока
                var draftCorner by remember(prefs.dockCornerRadius) { mutableFloatStateOf(prefs.dockCornerRadius.coerceIn(0, 32).toFloat()) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Скругление краёв",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${draftCorner.toInt()} dp",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Slider(
                    value = draftCorner,
                    onValueChange = { draftCorner = it },
                    onValueChangeFinished = {
                        val v = draftCorner.toInt()
                        viewModel.updatePrefs { it.copy(dockCornerRadius = v) }
                    },
                    valueRange = 0f..32f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onSurface,
                        activeTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                )

                // Затемнение дока (0..100% — до полного непрозрачного чёрного)
                var draftDim by remember(prefs.dockDim) { mutableFloatStateOf(prefs.dockDim.coerceIn(0, 100).toFloat()) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Затемнение",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (draftDim.toInt() >= 100) "100% (полное)" else "${draftDim.toInt()}%",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Slider(
                    value = draftDim,
                    onValueChange = { draftDim = it },
                    onValueChangeFinished = {
                        val v = draftDim.toInt()
                        viewModel.updatePrefs { it.copy(dockDim = v) }
                    },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onSurface,
                        activeTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                )

                // Блюр дока (0..60 dp)
                var draftDockBlur by remember(prefs.dockBlur) { mutableFloatStateOf(prefs.dockBlur.coerceIn(0, 60).toFloat()) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Размытие (Блюр)",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${draftDockBlur.toInt()} dp",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Slider(
                    value = draftDockBlur,
                    onValueChange = { draftDockBlur = it },
                    onValueChangeFinished = {
                        val v = draftDockBlur.toInt()
                        viewModel.updatePrefs { it.copy(dockBlur = v) }
                    },
                    valueRange = 0f..60f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onSurface,
                        activeTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    }
}

@Composable
private fun AppearanceSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
        fontWeight = FontWeight.SemiBold,
        color = VotifyColors.TextMuted,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )
}

@Composable
private fun ThemeModeCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    spec: GlassSpec = rememberGlassSpec(),
    onClick: () -> Unit,
) {
    val cardShape = RoundedCornerShape(20.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .votifyGlass(
                shape = cardShape,
                baseColor = if (selected) VotifyColors.SurfaceContainerHigh else VotifyColors.SurfaceContainer,
                spec = spec,
                showBorder = false,
            )
            .clickable(onClick = onClick),
        shape = cardShape,
        color = Color.Transparent,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
