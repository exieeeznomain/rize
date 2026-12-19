package app.votify.mobile.ui.account

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.votify.mobile.R
import app.votify.mobile.data.DeezerApi
import app.votify.mobile.data.DeezerArtist
import app.votify.mobile.data.PlayerDesign
import app.votify.mobile.ui.theme.VotifyColors
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// RIZE Onboarding Dark Crimson Palette & Display Font (matching rize.html)
internal val RizeDisplayFont = FontFamily(
    Font(R.font.unbounded_bold, FontWeight.Bold),
    Font(R.font.unbounded_extrabold, FontWeight.ExtraBold),
    Font(R.font.unbounded_extrabold, FontWeight.Black),
)

internal val RizeRed = Color(0xFFFF2438)
internal val RizeRedDark = Color(0xFFE5192B)
private val RizeRedChipBg = Color(0xFF610D17)
private val RizeRedChipFg = Color(0xFFFF99A3)
internal val SurfaceInput = Color(0xFF1B1B1B)
internal val SurfaceCard = Color(0xFF18171C)
internal val SurfaceDisabled = Color(0xFF2C2B31)
internal val TextSecondary = Color(0xFF9C9AA3)
internal val TextDisabled = Color(0xFF7A7882)
internal val BorderMuted = Color(0xFF34323B)

enum class OnboardingStep {
    WELCOME,
    LOGIN,
    FORGOT_PASSWORD,
    EMAIL,
    PASSWORD,
    USERNAME,
    AGE,
    PRIOR_APP,
    IMPORT_LIBRARY,
    PLAYER_STYLE,
    ARTIST_PICKER,
    WORLD_CREATION,
}

/**
 * Merges freshly fetched related artists into a deduplicated recommendation list,
 * excluding any artists that are already selected by the user.
 */
internal fun mergeRecommendedArtists(
    existing: List<DeezerArtist>,
    related: List<DeezerArtist>,
    selectedIds: Set<Long>,
    maxCount: Int = 12,
): List<DeezerArtist> {
    val combined = related + existing
    return combined
        .filter { it.id !in selectedIds && it.name.isNotBlank() }
        .distinctBy { it.id }
        .take(maxCount)
}

/**
 * RIZE multi-step welcome & onboarding flow (matching rize.html):
 * 1. Welcome screen with RIZE crimson wave & giant typography
 * 2. Email -> Password -> Username -> Age (16+) registration
 * 3. Prior music app survey & library transfer prompt
 * 4. Horizontal Player Style Carousel (RIZE / Pixel player / Spotisy)
 * 5. Real Artist Search + dynamic Similar Artist recommendations (Deezer API)
 * 6. Finalizing "Ваш музыкальный мир обретает очертания" animation
 */
@Composable
fun WelcomeOverlay(
    onSignIn: () -> Unit,
    onGuest: () -> Unit,
    onRegister: ((email: String, username: String, pass: String) -> Unit)? = null,
    onRegisterSuccess: (() -> Unit)? = null,
    onImport: (() -> Unit)? = null,
    onGoogleSignIn: (() -> Unit)? = null,
    onSelectPlayerDesign: ((PlayerDesign) -> Unit)? = null,
    onCompleteOnboarding: ((PlayerDesign, List<DeezerArtist>) -> Unit)? = null,
    accountVm: AccountViewModel? = null,
) {
    var step by remember { mutableStateOf(OnboardingStep.WELCOME) }

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var age by remember { mutableStateOf("") }
    var hasUsedOtherApp by remember { mutableStateOf(true) }
    var selectedDesign by remember { mutableStateOf(PlayerDesign.Rize) }
    val selectedArtists = remember { mutableStateListOf<DeezerArtist>() }

    var isRegistering by remember { mutableStateOf(false) }
    var registerError by remember { mutableStateOf<String?>(null) }
    var loginHint by remember { mutableStateOf<String?>(null) }
    var webLoginService by remember { mutableStateOf<app.votify.mobile.data.ExternalService?>(null) }
    val scope = rememberCoroutineScope()

    if (webLoginService != null) {
        val svc = webLoginService!!
        ServiceWebLoginDialog(
            service = svc,
            onDismiss = { webLoginService = null },
            onImported = { imported ->
                webLoginService = null
                scope.launch {
                    runCatching {
                        app.votify.mobile.data.ServiceAccountImporter.applyImportedAccount(
                            app.votify.mobile.VotifyApp.instance,
                            imported,
                            applyProfile = true,
                        )
                    }.onSuccess {
                        onRegisterSuccess?.invoke()
                        step = OnboardingStep.PLAYER_STYLE
                    }.onFailure { e ->
                        registerError = e.message ?: "Ошибка импорта аккаунта"
                    }
                }
            },
        )
    }

    fun finishAll() {
        onSelectPlayerDesign?.invoke(selectedDesign)
        if (onCompleteOnboarding != null) {
            onCompleteOnboarding(selectedDesign, selectedArtists.toList())
        } else {
            onGuest()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
            label = "rize_onboarding_steps",
            modifier = Modifier.fillMaxSize(),
        ) { currentStep ->
            when (currentStep) {
                OnboardingStep.WELCOME -> WelcomeStep(
                    onContinueEmail = {
                        loginHint = null
                        step = OnboardingStep.EMAIL
                    },
                    onOpenLogin = {
                        loginHint = null
                        step = OnboardingStep.LOGIN
                    },
                    onGoogle = { onGoogleSignIn?.invoke() ?: run { step = OnboardingStep.LOGIN } },
                    onYoutubeMusic = { webLoginService = app.votify.mobile.data.ExternalService.YOUTUBE_MUSIC },
                    onSpotify = { webLoginService = app.votify.mobile.data.ExternalService.SPOTIFY },
                    onGuestLocal = { step = OnboardingStep.PLAYER_STYLE },
                )
                OnboardingStep.LOGIN -> LoginStep(
                    email = email,
                    onEmailChange = { email = it },
                    password = password,
                    onPasswordChange = { password = it },
                    hintMessage = loginHint,
                    onBack = { step = OnboardingStep.WELCOME },
                    onForgotPassword = { step = OnboardingStep.FORGOT_PASSWORD },
                    onGoToRegister = {
                        loginHint = null
                        step = OnboardingStep.EMAIL
                    },
                    onGoogle = { onGoogleSignIn?.invoke() },
                    onYoutubeMusic = { webLoginService = app.votify.mobile.data.ExternalService.YOUTUBE_MUSIC },
                    onSpotify = { webLoginService = app.votify.mobile.data.ExternalService.SPOTIFY },
                    onLoginSuccess = {
                        onRegisterSuccess?.invoke()
                        step = OnboardingStep.PLAYER_STYLE
                    },
                    accountVm = accountVm,
                )
                OnboardingStep.FORGOT_PASSWORD -> ForgotPasswordStep(
                    email = email,
                    onEmailChange = { email = it },
                    onBack = { step = OnboardingStep.LOGIN },
                    accountVm = accountVm,
                )
                OnboardingStep.EMAIL -> EmailStep(
                    email = email,
                    onEmailChange = { email = it },
                    onNext = { step = OnboardingStep.PASSWORD },
                    onExistingAccount = {
                        loginHint = "Этот email уже зарегистрирован — введите пароль"
                        step = OnboardingStep.LOGIN
                    },
                    onOpenLogin = {
                        loginHint = null
                        step = OnboardingStep.LOGIN
                    },
                    onBack = { step = OnboardingStep.WELCOME },
                    accountVm = accountVm,
                )
                OnboardingStep.PASSWORD -> PasswordStep(
                    password = password,
                    onPasswordChange = { password = it },
                    onNext = { step = OnboardingStep.USERNAME },
                    onBack = { step = OnboardingStep.EMAIL },
                    onSignIn = {
                        loginHint = null
                        step = OnboardingStep.LOGIN
                    },
                )
                OnboardingStep.USERNAME -> UsernameStep(
                    username = username,
                    onUsernameChange = { username = it },
                    onNext = { step = OnboardingStep.AGE },
                    onBack = { step = OnboardingStep.PASSWORD },
                    accountVm = accountVm,
                )
                OnboardingStep.AGE -> AgeStep(
                    age = age,
                    onAgeChange = { age = it.filter { ch -> ch.isDigit() }.take(3) },
                    isRegistering = isRegistering,
                    registerError = registerError,
                    onGoToEmail = {
                        registerError = null
                        step = OnboardingStep.EMAIL
                    },
                    onSignIn = {
                        registerError = null
                        loginHint = null
                        step = OnboardingStep.LOGIN
                    },
                    onSubmit = {
                        if (isRegistering) return@AgeStep
                        scope.launch {
                            isRegistering = true
                            registerError = null
                            if (accountVm != null) {
                                val res = accountVm.registerAsync(email, username, password)
                                isRegistering = false
                                if (res.isSuccess) {
                                    onRegisterSuccess?.invoke()
                                    step = OnboardingStep.PRIOR_APP
                                } else {
                                    val msg = res.exceptionOrNull()?.message ?: "Ошибка регистрации"
                                    val isEmailExists = msg.contains("EMAIL_EXISTS", ignoreCase = true) ||
                                        msg.contains("уже зарегистрирован", ignoreCase = true) ||
                                        msg.contains("уже используется", ignoreCase = true)
                                    if (isEmailExists) {
                                        loginHint = "Этот email уже зарегистрирован — введите пароль"
                                        step = OnboardingStep.LOGIN
                                    } else {
                                        registerError = msg
                                    }
                                }
                            } else {
                                onRegister?.invoke(email, username, password)
                                onRegisterSuccess?.invoke()
                                isRegistering = false
                                step = OnboardingStep.PRIOR_APP
                            }
                        }
                    },
                    onBack = { step = OnboardingStep.USERNAME },
                )
                OnboardingStep.PRIOR_APP -> PriorAppStep(
                    hasUsedOtherApp = hasUsedOtherApp,
                    onSelect = { hasUsedOtherApp = it },
                    onNext = {
                        step = if (hasUsedOtherApp) OnboardingStep.IMPORT_LIBRARY else OnboardingStep.PLAYER_STYLE
                    },
                    onSkip = { step = OnboardingStep.PLAYER_STYLE },
                    onBack = { step = OnboardingStep.WELCOME },
                )
                OnboardingStep.IMPORT_LIBRARY -> ImportLibraryStep(
                    onImport = {
                        onImport?.invoke()
                        step = OnboardingStep.PLAYER_STYLE
                    },
                    onSkip = { step = OnboardingStep.PLAYER_STYLE },
                    onBack = { step = OnboardingStep.PRIOR_APP },
                )
                OnboardingStep.PLAYER_STYLE -> PlayerStyleStep(
                    selectedDesign = selectedDesign,
                    onSelectDesign = { design ->
                        selectedDesign = design
                        onSelectPlayerDesign?.invoke(design)
                    },
                    onConfirm = { design ->
                        selectedDesign = design
                        onSelectPlayerDesign?.invoke(design)
                        step = OnboardingStep.ARTIST_PICKER
                    },
                    onBack = { step = OnboardingStep.WELCOME },
                )
                OnboardingStep.ARTIST_PICKER -> ArtistPickerStep(
                    selectedArtists = selectedArtists,
                    onToggleArtist = { artist ->
                        if (selectedArtists.any { it.id == artist.id }) {
                            selectedArtists.removeAll { it.id == artist.id }
                        } else if (selectedArtists.size < 15) {
                            selectedArtists.add(artist)
                        }
                    },
                    onNext = { step = OnboardingStep.WORLD_CREATION },
                    onSkip = ::finishAll,
                    onBack = { step = OnboardingStep.PLAYER_STYLE },
                )
                OnboardingStep.WORLD_CREATION -> WorldCreationStep(
                    selectedArtists = selectedArtists,
                    onComplete = ::finishAll,
                )
            }
        }
    }
}

// -------------------------------------------------------------
// STEP 0: WELCOME ("ДОБРО ПОЖАЛОВАТЬ В RIZE")
// -------------------------------------------------------------
@Composable
private fun WelcomeStep(
    onContinueEmail: () -> Unit,
    onOpenLogin: () -> Unit,
    onGoogle: () -> Unit,
    onYoutubeMusic: () -> Unit = {},
    onSpotify: () -> Unit = {},
    onGuestLocal: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        // Crimson RIZE wave top graphic (matching rize.html)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(225.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(color = RizeRed)
                val cutout = Path().apply {
                    moveTo(0f, h * 0.82f)
                    cubicTo(
                        w * 0.135f, h * 0.82f,
                        w * 0.205f, h * 0.49f,
                        w * 0.358f, h * 0.506f,
                    )
                    cubicTo(
                        w * 0.498f, h * 0.52f,
                        w * 0.530f, h * 0.806f,
                        w * 0.670f, h * 0.773f,
                    )
                    cubicTo(
                        w * 0.790f, h * 0.743f,
                        w * 0.846f, h * 0.426f,
                        w, h * 0.48f,
                    )
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(path = cutout, color = Color.Black)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "ДОБРО\nПОЖАЛО\nВАТЬ В\nRIZE",
                    fontFamily = RizeDisplayFont,
                    fontSize = 33.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp,
                    color = Color.White,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Зарегистрируйтесь бесплатно или войдите",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary,
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RizePrimaryButton(
                    text = "Продолжить с адресом эл. почты",
                    enabled = true,
                    onClick = onContinueEmail,
                )

                Surface(
                    onClick = onOpenLogin,
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.5.dp, BorderMuted),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Уже есть аккаунт? Войти",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                }

                Text(
                    text = "или",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary,
                )

                ExternalAuthCirclesRow(
                    onGoogle = onGoogle,
                    onYoutubeMusic = onYoutubeMusic,
                    onSpotify = onSpotify,
                    buttonSizeDp = 52,
                    borderColor = BorderMuted,
                )

                Text(
                    text = "Продолжить локально без аккаунта →",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onGuestLocal)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

// -------------------------------------------------------------
// STEP 0B: LOGIN (RIZE Dark Crimson Style)
// -------------------------------------------------------------
@Composable
private fun LoginStep(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    hintMessage: String?,
    onBack: () -> Unit,
    onForgotPassword: () -> Unit,
    onGoToRegister: () -> Unit,
    onGoogle: () -> Unit,
    onYoutubeMusic: () -> Unit = {},
    onSpotify: () -> Unit = {},
    onLoginSuccess: () -> Unit,
    accountVm: AccountViewModel? = null,
) {
    var passwordVisible by remember { mutableStateOf(false) }
    var isLoggingIn by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val canSubmit = email.contains('@') && password.isNotBlank() && !isLoggingIn

    fun submitLogin() {
        if (!canSubmit) return
        if (accountVm == null) {
            onLoginSuccess()
            return
        }
        scope.launch {
            isLoggingIn = true
            loginError = null
            val res = accountVm.loginAsync(email, password)
            isLoggingIn = false
            if (res.isSuccess) {
                onLoginSuccess()
            } else {
                val raw = res.exceptionOrNull()?.message ?: "Не удалось войти"
                loginError = when {
                    raw.contains("INVALID_LOGIN_CREDENTIALS", true) ||
                        raw.contains("INVALID_PASSWORD", true) ||
                        raw.contains("EMAIL_NOT_FOUND", true) -> "Неверный email или пароль"
                    raw.contains("TOO_MANY_ATTEMPTS", true) -> "Слишком много попыток. Попробуйте позже"
                    else -> raw
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
    ) {
        RizeTopBar(title = "Вход", onBack = onBack)

        Spacer(Modifier.height(22.dp))

        Text(
            text = "Войти в RIZE",
            fontFamily = RizeDisplayFont,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        if (!hintMessage.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = hintMessage,
                fontSize = 13.5.sp,
                color = RizeRedChipFg,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(22.dp))

        RizeTextField(
            value = email,
            onValueChange = {
                loginError = null
                onEmailChange(it)
            },
            placeholder = "Адрес электронной почты",
            isError = loginError != null,
            keyboardType = KeyboardType.Email,
        )

        Spacer(Modifier.height(14.dp))

        OutlinedTextField(
            value = password,
            onValueChange = {
                loginError = null
                onPasswordChange(it)
            },
            placeholder = { Text("Ваш пароль", color = TextDisabled) },
            singleLine = true,
            isError = loginError != null,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = null,
                        tint = TextSecondary,
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = SurfaceInput,
                unfocusedContainerColor = SurfaceInput,
                focusedBorderColor = if (loginError != null) VotifyColors.Error else RizeRed,
                unfocusedBorderColor = if (loginError != null) VotifyColors.Error else RizeRed.copy(alpha = 0.7f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = RizeRed,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        if (loginError != null) {
            Spacer(Modifier.height(10.dp))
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
                    Text(text = loginError.orEmpty(), fontSize = 13.sp, color = VotifyColors.Error)
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        RizePrimaryButton(
            text = if (isLoggingIn) "Входим..." else "Войти",
            enabled = canSubmit,
            onClick = ::submitLogin,
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = "Забыли пароль?",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onForgotPassword)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )

        Spacer(Modifier.weight(1f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = "или", fontSize = 13.5.sp, color = TextSecondary)
            ExternalAuthCirclesRow(
                onGoogle = onGoogle,
                onYoutubeMusic = onYoutubeMusic,
                onSpotify = onSpotify,
                buttonSizeDp = 50,
                borderColor = BorderMuted,
            )
            Text(
                text = "Нет аккаунта? Зарегистрироваться",
                fontSize = 14.sp,
                color = RizeRed,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onGoToRegister)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

// -------------------------------------------------------------
// STEP 0C: FORGOT PASSWORD (RIZE Dark Crimson Style)
// -------------------------------------------------------------
@Composable
private fun ForgotPasswordStep(
    email: String,
    onEmailChange: (String) -> Unit,
    onBack: () -> Unit,
    accountVm: AccountViewModel? = null,
) {
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val isValid = email.contains('@') && email.contains('.')

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
    ) {
        RizeTopBar(title = "Восстановление", onBack = onBack)

        Spacer(Modifier.height(24.dp))

        Text(
            text = "Сброс пароля",
            fontFamily = RizeDisplayFont,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(10.dp))

        Text(
            text = "Отправим ссылку для создания нового пароля на вашу почту.",
            fontSize = 14.sp,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(22.dp))

        if (sent) {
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
                        color = Color.White,
                    )
                    Text(
                        text = "Проверьте почту $email и перейдите по ссылке для смены пароля.",
                        fontSize = 13.5.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            RizePrimaryButton(text = "Вернуться ко входу", enabled = true, onClick = onBack)
        } else {
            RizeTextField(
                value = email,
                onValueChange = {
                    error = null
                    onEmailChange(it)
                },
                placeholder = "Адрес электронной почты",
                isError = error != null,
                keyboardType = KeyboardType.Email,
            )

            if (error != null) {
                Spacer(Modifier.height(10.dp))
                Text(text = error.orEmpty(), fontSize = 13.sp, color = VotifyColors.Error)
            }

            Spacer(Modifier.height(20.dp))

            RizePrimaryButton(
                text = if (sending) "Отправляем..." else "Отправить ссылку",
                enabled = isValid && !sending,
                onClick = {
                    if (accountVm == null) {
                        sent = true
                        return@RizePrimaryButton
                    }
                    scope.launch {
                        sending = true
                        error = null
                        val res = accountVm.sendPasswordResetAsync(email)
                        sending = false
                        if (res.isSuccess) {
                            sent = true
                        } else {
                            error = res.exceptionOrNull()?.message ?: "Не удалось отправить письмо"
                        }
                    }
                },
            )
        }
    }
}

// -------------------------------------------------------------
// STEP 1: EMAIL
// -------------------------------------------------------------
@Composable
private fun EmailStep(
    email: String,
    onEmailChange: (String) -> Unit,
    onNext: () -> Unit,
    onExistingAccount: () -> Unit,
    onOpenLogin: () -> Unit,
    onBack: () -> Unit,
    accountVm: AccountViewModel? = null,
) {
    var isChecking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isValid = email.contains('@') && email.contains('.')

    fun submit() {
        if (!isValid || isChecking) return
        if (accountVm == null) {
            onNext()
            return
        }
        scope.launch {
            isChecking = true
            val registered = runCatching { accountVm.checkEmailRegistered(email) }.getOrDefault(false)
            isChecking = false
            if (registered) {
                onExistingAccount()
            } else {
                onNext()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
    ) {
        RizeTopBar(title = "Регистрация", onBack = onBack)

        Spacer(Modifier.height(24.dp))

        Text(
            text = "Email",
            fontFamily = RizeDisplayFont,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(22.dp))

        RizeTextField(
            value = email,
            onValueChange = onEmailChange,
            placeholder = "Адрес электронной почты",
            keyboardType = KeyboardType.Email,
        )

        Spacer(Modifier.height(20.dp))

        RizePrimaryButton(
            text = if (isChecking) "Проверка..." else "Продолжить",
            enabled = isValid && !isChecking,
            onClick = ::submit,
        )

        Spacer(Modifier.height(14.dp))

        Surface(
            onClick = onOpenLogin,
            shape = RoundedCornerShape(14.dp),
            color = SurfaceCard,
            border = BorderStroke(1.2.dp, BorderMuted),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "Уже есть аккаунт? Войти",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }
    }
}

// -------------------------------------------------------------
// STEP 2: PASSWORD
// -------------------------------------------------------------
@Composable
private fun PasswordStep(
    password: String,
    onPasswordChange: (String) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
) {
    var passwordVisible by remember { mutableStateOf(false) }

    val hasLength = password.length >= 8
    val hasLetter = password.any { it.isLetter() }
    val hasDigit = password.any { it.isDigit() }
    val allValid = hasLength && hasLetter && hasDigit

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
    ) {
        RizeTopBar(title = "Регистрация", onBack = onBack)

        Spacer(Modifier.height(24.dp))

        Text(
            text = "Создать пароль",
            fontFamily = RizeDisplayFont,
            fontSize = 23.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            placeholder = { Text("Ваш пароль", color = TextDisabled) },
            singleLine = true,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = null,
                        tint = TextSecondary,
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
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = RizeRed,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(18.dp))

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceCard,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Text(
                    text = "Пароль должен включать",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                PasswordRuleItem("Как минимум 8 символов", hasLength)
                PasswordRuleItem("Как минимум одну букву", hasLetter)
                PasswordRuleItem("Как минимум одну цифру", hasDigit)
            }
        }

        Spacer(Modifier.height(20.dp))

        RizePrimaryButton(
            text = "Продолжить",
            enabled = allValid,
            onClick = onNext,
        )

        Spacer(Modifier.weight(1f))

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "Уже есть аккаунт? Войти",
                fontSize = 14.sp,
                color = RizeRed,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onSignIn)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
internal fun PasswordRuleItem(text: String, passed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (passed) RizeRed else Color.Transparent)
                .border(1.5.dp, if (passed) RizeRed else Color(0xFF6F6D78), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = if (passed) Color.White else Color(0xFF6F6D78),
                modifier = Modifier.size(12.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            fontSize = 14.sp,
            color = if (passed) Color.White else Color(0xFFC8C6CF),
        )
    }
}

// -------------------------------------------------------------
// STEP 3: USERNAME
// -------------------------------------------------------------
@Composable
private fun UsernameStep(
    username: String,
    onUsernameChange: (String) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
    accountVm: AccountViewModel? = null,
) {
    var isChecking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<app.votify.mobile.data.UsernameAvailability?>(null) }
    val cleanUsername = app.votify.mobile.data.FirebaseRest.normalizeHandle(username)

    LaunchedEffect(cleanUsername) {
        if (cleanUsername.isEmpty()) {
            isChecking = false
            status = null
            return@LaunchedEffect
        }
        if (!app.votify.mobile.data.FirebaseRest.isValidHandle(cleanUsername)) {
            isChecking = false
            status = app.votify.mobile.data.UsernameAvailability.INVALID
            return@LaunchedEffect
        }
        if (accountVm == null) {
            status = app.votify.mobile.data.UsernameAvailability.AVAILABLE
            return@LaunchedEffect
        }
        isChecking = true
        delay(350)
        status = runCatching { accountVm.checkUsernameAvailability(cleanUsername) }
            .getOrDefault(app.votify.mobile.data.UsernameAvailability.UNKNOWN)
        isChecking = false
    }

    val isTaken = status == app.votify.mobile.data.UsernameAvailability.TAKEN
    val isInvalid = status == app.votify.mobile.data.UsernameAvailability.INVALID
    val isValid = app.votify.mobile.data.FirebaseRest.isValidHandle(cleanUsername) && !isChecking && !isTaken

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
    ) {
        RizeTopBar(title = "Регистрация", onBack = onBack)

        Spacer(Modifier.height(24.dp))

        Text(
            text = "Имя пользователя",
            fontFamily = RizeDisplayFont,
            fontSize = 23.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(20.dp))

        RizeTextField(
            value = username,
            onValueChange = onUsernameChange,
            placeholder = "Имя пользователя",
            isError = isTaken || isInvalid,
        )

        if (isChecking) {
            Spacer(Modifier.height(8.dp))
            Text("Проверяем доступность...", fontSize = 12.5.sp, color = TextSecondary)
        } else if (isTaken) {
            Spacer(Modifier.height(8.dp))
            Text("Этот никнейм уже занят", fontSize = 13.sp, color = VotifyColors.Error)
        } else if (isInvalid) {
            Spacer(Modifier.height(8.dp))
            Text("3–20 символов: латиница, цифры, _", fontSize = 13.sp, color = VotifyColors.Error)
        } else if (status == app.votify.mobile.data.UsernameAvailability.AVAILABLE) {
            Spacer(Modifier.height(8.dp))
            Text("Никнейм @$cleanUsername свободен", fontSize = 12.5.sp, color = Color(0xFF22C55E))
        }

        Spacer(Modifier.height(20.dp))

        RizePrimaryButton(
            text = "Продолжить",
            enabled = isValid,
            onClick = onNext,
        )
    }
}

// -------------------------------------------------------------
// STEP 4: AGE (16+) & ACCOUNT CREATION
// -------------------------------------------------------------
@Composable
private fun AgeStep(
    age: String,
    onAgeChange: (String) -> Unit,
    isRegistering: Boolean,
    registerError: String?,
    onGoToEmail: () -> Unit,
    onSignIn: () -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    val ageNum = age.toIntOrNull() ?: 0
    val isValid = ageNum in 16..120

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
    ) {
        RizeTopBar(title = "Регистрация", onBack = onBack)

        Spacer(Modifier.height(24.dp))

        Text(
            text = "Возраст",
            fontFamily = RizeDisplayFont,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(20.dp))

        RizeTextField(
            value = age,
            onValueChange = onAgeChange,
            placeholder = "Возраст",
            keyboardType = KeyboardType.Number,
        )

        Spacer(Modifier.height(10.dp))

        Text(
            text = "Вы должны быть не моложе 16 лет, чтобы создать аккаунт.",
            fontSize = 13.5.sp,
            color = TextSecondary,
        )

        if (registerError != null) {
            Spacer(Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = VotifyColors.Error.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(text = registerError, fontSize = 13.sp, color = VotifyColors.Error)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            text = "Изменить email",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = RizeRed,
                            modifier = Modifier.clickable(onClick = onGoToEmail),
                        )
                        Text(
                            text = "Войти",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.clickable(onClick = onSignIn),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        RizePrimaryButton(
            text = if (isRegistering) "Создаём аккаунт..." else "Продолжить",
            enabled = isValid && !isRegistering,
            onClick = onSubmit,
        )
    }
}

// -------------------------------------------------------------
// STEP 5: PRIOR MUSIC APP
// -------------------------------------------------------------
@Composable
private fun PriorAppStep(
    hasUsedOtherApp: Boolean,
    onSelect: (Boolean) -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
    ) {
        RizeTopBar(title = "Давайте познакомимся!", onBack = onBack)

        Spacer(Modifier.height(16.dp))

        Text(
            text = "Вы раньше пользовались другим музыкальным приложением?",
            fontFamily = RizeDisplayFont,
            fontSize = 21.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = "Например, Spotify, Apple Music или другим приложением?",
            fontSize = 15.sp,
            color = TextSecondary,
        )

        Spacer(Modifier.height(26.dp))

        RadioPillOption(label = "Да", selected = hasUsedOtherApp, onClick = { onSelect(true) })
        Spacer(Modifier.height(12.dp))
        RadioPillOption(label = "Нет", selected = !hasUsedOtherApp, onClick = { onSelect(false) })

        Spacer(Modifier.weight(1f))

        RizePrimaryButton(text = "Продолжить", enabled = true, onClick = onNext)
        Spacer(Modifier.height(6.dp))
        RizeSkipButton(text = "Пропустить", onClick = onSkip)
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun RadioPillOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) RizeRed.copy(alpha = 0.10f) else Color(0xFF0B0A0E),
        border = BorderStroke(1.8.dp, if (selected) RizeRed else Color(0xFF35333D)),
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .border(2.dp, if (selected) RizeRed else Color(0xFF6B6975), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(RizeRed),
                    )
                }
            }
            Text(
                text = label,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White else Color(0xFFB7B5BF),
            )
        }
    }
}

// -------------------------------------------------------------
// STEP 6: TRANSFER LIBRARY TO RIZE
// -------------------------------------------------------------
@Composable
private fun ImportLibraryStep(
    onImport: () -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
    ) {
        RizeTopBar(title = "Давайте познакомимся!", onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlatformTile("Spotify", Color(0xFF1DB954))
                PlatformTile("Apple", Color(0xFFFA2D48))
                PlatformTile("YT Music", Color(0xFFFF0000))
                PlatformTile("SC", Color(0xFFFF5500))
            }

            Spacer(Modifier.height(26.dp))

            Text(
                text = "Перенесите свою музыкальную библиотеку в RIZE",
                fontFamily = RizeDisplayFont,
                fontSize = 21.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = "Всего несколько касаний, с любой платформы, бесплатно. Импортируйте плейлисты Spotify, YouTube или SoundCloud.",
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }

        RizePrimaryButton(text = "Импортировать плейлист", enabled = true, onClick = onImport)
        Spacer(Modifier.height(6.dp))
        RizeSkipButton(text = "Пропустить", onClick = onSkip)
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun PlatformTile(label: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceCard,
        modifier = Modifier.size(64.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(text = label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        }
    }
}

// -------------------------------------------------------------
// STEP 7: HORIZONTAL PLAYER STYLE CAROUSEL (RIZE / Pixel / Spotisy)
// -------------------------------------------------------------
private data class PlayerStyleCardMeta(
    val design: PlayerDesign,
    val title: String,
    val description: String,
)

@Composable
private fun PlayerStyleStep(
    selectedDesign: PlayerDesign,
    onSelectDesign: (PlayerDesign) -> Unit,
    onConfirm: (PlayerDesign) -> Unit,
    onBack: () -> Unit,
) {
    val styles = remember {
        listOf(
            PlayerStyleCardMeta(
                design = PlayerDesign.Rize,
                title = "RIZE",
                description = "Полноэкранная обложка, бейдж кодека Opus и минимум лишнего",
            ),
            PlayerStyleCardMeta(
                design = PlayerDesign.Pixel,
                title = "Pixel player",
                description = "Material 3 Expressive: волнистая шкала, морфинг кнопки и мягкая палитра",
            ),
            PlayerStyleCardMeta(
                design = PlayerDesign.Spotisy,
                title = "Spotisy",
                description = "Адаптивный градиент из обложки, синхронный текст и классический макет",
            ),
        )
    }

    val initialPage = styles.indexOfFirst { it.design == selectedDesign }.coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { styles.size })
    val scope = rememberCoroutineScope()
    val activeStyle = styles[pagerState.currentPage]

    LaunchedEffect(pagerState.currentPage) {
        onSelectDesign(styles[pagerState.currentPage].design)
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.padding(horizontal = 22.dp)) {
            RizeTopBar(title = "Стиль плеера", onBack = onBack)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Выберите стиль плеера",
                fontFamily = RizeDisplayFont,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Листайте горизонтально — сменить можно в любой момент",
                fontSize = 12.5.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(14.dp))

        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 64.dp),
            pageSpacing = 14.dp,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { page ->
            val meta = styles[page]
            val isCurrent = pagerState.currentPage == page
            val scale by animateFloatAsState(targetValue = if (isCurrent) 1f else 0.91f, label = "cardScale")
            val alpha by animateFloatAsState(targetValue = if (isCurrent) 1f else 0.55f, label = "cardAlpha")

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .scale(scale)
                    .alpha(alpha)
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color(0xFF141319))
                    .border(
                        width = 2.dp,
                        color = if (isCurrent) RizeRed else Color(0xFF2B2934),
                        shape = RoundedCornerShape(26.dp),
                    )
                    .clickable {
                        scope.launch { pagerState.animateScrollToPage(page) }
                    }
                    .padding(6.dp),
            ) {
                when (meta.design) {
                    PlayerDesign.Rize -> MiniRizePlayerPreview()
                    PlayerDesign.Pixel -> MiniPixelPlayerPreview()
                    PlayerDesign.Spotisy -> MiniSpotisyPlayerPreview()
                    PlayerDesign.AppleMusic -> MiniRizePlayerPreview()
                }

                if (isCurrent) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(RizeRed),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = activeStyle.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = activeStyle.description,
                fontSize = 12.5.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                styles.forEachIndexed { idx, _ ->
                    val active = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .height(7.dp)
                            .width(if (active) 22.dp else 7.dp)
                            .clip(CircleShape)
                            .background(if (active) RizeRed else Color(0xFF3A3843))
                            .clickable { scope.launch { pagerState.animateScrollToPage(idx) } },
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 18.dp),
        ) {
            RizePrimaryButton(
                text = "Выбрать ${activeStyle.title}",
                enabled = true,
                onClick = { onConfirm(activeStyle.design) },
            )
        }
    }
}

@Composable
private fun MiniRizePlayerPreview() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF0D0B0B)),
    ) {
        // Full-bleed gradient artwork backdrop
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxSize(0.75f)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFFE37C7E), Color(0xFFC95B60), Color(0xFF361417), Color(0xFF0D0B0B)),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.1f),
                        0.45f to Color.Transparent,
                        0.68f to Color(0xFF0D0B0B).copy(alpha = 0.88f),
                        0.78f to Color(0xFF0D0B0B),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(42.dp)
                    .height(3.5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.55f)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Stress Relief", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1)
                        Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.15f)) {
                            Text(
                                "OPUS",
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Text("late night drive home", fontSize = 11.sp, color = Color.White.copy(alpha = 0.65f))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.24f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.28f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Icon(Icons.Filled.Pause, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                    Icon(Icons.Filled.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun MiniPixelPlayerPreview() {
    val bg = Color(0xFF684E1E)
    val surfaceDark = Color(0xFF4D3915)
    val accent = Color(0xFFEDDAB5)
    val onAccent = Color(0xFF3D2B0D)
    val waveAnim = rememberInfiniteTransition(label = "miniWave")
    val phase by waveAnim.animateFloat(
        initialValue = 0f,
        targetValue = (2f * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "miniWavePhase",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(22.dp))
            .background(bg)
            .padding(horizontal = 13.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier.size(22.dp).clip(CircleShape).background(surfaceDark),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                }
                Text("Now Playing", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE2D0AE))
            }
            Box(
                modifier = Modifier.size(22.dp).clip(CircleShape).background(surfaceDark),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.MoreHoriz, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2C2154), Color(0xFF4D1F47)))),
            contentAlignment = Alignment.BottomStart,
        ) {
            Text(
                "5 Years Time",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFFF8EB),
                modifier = Modifier.padding(12.dp),
            )
        }

        Column {
            Text("5 Years Time", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFFFF8EB), maxLines = 1)
            Text("Noah And The Whale", fontSize = 10.sp, color = Color(0xFFE2D0AE), maxLines = 1)
        }

        // Animated M3 Wavy Progress Bar
        Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
            val cy = size.height / 2f
            val thumbX = size.width * 0.42f
            drawLine(
                color = accent.copy(alpha = 0.28f),
                start = Offset(thumbX, cy),
                end = Offset(size.width, cy),
                strokeWidth = 5f,
                cap = StrokeCap.Round,
            )
            val path = Path()
            val steps = 36
            for (i in 0..steps) {
                val x = thumbX * (i.toFloat() / steps)
                val y = cy + kotlin.math.sin((x / 14f) - phase).toFloat() * 4.5f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = accent, style = Stroke(width = 5.5f, cap = StrokeCap.Round))
            drawCircle(color = accent, radius = 7f, center = Offset(thumbX, cy))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF7E6437)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            }
            Box(
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Pause, contentDescription = null, tint = onAccent, modifier = Modifier.size(20.dp))
            }
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF7E6437)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.SkipNext, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clip(CircleShape)
                .background(Color(0xFF4A3714))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier.width(34.dp).height(22.dp).clip(RoundedCornerShape(11.dp, 5.dp, 5.dp, 11.dp)).background(Color(0xFF59431B)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Shuffle, contentDescription = null, tint = accent, modifier = Modifier.size(11.dp))
            }
            Box(
                modifier = Modifier.width(34.dp).height(22.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF59431B)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Repeat, contentDescription = null, tint = accent, modifier = Modifier.size(11.dp))
            }
            Box(
                modifier = Modifier.width(34.dp).height(22.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xFFA9D6BD)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Favorite, contentDescription = null, tint = Color(0xFF1D4230), modifier = Modifier.size(11.dp))
            }
        }
    }
}

@Composable
private fun MiniSpotisyPlayerPreview() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    0f to Color(0xFF5F5642),
                    0.56f to Color(0xFF343025),
                    1f to Color(0xFF121212),
                ),
            )
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("NOW PLAYING", fontSize = 7.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.65f))
                Text("Pinkerton", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Icon(Icons.Filled.MoreHoriz, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(9.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF14120C), Color(0xFF3D3626)))),
            contentAlignment = Alignment.BottomStart,
        ) {
            Text(
                "Across The Sea",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFE6D6B3),
                modifier = Modifier.padding(10.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Across The Sea", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1)
                Text("Weezer", fontSize = 9.5.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1)
            }
            Box(
                modifier = Modifier.size(20.dp).clip(CircleShape).background(Color(0xFFE5CE9A)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF121212), modifier = Modifier.size(13.dp))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.22f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.54f)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Shuffle, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(13.dp))
            Icon(Icons.Filled.SkipPrevious, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Pause, contentDescription = null, tint = Color(0xFF121212), modifier = Modifier.size(18.dp))
            }
            Icon(Icons.Filled.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Icon(Icons.Outlined.Repeat, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(13.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("EQ", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.65f))
            Text("Текст · Очередь", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.65f))
        }
    }
}

// -------------------------------------------------------------
// STEP 8: REAL ARTIST SEARCH + DYNAMIC RELATED RECOMMENDATIONS
// -------------------------------------------------------------
@Composable
private fun ArtistPickerStep(
    selectedArtists: List<DeezerArtist>,
    onToggleArtist: (DeezerArtist) -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
) {
    val genres = listOf(
        "Все" to "all",
        "Поп" to "pop",
        "Рэп" to "rap",
        "Инди" to "indie",
        "Рок" to "rock",
        "Электроника" to "electronic",
    )
    var selectedGenre by remember { mutableStateOf("Все") }
    var searchQuery by remember { mutableStateOf("") }
    var curatedArtists by remember { mutableStateOf<List<DeezerArtist>>(emptyList()) }
    var searchResults by remember { mutableStateOf<List<DeezerArtist>>(emptyList()) }
    var relatedArtists by remember { mutableStateOf<List<DeezerArtist>>(emptyList()) }
    var lastRelatedSourceName by remember { mutableStateOf<String?>(null) }
    var loadingGrid by remember { mutableStateOf(true) }
    var searching by remember { mutableStateOf(false) }
    var loadingRelated by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Load curated real artists for selected genre
    LaunchedEffect(selectedGenre) {
        loadingGrid = true
        val key = genres.firstOrNull { it.first == selectedGenre }?.second ?: "all"
        curatedArtists = runCatching { DeezerApi.getCuratedArtists(key, limit = 16) }.getOrDefault(emptyList())
        loadingGrid = false
    }

    // Real debounced artist search via Deezer API
    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.length < 2) {
            searchResults = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(300)
        searchResults = runCatching {
            DeezerApi.searchArtists(q, limit = 24).distinctBy { it.id }
        }.getOrDefault(emptyList())
        searching = false
    }

    fun handleSelectArtist(artist: DeezerArtist) {
        val wasSelected = selectedArtists.any { it.id == artist.id }
        onToggleArtist(artist)
        if (!wasSelected) {
            // Immediately fetch real similar artists from Deezer API
            lastRelatedSourceName = artist.name
            scope.launch {
                loadingRelated = true
                val fetched = runCatching { DeezerApi.getRelatedArtists(artist.id, limit = 10) }.getOrDefault(emptyList())
                val selectedIds = selectedArtists.map { it.id }.toSet() + artist.id
                relatedArtists = mergeRecommendedArtists(
                    existing = relatedArtists,
                    related = fetched,
                    selectedIds = selectedIds,
                    maxCount = 12,
                )
                loadingRelated = false
            }
        }
    }

    val isSearchingMode = searchQuery.trim().length >= 2
    val displayedArtists = if (isSearchingMode) searchResults else curatedArtists

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.padding(horizontal = 22.dp)) {
            RizeTopBar(title = "", onBack = onBack, onSkip = onSkip)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
        ) {
            Text(
                text = "Выберите как минимум 3 исполнителей",
                fontFamily = RizeDisplayFont,
                fontSize = 20.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Чтобы предлагать вам музыку по вкусу.",
                fontSize = 14.sp,
                color = TextSecondary,
            )

            Spacer(Modifier.height(14.dp))

            // Real Search Input
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1D1C22))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(19.dp),
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text("Поиск исполнителя...", fontSize = 14.5.sp, color = Color(0xFF7E7C87))
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 14.5.sp),
                        cursorBrush = SolidColor(RizeRed),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (searching) {
                    CircularProgressIndicator(
                        color = RizeRed,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                } else if (searchQuery.isNotEmpty()) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Clear",
                        tint = TextSecondary,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { searchQuery = "" },
                    )
                }
            }
        }

        // Genre chips (hidden while actively searching)
        if (!isSearchingMode) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(genres) { (label, _) ->
                    val active = selectedGenre == label
                    Surface(
                        onClick = { selectedGenre = label },
                        shape = CircleShape,
                        color = if (active) RizeRedChipBg else Color(0xFF1E1D23),
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) RizeRedChipFg else Color(0xFFC7C5CE),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(10.dp))
        }

        // Artist Grid + Dynamic "Похожие на..." Recommendations Strip
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if ((isSearchingMode && searching && displayedArtists.isEmpty()) || (!isSearchingMode && loadingGrid)) {
                CircularProgressIndicator(color = RizeRed, strokeWidth = 2.5.dp)
            } else if (isSearchingMode && !searching && displayedArtists.isEmpty()) {
                Text(
                    text = "Никого не найдено по запросу «$searchQuery»",
                    fontSize = 14.sp,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // Dynamic Similar Artists Recommendation Strip (appears as soon as user picks an artist!)
                    if (relatedArtists.isNotEmpty() || loadingRelated) {
                        item(span = { GridItemSpan(2) }) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.AutoAwesome,
                                        contentDescription = null,
                                        tint = RizeRed,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = lastRelatedSourceName?.let { "Похожие на $it" } ?: "Похожие исполнители",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (loadingRelated) {
                                        CircularProgressIndicator(
                                            color = RizeRed,
                                            strokeWidth = 1.5.dp,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    items(relatedArtists, key = { "rel_${it.id}" }) { sim ->
                                        val isSimSelected = selectedArtists.any { it.id == sim.id }
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .width(82.dp)
                                                .clickable { handleSelectArtist(sim) },
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(72.dp)
                                                    .clip(CircleShape)
                                                    .border(
                                                        width = 2.5.dp,
                                                        color = if (isSimSelected) RizeRed else RizeRed.copy(alpha = 0.35f),
                                                        shape = CircleShape,
                                                    )
                                                    .background(SurfaceCard),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (sim.picture.isNotBlank()) {
                                                    AsyncImage(
                                                        model = sim.pictureBig.ifBlank { sim.picture },
                                                        contentDescription = sim.name,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                } else {
                                                    Text(sim.name.take(1), color = Color.White, fontWeight = FontWeight.Bold)
                                                }
                                                if (isSimSelected) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(RizeRed.copy(alpha = 0.45f)),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.height(5.dp))
                                            Text(
                                                text = sim.name,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }

                    // 2-Column Circular Artist Tiles (Deezer / rize.html style)
                    items(displayedArtists, key = { "grid_${it.id}" }) { artist ->
                        val isSelected = selectedArtists.any { it.id == artist.id }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { handleSelectArtist(artist) },
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                                    .border(
                                        width = 3.dp,
                                        color = if (isSelected) RizeRed else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .background(SurfaceCard),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (artist.picture.isNotBlank()) {
                                    AsyncImage(
                                        model = artist.pictureBig.ifBlank { artist.picture },
                                        contentDescription = artist.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Text(
                                        text = artist.name.take(1).uppercase(),
                                        fontSize = 28.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                }
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(RizeRed.copy(alpha = 0.42f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(34.dp),
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = artist.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        // Bottom CTA
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                .padding(horizontal = 22.dp, vertical = 14.dp),
        ) {
            val count = selectedArtists.size
            RizePrimaryButton(
                text = if (count >= 3) "Продолжить ($count)" else "Выбрано $count из 3",
                enabled = count >= 3,
                onClick = onNext,
            )
        }
    }
}

// -------------------------------------------------------------
// STEP 9: FINALIZING ("Ваш музыкальный мир обретает очертания")
// -------------------------------------------------------------
@Composable
private fun WorldCreationStep(
    selectedArtists: List<DeezerArtist>,
    onComplete: () -> Unit,
) {
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2200, easing = LinearEasing),
        )
        onComplete()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // 5-dot horizontal overlapping avatar cluster (matching rize.html)
        val cluster = selectedArtists.take(5)
        if (cluster.isNotEmpty()) {
            val sizes = listOf(52.dp, 72.dp, 102.dp, 72.dp, 52.dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((-14).dp),
            ) {
                cluster.forEachIndexed { idx, artist ->
                    val sz = sizes.getOrElse(idx) { 64.dp }
                    Box(
                        modifier = Modifier
                            .size(sz)
                            .clip(CircleShape)
                            .border(2.5.dp, Color.Black, CircleShape)
                            .background(SurfaceCard),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (artist.picture.isNotBlank()) {
                            AsyncImage(
                                model = artist.pictureBig.ifBlank { artist.picture },
                                contentDescription = artist.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(artist.name.take(1), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }

        Text(
            text = "Ваш музыкальный мир обретает очертания",
            fontFamily = RizeDisplayFont,
            fontSize = 21.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(14.dp))

        Text(
            text = "Отныне вы можете слушать любимые треки и открывать для себя новые.",
            fontSize = 15.sp,
            lineHeight = 21.sp,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(28.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(Color(0xFF27252D)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.value)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(RizeRed),
            )
        }
    }
}

// -------------------------------------------------------------
// REUSABLE RIZE ONBOARDING CONTROLS
// -------------------------------------------------------------
@Composable
internal fun RizeTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    onSkip: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Назад",
                    tint = Color.White,
                )
            }
        } else {
            Spacer(Modifier.size(38.dp))
        }

        Text(
            text = title,
            fontFamily = RizeDisplayFont,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        if (onSkip != null) {
            Text(
                text = "Пропустить",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onSkip)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        } else {
            Spacer(Modifier.size(38.dp))
        }
    }
}

@Composable
internal fun RizeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isError: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, color = TextDisabled) },
        singleLine = true,
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = SurfaceInput,
            unfocusedContainerColor = SurfaceInput,
            focusedBorderColor = if (isError) VotifyColors.Error else RizeRed,
            unfocusedBorderColor = if (isError) VotifyColors.Error else RizeRed.copy(alpha = 0.7f),
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = RizeRed,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun RizePrimaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = if (enabled) RizeRed else SurfaceDisabled,
        contentColor = if (enabled) Color.White else TextDisabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun RizeSkipButton(
    text: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        contentColor = Color.White,
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
