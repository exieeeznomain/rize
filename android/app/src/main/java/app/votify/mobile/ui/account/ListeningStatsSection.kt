package app.votify.mobile.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.votify.mobile.data.FavTrackInfo
import app.votify.mobile.data.ListeningStats
import app.votify.mobile.data.ListeningStatsCalculator
import app.votify.mobile.ui.components.Artwork
import app.votify.mobile.ui.theme.LocalVotifyPalette
import app.votify.mobile.ui.theme.VotifyColors

private val StatsCrimson = Color(0xFFFF2438)

@Composable
fun ListeningStatsSection(
    stats: ListeningStats,
    isOwnProfile: Boolean,
    statsPublic: Boolean = false,
    isLocked: Boolean = false,
    onTogglePublic: ((Boolean) -> Unit)? = null,
    onPlayTrack: ((FavTrackInfo) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cardBg = VotifyColors.SurfaceContainerLow
    val cardElevated = VotifyColors.SurfaceContainer
    val textPrimary = VotifyColors.TextPrimary
    val textSecondary = VotifyColors.TextSecondary
    val textMuted = VotifyColors.TextMuted

    Column(modifier = modifier.fillMaxWidth()) {
        // Section header + privacy pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Статистика",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = textPrimary,
                fontSize = 16.sp,
            )
            if (isOwnProfile && onTogglePublic != null) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = if (statsPublic) VotifyColors.Primary.copy(alpha = 0.14f) else cardElevated,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .clickable { onTogglePublic(!statsPublic) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (statsPublic) Icons.Outlined.Public else Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = if (statsPublic) VotifyColors.Primary else textMuted,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (statsPublic) "Видно всем" else "Только для себя",
                            color = if (statsPublic) textPrimary else textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (isLocked) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .blur(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatBentoCard(
                            label = "Прослушано",
                            value = "128",
                            subtitle = "94 уник.",
                            accentValue = false,
                            cardBg = cardBg,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            modifier = Modifier.weight(1f),
                        )
                        StatBentoCard(
                            label = "Время в музыке",
                            value = "8 ч",
                            subtitle = "5 дн. активности",
                            accentValue = false,
                            cardBg = cardBg,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatBentoCard(
                            label = "Серия дней",
                            value = "3",
                            subtitle = "дн. подряд",
                            accentValue = false,
                            cardBg = cardBg,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            modifier = Modifier.weight(1f),
                        )
                        StatBentoCard(
                            label = "Медиатека",
                            value = "24",
                            subtitle = "избр. · 3 плейл.",
                            accentValue = false,
                            cardBg = cardBg,
                            textPrimary = textPrimary,
                            textMuted = textMuted,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cardElevated.copy(alpha = 0.88f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = textPrimary,
                            modifier = Modifier.size(26.dp),
                        )
                        Text(
                            text = "Статистика приватная",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = textPrimary,
                        )
                    }
                }
            }
        } else if (stats.totalPlays == 0) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ShowChart,
                        contentDescription = null,
                        tint = textMuted,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Пока нет прослушиваний",
                            color = textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Включите любимые треки — здесь появятся прослушивания, время и топ исполнителей",
                            color = textMuted,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
            return
        }

        // 2x2 Bento Metric Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatBentoCard(
                label = "Прослушано",
                value = stats.totalPlays.toString(),
                subtitle = "${stats.uniqueTracks} уник.",
                accentValue = false,
                cardBg = cardBg,
                textPrimary = textPrimary,
                textMuted = textMuted,
                modifier = Modifier.weight(1f),
            )
            StatBentoCard(
                label = "Время в музыке",
                value = ListeningStatsCalculator.formatDuration(stats.totalDurationSeconds),
                subtitle = "${stats.activeDays} дн. активности",
                accentValue = false,
                cardBg = cardBg,
                textPrimary = textPrimary,
                textMuted = textMuted,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatBentoCard(
                label = "Серия дней",
                value = "${stats.streakDays}",
                subtitle = if (stats.streakDays == 1) "день подряд" else "дн. подряд",
                accentValue = stats.streakDays >= 2,
                cardBg = cardBg,
                textPrimary = textPrimary,
                textMuted = textMuted,
                modifier = Modifier.weight(1f),
            )
            StatBentoCard(
                label = "Медиатека",
                value = stats.favoritesCount.toString(),
                subtitle = "избр. · ${stats.playlistsCount} плейл.",
                accentValue = false,
                cardBg = cardBg,
                textPrimary = textPrimary,
                textMuted = textMuted,
                modifier = Modifier.weight(1f),
            )
        }

        // Top Artists
        if (stats.topArtists.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Топ исполнителей",
                        color = textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                    stats.topArtists.forEachIndexed { idx, artist ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (idx == 0) StatsCrimson else textMuted,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                modifier = Modifier.width(18.dp),
                            )
                            Artwork(
                                url = artist.cover,
                                size = 38.dp,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape),
                            )
                            Text(
                                text = artist.name,
                                color = textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${artist.plays}",
                                color = textMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatBentoCard(
    label: String,
    value: String,
    subtitle: String,
    accentValue: Boolean,
    cardBg: Color,
    textPrimary: Color,
    textMuted: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cardBg,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
        ) {
            Text(
                text = label,
                color = textMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = if (accentValue) StatsCrimson else textPrimary,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                color = textMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
