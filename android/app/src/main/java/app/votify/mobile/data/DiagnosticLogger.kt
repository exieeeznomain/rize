package app.votify.mobile.data

import android.content.Context
import android.os.Build
import android.telephony.TelephonyManager
import app.votify.mobile.BuildConfig
import app.votify.mobile.VotifyApp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Lightweight in-memory ring-buffer logger for track playback, downloads, and country/region info.
 * Copied to clipboard when the user taps the Settings nav button 10 times.
 */
object DiagnosticLogger {

    private const val MAX_ENTRIES = 250
    private val lock = Any()
    private val entries = ArrayDeque<String>(MAX_ENTRIES)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun logPlay(message: String) = add("PLAY", message)

    fun logDownload(message: String) = add("DOWNLOAD", message)

    fun logImport(message: String) = add("IMPORT", message)

    fun logCountry(message: String) = add("COUNTRY", message)

    private fun add(tag: String, message: String) {
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        val line = "[$ts][$tag] $message"
        synchronized(lock) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(line)
        }
    }

    fun snapshotCountryInfo(context: Context): String {
        val loc = Locale.getDefault()
        val tz = TimeZone.getDefault().id
        val tm = runCatching { context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager }.getOrNull()
        val netIso = runCatching { tm?.networkCountryIso?.uppercase(Locale.US).orEmpty() }.getOrDefault("")
        val simIso = runCatching { tm?.simCountryIso?.uppercase(Locale.US).orEmpty() }.getOrDefault("")
        val cp = runCatching { VotifyApp.instance.getCurrentCustomPrefs() }.getOrNull()
        val server = runCatching { VotifyApp.instance.api.baseUrl.toString() }.getOrDefault("")
        return buildString {
            appendLine("=== RIZE DIAGNOSTIC LOGS ===")
            appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})")
            appendLine("Country/Locale: country=${loc.country.ifBlank { "?" }}, lang=${loc.language}, tag=${loc.toLanguageTag()}, tz=$tz")
            appendLine("Telephony ISO: network=${netIso.ifBlank { "-" }}, sim=${simIso.ifBlank { "-" }}")
            appendLine("Network/Proxy: proxy=${cp?.proxyEnabled == true} (${cp?.proxyHost}:${cp?.proxyPort}), zapret=${cp?.zapretEnabled == true}, api=$server")
        }
    }

    fun buildClipboardReport(context: Context): String {
        val header = snapshotCountryInfo(context)
        val lines = synchronized(lock) { entries.toList() }
        return buildString {
            append(header)
            appendLine("=== EVENTS (${lines.size}) ===")
            if (lines.isEmpty()) {
                appendLine("(нет записей за текущую сессию)")
            } else {
                lines.forEach { appendLine(it) }
            }
        }
    }
}
