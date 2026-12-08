package app.votify.mobile.ui.wrapped

import android.content.ContentValues
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.votify.mobile.VotifyApp
import app.votify.mobile.data.FirebaseRest
import app.votify.mobile.data.WrappedSchedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

@Composable
fun WrappedScreen(
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val app = VotifyApp.instance
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val snapshot by app.accountStats.snapshot.collectAsStateWithLifecycle()
    val account by app.settings.account.collectAsStateWithLifecycle(initialValue = null)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    BackHandler(onBack = onClose)

    val bridge = remember(onClose, context) {
        object {
            @JavascriptInterface
            fun close() {
                mainHandler.post { onClose() }
            }

            @JavascriptInterface
            fun sharePoster(dataUrl: String) {
                scope.launch {
                    val saved = savePosterPngToGallery(context, dataUrl)
                    withContext(Dispatchers.Main) {
                        val msg = if (saved) {
                            "Постер сохранён в Галерею (Pictures/RIZE)"
                        } else {
                            "Не удалось сохранить постер"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                removeJavascriptInterface("RizeWrappedBridge")
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E0E10)),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(AndroidColor.parseColor("#0E0E10"))
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = true
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    addJavascriptInterface(bridge, "RizeWrappedBridge")
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean = true

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            val targetView = view ?: return
                            val year = WrappedSchedule.activeWrappedYear()
                            val displayName = account?.username?.ifBlank {
                                account?.email?.substringBefore('@')
                            } ?: "RIZE"

                            val localJson = WrappedSchedule.buildWrappedJson(
                                year = year,
                                displayName = displayName,
                                snapshot = snapshot,
                            )
                            targetView.evaluateJavascript(
                                "window.applyRizeWrappedData && window.applyRizeWrappedData($localJson, 'LOCAL');",
                                null,
                            )

                            val uid = account?.uid.orEmpty()
                            if (uid.isNotBlank()) {
                                scope.launch(Dispatchers.IO) {
                                    val settings = app.settings.settings.first()
                                    // 1. Try finding real Musical Doppelganger from Firestore public profiles
                                    val acct = account
                                    if (acct != null && acct.isFirebase) {
                                        val fbCfg = FirebaseRest.effectiveConfig(settings.firebaseConfig)
                                        if (fbCfg != null) {
                                            runCatching {
                                                val fb = FirebaseRest(fbCfg)
                                                val token = runCatching { fb.refreshIdToken(acct.refreshToken) }.getOrNull() ?: acct.token
                                                val profiles = fb.listPublicProfiles(token, acct.uid)
                                                val match = WrappedSchedule.findRealDoppelganger(snapshot, profiles)
                                                if (match != null) {
                                                    val realJson = WrappedSchedule.buildWrappedJson(
                                                        year = year,
                                                        displayName = displayName,
                                                        snapshot = snapshot,
                                                        doppelganger = match,
                                                    )
                                                    withContext(Dispatchers.Main) {
                                                        webViewRef?.evaluateJavascript(
                                                            "window.applyRizeWrappedData && window.applyRizeWrappedData($realJson, 'CLOUD');",
                                                            null,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // 2. Also pull from hosting server if configured (full hosting stats + doppelganger)
                                    if (settings.serverUrl.isNotBlank() || acct?.isFirebase == false) {
                                        val raw = app.api.fetchWrappedRawJson(year, uid) ?: return@launch
                                        val wrappedObj = runCatching {
                                            JSONObject(raw).optJSONObject("wrapped")?.toString()
                                        }.getOrNull() ?: return@launch
                                        withContext(Dispatchers.Main) {
                                            webViewRef?.evaluateJavascript(
                                                "window.applyRizeWrappedData && window.applyRizeWrappedData($wrappedObj, 'HOSTING');",
                                                null,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    loadUrl("file:///android_asset/wrapped_2026.html")
                    webViewRef = this
                }
            },
        )

        IconButton(
            onClick = onClose,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = Color(0xCC0E0E10),
                contentColor = Color(0xFFF3EFE6),
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 8.dp, end = 10.dp)
                .size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Закрыть",
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private suspend fun savePosterPngToGallery(context: Context, dataUrl: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val base64 = dataUrl.substringAfter("base64,", "")
            if (base64.isBlank()) return@runCatching false
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val fileName = "rize-wrapped-2026-${System.currentTimeMillis()}.png"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/RIZE")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching false
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return@runCatching false
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "RIZE",
                )
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { it.write(bytes) }
                true
            }
        }.getOrDefault(false)
    }
