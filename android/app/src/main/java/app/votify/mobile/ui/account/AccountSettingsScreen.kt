package app.votify.mobile.ui.account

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.ui.settings.SettingsCard
import app.votify.mobile.ui.settings.SettingsDivider
import app.votify.mobile.ui.settings.SettingsNavRow
import app.votify.mobile.ui.settings.SettingsScaffold
import app.votify.mobile.ui.settings.SettingsSectionLabel
import app.votify.mobile.ui.settings.SettingsToggleRow
import app.votify.mobile.ui.theme.VotifyColors
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch

private val DangerRed = Color(0xFFEF4444)

@Composable
fun AccountSettingsScreen(
    viewModel: ProfileViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onEditProfile: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onAfterLogoutOrDelete: () -> Unit,
    onToast: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val statsPublic by viewModel.statsPublic.collectAsStateWithLifecycle()
    val googleClientId by viewModel.googleClientId.collectAsStateWithLifecycle()

    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showResetPasswordDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var confirmPermanentDelete by remember { mutableStateOf(false) }
    var reauthPassword by remember { mutableStateOf("") }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { e ->
            if (e is ProfileEvent.Message) onToast(e.text)
        }
    }

    val acct = account
    val p = state.profile
    val isGuest = acct == null || state.isGuest
    val isExternal = acct != null && acct.uid.startsWith("ext_") && acct.token.isBlank()
    val isFirebase = acct?.isFirebase == true

    val displayName = (p?.name ?: "").takeIf { it.isNotBlank() }
        ?: if (isGuest) "Гость" else state.fallbackName
    val handle = (p?.handle ?: "").takeIf { it.isNotBlank() }
        ?: if (isGuest) "guest" else state.fallbackHandle
    val avatarUrl = state.stagedAvatar ?: p?.avatar.orEmpty()

    val accountBadge = when {
        isGuest -> "Гостевой режим"
        acct?.uid?.startsWith("ext_spotify_") == true -> "Профиль Spotify (локально)"
        acct?.uid?.startsWith("ext_youtube_music_") == true -> "Профиль YouTube Music (локально)"
        isFirebase -> "Аккаунт RIZE (облако)"
        else -> "Локальный сервер"
    }

    if (showResetPasswordDialog && acct != null) {
        AlertDialog(
            onDismissRequest = { showResetPasswordDialog = false },
            containerColor = VotifyColors.SurfaceContainer,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Смена пароля", color = VotifyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Мы отправим письмо со ссылкой для сброса пароля на ${acct.email}.",
                    color = VotifyColors.TextSecondary,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetPasswordDialog = false
                        viewModel.sendPasswordReset()
                    },
                ) {
                    Text("Отправить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetPasswordDialog = false }) {
                    Text("Отмена")
                }
            },
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            containerColor = VotifyColors.SurfaceContainer,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Выйти из аккаунта?", color = VotifyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (isFirebase) {
                        "Локальная библиотека и кэш текущей сессии будут очищены. Ваши облачные данные останутся в аккаунте."
                    } else {
                        "Вы выйдете из профиля, а локальные плейлисты и сессия этого профиля будут очищены."
                    },
                    color = VotifyColors.TextSecondary,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutDialog = false
                        viewModel.logoutAccount(onDone = onAfterLogoutOrDelete)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed, contentColor = Color.White),
                ) {
                    Text("Выйти")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text("Отмена")
                }
            },
        )
    }

    if (showDeleteDialog) {
        val needsReauth = state.deleteReauthProviders.isNotEmpty()
        val supportsGoogleReauth = "google.com" in state.deleteReauthProviders
        val supportsPasswordReauth = "password" in state.deleteReauthProviders || !supportsGoogleReauth

        AlertDialog(
            onDismissRequest = {
                if (!state.deletingAccount) {
                    showDeleteDialog = false
                    viewModel.clearDeleteState()
                    confirmPermanentDelete = false
                    reauthPassword = ""
                }
            },
            containerColor = VotifyColors.SurfaceContainer,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = if (needsReauth) "Подтвердите вход" else "Удалить аккаунт?",
                    color = DangerRed,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!needsReauth) {
                        Text(
                            text = if (isFirebase) {
                                "Аккаунт @$handle и все связанные данные будут удалены без возможности восстановления: профиль, резерв юзернейма, облачные плейлисты, список друзей и учётная запись."
                            } else {
                                "Импортированный профиль @$handle, все локальные плейлисты, лайки, история и сохранённая сессия будут удалены с устройства."
                            },
                            color = VotifyColors.TextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Checkbox(
                                checked = confirmPermanentDelete,
                                onCheckedChange = { confirmPermanentDelete = it },
                                colors = CheckboxDefaults.colors(checkedColor = DangerRed),
                            )
                            Text(
                                text = "Я понимаю, что восстановить аккаунт невозможно",
                                color = VotifyColors.TextPrimary,
                                fontSize = 13.sp,
                            )
                        }
                    } else {
                        Text(
                            text = "В целях безопасности перед удалением аккаунта нужно повторно подтвердить вход.",
                            color = VotifyColors.TextSecondary,
                            fontSize = 13.5.sp,
                        )
                        if (supportsPasswordReauth) {
                            OutlinedTextField(
                                value = reauthPassword,
                                onValueChange = { reauthPassword = it },
                                label = { Text("Текущий пароль") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (supportsGoogleReauth) {
                            OutlinedButton(
                                onClick = {
                                    val gmsOk = GoogleApiAvailability.getInstance()
                                        .isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
                                    if (!gmsOk) {
                                        onToast("Сервисы Google Play недоступны")
                                        return@OutlinedButton
                                    }
                                    scope.launch {
                                        runCatching {
                                            val cm = CredentialManager.create(context)
                                            val opt = GetSignInWithGoogleOption.Builder(googleClientId).build()
                                            val res = cm.getCredential(context, GetCredentialRequest(listOf(opt)))
                                            val cred = res.credential
                                            if (cred is CustomCredential &&
                                                cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                            ) {
                                                GoogleIdTokenCredential.createFrom(cred.data).idToken
                                            } else {
                                                null
                                            }
                                        }.onSuccess { idTok ->
                                            if (idTok != null) {
                                                viewModel.deleteAccount(googleIdTokenForReauth = idTok) {
                                                    showDeleteDialog = false
                                                    confirmPermanentDelete = false
                                                    reauthPassword = ""
                                                    onAfterLogoutOrDelete()
                                                }
                                            }
                                        }.onFailure { e ->
                                            onToast(e.message ?: "Не удалось подтвердить через Google")
                                        }
                                    }
                                },
                                enabled = !state.deletingAccount,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Подтвердить через Google")
                            }
                        }
                    }
                    state.deleteError?.let { err ->
                        Text(err, color = DangerRed, fontSize = 12.5.sp)
                    }
                }
            },
            confirmButton = {
                if (!needsReauth || supportsPasswordReauth) {
                    Button(
                        onClick = {
                            viewModel.deleteAccount(
                                passwordForReauth = if (needsReauth) reauthPassword else null,
                            ) {
                                showDeleteDialog = false
                                confirmPermanentDelete = false
                                reauthPassword = ""
                                onAfterLogoutOrDelete()
                            }
                        },
                        enabled = !state.deletingAccount && if (needsReauth) reauthPassword.isNotBlank() else confirmPermanentDelete,
                        colors = ButtonDefaults.buttonColors(containerColor = DangerRed, contentColor = Color.White),
                    ) {
                        if (state.deletingAccount) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Удалить навсегда")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        viewModel.clearDeleteState()
                        confirmPermanentDelete = false
                        reauthPassword = ""
                    },
                    enabled = !state.deletingAccount,
                ) {
                    Text("Отмена")
                }
            },
        )
    }

    SettingsScaffold("Настройки аккаунта", contentPadding, onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            SettingsSectionLabel("Аккаунт")
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AvatarBox(url = avatarUrl, size = 54.dp, border = false)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = VotifyColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "@$handle",
                            style = MaterialTheme.typography.bodySmall,
                            color = VotifyColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (acct != null && acct.email.isNotBlank() && !isExternal) {
                            Text(
                                text = acct.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = VotifyColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = VotifyColors.SurfaceContainerHigh,
                        ) {
                            Text(
                                text = accountBadge,
                                fontSize = 11.sp,
                                color = VotifyColors.TextSecondary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                if (isGuest) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = onOpenLogin,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Войти или создать аккаунт", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (!isGuest) {
                SettingsSectionLabel("Профиль и данные")
                SettingsCard {
                    SettingsNavRow(
                        icon = Icons.Outlined.Edit,
                        title = "Редактировать профиль",
                        subtitle = "Имя, @юзернейм, аватарка, баннер и ссылки",
                        onClick = {
                            viewModel.startEdit()
                            onEditProfile()
                        },
                    )
                    SettingsDivider()
                    SettingsNavRow(
                        icon = Icons.Outlined.Download,
                        title = "Импорт из Spotify или YouTube Music",
                        subtitle = "Подтянуть плейлисты, лайки и профиль",
                        onClick = onOpenImport,
                    )
                    SettingsDivider()
                    SettingsNavRow(
                        icon = Icons.Outlined.ContentCopy,
                        title = "Скопировать @юзернейм",
                        subtitle = "@$handle",
                        onClick = {
                            clipboard.setText(AnnotatedString("@$handle"))
                            onToast("Скопировано: @$handle")
                        },
                    )
                    acct?.uid?.takeIf { it.isNotBlank() }?.let { uid ->
                        SettingsDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.ContentCopy,
                            title = "Скопировать ID аккаунта",
                            subtitle = uid,
                            onClick = {
                                clipboard.setText(AnnotatedString(uid))
                                onToast("ID аккаунта скопирован")
                            },
                        )
                    }
                }

                SettingsSectionLabel("Приватность и облако")
                SettingsCard {
                    SettingsToggleRow(
                        title = "Публичная статистика",
                        subtitle = if (statsPublic) {
                            "Прослушивания и топ исполнителей видны другим пользователям"
                        } else {
                            "Статистика видна только вам"
                        },
                        checked = statsPublic,
                        onChange = viewModel::setStatsPublic,
                    )
                    if (isFirebase) {
                        SettingsDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.CloudUpload,
                            title = if (state.publishing) "Публикация плейлистов..." else "Опубликовать плейлисты в облако",
                            subtitle = state.publishMsg ?: "Синхронизировать библиотеку и профиль в облаке",
                            onClick = {
                                if (!state.publishing) viewModel.publish()
                            },
                        )
                    }
                }

                if (isFirebase && acct?.email?.contains('@') == true) {
                    SettingsSectionLabel("Безопасность")
                    SettingsCard {
                        SettingsNavRow(
                            icon = Icons.Outlined.LockReset,
                            title = "Сменить пароль",
                            subtitle = "Отправить письмо для сброса пароля на ${acct.email}",
                            onClick = { showResetPasswordDialog = true },
                        )
                    }
                }

                SettingsSectionLabel("Управление аккаунтом")
                SettingsCard {
                    SettingsNavRow(
                        icon = Icons.AutoMirrored.Outlined.Logout,
                        title = "Выйти из аккаунта",
                        subtitle = "Завершить текущую сессию на этом устройстве",
                        onClick = { showLogoutDialog = true },
                    )
                    SettingsDivider()
                    SettingsNavRow(
                        icon = Icons.Outlined.DeleteForever,
                        title = "Удалить аккаунт",
                        subtitle = if (isFirebase) {
                            "Навсегда удалить профиль, юзернейм и данные из облака"
                        } else {
                            "Удалить локальный профиль и импортированные данные"
                        },
                        onClick = {
                            viewModel.clearDeleteState()
                            confirmPermanentDelete = false
                            reauthPassword = ""
                            showDeleteDialog = true
                        },
                    )
                }
            }

            SettingsSectionLabel("Приложение")
            SettingsCard {
                SettingsNavRow(
                    icon = Icons.Outlined.Settings,
                    title = "Общие настройки приложения",
                    subtitle = "Оформление, звук, кэш и язык",
                    onClick = onOpenAppSettings,
                )
            }
        }
    }
}
