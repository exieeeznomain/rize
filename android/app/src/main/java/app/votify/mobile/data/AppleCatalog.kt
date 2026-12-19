package app.votify.mobile.data

import android.webkit.WebView
import android.webkit.WebViewClient
import app.votify.mobile.VotifyApp
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Public playlist pages truncate at 300. Use MusicKit in Apple's embedded player for pagination. */
internal object AppleCatalog {
    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    suspend fun complete(url: String, preview: AppleParseResult): AppleParseResult {
        val id = url.toHttpUrl().pathSegments.lastOrNull { it.isNotEmpty() } ?: return preview
        if (preview.tracks.size < 300 || !id.matches(Regex("""pl\.[a-zA-Z0-9._-]+"""))) return preview
        val country = AppleMusicParser.parseStorefront(url)
        val script = VotifyApp.instance.assets.open("apple-playlist.js").bufferedReader().use { it.readText() }
        val result = withContext(Dispatchers.Main) {
            val view = WebView(VotifyApp.instance)
            try {
                view.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    blockNetworkImage = true
                }
                view.webViewClient = WebViewClient()
                view.loadUrl("https://embed.music.apple.com/$country/playlist/playlist/$id")
                withTimeoutOrNull(60000L) {
                    var response: String
                    do {
                        delay(400)
                        response = suspendCancellableCoroutine { continuation ->
                            view.evaluateJavascript(script) { continuation.resume(it ?: "null") }
                        }
                    } while (response == "null" || response == """{"loading":true}""")
                    response
                }
            } finally {
                view.stopLoading()
                view.destroy()
            }
        }
        val rows = result?.let { Json.parseToJsonElement(it).jsonObject["tracks"]?.jsonArray }
        if (rows == null || rows.size < preview.tracks.size) {
            throw IOException("Apple Music отдала только предпросмотр. Повторите импорт или обновите Android System WebView.")
        }
        return preview.copy(tracks = decodeRows(rows))
    }

    fun readExport(text: String): AppleParseResult? {
        if (!text.trimStart().startsWith("{") || !text.contains("\"rizeApplePlaylist\"")) return null
        val root = Json.parseToJsonElement(text).jsonObject
        if (root["rizeApplePlaylist"]?.jsonPrimitive?.intOrNull != 1) return null
        return AppleParseResult(root.getValue("name").jsonPrimitive.content,
            tracks = decodeRows(root.getValue("tracks").jsonArray))
    }

    private fun decodeRows(rows: JsonArray) = rows.map { row ->
            val fields = row.jsonArray
            AppleTrackCandidate(fields[0].jsonPrimitive.content, fields[1].jsonPrimitive.content,
                fields[2].jsonPrimitive.intOrNull ?: 0, fields[3].jsonPrimitive.content.takeIf {
                    it.startsWith("https://") &&
                        runCatching { it.toHttpUrl().host.endsWith(".mzstatic.com") }.getOrDefault(false)
                }.orEmpty(), fields[4].jsonPrimitive.content)
        }
}
