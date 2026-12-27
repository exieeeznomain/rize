package app.votify.mobile.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.votify.mobile.R
import app.votify.mobile.ui.components.rememberVotifyHaptic
import app.votify.mobile.ui.settings.ChoiceBottomSheet
import app.votify.mobile.ui.settings.ChoiceOption
import app.votify.mobile.ui.settings.SettingsValueRow
import app.votify.mobile.ui.theme.VotifyColors
import org.json.JSONObject
import kotlin.math.roundToInt

/** The WebView owns geometry and undo history. All editor controls use the app theme. */
@Composable
internal fun BoxScope.PlayerLayoutPanel(
    model: JSONObject,
    command: (String, String) -> Unit,
) {
    // The artwork sits directly behind the editor, including its sheets and menus.
    val colors = MaterialTheme.colorScheme
    MaterialTheme(
        colorScheme = colors.copy(
            surfaceContainer = colors.surfaceContainer.copy(alpha = 1f),
            surfaceContainerLow = colors.surfaceContainerLow.copy(alpha = 1f),
            surfaceContainerHigh = colors.surfaceContainerHigh.copy(alpha = 1f),
            surfaceContainerHighest = colors.surfaceContainerHighest.copy(alpha = 1f),
        ),
    ) {
        PlayerLayoutPanelContent(model, command)
    }
}

@Composable
private fun BoxScope.PlayerLayoutPanelContent(
    model: JSONObject,
    command: (String, String) -> Unit,
) {
    var atTop by remember { mutableStateOf(false) }
    var choosePiece by remember { mutableStateOf(false) }
    var resetMenu by remember { mutableStateOf(false) }
    val haptic = rememberVotifyHaptic()
    val piece = model.optString("piece")
    val choices = remember(model) {
        fun options(field: String): List<ChoiceOption> {
            val entries = model.optJSONObject(field) ?: return emptyList()
            return entries.keys().asSequence().map { ChoiceOption(it, entries.getString(it)) }.toList()
        }
        listOf("pieces", "styles", "shapes").associateWith(::options)
    }
    if (model.optBoolean("dragging")) return
    val pieces = choices.getValue("pieces")
    if (choosePiece) {
        ChoiceBottomSheet(
            title = stringResource(R.string.player_edit_layout),
            options = pieces,
            selected = piece,
            onDismiss = { choosePiece = false },
            onPick = { choosePiece = false; command("piece", it) },
        )
    }
    BoxWithConstraints(
        modifier = Modifier.align(if (atTop) Alignment.TopCenter else Alignment.BottomCenter)
            .systemBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        val limit = maxHeight * 0.55f
        Surface(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(max = limit),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = VotifyColors.TextPrimary,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { command("cancel", "") }) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.action_cancel))
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(23.dp),
                    ) {
                        Row(
                            Modifier.clickable { haptic(); choosePiece = true }.padding(horizontal = 14.dp).height(44.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                pieces.firstOrNull { it.key == piece }?.label.orEmpty(),
                                Modifier.weight(1f), color = VotifyColors.TextPrimary,
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Icon(Icons.Outlined.ExpandMore, null, tint = VotifyColors.TextSecondary)
                        }
                    }
                    IconButton(onClick = { atTop = !atTop }) {
                        Icon(Icons.Outlined.SwapVert, "Перенести панель")
                    }
                    FilledIconButton(onClick = { haptic(); command("save", "") }) {
                        Icon(Icons.Outlined.Check, stringResource(R.string.action_save))
                    }
                }
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("style" to "Стиль", "shape" to "Форма").forEach { (key, title) ->
                        val options = choices.getValue(key + "s")
                        if (options.size > 1) {
                            Box(Modifier.weight(1f)) {
                                SettingsValueRow(
                                    title = title,
                                    value = options.firstOrNull { it.key == model.optString(key) }?.label.orEmpty(),
                                    choiceOptions = options,
                                    onPick = { command(key, it) },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(enabled = model.optBoolean("canUndo"), onClick = { command("undo", "") }) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, "Шаг назад")
                    }
                    Box {
                        IconButton(onClick = { resetMenu = true }) { Icon(Icons.Outlined.MoreHoriz, "Сброс") }
                        DropdownMenu(expanded = resetMenu, onDismissRequest = { resetMenu = false }) {
                            DropdownMenuItem(text = { Text("Сбросить элемент") }, onClick = {
                                resetMenu = false
                                command("reset", "")
                            })
                            DropdownMenuItem(text = { Text("Сбросить всё") }, onClick = {
                                resetMenu = false
                                command("all", "")
                            })
                        }
                    }
                }
                if (!model.optBoolean("fixed")) {
                    val range = if (piece == "background") 100f..200f else 35f..165f
                    var size by remember(model) { mutableFloatStateOf(model.optInt("size", 100).toFloat()) }
                    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Размер", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = size,
                            valueRange = range,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            onValueChange = { size = it; command("size", it.roundToInt().toString()) },
                            onValueChangeFinished = { command("finishSize", "") },
                        )
                        Text("${size.roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = VotifyColors.TextSecondary)
                    }
                }
            }
        }
    }
}
