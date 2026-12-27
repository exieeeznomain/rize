package app.votify.mobile.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.R
import app.votify.mobile.data.PlayerDesign
import app.votify.mobile.ui.components.rememberVotifyHaptic

/** «Плеер»: чистый выбор дизайна плеера (RIZE / Spotisy / Pixel player). */
@Composable
fun PlayerSettingsScreen(
    viewModel: SettingsViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenPresets: () -> Unit,
    onEditLayout: () -> Unit,
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val haptic = rememberVotifyHaptic()
    val selectedDesign = PlayerDesign.fromKey(prefs.playerDesign)

    SettingsScaffold(stringResource(R.string.settings_player), contentPadding, onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
        ) {
            SettingsCard {
                SettingsNavRow(
                    icon = Icons.Outlined.Tune,
                    title = stringResource(R.string.player_edit_layout),
                    onClick = onEditLayout,
                )
            }
            SettingsSectionLabel(stringResource(R.string.settings_player_design_section))
            Column(
                modifier = Modifier
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PlayerDesignCard(
                    icon = Icons.Outlined.AutoAwesome,
                    title = stringResource(R.string.player_design_rize_title),
                    subtitle = stringResource(R.string.player_design_rize_desc),
                    selected = selectedDesign == PlayerDesign.Rize,
                    onClick = {
                        haptic()
                        viewModel.updatePrefs { it.copy(playerDesign = PlayerDesign.Rize.key) }
                    },
                )
                PlayerDesignCard(
                    icon = Icons.Outlined.MusicNote,
                    title = stringResource(R.string.player_design_spotisy_title),
                    subtitle = stringResource(R.string.player_design_spotisy_desc),
                    selected = selectedDesign == PlayerDesign.Spotisy,
                    onClick = {
                        haptic()
                        viewModel.updatePrefs { it.copy(playerDesign = PlayerDesign.Spotisy.key) }
                    },
                )
                PlayerDesignCard(
                    icon = Icons.Outlined.GraphicEq,
                    title = stringResource(R.string.player_design_pixel_title),
                    subtitle = stringResource(R.string.player_design_pixel_desc),
                    selected = selectedDesign == PlayerDesign.Pixel,
                    onClick = {
                        haptic()
                        viewModel.updatePrefs { it.copy(playerDesign = PlayerDesign.Pixel.key) }
                    },
                )
                PlayerDesignCard(
                    icon = Icons.Outlined.MusicNote,
                    title = "Apple Music",
                    subtitle = "Минималистичный стиль с динамическим фоном",
                    selected = selectedDesign == PlayerDesign.AppleMusic,
                    onClick = {
                        haptic()
                        viewModel.updatePrefs { it.copy(playerDesign = PlayerDesign.AppleMusic.key) }
                    },
                )
            }
        }
    }
}

@Composable
private fun PlayerDesignCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .settingsGlass(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.09f) else androidx.compose.ui.graphics.Color.Transparent,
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
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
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
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
