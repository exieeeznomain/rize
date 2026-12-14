package app.votify.mobile.ui.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.ui.theme.VotifyColors
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * RIZE Dark Crimson Account screen (Login / Register / Password Reset).
 * Uses the exact same visual language and Unbounded display typography as [WelcomeOverlay].
 */
@Composable
fun AccountScreen(
    viewModel: AccountViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var email by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var newPassword by rememberSaveable { mutableStateOf("") }
    var googleError by remember { mutableStateOf<String?>(null) }
    var webLoginService by remember { mutableStateOf<app.votify.mobile.data.ExternalService?>(null) }
    var importingExternal by remember { mutableStateOf(false) }

    LaunchedEffect(account, importingExternal) {
        if (account != null && !importingExternal) onBack()
    }

    if (webLoginService != null) {
        val svc = webLoginService!!
        ServiceWebLoginDialog(
            service = svc,
            onDismiss = { webLoginService = null },
            onImported = { imported ->
                webLoginService = null
                importingExternal = true
                scope.launch {
                    runCatching {
                        app.votify.mobile.data.ServiceAccountImporter.applyImportedAccount(
                            app.votify.mobile.VotifyApp.instance,
                            imported,
                            applyProfile = true,
                        )
                    }.onSuccess { summary ->
                        importingExternal = false
                        android.widget.Toast.makeText(
                            context,
                            "Импортировано из ${summary.service.displayName}: ${summary.playlistsCount} плейл., ${summary.likedCount} лайков",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                        onBack()
                    }.onFailure { e ->
                        importingExternal = false
                        googleError = e.message ?: "Ошибка импорта профиля"
                    }
                }
            },
        )
    }

    if (account != null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(VotifyColors.SurfaceBase),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = RizeRed)
        }
        return
    }

    fun startGoogleSignIn() {
        val gmsOk = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        if (!gmsOk) {
            googleError = "Сервисы Google Play недоступны на этом устройстве"
            return
        }
        scope.launch {
            googleError = null
            runCatching {
                val cm = CredentialManager.create(context)
                val opt = GetSignInWithGoogleOption.Builder(state.googleClientId).build()
                val res = cm.getCredential(context, GetCredentialRequest(listOf(opt)))
                val cred = res.credential
                if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    GoogleIdTokenCredential.createFrom(cred.data).idToken
                } else {
                    null
                }
            }.onSuccess { token ->
                if (token != null) viewModel.googleSignIn(token)
            }.onFailure { e ->
                if (e !is GetCredentialCancellationException) {
                    googleError = e.message ?: "Не удалось войти через Google"
                }
            }
        }
    }

    val topTitle = when (state.mode) {
        AccountMode.Login -> "Вход"
        AccountMode.Register -> "Регистрация"
        AccountMode.ForgotEmail, AccountMode.ForgotCode -> "Восстановление"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VotifyColors.SurfaceBase)
            .verticalScroll(rememberScrollState())
            .padding(
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            )
            .padding(horizontal = 22.dp),
    ) {
        RizeTopBar(
            title = topTitle,
            onBack = {
                if (state.mode == AccountMode.ForgotEmail || state.mode == AccountMode.ForgotCode) {
                    viewModel.setMode(AccountMode.Login)
                } else {
                    onBack()
                }
            },
        )

        Spacer(Modifier.height(22.dp))

        when (state.mode) {
            AccountMode.Login -> {
                Text(
                    text = "Войти в RIZE",
                    fontFamily = RizeDisplayFont,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VotifyColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(22.dp))

                RizeTextField(
                    value = email,
                    onValueChange = { email = it },
                    placeholder = "Адрес электронной почты",
                    keyboardType = KeyboardType.Email,
                )

                Spacer(Modifier.height(14.dp))

                RizePasswordField(
                    value = password,
                    onValueChange = { password = it },
                    visible = passwordVisible,
                    onToggleVisible = { passwordVisible = !passwordVisible },
                    placeholder = "Ваш пароль",
                )

                val err = state.error ?: googleError
                if (err != null) {
                    Spacer(Modifier.height(12.dp))
                    RizeErrorBanner(formatAuthError(err))
                }

                Spacer(Modifier.height(20.dp))

                RizePrimaryButton(
                    text = if (state.loading) "Входим..." else "Войти",
                    enabled = email.contains('@') && password.isNotBlank() && !state.loading,
                    onClick = { viewModel.login(email, password) },
                )

                Spacer(Modifier.height(12.dp))

                Text(
                    text = "Забыли пароль?",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = VotifyColors.TextMuted,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { viewModel.setMode(AccountMode.ForgotEmail) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )

                Spacer(Modifier.height(28.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(text = "или", fontSize = 13.5.sp, color = VotifyColors.TextMuted)
                    ExternalAuthCirclesRow(
                        onGoogle = ::startGoogleSignIn,
                        onYoutubeMusic = { webLoginService = app.votify.mobile.data.ExternalService.YOUTUBE_MUSIC },
                        onSpotify = { webLoginService = app.votify.mobile.data.ExternalService.SPOTIFY },
                        buttonSizeDp = 52,
                        borderColor = BorderMuted,
                    )
                    Text(
                        text = "Нет аккаунта? Зарегистрироваться",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RizeRed,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { viewModel.setMode(AccountMode.Register) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            AccountMode.Register -> {
                var isCheckingUsername by remember { mutableStateOf(false) }
                var usernameStatus by remember { mutableStateOf<app.votify.mobile.data.UsernameAvailability?>(null) }
                val cleanUsername = app.votify.mobile.data.FirebaseRest.normalizeHandle(username)

                LaunchedEffect(cleanUsername) {
                    if (cleanUsername.isEmpty()) {
                        isCheckingUsername = false
                        usernameStatus = null
                        return@LaunchedEffect
                    }
                    if (!app.votify.mobile.data.FirebaseRest.isValidHandle(cleanUsername)) {
                        isCheckingUsername = false
                        usernameStatus = app.votify.mobile.data.UsernameAvailability.INVALID
                        return@LaunchedEffect
                    }
                    isCheckingUsername = true
                    delay(350)
                    usernameStatus = runCatching { viewModel.checkUsernameAvailability(cleanUsername) }
                        .getOrDefault(app.votify.mobile.data.UsernameAvailability.UNKNOWN)
                    isCheckingUsername = false
                }
                val isUsernameTaken = usernameStatus == app.votify.mobile.data.UsernameAvailability.TAKEN
                val isUsernameInvalid = usernameStatus == app.votify.mobile.data.UsernameAvailability.INVALID

                val hasLen = password.length >= 8
                val hasLet = password.any { it.isLetter() }
                val hasDig = password.any { it.isDigit() }
                val allPass = hasLen && hasLet && hasDig

                Text(
                    text = "Создать аккаунт",
                    fontFamily = RizeDisplayFont,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VotifyColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(22.dp))

                RizeTextField(
                    value = email,
                    onValueChange = { email = it },
                    placeholder = "Адрес электронной почты",
                    keyboardType = KeyboardType.Email,
                )

                Spacer(Modifier.height(14.dp))

                RizeTextField(
                    value = username,
                    onValueChange = { username = it },
                    placeholder = "Имя пользователя",
                    isError = isUsernameTaken || isUsernameInvalid,
                )
                if (isCheckingUsername) {
                    Spacer(Modifier.height(6.dp))
                    Text("Проверяем никнейм...", fontSize = 12.5.sp, color = VotifyColors.TextMuted)
                } else if (isUsernameTaken) {
                    Spacer(Modifier.height(6.dp))
                    Text("Никнейм @$cleanUsername уже занят", fontSize = 13.sp, color = VotifyColors.Error)
                } else if (isUsernameInvalid) {
                    Spacer(Modifier.height(6.dp))
                    Text("3–20 символов: латиница, цифры, _", fontSize = 13.sp, color = VotifyColors.Error)
                } else if (usernameStatus == app.votify.mobile.data.UsernameAvailability.AVAILABLE) {
                    Spacer(Modifier.height(6.dp))
                    Text("Никнейм @$cleanUsername свободен", fontSize = 12.5.sp, color = Color(0xFF22C55E))
                }

                Spacer(Modifier.height(14.dp))

                RizePasswordField(
                    value = password,
                    onValueChange = { password = it },
                    visible = passwordVisible,
                    onToggleVisible = { passwordVisible = !passwordVisible },
                    placeholder = "Придумайте пароль",
                )

                Spacer(Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceCard,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Пароль должен включать", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = VotifyColors.TextPrimary)
                        PasswordRuleItem("Как минимум 8 символов", hasLen)
                        PasswordRuleItem("Как минимум одну букву", hasLet)
                        PasswordRuleItem("Как минимум одну цифру", hasDig)
                    }
                }

                val err = state.error
                if (err != null) {
                    Spacer(Modifier.height(12.dp))
                    RizeErrorBanner(formatAuthError(err))
                }

                Spacer(Modifier.height(20.dp))

                RizePrimaryButton(
                    text = if (state.loading) "Создаём..." else "Зарегистрироваться",
                    enabled = email.contains('@') && app.votify.mobile.data.FirebaseRest.isValidHandle(cleanUsername) && !isUsernameTaken && !isCheckingUsername && allPass && !state.loading,
                    onClick = { viewModel.register(email, username, password) },
                )

                Spacer(Modifier.height(16.dp))

                Text(
                    text = "Уже есть аккаунт? Войти",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RizeRed,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { viewModel.setMode(AccountMode.Login) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            AccountMode.ForgotEmail -> {
                Text(
                    text = "Сброс пароля",
                    fontFamily = RizeDisplayFont,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VotifyColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = "Отправим ссылку для смены пароля на вашу почту.",
                    fontSize = 14.sp,
                    color = VotifyColors.TextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(22.dp))

                if (state.resetSent) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier.size(40.dp).clip(CircleShape).background(RizeRed),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                            Text(
                                text = "Письмо отправлено",
                                fontFamily = RizeDisplayFont,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = VotifyColors.TextPrimary,
                            )
                            Text(
                                text = "Проверьте почту $email и перейдите по ссылке для создания нового пароля.",
                                fontSize = 13.5.sp,
                                color = VotifyColors.TextMuted,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    RizePrimaryButton(
                        text = "Вернуться ко входу",
                        enabled = true,
                        onClick = { viewModel.setMode(AccountMode.Login) },
                    )
                } else {
                    RizeTextField(
                        value = email,
                        onValueChange = { email = it },
                        placeholder = "Адрес электронной почты",
                        keyboardType = KeyboardType.Email,
                    )

                    if (state.error != null) {
                        Spacer(Modifier.height(12.dp))
                        RizeErrorBanner(formatAuthError(state.error!!))
                    }

                    Spacer(Modifier.height(20.dp))

                    RizePrimaryButton(
                        text = if (state.loading) "Отправляем..." else "Отправить ссылку",
                        enabled = email.contains('@') && email.contains('.') && !state.loading,
                        onClick = { viewModel.sendResetCode(email) },
                    )
                }
            }

            AccountMode.ForgotCode -> {
                Text(
                    text = "Новый пароль",
                    fontFamily = RizeDisplayFont,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VotifyColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(20.dp))

                state.resetCode?.let { inlineCode ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Код подтверждения: $inlineCode",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = RizeRed,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }

                RizeTextField(value = code, onValueChange = { code = it }, placeholder = "Код из письма")
                Spacer(Modifier.height(14.dp))
                RizePasswordField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    visible = passwordVisible,
                    onToggleVisible = { passwordVisible = !passwordVisible },
                    placeholder = "Новый пароль",
                )

                if (state.error != null) {
                    Spacer(Modifier.height(12.dp))
                    RizeErrorBanner(formatAuthError(state.error!!))
                }

                Spacer(Modifier.height(20.dp))

                RizePrimaryButton(
                    text = if (state.loading) "Сохраняем..." else "Сохранить пароль",
                    enabled = code.isNotBlank() && newPassword.length >= 8 && !state.loading,
                    onClick = { viewModel.resetPassword(email, code, newPassword) },
                )
            }
        }
    }
}

@Composable
private fun RizePasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    placeholder: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, color = TextDisabled) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = onToggleVisible) {
                Icon(
                    if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = null,
                    tint = VotifyColors.TextMuted,
                )
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = SurfaceInput,
            unfocusedContainerColor = SurfaceInput,
            focusedBorderColor = RizeRed,
            unfocusedBorderColor = RizeRed.copy(alpha = 0.7f),
            focusedTextColor = VotifyColors.TextPrimary,
            unfocusedTextColor = VotifyColors.TextPrimary,
            cursorColor = RizeRed,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RizeErrorBanner(message: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = VotifyColors.Error.copy(alpha = 0.14f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.Close, contentDescription = null, tint = VotifyColors.Error, modifier = Modifier.size(16.dp))
            Text(text = message, fontSize = 13.sp, color = VotifyColors.Error)
        }
    }
}

private fun formatAuthError(raw: String): String = when {
    raw.contains("INVALID_LOGIN_CREDENTIALS", true) ||
        raw.contains("INVALID_PASSWORD", true) ||
        raw.contains("EMAIL_NOT_FOUND", true) -> "Неверный email или пароль"
    raw.contains("EMAIL_EXISTS", true) -> "Этот email уже зарегистрирован"
    raw.contains("TOO_MANY_ATTEMPTS", true) -> "Слишком много попыток. Попробуйте позже"
    else -> raw
}
