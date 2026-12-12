package app.votify.mobile.ui.account

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.votify.mobile.data.ExternalService
import app.votify.mobile.data.ImportedExternalAccount
import app.votify.mobile.data.ServiceAccountImporter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CHROME_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
private const val CHROME_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

@Composable
fun ExternalAuthCirclesRow(
    onGoogle: () -> Unit,
    onYoutubeMusic: () -> Unit,
    onSpotify: () -> Unit,
    buttonSizeDp: Int = 52,
    borderColor: Color = Color(0xFF27272E),
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onGoogle,
            shape = CircleShape,
            color = Color(0xFF0A0A0D),
            border = BorderStroke(1.5.dp, borderColor),
            modifier = Modifier.size(buttonSizeDp.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("G", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            }
        }
        Surface(
            onClick = onYoutubeMusic,
            shape = CircleShape,
            color = Color(0xFF0A0A0D),
            border = BorderStroke(1.5.dp, Color(0xFFFF0033).copy(alpha = 0.55f)),
            modifier = Modifier.size(buttonSizeDp.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("YT", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFFF3B5C))
            }
        }
        Surface(
            onClick = onSpotify,
            shape = CircleShape,
            color = Color(0xFF0A0A0D),
            border = BorderStroke(1.5.dp, Color(0xFF1DB954).copy(alpha = 0.55f)),
            modifier = Modifier.size(buttonSizeDp.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("SP", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1DB954))
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ServiceWebLoginDialog(
    service: ExternalService,
    onDismiss: () -> Unit,
    onImported: (ImportedExternalAccount) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var extracting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var autoTriggered by remember { mutableStateOf(false) }
    var onGoogleAuthPage by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableStateOf(0) }

    fun triggerExtraction() {
        if (extracting) return
        autoTriggered = true
        extracting = true
        errorMsg = null
        scope.launch {
            runCatching { ServiceAccountImporter.extractFromCookies(service) }
                .onSuccess { imported ->
                    extracting = false
                    onImported(imported)
                }
                .onFailure { e ->
                    extracting = false
                    errorMsg = e.message ?: "Не удалось получить данные из ${service.displayName}"
                }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!extracting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0E0E0E))
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = { if (!extracting) onDismiss() }) {
                    Icon(Icons.Filled.Close, contentDescription = "Закрыть", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Вход через ${service.displayName}",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Войдите в аккаунт — профиль и плейлисты импортируются сами",
                        color = Color(0xFF9A9A9A),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = { triggerExtraction() },
                    enabled = !extracting && webViewRef != null,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (service == ExternalService.SPOTIFY) Color(0xFF1DB954) else Color(0xFFFF0033),
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Готово", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (errorMsg != null) {
                Surface(
                    color = Color(0xFF2B1215),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = errorMsg.orEmpty(),
                        color = Color(0xFFFF8A93),
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (service == ExternalService.SPOTIFY && onGoogleAuthPage) {
                Surface(
                    color = Color(0xFF181820),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Если Google блокирует WebView — войдите в Spotify по email или коду",
                            color = Color(0xFFD0D0DA),
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                onGoogleAuthPage = false
                                webViewRef?.loadUrl(service.loginUrl)
                            },
                        ) {
                            Text("В Spotify", color = Color(0xFF1DB954), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)
                            if (service == ExternalService.SPOTIFY) {
                                ServiceAccountImporter.clearCapturedSpotifyToken()
                            }
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.userAgentString = if (service == ExternalService.SPOTIFY) CHROME_DESKTOP_UA else CHROME_MOBILE_UA
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    if (service == ExternalService.SPOTIFY && request != null) {
                                        val host = request.url?.host.orEmpty()
                                        if (host == "api-partner.spotify.com" || host == "spclient.wg.spotify.com" || host == "api.spotify.com") {
                                            request.requestHeaders?.entries
                                                ?.firstOrNull { it.key.equals("client-token", ignoreCase = true) }
                                                ?.value
                                                ?.let { ServiceAccountImporter.onSpotifyClientTokenHeader(it) }
                                            if (ServiceAccountImporter.hasLoggedInCookies(ExternalService.SPOTIFY)) {
                                                request.requestHeaders?.entries
                                                    ?.firstOrNull { it.key.equals("Authorization", ignoreCase = true) }
                                                    ?.value
                                                    ?.let { auth ->
                                                        ServiceAccountImporter.onSpotifyAuthorizationHeader(auth)
                                                        if (!autoTriggered && ServiceAccountImporter.hasCapturedSpotifyToken()) {
                                                            view?.post {
                                                                if (!autoTriggered) triggerExtraction()
                                                            }
                                                        }
                                                    }
                                            }
                                        }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                    if (scheme.isNotBlank() && scheme != "http" && scheme != "https") {
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    errorMsg = null
                                    val host = runCatching { android.net.Uri.parse(url.orEmpty()).host.orEmpty() }.getOrDefault("")
                                    onGoogleAuthPage = host.endsWith("google.com") || url.orEmpty().contains("disallowed_useragent", ignoreCase = true)
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?,
                                ) {
                                    super.onReceivedError(view, request, error)
                                    if (request?.isForMainFrame == true) {
                                        val desc = error?.description?.toString()?.takeIf { it.isNotBlank() } ?: "Ошибка загрузки страницы"
                                        errorMsg = "$desc (${error?.errorCode ?: -1})"
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?,
                                ): Boolean {
                                    errorMsg = "WebView был перезапущен системой. Нажмите «В Spotify» или откройте заново."
                                    return true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val u = url.orEmpty()
                                    val host = runCatching { android.net.Uri.parse(u).host.orEmpty() }.getOrDefault("")
                                    onGoogleAuthPage = host.endsWith("google.com") || u.contains("disallowed_useragent", ignoreCase = true)
                                    val onTargetHost = when (service) {
                                        ExternalService.YOUTUBE_MUSIC -> u.startsWith("https://music.youtube.com")
                                        ExternalService.SPOTIFY -> u.startsWith("https://open.spotify.com")
                                    }
                                    if (onTargetHost && !autoTriggered && ServiceAccountImporter.hasLoggedInCookies(service)) {
                                        if (service == ExternalService.YOUTUBE_MUSIC || ServiceAccountImporter.hasCapturedSpotifyToken()) {
                                            triggerExtraction()
                                        } else {
                                            scope.launch {
                                                delay(1500)
                                                if (!autoTriggered && ServiceAccountImporter.hasLoggedInCookies(service)) {
                                                    triggerExtraction()
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            loadUrl(service.loginUrl)
                            webViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                if (loadProgress in 1..99 && !extracting) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        color = if (service == ExternalService.SPOTIFY) Color(0xFF1DB954) else Color(0xFFFF0033),
                        trackColor = Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .align(Alignment.TopCenter),
                    )
                }

                if (extracting) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(38.dp))
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "Импортируем профиль и плейлисты...",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}
