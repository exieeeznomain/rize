package app.votify.mobile.data

import app.votify.mobile.VotifyApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request as OkHttpRequest
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.Image
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Standalone (serverless) music source built on NewPipeExtractor — the same engine that powers
 * the NewPipe app. Search, stream URLs and playlist imports are fetched directly from
 * YouTube / YouTube Music / SoundCloud, and lyrics come straight from lrclib.net.
 *
 * All functions are **synchronous** (blocking network); callers wrap them in Dispatchers.IO.
 * [resolveAudioUrl] is additionally used from ExoPlayer's loading thread via ResolvingDataSource.
 */
object EmbeddedMusicSource {

    /** Offline downloads directory (set from VotifyApp). */
    @Volatile
    var downloadsDir: java.io.File? = null

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    // NewPipe and provider fallback requests are synchronous on the download worker.
    // Bound the whole lookup, including all fallback hosts, separately from the audio transfer.
    private val lookupDeadline = ThreadLocal<Long>()
    private val skipDownloadProbe = ThreadLocal<Boolean>()

    private fun OkHttpClient.sourceCall(request: OkHttpRequest): okhttp3.Call {
        val deadline = lookupDeadline.get() ?: return newCall(request)
        val remaining = deadline - System.nanoTime()
        if (remaining <= 0) throw java.net.SocketTimeoutException("Время поиска аудио истекло")
        val client = if (this === http) getEffectiveHttpClient() else this
        return client.newCall(request).apply {
            timeout().timeout(minOf(remaining, TimeUnit.SECONDS.toNanos(8)), TimeUnit.NANOSECONDS)
        }
    }

    /** YouTube stream URLs live ~6h — cache 4h to be safe. */
    private const val STREAM_TTL_MS = 4 * 60 * 60 * 1000L

    /** Живой чарт Apple Music (Россия): что слушают прямо сейчас, без ключа и регистрации. */
    private const val CHART_URL = "https://rss.marketingtools.apple.com/api/v2/ru/music/most-played/50/songs.json"

    private val EXCLUDED_POP_ARTISTS = setOf(
        "anna asti", "анна асти", "клава кока", "klava koka", "zivert", "зиверт",
        "мари краймбрери", "jony", "джони", "mia boyka", "миа бойка", "artik & asti",
        "люся чеботина", "niletto", "инстасамка", "instasamka", "шаман", "shaman",
        "сергей лазарев", "дима билан", "руки вверх", "ваня дмитриенко", "dabro",
        "хабиб", "юрий шатунов", "секрет", "ленинград",
    )

    /** Tracks shorter/longer than this are noise: intros, livestreams, hour-long mixes. */
    private const val MIN_TRACK_SECONDS = 30L
    private const val MAX_TRACK_SECONDS = 15 * 60L
    private const val MAX_WAVE_SECONDS = 10 * 60L

    /** Import caps: no intros in playlists, and never fetch more than this many items. */
    private const val MIN_IMPORT_SECONDS = 15L
    private const val MAX_IMPORT_ITEMS = 1000

    private val streamCache = ConcurrentHashMap<String, CachedUrl>()
    private val deezerToYtCache = ConcurrentHashMap<String, String>()
    /** true when a SoundCloud track only provides HLS (.m3u8) and no progressive MP3 stream. */
    private val trackHlsHints = ConcurrentHashMap<String, Boolean>()

    fun isTrackHlsOnly(trackId: String): Boolean = trackHlsHints[trackId] == true

@Volatile
private var trendingCache: Pair<Long, List<Track>>? = null

private const val TRENDING_TTL_MS = 30 * 60 * 1000L

    private data class CachedUrl(val url: String, val at: Long, val recordingId: String? = null)

    private class AudioHttpException(val status: Int) : IOException("HTTP $status")

    @Volatile
    private var initialized = false

    fun ensureInit() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            NewPipe.init(OkHttpDownloader(http), Localization("ru", "UA"), ContentCountry("UA"))
            initialized = true
        }
    }

    // ------------------------------------------------------------------ search

    /**
     * YouTube search. `music = true` merges the YouTube Music catalog (clean "artist"
     * metadata, songs only) with a regular YouTube video search: amateur releases that
     * never made it into the Music catalog (e.g. «Отчим» — KSB muzic) exist only as
     * plain uploads, so without the merge they are unfindable.
     *
     * When Settings → Аудио → «Треки из SoundCloud» is enabled, lesser-known and
     * SoundCloud-only tracks are also fetched and merged into the results.
     */
    fun search(query: String, limit: Int = 24, music: Boolean = true): List<Track> {
        ensureInit()
        val clean = query.trim().replace(Regex("\\s+"), " ")
        val scEnabled = runCatching { VotifyApp.instance.getCurrentCustomPrefs().includeSoundcloud }.getOrDefault(false)
        if (!music) {
            return runCatching { rawSearch(clean, music = false, limit) }
                .getOrElse { throw IOException("Поиск не отвечает: ${it.message ?: "нет связи"}") }
        }

        // Попытка №1: песни из каталога YouTube Music + обычные видео YouTube (+ SoundCloud, если включён).
        // Сбой отличается от «пусто»: если упали все запросы, показываем подсказку про связь.
        val songs = runCatching { rawSearch(clean, music = true, limit) }.getOrNull()
        val videos = runCatching { rawSearch(clean, music = false, limit) }.getOrNull()
        val scTracks = if (scEnabled) {
            runCatching { searchSoundcloud(clean, limit = maxOf(limit / 2, 10)) }.getOrNull()
        } else null
        if (songs == null && videos == null && scTracks == null) {
            throw IOException("Поиск не отвечает: нет связи с YouTube")
        }
        var found = mergeResults(songs.orEmpty(), videos.orEmpty(), clean, limit, scTracks.orEmpty())
        if (found.isNotEmpty()) return found

        // Попытка №2: по длинной фразе пусто — ищем по первым двум словам
        // («мейби бейби любимая школа» → «мейби бейби»).
        val words = clean.split(' ')
        if (words.size > 2) {
            val short = words.take(2).joinToString(" ")
            val s2 = runCatching { rawSearch(short, music = true, limit) }.getOrDefault(emptyList())
            val v2 = runCatching { rawSearch(short, music = false, limit) }.getOrDefault(emptyList())
            val sc2 = if (scEnabled) {
                runCatching { searchSoundcloud(short, limit = maxOf(limit / 2, 10)) }.getOrDefault(emptyList())
            } else emptyList()
            found = mergeResults(s2, v2, short, limit, sc2)
            if (found.isNotEmpty()) return found
        }

        // Попытка №3: та же выдача без отсева по длительности — у части результатов она
        // приходит нулевой, и трек пропадал из списка.
        val s3 = runCatching { rawSearch(clean, music = true, limit, strictDuration = false) }
            .getOrDefault(emptyList())
        val v3 = runCatching { rawSearch(clean, music = false, limit, strictDuration = false) }
            .getOrDefault(emptyList())
        return mergeResults(s3, v3, clean, limit, scTracks.orEmpty())
    }

    /**
     * Склейка «песни каталога + обычные видео (+ SoundCloud)» без дублей, отсортированная по
     * совпадению с запросом. Если включён SoundCloud, часть мест резервируется под него, чтобы
     * редкие/непопулярные загрузки не вытеснялись популярными треками YouTube.
     */
    private fun mergeResults(
        songs: List<Track>,
        videos: List<Track>,
        query: String,
        limit: Int,
        soundcloud: List<Track> = emptyList(),
    ): List<Track> {
        val words = relevanceWords(query)
        val merged = (songs + videos + soundcloud)
            .distinctBy { it.id }
            .distinctBy { "${it.artist}|${it.title}".lowercase() }
            .sortedByDescending { searchScore(it, words) }
        if (soundcloud.isEmpty()) return merged.take(limit)

        val top = merged.take(limit).toMutableList()
        val scIds = soundcloud.map { it.id }.toSet()
        val targetScCount = minOf((limit / 3).coerceAtLeast(4), soundcloud.size)
        val currentScCount = top.count { it.id in scIds }
        if (currentScCount >= targetScCount) return top

        val topIds = top.map { it.id }.toMutableSet()
        val extraSc = merged
            .filter { it.id in scIds && it.id !in topIds }
            .take(targetScCount - currentScCount)
        if (extraSc.isEmpty()) return top

        var replaceIdx = top.lastIndex
        for (sc in extraSc) {
            while (replaceIdx >= 0 && top[replaceIdx].id in scIds) replaceIdx--
            if (replaceIdx >= 0) {
                top[replaceIdx] = sc
                topIds.add(sc.id)
                replaceIdx--
            }
        }
        return top.sortedByDescending { searchScore(it, words) }
    }

    /** Слова запроса от трёх букв. */
    private fun relevanceWords(query: String): List<String> =
        normalizeText(query).split(' ').filter { it.length >= 3 }.distinct()

    /**
     * Приводит текст к сравнимому виду: регистр, «ё»/«э» → «е», дефисы — в пробелы.
     * Без этого «мейби бейби» не совпадает с «Мэйби Бэйби».
     */
    private fun normalizeText(text: String): String = text
        .lowercase()
        .replace('ё', 'е')
        .replace('э', 'е')
        .replace('-', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()

    /** Насколько трек отвечает на запрос: название весит больше исполнителя. */
    private fun searchScore(track: Track, words: List<String>): Int {
        if (words.isEmpty()) return 0
        val title = normalizeText(track.title)
        val artist = normalizeText(track.artist)
        var score = 0
        words.forEach { word ->
            if (title.contains(word)) score += 3
            if (artist.contains(word)) score += 2
        }
        // Весь запрос в названии/исполнителе — почти наверняка то, что искали.
        if (words.all { title.contains(it) || artist.contains(it) }) score += 2
        return score
    }

    /** Popular tracks of an artist (YouTube Music songs search). */
    fun artistTracks(artist: String, limit: Int = 50): List<Track> {
        ensureInit()
        return runCatching { rawSearch(artist, music = true, limit) }.getOrDefault(emptyList())
    }

    private fun rawSearch(
        query: String,
        music: Boolean,
        limit: Int,
        strictDuration: Boolean = true,
        keepAlternativeUploads: Boolean = false,
    ): List<Track> {
        val service = ServiceList.YouTube
        val handler = if (music) {
            service.searchQHFactory.fromQuery(query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), "")
        } else {
            service.searchQHFactory.fromQuery(query)
        }
        return SearchInfo.getInfo(service, handler)
            .relatedItems
            .filterIsInstance<StreamInfoItem>()
            // Keep real songs only: drop livestreams, mixes and podcasts (30 s … 15 min).
            // При strictDuration = false фильтр выключен: у части результатов длительность
            // неизвестна (0), и трек терялся.
            .filter { !strictDuration || it.duration in MIN_TRACK_SECONDS..MAX_TRACK_SECONDS }
            .mapNotNull { it.toTrack() }
            .distinctBy { it.id }
            .let { items ->
                if (keepAlternativeUploads) items else items.distinctBy { "${it.artist}|${it.title}".lowercase() }
            }
            .take(limit)
    }

    // ------------------------------------------------------------------ wave / recommendations

    // NewPipe runs synchronously. Install the same deadline on each IO worker
    // so a slow provider cannot multiply its timeout by the number of seeds.
    private fun waveLookup(deadline: Long, block: () -> List<Track>): List<Track> {
        if (System.nanoTime() >= deadline) return emptyList()
        val previous = lookupDeadline.get()
        lookupDeadline.set(deadline)
        return try {
            block()
        } finally {
            if (previous == null) lookupDeadline.remove() else lookupDeadline.set(previous)
        }
    }

    /**
     * «Моя волна» without a server: search a few songs of every seed artist, anchor with
     * track seeds, drop everything the user heard recently.
     */
    fun wave(artistSeeds: List<String>, trackSeeds: List<String>, exclude: Set<String>, limit: Int): List<Track> {
        ensureInit()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
        val blocked = exclude.toMutableSet()

        // 1. Якоря — недавние и любимые треки: по одному поиску на трек, параллельно.
        val anchors = fanOut(trackSeeds.take(6).filter { it.isNotBlank() }, limit = 3) { seed ->
            waveLookup(deadline) { rawSearch(seed, music = true, 1) }
        }.distinctBy { it.id }
        blocked += anchors.map { it.id }

        // 2. Похожее: блок «Далее» у каждого якоря отдельно. Трек, который всплыл у
        //    нескольких якорей, правда похож — считаем, сколько раз он встретился.
        val anchorIds = anchors.map { it.id }.distinct().take(4)
        val perAnchor: List<List<Track>> = if (anchorIds.isEmpty()) emptyList() else runBlocking {
            coroutineScope {
                anchorIds.map { id ->
                    async(Dispatchers.IO) { runCatching { waveLookup(deadline) { relatedTracks(id, 12) } }.getOrDefault(emptyList()) }
                }.awaitAll()
            }
        }
        val hits = mutableMapOf<String, Int>()
        perAnchor.forEach { list -> list.distinctBy { it.id }.forEach { t -> hits[t.id] = (hits[t.id] ?: 0) + 1 } }
        val related = perAnchor.flatten()

        // 3. Свежие треки артистов из истории — только чтобы добить хвост, если
        //    «похожего» набралось мало.
        val fromArtists = fanOut(
            artistSeeds.take(4).filter { it.isNotBlank() && !it.equals("Unknown", true) },
            limit = 4,
        ) { artist -> waveLookup(deadline) { rawSearch(artist, music = true, 6) } }


        val seedArtists = artistSeeds.map { normalizeArtist(it) }.filter { it.isNotBlank() }.toSet()
        val anchorArtists = anchors.map { normalizeArtist(it.artist) }.filter { it.isNotBlank() }.toSet()
        val anchorWords = anchors.flatMap { significantWords(it.title) }.toSet()

        val ranked = (related + fromArtists)
            .asSequence()
            .distinctBy { it.id }
            .distinctBy { dedupeKey(it) }
            .filter { it.id !in blocked && it.duration in MIN_TRACK_SECONDS..MAX_WAVE_SECONDS }
            .map { track -> track to relevance(track, anchorArtists, seedArtists, anchorWords, hits[track.id] ?: 0) }
            .sortedByDescending { it.second }
            .map { it.first }
            .toList()
            .take(limit)

        // Подряд идущие треки одного артиста разводим, порядок по похожести сохраняем.
        return spreadByArtist(ranked)
    }

    /** Насколько трек близок к тому, что человек реально слушает (больше — лучше). */
    private fun relevance(
        track: Track,
        anchorArtists: Set<String>,
        seedArtists: Set<String>,
        anchorWords: Set<String>,
        hits: Int,
    ): Double {
        val artist = normalizeArtist(track.artist)
        var score = 0.0
        if (artist in anchorArtists) score += 6.0
        else if (anchorArtists.any { artist.contains(it) || it.contains(artist) }) score += 4.0
        if (artist in seedArtists) score += 2.5
        else if (seedArtists.any { artist.contains(it) || it.contains(artist) }) score += 1.5
        if (significantWords(track.title).any { it in anchorWords }) score += 0.75
        score += hits * 1.5
        // Немного случайности, чтобы волна не залипала на одном и том же наборе.
        return score + Math.random()
    }

    /** Round-robin по артистам: подряд не идут пять треков одного исполнителя. */
    private fun spreadByArtist(tracks: List<Track>): List<Track> {
        val groups = linkedMapOf<String, MutableList<Track>>()
        tracks.forEach { track -> groups.getOrPut(normalizeArtist(track.artist)) { mutableListOf() } += track }
        val queues = groups.values.toList()
        val out = mutableListOf<Track>()
        var index = 0
        while (out.size < tracks.size) {
            var added = false
            for (queue in queues) {
                if (index < queue.size) {
                    out += queue[index]
                    added = true
                }
            }
            if (!added) break
            index++
        }
        return out
    }

    private fun dedupeKey(track: Track): String = "${normalizeArtist(track.artist)}|${track.title.lowercase()}"

    /** «Artist Name», «artist-name», «ARTIST» — один и тот же артист. */
    private fun normalizeArtist(value: String): String =
        value.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}& ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun significantWords(title: String): Set<String> =
        title.lowercase()
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 }
            .toSet()

    /**
     * Выполняет [block] для каждого элемента на пуле IO (не более [limit] одновременно)
     * и склеивает результаты. Ошибки проглатываются: волна и чарт должны жить, даже
     * если один из запросов не прошёл.
     */
    private fun <T> fanOut(items: List<T>, limit: Int = 6, block: (T) -> List<Track>): List<Track> {
        if (items.isEmpty()) return emptyList()
        return runBlocking {
            coroutineScope {
                items.chunked(limit).flatMap { batch ->
                    batch.map { item -> async(Dispatchers.IO) { runCatching { block(item) }.getOrDefault(emptyList()) } }
                        .awaitAll()
                        .flatten()
                }
            }
        }
    }

    /** То же, что [fanOut], но результат каждого элемента остаётся отдельным списком. */
    private fun <T, R : Any> mapParallel(items: List<T>, limit: Int = 6, block: (T) -> R): List<R> {
        if (items.isEmpty()) return emptyList()
        return runBlocking {
            coroutineScope {
                items.chunked(limit).flatMap { batch ->
                    batch.map { item -> async(Dispatchers.IO) { runCatching { block(item) }.getOrNull() } }.awaitAll()
                }
            }
        }.filterNotNull()
    }

    /**
     * По-настоящему похожие треки: блок «Далее» у видео-якоря (YouTube related).
     * Поиск по имени артиста даёт случайную популярщину, а related — близкую по звуку музыку.
     * Пусто, если related-блок недоступен (тогда волна работает по-старому).
     */
    fun relatedTracks(trackId: String, limit: Int = 6): List<Track> {
        if (trackId.isBlank() || trackId.startsWith("sc_") || trackId.startsWith("http")) return emptyList()
        ensureInit()
        return runCatching {
            val pageUrl = "https://www.youtube.com/watch?v=$trackId"
            val extractor = NewPipe.getServiceByUrl(pageUrl).getStreamExtractor(pageUrl)
            extractor.fetchPage()
            extractor.getRelatedItems()?.items
                ?.filterIsInstance<StreamInfoItem>()
                .orEmpty()
                .filter { it.duration in MIN_TRACK_SECONDS..MAX_WAVE_SECONDS }
                .mapNotNull { it.toTrack() }
                .distinctBy { it.id }
                .distinctBy { "${it.artist}|${it.title}".lowercase() }
                .take(limit)
        }.getOrDefault(emptyList())
    }

    /**
     * «В тренде»: живой чарт Apple Music (Россия) — то, что действительно слушают прямо
     * сейчас. Позиции чарта ищем на YouTube Music параллельно и сохраняем порядок:
     * первая строчка чарта остаётся первой в списке. Кэш 30 минут.
     *
     * Если чарт недоступен — запасной путь: свежие запросы и хиты актуальных артистов.
     */
    fun trendingCis(limit: Int = 50): List<Track> {
        ensureInit()
        val cached = trendingCache
        if (cached != null && System.currentTimeMillis() - cached.first < TRENDING_TTL_MS) {
            return cached.second.take(limit)
        }

        // 1. Артисты актуального звучания (ONDA ANDAR, madk1d, 52 NGG, андеграунд рэп)
        val artists = listOf(
            "ONDA ANDAR", "madk1d", "VILLIAN", "ICEGERGERT", "Friendly Thug 52 NGG",
            "ALBLAK 52", "Hugo Loud", "Toxi$", "Heronwater", "Scally Milano",
            "Big Baby Tape", "Kizaru", "Bushido Zho", "SALUKI", "Платина",
            "OG Buda", "unki", "Voskresenskii", "kai angel", "9mice",
            "Pepel Nahudi", "Aarne", "10AGE", "Macan",
        )
        val perArtist = mapParallel(artists.shuffled().take(12), limit = 4) { artist ->
            rawSearch(artist, music = true, 4).take(3)
        }
        val interleaved = mutableListOf<Track>()
        (0 until 3).forEach { i -> perArtist.forEach { page -> page.getOrNull(i)?.let { interleaved += it } } }

        // 2. Живой чарт (с фильтрацией попсы)
        val chart = chartEntries(50)
        val chartTracks = fanOut(chart.take(25), limit = 5) { (artist, title) ->
            rawSearch(if (artist.isBlank()) title else "$artist $title", music = true, 1)
        }

        val freshQueries = listOf(
            "ONDA ANDAR", "madk1d", "VILLIAN ДИНАСТИЯ", "русский рэп андеграунд",
            "52 ngg", "ICEGERGERT", "dark trap", "хип хоп 2026",
        )
        val fresh = fanOut(freshQueries, limit = 4) { q -> rawSearch(q, music = true, 6) }

        val combined = (interleaved.take(15) + chartTracks + interleaved.drop(15) + fresh)
            .distinctBy { it.id }
            .distinctBy { dedupeKey(it) }
            .filter { it.duration in MIN_TRACK_SECONDS..MAX_WAVE_SECONDS }

        if (combined.isNotEmpty()) {
            trendingCache = System.currentTimeMillis() to combined
            return combined.take(limit)
        }
        return recommendations(limit)
    }

    /** Позиции живого чарта Apple Music (с отсевом попсы): (артист, название). */
    private fun chartEntries(limit: Int): List<Pair<String, String>> {
        val body = runCatching { httpGetString(CHART_URL) }.getOrNull() ?: return emptyList()
        return runCatching {
            val results = json.parseToJsonElement(body)
                .jsonObject["feed"]?.jsonObject
                ?.get("results")?.jsonArray
                .orEmpty()
            results.mapNotNull { item ->
                val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
                val title = obj["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val artist = obj["artistName"]?.jsonPrimitive?.content.orEmpty()
                val full = "$artist $title".lowercase()
                if (EXCLUDED_POP_ARTISTS.any { full.contains(it) }) return@mapNotNull null
                artist to title
            }.take(limit)
        }.getOrDefault(emptyList())
    }

    fun recommendations(limit: Int): List<Track> {
        ensureInit()
        val queries = listOf(
            "ONDA ANDAR",
            "madk1d",
            "VILLIAN ДИНАСТИЯ",
            "ICEGERGERT",
            "Friendly Thug 52 NGG",
            "ALBLAK 52",
            "Hugo Loud",
            "Toxi$",
            "Heronwater",
            "Scally Milano",
            "Big Baby Tape",
            "Kizaru",
            "Bushido Zho",
            "SALUKI",
            "Платина",
            "OG Buda",
        )
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        return fanOut(queries.shuffled().take(6), limit = 3) { query ->
            waveLookup(deadline) { rawSearch(query, music = true, 6) }
        }
            .distinctBy { it.id }
            .distinctBy { dedupeKey(it) }
            .filter { it.duration in MIN_TRACK_SECONDS..MAX_WAVE_SECONDS }
            .shuffled()
            .take(limit)
            .toList()
    }

    // ------------------------------------------------------------------ offline downloads

    /** File the track is downloaded to, or null when storage is not set up. */
    fun downloadFileFor(trackId: String): java.io.File? =
        downloadsDir?.let { java.io.File(it, downloadName(trackId) + ".audio") }

    private fun downloadName(trackId: String): String =
        if (trackId.matches(Regex("[A-Za-z0-9_-]{1,64}"))) trackId
        else "u_" + Integer.toHexString(trackId.hashCode()) + "_" + trackId.length

    fun isDownloaded(trackId: String): Boolean =
        downloadFileFor(trackId)?.let { it.exists() && it.length() > 0 } == true

    /** Count + total size of offline copies (for the storage screen). */
    fun downloadStats(): Pair<Int, Long> {
        val dir = downloadsDir ?: return 0 to 0L
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".audio") } ?: return 0 to 0L
        return files.size to files.sumOf { it.length() }
    }

    fun deleteDownload(trackId: String) {
        downloadFileFor(trackId)?.takeIf { it.exists() }?.delete()
    }

    /**
     * Download a track for offline listening: resolve the stream URL, fetch the bytes into
     * a temp file, then atomically move it into place. Existing copies are reused as-is.
     * [onProgress] reports (receivedBytes, totalBytes); total is -1 when the server does
     * not send Content-Length.
     */
    fun downloadTrack(
        trackId: String,
        quality: AudioQuality,
        probeBeforeDownload: Boolean = false,
        rejectedRecordings: MutableSet<String> = mutableSetOf(),
        deferAlternatives: Boolean = false,
        onProgress: (received: Long, total: Long) -> Unit = { _, _ -> },
    ): java.io.File {
        ensureInit()
        val dir = downloadsDir ?: throw IOException("Хранилище недоступно")
        dir.mkdirs()
        val target = java.io.File(dir, downloadName(trackId) + ".audio")
        if (target.exists() && target.length() > 0) {
            DiagnosticLogger.logDownload("cache hit: id=$trackId (${target.length()} bytes)")
            return target
        }
        val deferOnFirstFailure = deferAlternatives && rejectedRecordings.isEmpty()
        while (true) {
            val startedAt = System.nanoTime()
            lookupDeadline.set(startedAt + TimeUnit.SECONDS.toNanos(22))
            skipDownloadProbe.set(!probeBeforeDownload)
            val source = try {
                if (trackId.startsWith("am_")) {
                    resolveAppleSource(trackId, quality, rejectedRecordings, forDownload = true)
                } else if (trackId.startsWith("sc_") || "soundcloud.com" in trackId) {
                    val directSc = if (trackId.startsWith("sc_")) {
                        resolveSoundcloudStreamDirect(trackId.removePrefix("sc_"), progressiveOnly = true)
                    } else {
                        resolveSoundcloudStreamByPageUrl(trackId, progressiveOnly = true)
                    }
                    val chosen = directSc?.takeUnless { isPlaylistStream(it) }
                        ?: resolveTrackViaYoutubeFallback(trackId, quality)
                        ?: throw IOException("Нет прямого аудиопотока для трека SoundCloud")
                    CachedUrl(chosen, System.currentTimeMillis())
                } else {
                    val resolved = resolveAudioUrl(trackId, quality)
                    val direct = if (isPlaylistStream(resolved)) {
                        resolveTrackViaYoutubeFallback(trackId, quality) ?: throw IOException("Нет прямого аудиопотока")
                    } else resolved
                    CachedUrl(direct, System.currentTimeMillis())
                }
            } catch (e: IOException) {
                val lookupMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                DiagnosticLogger.logDownload("id=$trackId lookup failed after ${lookupMs}ms: ${e.message}")
                throw e
            } finally {
                lookupDeadline.remove()
                skipDownloadProbe.remove()
            }

            val lookupMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            try {
                return saveDownload(trackId, source.url, target, lookupMs, onProgress)
            } catch (e: AudioHttpException) {
                val recording = source.recordingId
                if (recording == null || e.status !in setOf(403, 404, 410)) throw e
                rejectedRecordings.add(recording)
                if (rejectedRecordings.size >= 4) throw NoMatchingRecordingException()
                if (deferOnFirstFailure) {
                    DiagnosticLogger.logDownload("id=$trackId source=$recording rejected (${e.status}), alternatives deferred")
                    throw e
                }
                DiagnosticLogger.logDownload("id=$trackId source=$recording rejected (${e.status}), checking alternatives")
                onProgress(0, -1)
            }
        }
    }

    private fun saveDownload(
        trackId: String,
        url: String,
        target: java.io.File,
        lookupMs: Long,
        onProgress: (Long, Long) -> Unit,
    ): java.io.File {
        val transferStart = System.nanoTime()
        var firstProgressMs: Long? = null
        val tmp = java.io.File.createTempFile("rize-", ".tmp", target.parentFile)
        try {
            downloadWhole(stripRangeParam(url), tmp) { received, total ->
                if (firstProgressMs == null && received > 0) {
                    firstProgressMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - transferStart)
                }
                onProgress(received, total)
            }
            if (!tmp.renameTo(target)) throw IOException("Не удалось сохранить файл")
            val transferMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - transferStart)
            DiagnosticLogger.logDownload("id=$trackId lookup=${lookupMs}ms firstProgress=${firstProgressMs}ms transfer=${transferMs}ms bytes=${target.length()}")
            return target
        } catch (e: IOException) {
            val transferMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - transferStart)
            DiagnosticLogger.logDownload("id=$trackId lookup=${lookupMs}ms transfer failed after ${transferMs}ms: ${e.message}")
            invalidateStreamUrl(url)
            throw e
        } finally {
            tmp.delete()
        }
    }

    private fun fetchCoverJpeg(coverUrl: String): ByteArray? {
        if (coverUrl.isBlank()) return null
        return runCatching {
            val req = okhttp3.Request.Builder().url(coverUrl).build()
            http.sourceCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.bytes() ?: return null
                val bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return raw
                val out = java.io.ByteArrayOutputStream()
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
                bmp.recycle()
                out.toByteArray()
            }
        }.getOrNull()
    }

    private fun isMp3Bytes(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        if (bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) return true
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return b0 == 0xFF && (b1 and 0xE0) == 0xE0
    }

    private fun id3SyncSafe(value: Int): ByteArray = byteArrayOf(
        ((value shr 21) and 0x7F).toByte(),
        ((value shr 14) and 0x7F).toByte(),
        ((value shr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte(),
    )

    private fun id3Int32(value: Int): ByteArray = byteArrayOf(
        ((value shr 24) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    private fun id3Frame(id: String, payload: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(10 + payload.size)
        out.write(id.toByteArray(Charsets.US_ASCII), 0, 4)
        out.write(id3Int32(payload.size))
        out.write(byteArrayOf(0, 0))
        out.write(payload)
        return out.toByteArray()
    }

    private fun writeExport(
        cachedFile: java.io.File,
        out: java.io.OutputStream,
        title: String,
        artist: String,
        coverUrl: String,
    ) {
        cachedFile.inputStream().use { input ->
            val audioBytes = input.readNBytesCompat(10)
            input.channel.position(0L)
            if (!isMp3Bytes(audioBytes)) {
                input.copyTo(out)
                return
            }
            val coverJpeg = fetchCoverJpeg(coverUrl)
            var audioOffset = 0
            if (audioBytes.size >= 10 &&
                audioBytes[0] == 'I'.code.toByte() &&
                audioBytes[1] == 'D'.code.toByte() &&
                audioBytes[2] == '3'.code.toByte()
            ) {
                val tagSize = ((audioBytes[6].toInt() and 0x7F) shl 21) or
                    ((audioBytes[7].toInt() and 0x7F) shl 14) or
                    ((audioBytes[8].toInt() and 0x7F) shl 7) or
                    (audioBytes[9].toInt() and 0x7F)
                val end = 10 + tagSize
                if (end.toLong() in 10L..cachedFile.length()) audioOffset = end
            }

            val frames = java.io.ByteArrayOutputStream()
            fun textPayload(text: String): ByteArray = byteArrayOf(3) + text.toByteArray(Charsets.UTF_8)
            frames.write(id3Frame("TIT2", textPayload(title)))
            frames.write(id3Frame("TPE1", textPayload(artist)))
            if (coverJpeg != null && coverJpeg.isNotEmpty()) {
                val apic = java.io.ByteArrayOutputStream(16 + coverJpeg.size)
                apic.write(0) // ISO-8859-1
                apic.write("image/jpeg".toByteArray(Charsets.US_ASCII))
                apic.write(0)
                apic.write(3) // Cover (front)
                apic.write(0) // empty description
                apic.write(coverJpeg)
                frames.write(id3Frame("APIC", apic.toByteArray()))
            }
            val frameBytes = frames.toByteArray()
            out.write("ID3".toByteArray(Charsets.US_ASCII))
            out.write(byteArrayOf(3, 0, 0)) // ID3v2.3.0
            out.write(id3SyncSafe(frameBytes.size))
            out.write(frameBytes)
            input.channel.position(audioOffset.toLong())
            input.copyTo(out)
        }
    }

    /**
     * Экспорт трека в публичные «Загрузки» устройства (Scoped Storage через MediaStore.Downloads).
     * Сохраняет трек с метаданными (название, исполнитель, обложка) в целевом формате (opus, ogg, mp3, flac).
     */
    fun exportTrackToPublicDownloads(
        context: android.content.Context,
        trackId: String,
        title: String,
        artist: String,
        format: String = "opus",
        coverUrl: String = "",
    ): Boolean {
        return runCatching {
            val cachedFile = downloadTrack(trackId, AudioQuality.High)
            if (!cachedFile.exists() || cachedFile.length() == 0L) return false

            val ext = when (format.lowercase()) {
                "ogg" -> "ogg"
                "mp3" -> "mp3"
                "flac" -> "flac"
                else -> "opus"
            }
            val mimeType = when (ext) {
                "ogg" -> "audio/ogg"
                "mp3" -> "audio/mpeg"
                "flac" -> "audio/flac"
                else -> "audio/opus"
            }
            val safeTitle = title.replace(Regex("[^a-zA-Z0-9а-яА-ЯёЁ _\\-]"), "").trim().ifBlank { "Track" }
            val safeArtist = artist.replace(Regex("[^a-zA-Z0-9а-яА-ЯёЁ _\\-]"), "").trim().ifBlank { "Artist" }
            val baseName = "$safeArtist - $safeTitle"
            val fileName = "$baseName.$ext"

            val resolver = context.contentResolver
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val contentValues = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/RIZE")
                    put(android.provider.MediaStore.Audio.Media.TITLE, title)
                    put(android.provider.MediaStore.Audio.Media.ARTIST, artist)
                }
                val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                    ?: return false
                try {
                    val output = resolver.openOutputStream(uri) ?: throw java.io.IOException("Ошибка записи")
                    output.use { writeExport(cachedFile, it, title, artist, coverUrl) }
                } catch (e: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
            } else {
                val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                val targetDir = java.io.File(downloadsDir, "RIZE").apply { mkdirs() }
                java.io.File(targetDir, fileName).outputStream().use { writeExport(cachedFile, it, title, artist, coverUrl) }
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Экспортирует трек (с вшитой/сохранённой обложкой) напрямую в выбранную пользователем папку (SAF tree Uri).
     */
    fun exportTrackToTreeUri(
        context: android.content.Context,
        treeUri: android.net.Uri,
        trackId: String,
        title: String,
        artist: String,
        format: String = "opus",
        coverUrl: String = "",
    ): Boolean {
        return runCatching {
            val cachedFile = downloadTrack(trackId, AudioQuality.High)
            if (!cachedFile.exists() || cachedFile.length() == 0L) return false

            val ext = when (format.lowercase()) {
                "ogg" -> "ogg"
                "mp3" -> "mp3"
                "flac" -> "flac"
                else -> "opus"
            }
            val mimeType = when (ext) {
                "ogg" -> "audio/ogg"
                "mp3" -> "audio/mpeg"
                "flac" -> "audio/flac"
                else -> "audio/opus"
            }
            val safeTitle = title.replace(Regex("[^a-zA-Z0-9а-яА-ЯёЁ _\\-]"), "").trim().ifBlank { "Track" }
            val safeArtist = artist.replace(Regex("[^a-zA-Z0-9а-яА-ЯёЁ _\\-]"), "").trim().ifBlank { "Artist" }
            val baseName = "$safeArtist - $safeTitle"
            val fileName = "$baseName.$ext"

            val docId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val targetUri = android.provider.DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                mimeType,
                fileName,
            ) ?: return false

            try {
                val output = context.contentResolver.openOutputStream(targetUri) ?: throw java.io.IOException("Ошибка записи")
                output.use { writeExport(cachedFile, it, title, artist, coverUrl) }
            } catch (e: Exception) {
                runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, targetUri) }
                throw e
            }
            true
        }.getOrDefault(false)
    }

    /** Fetch a song in one request whenever the server returns the entire file. */
    private fun downloadWhole(url: String, tmp: java.io.File, onProgress: (Long, Long) -> Unit) {
        val host = url.toHttpUrl().host
        val requestRanges = host == "googlevideo.com" || host.endsWith(".googlevideo.com")
        val client = getEffectiveHttpClient().newBuilder()
            .connectTimeout(if (requestRanges) 5 else 10, TimeUnit.SECONDS)
            .readTimeout(if (requestRanges) 12 else 20, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES)
            .build()
        val rangePattern = Regex("""bytes (\d+)-(\d+)/(\d+)""")
        var offset = 0L
        var total: Long? = null
        var validator: String? = null
        tmp.outputStream().buffered().use { output ->
            do {
                val request = OkHttpRequest.Builder().url(url).header("Accept-Encoding", "identity")
                if (requestRanges) {
                    val rangeSize = if (offset == 0L) 256 * 1024L else 1024 * 1024L
                    val lastByte = minOf(offset + rangeSize, total ?: Long.MAX_VALUE) - 1
                    request.header("Range", "bytes=$offset-$lastByte")
                } else if (offset > 0) {
                    request.header("Range", "bytes=$offset-")
                }
                if (offset > 0) validator?.let { request.header("If-Range", it) }
                client.newCall(request.build()).execute().use { response ->
                    if (!response.isSuccessful) throw AudioHttpException(response.code)
                    val body = response.body ?: throw IOException("Пустой ответ")
                    val type = body.contentType()?.toString().orEmpty().lowercase()
                    if (type.startsWith("text/") || "mpegurl" in type || "json" in type || "xml" in type) {
                        throw IOException("Вместо аудио получен ответ $type")
                    }
                    if (response.code != 206) {
                        if (offset != 0L) throw IOException("Сервер не продолжил скачивание")
                        copyDownload(body.byteStream(), output, body.contentLength(), progress = onProgress)
                        return
                    }
                    val range = rangePattern.matchEntire(response.header("Content-Range").orEmpty())
                        ?: throw IOException("Неверный диапазон аудио")
                    val (start, end, size) = range.destructured
                    val lastByte = end.toLong()
                    val fullSize = size.toLong()
                    if (start.toLong() != offset || lastByte < offset || lastByte >= fullSize ||
                        (total != null && total != fullSize)) {
                        throw IOException("Некорректное продолжение скачивания")
                    }
                    if (offset == 0L) validator = response.header("ETag") ?: response.header("Last-Modified")
                    total = fullSize
                    copyDownload(body.byteStream(), output, lastByte - offset + 1L, checkHeader = offset == 0L) { received, _ ->
                        onProgress(offset + received, fullSize)
                    }
                    offset = lastByte + 1L
                }
            } while (offset < requireNotNull(total))
        }
    }

    /**
     * Ссылки YouTube бывают с параметром «range=0-N»: он ограничивает отдачу, поэтому
     * для своей нарезки на куски этот параметр убираем.
     */
    private fun stripRangeParam(url: String): String {
        if (!url.contains("range=")) return url
        return runCatching {
            url.toHttpUrl().newBuilder().removeAllQueryParameters("range").build().toString()
        }.getOrDefault(url)
    }

    // ------------------------------------------------------------------ streaming

    // A failed open may race a newer lookup. Never discard a replacement URL.
    internal fun invalidateStreamUrl(url: String) {
        streamCache.entries.forEach { (key, value) ->
            if (value.url == url) streamCache.remove(key, value)
        }
    }

    private val trackMetaCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

    fun rememberTrackMeta(track: Track) {
        if (track.id.isNotBlank() && (track.title.isNotBlank() || track.artist.isNotBlank())) {
            trackMetaCache[track.id] = track.artist to track.title
        }
    }

    private fun cleanFallbackQuery(raw: String): String = raw
        .replace(Regex("""(?i)\s*[\(\[](?:feat|ft|official|prod|audio|video|music video|lyric video|lyrics|clip|hd|hq|4k)[^\)\]]*[\)\]]"""), "")
        .replace(Regex("""(?i)\s*\b(?:feat\.?|ft\.?)\s+[^,\-]+"""), "")
        .replace(Regex("""\s+-\s+Topic\b""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .ifBlank { raw.trim() }

    private fun lookupTrackQuery(trackId: String): String? {
        trackMetaCache[trackId]?.let { (a, t) ->
            val q = "$a $t".trim()
            if (q.isNotBlank()) return q
        }
        val fromDb = runCatching { VotifyApp.instance.database.tracks().byIdSync(trackId) }.getOrNull()
        if (fromDb != null) {
            val q = "${fromDb.artist} ${fromDb.title}".trim()
            if (q.isNotBlank()) return q
        }
        return null
    }

    private fun resolveViaPiped(videoId: String): String? {
        val instances = listOf(
            "https://pipedapi.kavin.rocks",
            "https://api.piped.private.coffee",
            "https://pipedapi.adminforge.de",
            "https://pipedapi.drgns.space",
        )
        val fastClient = http.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        for (base in instances) {
            val url = runCatching {
                val req = okhttp3.Request.Builder()
                    .url("$base/streams/$videoId")
                    .addHeader("User-Agent", "RIZE-Android/1.5")
                    .build()
                fastClient.sourceCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val body = resp.body?.string() ?: return@runCatching null
                    val root = json.parseToJsonElement(body).jsonObject
                    val streams = root["audioStreams"]?.jsonArray ?: return@runCatching null
                    streams
                        .mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                        .filter { obj ->
                            val u = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            u.startsWith("http")
                        }
                        .maxByOrNull { obj -> obj["bitrate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0 }
                        ?.get("url")?.jsonPrimitive?.contentOrNull
                }
            }.getOrNull()
            if (!url.isNullOrBlank()) {
                DiagnosticLogger.logPlay("resolved $videoId via Piped ($base)")
                return url
            }
        }
        return null
    }

    private fun resolveViaInvidious(videoId: String): String? {
        val instances = listOf(
            "https://inv.nadeko.net",
            "https://invidious.nerdvpn.de",
            "https://yt.artemislena.eu",
        )
        val fastClient = http.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        for (base in instances) {
            val url = runCatching {
                val req = okhttp3.Request.Builder()
                    .url("$base/api/v1/videos/$videoId")
                    .addHeader("User-Agent", "RIZE-Android/1.5")
                    .build()
                fastClient.sourceCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val body = resp.body?.string() ?: return@runCatching null
                    val root = json.parseToJsonElement(body).jsonObject
                    val formats = root["adaptiveFormats"]?.jsonArray ?: return@runCatching null
                    formats
                        .mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                        .filter { obj ->
                            val type = obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val u = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            type.startsWith("audio/") && u.startsWith("http")
                        }
                        .maxByOrNull { obj -> obj["bitrate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0 }
                        ?.get("url")?.jsonPrimitive?.contentOrNull
                }
            }.getOrNull()
            if (!url.isNullOrBlank()) {
                DiagnosticLogger.logPlay("resolved $videoId via Invidious ($base)")
                return url
            }
        }
        return null
    }

    private fun isStreamReachable(url: String): Boolean {
        return runCatching {
            val probeClient = http.newBuilder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(3, TimeUnit.SECONDS)
                .build()
            val req = okhttp3.Request.Builder()
                .url(url)
                .addHeader("Range", "bytes=0-1")
                .build()
            probeClient.sourceCall(req).execute().use { resp ->
                resp.isSuccessful || resp.code == 206
            }
        }.getOrDefault(false)
    }

    /**
     * Direct audio URL for a track id. YouTube ids are 11-char video ids; SoundCloud tracks
     * use their page URL as the id. Blocking; cached with a TTL because googlevideo links expire.
     */
    private fun isPlaylistStream(url: String): Boolean =
        url.contains(".m3u8", ignoreCase = true) || url.contains("stream/hls", ignoreCase = true)

    private fun resolveAppleSource(
        trackId: String,
        quality: AudioQuality,
        excluded: Set<String> = emptySet(),
        forDownload: Boolean = false,
    ): CachedUrl {
        val cacheKey = "$trackId|${quality.key}"
        streamCache[cacheKey]?.let {
            if (System.currentTimeMillis() - it.at < STREAM_TTL_MS &&
                (it.recordingId == null || it.recordingId !in excluded) && (!forDownload || !isPlaylistStream(it.url))
            ) return it
        }

        val stored = runCatching { VotifyApp.instance.database.tracks().byIdSync(trackId) }.getOrNull()
        val meta = trackMetaCache[trackId]
        val title = stored?.title ?: meta?.second ?: throw IOException("Нет названия трека Apple Music")
        val artist = stored?.artist ?: meta?.first.orEmpty()
        val duration = stored?.duration ?: 0
        val catalogSource = ApplePlaylist.verifiedSource(trackId)
        val queryTitle = catalogSource?.title ?: ApplePlaylist.searchTitle(title)
        val queryArtist = catalogSource?.artist ?: artist
        val query = listOf(queryArtist.takeUnless { it == "Unknown" }, queryTitle).filterNotNull().joinToString(" ")
        val attempted = excluded.toMutableSet()
        var successfulSearches = 0
        fun remember(id: String, url: String): CachedUrl =
            CachedUrl(url, System.currentTimeMillis(), id).also { streamCache[cacheKey] = it }

        fun resolveVideo(id: String, verifyDuration: Boolean = false): CachedUrl? {
            if (!attempted.add(id)) return null
            val url = "https://www.youtube.com/watch?v=$id"
            val resolved = runCatching {
                val info = StreamInfo.getInfo(ServiceList.YouTube, url)
                if (verifyDuration && duration > 0 && kotlin.math.abs(info.duration - duration) > 8) {
                    return@runCatching null
                }
                pickAudioStream(info.audioStreams, quality)?.getContent()
            }.getOrNull() ?: return null
            if (skipDownloadProbe.get() != true && !isStreamReachable(resolved)) return null
            return remember(id, resolved)
        }

        for (id in catalogSource?.videoIds.orEmpty()) {
            resolveVideo(id, verifyDuration = true)?.let { return it }
        }

        for (music in listOf(true, false)) {
            val results = runCatching { rawSearch(query, music, 12, strictDuration = false, keepAlternativeUploads = true) }.getOrNull() ?: continue
            successfulSearches++
            for (match in ApplePlaylist.matches(queryTitle, queryArtist, duration, results,
                requireCloseDuration = excluded.isNotEmpty() || catalogSource != null
            )) {
                resolveVideo(match.id)?.let { return it }
            }
        }
        val audius = runCatching { searchAudius(query, limit = 8) }.getOrDefault(emptyList())
        for (match in ApplePlaylist.matches(queryTitle, queryArtist, duration, audius, requireCloseDuration = true)) {
            if (!attempted.add(match.id)) continue
            val resolved = resolveAudiusStreamUrl(match.id) ?: continue
            if (forDownload && isPlaylistStream(resolved)) continue
            return remember(match.id, resolved)
        }

        val clientId = getSoundcloudClientId()
        if (clientId != null) {
            val results = soundcloudDownloadCandidates(query, clientId)
            val tracks = results.map { it.first }
            for (match in ApplePlaylist.matches(queryTitle, queryArtist, duration, tracks, requireCloseDuration = true)) {
                if (!attempted.add(match.id)) continue
                val data = results.first { it.first.id == match.id }.second
                val resolved = parseSoundcloudStreamFromTrackJson(data.toString(), clientId, progressiveOnly = true) ?: continue
                return remember(match.id, resolved)
            }
        }
        if (forDownload && successfulSearches == 2 && attempted == excluded) throw NoMatchingRecordingException()
        throw IOException("Не найден доступный источник для трека Apple Music")
    }

    private fun soundcloudDownloadCandidates(query: String, clientId: String): List<Pair<Track, JsonObject>> {
        val url = "https://api-v2.soundcloud.com/search/tracks?q=${encode(query)}&limit=8&client_id=$clientId"
        val body = httpGetString(url) ?: return emptyList()
        val results = runCatching { json.parseToJsonElement(body).jsonObject["collection"]?.jsonArray }
            .getOrNull().orEmpty()
        return results.mapNotNull { element ->
            val data = element as? JsonObject ?: return@mapNotNull null
            if (data["policy"]?.jsonPrimitive?.contentOrNull != "ALLOW") return@mapNotNull null
            val id = data["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = data["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val user = data["user"] as? JsonObject
            val publisher = data["publisher_metadata"] as? JsonObject
            val artist = publisher?.get("artist")?.jsonPrimitive?.contentOrNull
                ?: user?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty()
            val duration = data["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
            Track(id = "sc_$id", title = title, artist = artist, duration = (duration / 1000).toInt()) to data
        }
    }

    fun resolveAudioUrl(trackId: String, quality: AudioQuality): String {
        ensureInit()
        val cacheKey = "$trackId|${quality.key}"
        val cached = streamCache[cacheKey]
        if (cached != null && System.currentTimeMillis() - cached.at < STREAM_TTL_MS) return cached.url

        if (trackId.startsWith("am_")) return resolveAppleSource(trackId, quality).url

        if (trackId.startsWith("audius_")) {
            val audiusStream = resolveAudiusStreamUrl(trackId)
                ?: throw IOException("Не удалось получить аудиопоток Audius")
            streamCache[cacheKey] = CachedUrl(audiusStream, System.currentTimeMillis())
            return audiusStream
        }

        if (trackId.startsWith("sc_")) {
            val scStream = resolveSoundcloudStreamDirect(trackId.removePrefix("sc_"))
            if (scStream != null && !scStream.contains("preview") && !scStream.contains("/snippets/")) {
                trackHlsHints[trackId] = isPlaylistStream(scStream)
                streamCache[cacheKey] = CachedUrl(scStream, System.currentTimeMillis())
                return scStream
            }
            val fallbackStream = resolveTrackViaYoutubeFallback(trackId, quality)
            if (fallbackStream != null) {
                trackHlsHints[trackId] = isPlaylistStream(fallbackStream)
                streamCache[cacheKey] = CachedUrl(fallbackStream, System.currentTimeMillis())
                return fallbackStream
            }
            if (scStream != null) {
                trackHlsHints[trackId] = isPlaylistStream(scStream)
                streamCache[cacheKey] = CachedUrl(scStream, System.currentTimeMillis())
                return scStream
            }
            throw IOException("Не удалось получить аудиопоток SoundCloud")
        }

        if (trackId.startsWith("dz_")) {
            val dzStream = resolveDeezerTrackStream(trackId, quality)
            if (dzStream != null) {
                streamCache[cacheKey] = CachedUrl(dzStream, System.currentTimeMillis())
                return dzStream
            }
            throw IOException("Не удалось получить аудиопоток для трека Deezer")
        }

        val pageUrl = if (trackId.startsWith("http")) trackId else "https://www.youtube.com/watch?v=$trackId"
        val npStream = runCatching {
            val info = StreamInfo.getInfo(NewPipe.getServiceByUrl(pageUrl), pageUrl)
            pickAudioStream(info.audioStreams, quality)?.getContent()
        }.onFailure { e ->
            DiagnosticLogger.logPlay("NewPipe failed for $trackId: ${e.javaClass.simpleName}: ${e.message}")
        }.getOrNull()

        if (npStream != null) {
            val isGoogleVideo = "googlevideo.com" in npStream
            if (!isGoogleVideo || isStreamReachable(npStream)) {
                DiagnosticLogger.logPlay("resolved $trackId via NewPipe (${runCatching { java.net.URI(npStream).host }.getOrNull()})")
                streamCache[cacheKey] = CachedUrl(npStream, System.currentTimeMillis())
                return npStream
            }
            DiagnosticLogger.logPlay("googlevideo unreachable for $trackId, trying SoundCloud/Audius fallback")
        }

        if ("youtube.com" in pageUrl || "youtu.be" in pageUrl) {
            // Search fallbacks (Audius first — works in RU and responds in <500ms; then SoundCloud)
            val rawQuery = lookupTrackQuery(trackId)
            if (!rawQuery.isNullOrBlank()) {
                val cleanQuery = cleanFallbackQuery(rawQuery)
                val queriesToTry = listOf(cleanQuery, rawQuery).distinct()
                for (q in queriesToTry) {
                    val audiusFallback = runCatching { resolveAudiusByQuery(q) }.getOrNull()
                    if (!audiusFallback.isNullOrBlank()) {
                        DiagnosticLogger.logPlay("resolved $trackId via Audius fallback ($q)")
                        streamCache[cacheKey] = CachedUrl(audiusFallback, System.currentTimeMillis())
                        return audiusFallback
                    }
                }
                for (q in queriesToTry) {
                    val scFallback = runCatching { resolveSoundcloudByQuery(q) }.getOrNull()
                    if (!scFallback.isNullOrBlank()) {
                        DiagnosticLogger.logPlay("resolved $trackId via SoundCloud fallback ($q)")
                        streamCache[cacheKey] = CachedUrl(scFallback, System.currentTimeMillis())
                        return scFallback
                    }
                }
                DiagnosticLogger.logPlay("Audius/SoundCloud fallback found nothing for $trackId (q='$cleanQuery')")
            } else {
                DiagnosticLogger.logPlay("no track metadata for fallback of $trackId")
            }
            // Last resort: return NewPipe URL if we had one
            if (npStream != null) {
                streamCache[cacheKey] = CachedUrl(npStream, System.currentTimeMillis())
                return npStream
            }
        }

        if ("soundcloud.com" in pageUrl || trackId.startsWith("sc_")) {
            val scEngine = runCatching { VotifyApp.instance.getCurrentCustomPrefs().soundcloudEngine }.getOrDefault("alt")
            when (scEngine) {
                "extractor" -> {
                    val npStream = runCatching {
                        val info = StreamInfo.getInfo(ServiceList.SoundCloud, pageUrl)
                        pickAudioStream(info.audioStreams, quality)?.getContent()
                    }.getOrNull()
                    if (npStream != null) {
                        streamCache[cacheKey] = CachedUrl(npStream, System.currentTimeMillis())
                        return npStream
                    }
                }
                "direct" -> {
                    val scStream = resolveSoundcloudStreamByPageUrl(pageUrl)
                    if (scStream != null) {
                        streamCache[cacheKey] = CachedUrl(scStream, System.currentTimeMillis())
                        return scStream
                    }
                }
                else -> { // "alt" - default
                    val scStream = resolveSoundcloudStreamByPageUrl(pageUrl)
                    if (scStream != null && !scStream.contains("preview") && !scStream.contains("/snippets/")) {
                        streamCache[cacheKey] = CachedUrl(scStream, System.currentTimeMillis())
                        return scStream
                    }
                    val fallbackStream = resolveTrackViaYoutubeFallback(trackId, quality)
                    if (fallbackStream != null) {
                        streamCache[cacheKey] = CachedUrl(fallbackStream, System.currentTimeMillis())
                        return fallbackStream
                    }
                    if (scStream != null) {
                        streamCache[cacheKey] = CachedUrl(scStream, System.currentTimeMillis())
                        return scStream
                    }
                }
            }
        }

        throw IOException("Не удалось получить аудиопоток")
    }

    fun cacheDeezerToYt(dzId: String, ytId: String) {
        deezerToYtCache[dzId] = ytId
    }

    /**
     * Resolves a Deezer track (`dz_<id>`) by mapping its artist and title to a full audio
     * stream on YouTube / YouTube Music / SoundCloud / Audius.
     */
    private fun resolveDeezerTrackStream(trackId: String, quality: AudioQuality): String? {
        val rawId = trackId.removePrefix("dz_").toLongOrNull() ?: return null
        val meta = DeezerApi.getTrackSync(rawId)

        // 1. Check if we previously found a matching YouTube video ID
        val cachedYtId = deezerToYtCache[trackId]
        if (cachedYtId != null) {
            val ytStream = runCatching {
                val pageUrl = "https://www.youtube.com/watch?v=$cachedYtId"
                val info = StreamInfo.getInfo(NewPipe.getServiceByUrl(pageUrl), pageUrl)
                pickAudioStream(info.audioStreams, quality)?.getContent()
            }.getOrNull()
            if (ytStream != null) return ytStream
        }

        // Clean query to avoid overly strict search misses
        val rawTitle = meta?.title.orEmpty()
        val rawArtist = meta?.artist.orEmpty()
        val cleanTitle = rawTitle
            .replace(Regex("""(?i)\s*[\(\[](?:feat\.|ft\.|bonus|remaster(?:ed)?|version|deluxe|explicit|edition|mix|anniversary|prod\.)[^\)\]]*[\)\]]"""), "")
            .trim()
        val query = if (rawArtist.isNotBlank() && cleanTitle.isNotBlank()) {
            "$rawArtist $cleanTitle".trim()
        } else if (rawArtist.isNotBlank()) {
            "$rawArtist $rawTitle".trim()
        } else {
            rawTitle.trim()
        }

        // 2. Search on YouTube Music & YouTube with multi-step fallback
        val queries = listOfNotNull(
            query.takeIf { it.isNotBlank() },
            if (rawArtist.isNotBlank() && cleanTitle.isNotBlank()) "$rawArtist - $cleanTitle" else null,
            if (rawArtist.isNotBlank() && cleanTitle.isNotBlank()) "$cleanTitle $rawArtist" else null,
            cleanTitle.takeIf { it.isNotBlank() && it != query },
        ).distinct()

        for (q in queries) {
            val ytCandidates = runCatching { search(q, limit = 5, music = true) }.getOrDefault(emptyList())
                .ifEmpty { runCatching { rawSearch(q, music = false, limit = 4, strictDuration = false) }.getOrDefault(emptyList()) }

            for (cand in ytCandidates) {
                if (cand.id.isNotBlank() && !cand.id.startsWith("dz_") && (cand.duration == 0 || cand.duration >= 45)) {
                    val ytStream = runCatching {
                        val pageUrl = "https://www.youtube.com/watch?v=${cand.id}"
                        val info = StreamInfo.getInfo(NewPipe.getServiceByUrl(pageUrl), pageUrl)
                        pickAudioStream(info.audioStreams, quality)?.getContent()
                    }.getOrNull()
                    if (ytStream != null) {
                        deezerToYtCache[trackId] = cand.id
                        return ytStream
                    }
                }
            }

            // Fallback to SoundCloud full-length stream
            val scStream = runCatching { resolveSoundcloudByQuery(q) }.getOrNull()
            if (scStream != null) return scStream

            // Fallback to Audius full-length stream
            val audiusStream = runCatching { resolveAudiusByQuery(q) }.getOrNull()
            if (audiusStream != null) return audiusStream
        }

        // Never fallback to 30s previewUrl snippets per user requirement
        return null
    }

    /**
     * Searches SoundCloud directly (API v2 with NewPipe fallback) so underground,
     * rare, and SoundCloud-only tracks show up in search results with full metadata.
     */
    fun searchSoundcloud(query: String, limit: Int = 12): List<Track> {
        val clean = query.trim()
        if (clean.isEmpty()) return emptyList()

        val clientId = getSoundcloudClientId()
        if (!clientId.isNullOrBlank()) {
            val apiLimit = (limit * 2).coerceIn(10, 40)
            val url = "https://api-v2.soundcloud.com/search/tracks?q=${encode(clean)}&limit=$apiLimit&client_id=$clientId"
            val body = runCatching { httpGetString(url) }.getOrNull()
            if (!body.isNullOrBlank()) {
                val collection = runCatching {
                    json.parseToJsonElement(body).jsonObject["collection"]?.jsonArray
                }.getOrNull().orEmpty()
                val tracks = collection.mapNotNull { element ->
                    val data = element as? JsonObject ?: return@mapNotNull null
                    val policy = data["policy"]?.jsonPrimitive?.contentOrNull
                    if (policy == "SNIP" || policy == "BLOCK") return@mapNotNull null
                    val numericId = data["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val title = data["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val durationMs = data["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                    if (durationMs !in (MIN_TRACK_SECONDS * 1000L)..(MAX_TRACK_SECONDS * 1000L)) return@mapNotNull null

                    val transcodings = data["media"]?.jsonObject?.get("transcodings")?.jsonArray
                    if (transcodings != null && transcodings.isEmpty()) return@mapNotNull null
                    val hasProgressive = transcodings?.any { t ->
                        val fmt = (t as? JsonObject)?.get("format") as? JsonObject
                        val protocol = fmt?.get("protocol")?.jsonPrimitive?.contentOrNull
                        val snipped = (t as? JsonObject)?.get("snipped")?.jsonPrimitive?.contentOrNull == "true"
                        protocol == "progressive" && !snipped
                    } ?: false

                    val user = data["user"] as? JsonObject
                    val publisher = data["publisher_metadata"] as? JsonObject
                    val artist = publisher?.get("artist")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: user?.get("username")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: "SoundCloud"
                    val rawCover = data["artwork_url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: user?.get("avatar_url")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val cover = rawCover.replace("-large.", "-t500x500.")
                    val permalink = data["permalink_url"]?.jsonPrimitive?.contentOrNull.orEmpty()

                    val trackId = "sc_$numericId"
                    trackHlsHints[trackId] = transcodings != null && !hasProgressive
                    Track(
                        id = trackId,
                        title = title,
                        artist = artist,
                        cover = cover,
                        url = permalink,
                        duration = (durationMs / 1000L).toInt(),
                    ).also { rememberTrackMeta(it) }
                }.distinctBy { it.id }.take(limit)
                if (tracks.isNotEmpty()) return tracks
            }
        }

        // Fallback to NewPipe SoundCloud extractor if API v2 returned nothing
        return runCatching {
            val service = ServiceList.SoundCloud
            val handler = service.searchQHFactory.fromQuery(clean)
            SearchInfo.getInfo(service, handler)
                .relatedItems
                .filterIsInstance<StreamInfoItem>()
                .filter { it.duration in MIN_TRACK_SECONDS..MAX_TRACK_SECONDS }
                .mapNotNull { it.toTrack() }
                .distinctBy { it.id }
                .onEach { rememberTrackMeta(it) }
                .take(limit)
        }.getOrDefault(emptyList())
    }

    /**
     * Resolves a full-length track from SoundCloud by search query.
     */
    fun resolveSoundcloudByQuery(query: String): String? {
        val clientId = getSoundcloudClientId() ?: return null
        val url = "https://api-v2.soundcloud.com/search/tracks?q=" + encode(query) + "&limit=6&client_id=" + clientId
        val data = httpGetString(url) ?: return null
        val root = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return null
        val collection = root["collection"]?.jsonArray ?: return null
        for (item in collection) {
            val trackObj = runCatching { item.jsonObject }.getOrNull() ?: continue
            val id = trackObj["id"]?.jsonPrimitive?.contentOrNull ?: continue
            val durationMs = trackObj["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            // Skip short snippets/previews (< 40 seconds)
            if (durationMs in 1..40_000) continue
            val stream = resolveSoundcloudStreamDirect(id)
            if (!stream.isNullOrBlank() && !stream.contains("preview") && !stream.contains("/snippets/")) {
                return stream
            }
        }
        return null
    }

    /**
     * Resolves a full-length track from Audius by search query.
     */
    fun resolveAudiusByQuery(query: String): String? {
        val audiusTracks = runCatching { searchAudius(query, limit = 4) }.getOrDefault(emptyList())
        for (t in audiusTracks) {
            val stream = runCatching { resolveAudiusStreamUrl(t.id) }.getOrNull()
            if (!stream.isNullOrBlank()) return stream
        }
        return null
    }

    /**
     * Resolves any track (SoundCloud, custom) via YouTube / YouTube Music search fallback
     * when the original source is geo-blocked, unavailable, or restricted.
     */
    private fun resolveTrackViaYoutubeFallback(trackId: String, quality: AudioQuality): String? {
        val cachedYt = deezerToYtCache[trackId]
        if (cachedYt != null) {
            val ytStream = runCatching {
                val pageUrl = "https://www.youtube.com/watch?v=$cachedYt"
                val info = StreamInfo.getInfo(NewPipe.getServiceByUrl(pageUrl), pageUrl)
                pickAudioStream(info.audioStreams, quality)?.getContent()
            }.getOrNull()
            if (ytStream != null) return ytStream
        }

        // 1. Look up track metadata from the local database
        var title: String? = null
        var artist: String? = null
        val entity = runCatching { app.votify.mobile.VotifyApp.instance.database.tracks().byIdSync(trackId) }.getOrNull()
        if (entity != null) {
            title = entity.title
            artist = entity.artist
        }

        // 2. If not found in DB, try fetching track info from SoundCloud API v2
        if (title.isNullOrBlank()) {
            val clientId = getSoundcloudClientId()
            if (clientId != null) {
                val jsonStr = if (trackId.startsWith("sc_")) {
                    httpGetString("https://api-v2.soundcloud.com/tracks/${trackId.removePrefix("sc_")}?client_id=$clientId")
                } else if (trackId.startsWith("http")) {
                    httpGetString("https://api-v2.soundcloud.com/resolve?url=" + encode(trackId) + "&client_id=" + clientId)
                } else null
                if (jsonStr != null) {
                    val root = runCatching { json.parseToJsonElement(jsonStr).jsonObject }.getOrNull()
                    title = root?.get("title")?.jsonPrimitive?.contentOrNull
                    artist = root?.get("user")?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull
                }
            }
        }

        // 3. If still empty, parse slug from soundcloud URL: soundcloud.com/artist/title
        if (title.isNullOrBlank() && trackId.contains("soundcloud.com/")) {
            val path = trackId.substringAfter("soundcloud.com/").substringBefore('?').trim('/')
            val parts = path.split('/')
            if (parts.size >= 2) {
                artist = parts[0].replace('-', ' ').replace('_', ' ')
                title = parts[1].replace('-', ' ').replace('_', ' ')
            }
        }

        val query = if (!artist.isNullOrBlank() && !title.isNullOrBlank()) "$artist $title" else (title ?: "")
        if (query.isBlank()) return null

        val ytTrack = runCatching { rawSearch(query, music = true, limit = 3).firstOrNull() }.getOrNull()
            ?: runCatching { rawSearch(query, music = false, limit = 3).firstOrNull() }.getOrNull()

        if (ytTrack != null) {
            deezerToYtCache[trackId] = ytTrack.id
            val ytStream = runCatching {
                val pageUrl = "https://www.youtube.com/watch?v=${ytTrack.id}"
                val info = StreamInfo.getInfo(NewPipe.getServiceByUrl(pageUrl), pageUrl)
                pickAudioStream(info.audioStreams, quality)?.getContent()
            }.getOrNull()
            if (ytStream != null) return ytStream
        }
        return null
    }

    /**
     * Warm the cache for upcoming tracks (called from a background coroutine).
     * Параллельно и с запасом: разбор страницы — самое долгое в загрузке трека,
     * поэтому ссылки для следующей пачки готовим заранее.
     */
    fun preload(ids: List<String>, quality: AudioQuality) {
        if (ids.isEmpty()) return
        runBlocking {
            coroutineScope {
                ids.take(8).map { id ->
                    async(Dispatchers.IO) { runCatching { resolveAudioUrl(id, quality) } }
                }.awaitAll()
            }
        }
    }

    private fun isOpusStream(stream: AudioStream): Boolean {
        val codec = stream.codec?.lowercase() ?: ""
        val fmt = stream.format?.name?.lowercase() ?: ""
        return "opus" in codec || "opus" in fmt || "webm" in fmt || "ogg" in fmt
    }

    private fun pickAudioStream(streams: List<AudioStream>, quality: AudioQuality): AudioStream? {
        val progressive = streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        val opusOnly = progressive.filter { isOpusStream(it) }
        val candidates = if (opusOnly.isNotEmpty()) opusOnly else progressive

        val byBitrate = candidates.sortedBy { it.averageBitrate }
        val known = byBitrate.filter { it.averageBitrate > 0 }.ifEmpty { byBitrate }
        return when (quality) {
            AudioQuality.Low -> known.firstOrNull { it.averageBitrate >= 48_000 } ?: known.firstOrNull()
            AudioQuality.Medium -> known.firstOrNull { it.averageBitrate in 96_000..160_000 } ?: known.lastOrNull()
            AudioQuality.High -> known.lastOrNull()
        } ?: candidates.firstOrNull() ?: progressive.firstOrNull()
    }

    private const val AUDIUS_API_BASE = "https://api.audius.co"
    private const val AUDIUS_APP_NAME = "RIZE"

    fun searchAudius(query: String, limit: Int = 20): List<Track> {
        val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8")
        val url = "$AUDIUS_API_BASE/v1/tracks/search?query=$encodedQuery&app_name=$AUDIUS_APP_NAME"
        val request = OkHttpRequest.Builder().url(url).build()
        val response = runCatching { http.sourceCall(request).execute() }.getOrNull() ?: return emptyList()
        if (!response.isSuccessful) {
            response.close()
            return emptyList()
        }
        val body = response.body?.string().orEmpty()
        response.close()
        if (body.isBlank()) return emptyList()
        val jsonEl = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val data = jsonEl.jsonObject["data"]?.jsonArray ?: return emptyList()
        return data.mapNotNull { item ->
            val obj = item.jsonObject
            val id = "audius_" + (obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null)
            val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "Unknown Track"
            val user = obj["user"]?.jsonObject
            val artist = user?.get("name")?.jsonPrimitive?.contentOrNull ?: "Unknown Artist"
            val duration = obj["duration"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toLong() ?: 0L
            val artwork = obj["artwork"]?.jsonObject
            val artworkUrl = artwork?.get("480x480")?.jsonPrimitive?.contentOrNull
                ?: artwork?.get("150x150")?.jsonPrimitive?.contentOrNull
                ?: ""
            Track(
                id = id,
                title = title,
                artist = artist,
                cover = artworkUrl,
                url = "$AUDIUS_API_BASE/v1/tracks/${id.removePrefix("audius_")}/stream?app_name=$AUDIUS_APP_NAME",
                duration = duration.toInt(),
            )
        }.take(limit)
    }

    fun resolveAudiusStreamUrl(trackId: String): String? {
        val rawId = trackId.removePrefix("audius_")
        val streamUrl = "$AUDIUS_API_BASE/v1/tracks/$rawId/stream?app_name=$AUDIUS_APP_NAME"
        val req = OkHttpRequest.Builder().url(streamUrl).head().build()
        val resp = runCatching { http.sourceCall(req).execute() }.getOrNull()
        val finalUrl = resp?.request?.url?.toString() ?: streamUrl
        resp?.close()
        return finalUrl
    }

    // ------------------------------------------------------------------ lyrics

    /** lrclib.net — the same source the server used behind /api/lyrics. */
    fun lyrics(track: String, artist: String): LyricsResponse {
        val cleanTrack = track
            .replace(Regex("""(?i)\s*[\(\[](?:feat|ft|official|prod|audio|video|music video|lyric video|lyrics|clip|hd|hq|4k)[^\)\]]*[\)\]]"""), "")
            .replace(Regex("""(?i)\s*-\s*official.*$"""), "")
            .replace(Regex("""(?i)\s*\|\s*official.*$"""), "")
            .replace(Regex("""(?i)\b(?:official\s*(?:music\s*)?video|lyric\s*video|official\s*audio)\b"""), "")
            .trim()
            .ifBlank { track.trim() }
        val cleanArtist = artist
            .replace(Regex("""(?i)\s*(?:feat|ft|\&|,).*$"""), "")
            .trim()
            .ifBlank { artist.trim() }

        // 1. Direct get with clean track & artist
        val get1 = "https://lrclib.net/api/get?track_name=${encode(cleanTrack)}&artist_name=${encode(cleanArtist)}"
        runCatching { httpGetString(get1) }.getOrNull()?.let { body ->
            runCatching { json.decodeFromString<LrcLibTrack>(body) }.getOrNull()
                ?.takeIf { it.syncedLyrics != null || it.plainLyrics != null }
                ?.let { return it.toResponse(track, artist) }
        }

        // 2. Direct get with raw track & artist if clean differed
        if (cleanTrack != track || cleanArtist != artist) {
            val get2 = "https://lrclib.net/api/get?track_name=${encode(track)}&artist_name=${encode(artist)}"
            runCatching { httpGetString(get2) }.getOrNull()?.let { body ->
                runCatching { json.decodeFromString<LrcLibTrack>(body) }.getOrNull()
                    ?.takeIf { it.syncedLyrics != null || it.plainLyrics != null }
                    ?.let { return it.toResponse(track, artist) }
            }
        }

        // 2b. If track contains " - ", try splitting "Artist - Title" (common in YouTube video titles)
        val parts = cleanTrack.split(" - ", limit = 2)
        if (parts.size == 2) {
            val splitArtist = parts[0].trim()
            val splitTitle = parts[1].trim()
            val getSplit = "https://lrclib.net/api/get?track_name=${encode(splitTitle)}&artist_name=${encode(splitArtist)}"
            runCatching { httpGetString(getSplit) }.getOrNull()?.let { body ->
                runCatching { json.decodeFromString<LrcLibTrack>(body) }.getOrNull()
                    ?.takeIf { it.syncedLyrics != null || it.plainLyrics != null }
                    ?.let { return it.toResponse(track, artist) }
            }
        }

        val search = "https://lrclib.net/api/search?q=${encode("$cleanArtist $cleanTrack")}"
        val candidates = httpGetString(search)?.let { body ->
            runCatching { json.decodeFromString<List<LrcLibTrack>>(body) }.getOrNull()
        }.orEmpty()
        val matching = candidates.filter {
            ApplePlaylist.sameLabel(it.trackName, cleanTrack) &&
                ApplePlaylist.sameLabel(it.artistName, cleanArtist)
        }
        (matching.firstOrNull { it.syncedLyrics != null } ?: matching.firstOrNull { it.plainLyrics != null })
            ?.let { return it.toResponse(track, artist) }

        return LyricsResponse(syncedLyrics = null, plainLyrics = null, track = track, artist = artist)
    }

    @kotlinx.serialization.Serializable
    private data class LrcLibTrack(
        val syncedLyrics: String? = null,
        val plainLyrics: String? = null,
        val trackName: String? = null,
        val artistName: String? = null,
    )

    private fun LrcLibTrack.toResponse(track: String, artist: String) = LyricsResponse(
        syncedLyrics = syncedLyrics,
        plainLyrics = plainLyrics,
        track = trackName ?: track,
        artist = artistName ?: artist,
    )

    // ------------------------------------------------------------------ playlist import

    /** YouTube / SoundCloud playlists via NewPipe, Spotify, Deezer, Yandex & Apple Music via direct APIs/parsers. */
    suspend fun importPlaylist(url: String): ImportedTracks = withContext(Dispatchers.IO) {
        ensureInit()
        val resolvedUrl = resolveUrlRedirects(url.trim())
        when {
            YandexMusicParser.isYandexMusicUrl(resolvedUrl) -> importYandexMusic(resolvedUrl)
            AppleMusicParser.isAppleMusicUrl(resolvedUrl) -> importAppleMusic(resolvedUrl)
            "deezer.com" in resolvedUrl -> importDeezer(resolvedUrl)
            "soundcloud.com" in resolvedUrl -> importSoundcloud(resolvedUrl)
            "spotify.com" in resolvedUrl -> importSpotify(resolvedUrl)
            else -> importYoutube(resolvedUrl)
        }
    }

    /** Apple Music page HTML with a desktop browser UA — the web page embeds the full payload without auth. */
    private fun httpGetApple(url: String): String? = runCatching {
        val request = OkHttpRequest.Builder().url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
            )
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        getEffectiveHttpClient().sourceCall(request).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }.getOrNull()

    /**
     * Apple Music playlists, albums, songs and artist top-songs. The public web page
     * embeds the whole catalog payload (title, artwork, every track with artist and
     * duration) in a `serialized-server-data` script — no keys, no auth. Fallbacks:
     * JSON-LD block, then iTunes Lookup for numeric album/song ids.
     */
    suspend fun importAppleMusic(url: String): ImportedTracks = withContext(Dispatchers.IO) {
        val html = httpGetApple(url.trim())
            ?: throw IOException("Не удалось загрузить страницу Apple Music")

        val storefront = AppleMusicParser.parseStorefront(url)
        // "‎The Weeknd - Apple Music" → "The Weeknd" (artist-page hint for top songs).
        val artistHint = Regex("""<title>([^<]*)</title>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1).orEmpty()
            .replace("‎", "").replace("‬", "").replace("‪", "")
            .replace(Regex("""\s*[-–—]\s*Apple\s*Music\s*$""", RegexOption.IGNORE_CASE), "")
            .trim()

        val serverData = AppleMusicParser.extractServerDataJson(html)?.let { raw ->
            runCatching { AppleMusicParser.parseServerData(raw, artistHint) }.getOrNull()
        }
        val linkedData = Regex(
            """<script[^>]*type=["']application/ld\+json["'][^>]*>(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL,
        ).findAll(html).mapNotNull {
            runCatching { AppleMusicParser.parseJsonLd(it.groupValues[1]) }.getOrNull()
        }.maxByOrNull { it.tracks.size }
        val parsed = ApplePlaylist.combine(serverData, linkedData)
            ?: AppleMusicParser.parseLookupId(url)?.let { id ->
                httpGetString("https://itunes.apple.com/lookup?id=$id&entity=song&limit=200&country=$storefront")
                    ?.let { parseItunesLookup(it) }
            }
            ?: throw IOException("Не удалось извлечь треки Apple Music. Проверьте, что плейлист доступен по ссылке.")
        val tracks = ApplePlaylist.materialize(AppleCatalog.complete(url.trim(), parsed))
        return@withContext ImportedTracks(name = parsed.name.ifBlank { "Apple Music" }, tracks = tracks)
    }

    private fun parseItunesLookup(body: String): AppleParseResult? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val results = root["results"]?.jsonArray ?: return@runCatching null
        val collection = results.mapNotNull { it as? JsonObject }
            .firstOrNull { it["wrapperType"]?.jsonPrimitive?.contentOrNull == "collection" }
        val tracks = results.mapNotNull { obj ->
            obj as? JsonObject
        }.filter {
            it["wrapperType"]?.jsonPrimitive?.contentOrNull == "track"
        }.map { item ->
            AppleTrackCandidate(
                title = item["trackName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                artist = item["artistName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                durationMs = ((item["trackTimeMillis"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L)).toInt(),
                coverTemplate = AppleMusicParser.expandArtworkUrl(item["artworkUrl100"]?.jsonPrimitive?.contentOrNull),
            )
        }.filter { it.title.isNotBlank() }
        if (tracks.isEmpty()) return@runCatching null
        AppleParseResult(
            name = collection?.get("collectionName")?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Apple Music альбом" },
            coverTemplate = AppleMusicParser.expandArtworkUrl(collection?.get("artworkUrl100")?.jsonPrimitive?.contentOrNull),
            tracks = tracks,
        )
    }.getOrNull()

    // ------------------------------------------------------------------ text/list import

    /** Single search pass for the pasted-list import ("Исполнитель — Название"). */
    fun resolveQuery(query: String): Track? =
        runCatching { rawSearch(query, music = true, 1).firstOrNull() }.getOrNull()
            ?: runCatching { rawSearch(query, music = false, 1).firstOrNull() }.getOrNull()

    /**
     * Resolves metadata-only batches ([TrackListParser]) into playable tracks, batched
     * like the URL importers. Unmatched entries are kept with a placeholder id so the
     * user can still see (and later fix) them — same "never drop" behavior as Spotify.
     */
    suspend fun importTrackList(
        batches: List<TrackListParser.Batch<TrackListParser.Candidate>>,
    ): List<TrackListParser.Batch<Track>> =
        withContext(Dispatchers.IO) {
            ensureInit()
            batches.map { batch ->
                val resolved = mutableListOf<Track>()
                batch.tracks.take(MAX_IMPORT_ITEMS).chunked(5).forEach { chunk ->
                    coroutineScope {
                        chunk.map { cand ->
                            async(Dispatchers.IO) {
                                val q = if (cand.artist.isNotBlank()) "${cand.artist} ${cand.title}" else cand.title
                                val found = resolveQuery(q)
                                found ?: Track(
                                    id = "txt_${System.currentTimeMillis()}_${Math.abs((cand.title + cand.artist).hashCode())}",
                                    title = cand.title,
                                    artist = cand.artist.ifBlank { "Unknown" },
                                    cover = cand.cover,
                                    duration = cand.durationSec,
                                )
                            }
                        }.awaitAll().forEach { track ->
                            if (track != null) {
                                synchronized(resolved) { resolved += track }
                            }
                        }
                    }
                }
                TrackListParser.Batch(batch.name, resolved.distinctBy { "${it.artist}|${it.title}".lowercase() })
            }
        }

    private fun httpGetYandex(url: String, isApi: Boolean = true): String? = runCatching {
        val builder = OkHttpRequest.Builder().url(url)
        if (isApi) {
            builder
                .header("Accept", "application/json")
                .header("X-Yandex-Music-Client", "YandexMusicAndroid/24023621")
                .header("User-Agent", "Yandex-Music-API")
        } else {
            builder
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
                )
                .header("Referer", "https://music.yandex.ru/")
                .header("X-Retpath-Y", "https://music.yandex.ru/")
                .header("Accept-Language", "ru-RU,ru;q=0.9")
        }
        getEffectiveHttpClient().sourceCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }.getOrNull()

    suspend fun importYandexMusic(url: String): ImportedTracks = withContext(Dispatchers.IO) {
        ensureInit()
        val cleanUrl = url.substringBefore('?').substringBefore('#')
        val target = YandexMusicParser.parseUrl(url)

        var playlistName = "Яндекс Музыка"
        val candidates = mutableListOf<YandexTrackCandidate>()

        fun applyResult(res: YandexParseResult?) {
            if (res == null) return
            if (res.name.isNotBlank()) playlistName = res.name
            if (candidates.isEmpty() && res.tracks.isNotEmpty()) {
                candidates.addAll(res.tracks)
            }
        }

        when (target) {
            is YandexTarget.UuidPlaylist -> {
                val apiUrl = "https://api.music.yandex.net/playlist/${encode(target.uuid)}"
                httpGetYandex(apiUrl, isApi = true)
                    ?.let { YandexMusicParser.parsePlaylistJson(it, playlistName) }
                    ?.let(::applyResult)
            }
            is YandexTarget.UserPlaylist -> {
                val apiUrl = "https://api.music.yandex.net/users/${encode(target.owner)}/playlists/${encode(target.kind)}"
                val legacyUrl = "https://music.yandex.ru/handlers/playlist.jsx?owner=${encode(target.owner)}&kinds=${encode(target.kind)}"
                val res = httpGetYandex(apiUrl, isApi = true)?.let { YandexMusicParser.parsePlaylistJson(it, playlistName) }
                    ?: httpGetYandex(legacyUrl, isApi = false)?.let { YandexMusicParser.parsePlaylistJson(it, playlistName) }
                applyResult(res)
            }
            is YandexTarget.UserProfile -> {
                val fallbackOwnerName = "Плейлист ${target.owner}"
                val apiLikedUrl = "https://api.music.yandex.net/users/${encode(target.owner)}/playlists/3"
                val legacyLikedUrl = "https://music.yandex.ru/handlers/playlist.jsx?owner=${encode(target.owner)}&kinds=3"
                val likedRes = httpGetYandex(apiLikedUrl, isApi = true)?.let { YandexMusicParser.parsePlaylistJson(it, fallbackOwnerName) }
                    ?: httpGetYandex(legacyLikedUrl, isApi = false)?.let { YandexMusicParser.parsePlaylistJson(it, fallbackOwnerName) }
                applyResult(likedRes)

                if (candidates.isEmpty()) {
                    val libUrl = "https://music.yandex.ru/handlers/library.jsx?owner=${encode(target.owner)}&filter=playlists"
                    val libJson = httpGetYandex(libUrl, isApi = false)
                    val firstKind = if (!libJson.isNullOrBlank()) {
                        runCatching { json.parseToJsonElement(libJson).jsonObject }
                            .getOrNull()?.get("playlists")?.jsonArray
                            ?.firstOrNull()?.jsonObject?.get("kind")?.jsonPrimitive?.contentOrNull
                    } else null
                    if (!firstKind.isNullOrBlank()) {
                        val subApi = "https://api.music.yandex.net/users/${encode(target.owner)}/playlists/${encode(firstKind)}"
                        val subLegacy = "https://music.yandex.ru/handlers/playlist.jsx?owner=${encode(target.owner)}&kinds=${encode(firstKind)}"
                        val subRes = httpGetYandex(subApi, isApi = true)?.let { YandexMusicParser.parsePlaylistJson(it, fallbackOwnerName) }
                            ?: httpGetYandex(subLegacy, isApi = false)?.let { YandexMusicParser.parsePlaylistJson(it, fallbackOwnerName) }
                        applyResult(subRes)
                    }
                }
            }
            is YandexTarget.Album -> {
                val apiUrl = "https://api.music.yandex.net/albums/${encode(target.albumId)}/with-tracks"
                val legacyUrl = "https://music.yandex.ru/handlers/album.jsx?album=${encode(target.albumId)}"
                val res = httpGetYandex(apiUrl, isApi = true)?.let { YandexMusicParser.parseAlbumJson(it, playlistName) }
                    ?: httpGetYandex(legacyUrl, isApi = false)?.let { YandexMusicParser.parseAlbumJson(it, playlistName) }
                applyResult(res)
            }
            is YandexTarget.SingleTrack -> {
                val apiUrl = "https://api.music.yandex.net/tracks/${encode(target.trackId)}"
                val legacyUrl = "https://music.yandex.ru/handlers/track.jsx?track=${encode(target.trackId)}"
                val res = httpGetYandex(apiUrl, isApi = true)?.let { YandexMusicParser.parseTrackJson(it) }
                    ?: httpGetYandex(legacyUrl, isApi = false)?.let { YandexMusicParser.parseTrackJson(it) }
                applyResult(res)
            }
            is YandexTarget.Artist -> {
                val apiUrl = "https://api.music.yandex.net/artists/${encode(target.artistId)}/tracks?page=0&page-size=50"
                val legacyUrl = "https://music.yandex.ru/handlers/artist.jsx?artist=${encode(target.artistId)}&what=tracks"
                val res = httpGetYandex(apiUrl, isApi = true)?.let { YandexMusicParser.parseArtistTracksJson(it, "Исполнитель") }
                    ?: httpGetYandex(legacyUrl, isApi = false)?.let { YandexMusicParser.parseArtistTracksJson(it, "Исполнитель") }
                applyResult(res)
            }
            null -> Unit
        }

        // HTML + JSON-LD Fallback if API calls returned no candidates
        if (candidates.isEmpty()) {
            val html = httpGetYandex(cleanUrl, isApi = false)
            if (!html.isNullOrBlank()) {
                val ogTitle = Regex("""<meta\s+property=["']og:title["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.get(1)
                if (!ogTitle.isNullOrBlank()) {
                    playlistName = ogTitle.substringBefore(" — слушать").substringBefore(" — Яндекс Музыка").trim()
                }
                val jsonLd = Regex("""<script\s+type=["']application/ld\+json["'][^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
                    .find(html)?.groupValues?.get(1)
                if (!jsonLd.isNullOrBlank()) {
                    val ldRoot = runCatching { json.parseToJsonElement(jsonLd).jsonObject }.getOrNull()
                    val tracks = ldRoot?.get("tracks")?.jsonArray ?: ldRoot?.get("track")?.jsonObject?.get("itemListElement")?.jsonArray
                    if (tracks != null) {
                        for (elem in tracks) {
                            val obj = (elem as? JsonObject)?.get("item")?.jsonObject ?: (elem as? JsonObject) ?: continue
                            val tTitle = obj["name"]?.jsonPrimitive?.contentOrNull ?: continue
                            val byArtist = obj["byArtist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: ""
                            candidates.add(YandexTrackCandidate(title = tTitle, artist = byArtist))
                        }
                    }
                }
            }
        }

        if (candidates.isEmpty()) {
            throw IOException("Не удалось загрузить плейлист Яндекс Музыки. Убедитесь, что он открыт по ссылке (Поделиться → Скопировать ссылку).")
        }

        // Resolve candidates to full playable audio tracks in parallel batches
        val resolved = mutableListOf<Track>()
        candidates.take(MAX_IMPORT_ITEMS).chunked(5).forEach { batch ->
            coroutineScope {
                batch.map { cand ->
                    async(Dispatchers.IO) {
                        val q = if (cand.artist.isNotBlank()) "${cand.artist} ${cand.title}" else cand.title
                        val found = runCatching { rawSearch(q, music = true, 1).firstOrNull() }.getOrNull()
                            ?: runCatching { rawSearch(q, music = false, 1).firstOrNull() }.getOrNull()
                        if (found != null && found.cover.isBlank() && cand.cover.isNotBlank()) {
                            found.copy(cover = cand.cover)
                        } else {
                            found
                        }
                    }
                }.awaitAll().forEach { track ->
                    if (track != null) {
                        synchronized(resolved) { resolved += track }
                    }
                }
            }
        }

        if (resolved.isEmpty()) throw IOException("По трекам Яндекс Музыки ничего не найдено")
        ImportedTracks(name = playlistName, tracks = resolved.distinctBy { it.id })
    }

    suspend fun importDeezer(url: String): ImportedTracks = withContext(Dispatchers.IO) {
        ensureInit()
        val cleanUrl = url.substringBefore('?').substringBefore('#')
        val playlistId = Regex("""playlist/(\d+)""", RegexOption.IGNORE_CASE).find(cleanUrl)?.groupValues?.get(1)
        val albumId = Regex("""album/(\d+)""", RegexOption.IGNORE_CASE).find(cleanUrl)?.groupValues?.get(1)
        val trackId = Regex("""track/(\d+)""", RegexOption.IGNORE_CASE).find(cleanUrl)?.groupValues?.get(1)
        val artistId = Regex("""artist/(\d+)""", RegexOption.IGNORE_CASE).find(cleanUrl)?.groupValues?.get(1)

        var playlistName = "Deezer импорт"
        val candidates = mutableListOf<Triple<String, String, String>>() // (title, artist, cover)

        fun extractDeezerTrackList(arr: JsonArray?, fallbackCover: String = "") {
            arr?.forEach { elem ->
                val obj = elem as? JsonObject ?: return@forEach
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return@forEach
                val artist = (obj["artist"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val albumObj = obj["album"] as? JsonObject
                val cover = albumObj?.get("cover_big")?.jsonPrimitive?.contentOrNull
                    ?: albumObj?.get("cover_medium")?.jsonPrimitive?.contentOrNull
                    ?: fallbackCover
                candidates.add(Triple(title, artist, cover))
            }
        }

        when {
            playlistId != null -> {
                val jsonStr = httpGetString("https://api.deezer.com/playlist/$playlistId")
                val root = jsonStr?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
                root?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { playlistName = it }
                val tracksData = (root?.get("tracks") as? JsonObject)?.get("data") as? JsonArray
                extractDeezerTrackList(tracksData)
            }
            albumId != null -> {
                val jsonStr = httpGetString("https://api.deezer.com/album/$albumId")
                val root = jsonStr?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
                root?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { playlistName = it }
                val albumCover = root?.get("cover_big")?.jsonPrimitive?.contentOrNull
                    ?: root?.get("cover_medium")?.jsonPrimitive?.contentOrNull
                    ?: ""
                val tracksData = (root?.get("tracks") as? JsonObject)?.get("data") as? JsonArray
                extractDeezerTrackList(tracksData, albumCover)
            }
            trackId != null -> {
                val jsonStr = httpGetString("https://api.deezer.com/track/$trackId")
                val root = jsonStr?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
                val title = root?.get("title")?.jsonPrimitive?.contentOrNull?.trim()
                if (!title.isNullOrBlank()) {
                    playlistName = title
                    val artist = (root["artist"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val albumObj = root["album"] as? JsonObject
                    val cover = albumObj?.get("cover_big")?.jsonPrimitive?.contentOrNull
                        ?: albumObj?.get("cover_medium")?.jsonPrimitive?.contentOrNull
                        ?: ""
                    candidates.add(Triple(title, artist, cover))
                }
            }
            artistId != null -> {
                val artistJson = httpGetString("https://api.deezer.com/artist/$artistId")
                val artistName = artistJson?.let {
                    runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull()
                        ?.get("name")?.jsonPrimitive?.contentOrNull
                }
                if (!artistName.isNullOrBlank()) playlistName = artistName
                val topJson = httpGetString("https://api.deezer.com/artist/$artistId/top?limit=50")
                val topRoot = topJson?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
                extractDeezerTrackList(topRoot?.get("data") as? JsonArray)
            }
        }

        if (candidates.isEmpty()) throw IOException("Не удалось извлечь треки из ссылки Deezer")

        val resolved = mutableListOf<Track>()
        candidates.take(MAX_IMPORT_ITEMS).chunked(5).forEach { batch ->
            coroutineScope {
                batch.map { (title, artist, cover) ->
                    async(Dispatchers.IO) {
                        val q = if (artist.isNotBlank()) "$artist $title" else title
                        val found = runCatching { rawSearch(q, music = true, 1).firstOrNull() }.getOrNull()
                            ?: runCatching { rawSearch(q, music = false, 1).firstOrNull() }.getOrNull()
                        if (found != null && found.cover.isBlank() && cover.isNotBlank()) {
                            found.copy(cover = cover)
                        } else {
                            found
                        }
                    }
                }.awaitAll().forEach { track ->
                    if (track != null) {
                        synchronized(resolved) { resolved += track }
                    }
                }
            }
        }

        if (resolved.isEmpty()) throw IOException("По трекам Deezer ничего не найдено")
        ImportedTracks(name = playlistName, tracks = resolved.distinctBy { it.id })
    }

    private fun importYoutube(url: String): ImportedTracks {
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, url)
        val items = allPlaylistPages(ServiceList.YouTube, url, info.relatedItems, info.nextPage)
        val tracks = items.mapNotNull { it.toTrack() }
        if (tracks.isEmpty()) throw IOException("Плейлист пуст или недоступен")
        return ImportedTracks(name = info.name, tracks = tracks)
    }

    private fun importSoundcloud(url: String): ImportedTracks {
        val cleanUrl = url.substringBefore('?')
        // Direct SoundCloud API v2 with stub hydration handles 100+ track playlists completely
        val directResult = runCatching { importSoundcloudDirect(cleanUrl) }.getOrNull()
        if (directResult != null && directResult.tracks.isNotEmpty()) {
            return directResult
        }

        val npResult = runCatching {
            val info = PlaylistInfo.getInfo(ServiceList.SoundCloud, cleanUrl)
            val items = allPlaylistPages(ServiceList.SoundCloud, cleanUrl, info.relatedItems, info.nextPage)
            val tracks = items.mapNotNull { it.toTrack() }
            if (tracks.isNotEmpty()) {
                ImportedTracks(name = info.name, tracks = tracks)
            } else null
        }.getOrNull()

        if (npResult != null) return npResult

        return importSoundcloudDirect(cleanUrl)
    }

    /** The first page holds ~100 items — walk every next page so long playlists import fully. */
    private fun allPlaylistPages(
        service: org.schabi.newpipe.extractor.StreamingService,
        url: String,
        first: List<StreamInfoItem>,
        firstNextPage: org.schabi.newpipe.extractor.Page?,
    ): List<StreamInfoItem> {
        val items = first.toMutableList()
        var page = firstNextPage
        var guarded = 0
        while (page != null && items.size < MAX_IMPORT_ITEMS && guarded++ < 60) {
            val more = runCatching { PlaylistInfo.getMoreItems(service, url, page) }.getOrNull() ?: break
            items += more.items.filterIsInstance<StreamInfoItem>()
            page = more.nextPage
        }
        return items
            .distinctBy { it.url }
            .filter { it.duration in MIN_IMPORT_SECONDS..MAX_TRACK_SECONDS }
    }

    /**
     * Spotify has no public API for playlist tracks, so (like the PC server) we read the
     * playlist's embed page and resolve each title on YouTube Music.
     */
    suspend fun importSpotify(url: String): ImportedTracks = withContext(Dispatchers.IO) {
        val playlistId = Regex("playlist/([a-zA-Z0-9]+)").find(url)?.groupValues?.get(1)
            ?: throw IOException("Некорректная ссылка Spotify")
        val html = httpGetString("https://open.spotify.com/embed/playlist/$playlistId")
            ?: throw IOException("Не удалось загрузить страницу плейлиста Spotify")
        val data = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""")
            .find(html)?.groupValues?.get(1)
            ?: throw IOException("Не удалось извлечь треки из Spotify")
        val entries = parseSpotifyTrackList(data)
        if (entries.isEmpty()) throw IOException("Не удалось извлечь треки из Spotify")

        // Resolve in small sequential batches so we don't hammer YouTube with 100 parallel calls.
        val resolved = mutableListOf<Track>()
        entries.take(MAX_IMPORT_ITEMS).chunked(5).forEach { batch ->
            coroutineScope {
                val results = batch.map { (title, artist) ->
                    async(Dispatchers.IO) {
                        // YT Music first; fall back to a regular YouTube search (videos play fine too).
                        val found = runCatching { rawSearch("$artist $title", music = true, 1).firstOrNull() }
                            .getOrNull()
                            ?: runCatching { rawSearch("$artist $title", music = false, 1).firstOrNull() }
                                .getOrNull()
                        // Never drop a track: if search timed out or returned empty, retain the track
                        found ?: Track(
                            id = "sp_${System.currentTimeMillis()}_${Math.abs((title + artist).hashCode())}",
                            title = title,
                            artist = artist.ifBlank { "Unknown" },
                            cover = "",
                            duration = 0,
                        )
                    }
                }.awaitAll()
                synchronized(resolved) {
                    resolved += results
                }
            }
        }
        if (resolved.isEmpty()) throw IOException("По трекам Spotify ничего не найдено")
        ImportedTracks(
            name = parseSpotifyName(data) ?: "Spotify плейлист",
            tracks = resolved.distinctBy { it.id },
        )
    }

    /** (title, artist) pairs from the embed page's __NEXT_DATA__ JSON. */
    private fun parseSpotifyTrackList(nextData: String): List<Pair<String, String>> {
        val root = runCatching { json.parseToJsonElement(nextData).jsonObject }.getOrNull() ?: return emptyList()
        val candidates = listOf(
            listOf("props", "pageProps", "state", "data", "entity", "trackList"),
            listOf("props", "pageProps", "state", "data", "playlist", "trackList"),
            listOf("props", "pageProps", "tracks", "items"),
            listOf("props", "pageProps", "data", "playlist", "trackList"),
        )
        val entries = mutableListOf<Pair<String, String>>()
        for (path in candidates) {
            var node: kotlinx.serialization.json.JsonElement? = root
            for (key in path) {
                node = (node as? JsonObject)?.get(key) ?: break
            }
            val list = (node as? kotlinx.serialization.json.JsonElement)?.let { el ->
                runCatching { el.jsonArray }.getOrNull()
            } ?: continue
            for (item in list) {
                val obj = runCatching { item.jsonObject }.getOrNull() ?: continue
                val trk = obj["track"]?.let { runCatching { it.jsonObject }.getOrNull() } ?: obj
                val title = trk["title"]?.jsonPrimitive?.contentOrNull
                    ?: trk["name"]?.jsonPrimitive?.contentOrNull ?: continue
                val artist = trk["subtitle"]?.jsonPrimitive?.contentOrNull
                    ?: trk["artists"]?.let { arr ->
                        runCatching {
                            arr.jsonArray.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.joinToString(", ")
                        }.getOrNull()
                    }.orEmpty()
                if (title.isNotBlank() && entries.none { it.first == title && it.second == artist }) {
                    entries.add(title to artist)
                }
            }
            if (entries.isNotEmpty()) return entries
        }

        // Recursive tree walk fallback
        fun walk(node: kotlinx.serialization.json.JsonElement) {
            when (node) {
                is JsonObject -> {
                    val title = node["title"]?.jsonPrimitive?.contentOrNull ?: node["name"]?.jsonPrimitive?.contentOrNull
                    val subtitle = node["subtitle"]?.jsonPrimitive?.contentOrNull ?: node["artist"]?.jsonPrimitive?.contentOrNull
                    val uri = node["uri"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (!title.isNullOrBlank() && (!subtitle.isNullOrBlank() || uri.startsWith("spotify:track:"))) {
                        val pair = title.trim() to (subtitle?.trim().orEmpty())
                        if (entries.none { it.first == pair.first && it.second == pair.second }) {
                            entries.add(pair)
                        }
                    }
                    node.values.forEach { walk(it) }
                }
                is kotlinx.serialization.json.JsonArray -> {
                    node.forEach { walk(it) }
                }
                else -> {}
            }
        }
        walk(root)
        return entries
    }

    private fun parseSpotifyName(nextData: String): String? = runCatching {
        json.parseToJsonElement(nextData).jsonObject
            .get("props")!!.jsonObject["pageProps"]!!.jsonObject
            .get("state")!!.jsonObject["data"]!!.jsonObject
            .get("entity")!!.jsonObject["name"]!!.jsonPrimitive.content
    }.getOrNull()

    // ------------------------------------------------------------------ helpers

    private fun StreamInfoItem.toTrack(): Track? {
        val id = extractId(url) ?: return null
        return Track(
            id = id,
            title = name ?: "",
            artist = uploaderName?.trim().orEmpty().ifBlank { "Unknown" },
            cover = bestImage(thumbnails),
            url = url,
            duration = duration.toInt(),
        )
    }

    /** YouTube page URL → 11-char id; SoundCloud URL is its own id. */
    private fun extractId(pageUrl: String): String? = when {
        pageUrl.contains("youtube.com") || pageUrl.contains("youtu.be") ->
            Regex("[?&]v=([a-zA-Z0-9_-]{11})").find(pageUrl)?.groupValues?.get(1)
                ?: Regex("youtu\\.be/([a-zA-Z0-9_-]{11})").find(pageUrl)?.groupValues?.get(1)
        else -> pageUrl
    }

    private fun bestImage(images: List<Image>): String =
        images.maxByOrNull { (it.width.toLong()) * (it.height.toLong()) }?.url ?: ""

    private fun encode(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private fun getEffectiveHttpClient(): OkHttpClient {
        val prefs = runCatching { app.votify.mobile.VotifyApp.instance.getCurrentCustomPrefs() }.getOrNull()
        if (prefs != null && prefs.zapretEnabled) {
            val port = prefs.zapretPort.toIntOrNull() ?: 1080
            val host = prefs.zapretHost.ifBlank { "127.0.0.1" }
            return http.newBuilder()
                .proxy(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress(host, port)))
                .build()
        }
        if (prefs != null && prefs.proxyEnabled && prefs.proxyHost.isNotBlank()) {
            val port = prefs.proxyPort.toIntOrNull() ?: 8080
            return http.newBuilder()
                .proxy(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress(prefs.proxyHost, port)))
                .build()
        }
        return http
    }

    private fun httpGetString(url: String): String? {
        val request = OkHttpRequest.Builder()
            .url(url)
            .header("User-Agent", "RIZE Android (https://github.com/exieeez/RIZE)")
            .build()
        getEffectiveHttpClient().sourceCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            return resp.body?.string()
        }
    }

    /** Fallback cover search via iTunes API (clean 600x600 cover for releases without artwork on SoundCloud). */
    fun fetchCoverFallback(artist: String, title: String): String {
        val q = if (artist.isNotBlank() && artist != "Unknown") "$artist $title" else title
        if (q.isBlank()) return ""
        return runCatching {
            val encoded = encode(q)
            val jsonStr = httpGetString("https://itunes.apple.com/search?term=$encoded&entity=song&limit=1") ?: return@runCatching ""
            val root = json.parseToJsonElement(jsonStr).jsonObject
            val results = root["results"]?.jsonArray
            val first = results?.firstOrNull()?.jsonObject
            first?.get("artworkUrl100")?.jsonPrimitive?.contentOrNull?.replace("100x100bb", "600x600bb") ?: ""
        }.getOrDefault("")
    }

    private fun resolveUrlRedirects(rawUrl: String): String {
        var currentUrl = rawUrl.trim()
        if (!currentUrl.startsWith("http://") && !currentUrl.startsWith("https://")) {
            currentUrl = "https://$currentUrl"
        }
        return runCatching {
            val request = OkHttpRequest.Builder()
                .url(currentUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .build()
            http.sourceCall(request).execute().use { resp ->
                resp.request.url.toString()
            }
        }.getOrDefault(currentUrl)
    }

    @Volatile
    private var scClientId: String? = null
    @Volatile
    private var scClientIdExpiry: Long = 0

    private val FALLBACK_SOUNDCLOUD_CLIENT_IDS = listOf(
        "vt2oQexBfFF8I9fidrzKADHEtcll3t3Q",
        "2t9loNfhNvhAzikio344W5URvQXQXgit",
        "a3e059563d7fd3372b49b37f00a00bcf",
        "iZIs9mchVcX5lhVR1EzGCcyBDpqDe2cg",
        "fDoItMDbsbZz8dY16ZzARCZmzgHBPotA",
    )

    private fun getSoundcloudClientId(): String? {
        if (!scClientId.isNullOrBlank() && System.currentTimeMillis() < scClientIdExpiry) {
            return scClientId
        }
        val scraped = runCatching {
            val html = httpGetString("https://soundcloud.com") ?: return@runCatching null
            val scriptUrls = Regex("""(?:src|href)="((?:https?:)?//[^" ]+\.js[^" ]*)"""", RegexOption.IGNORE_CASE)
                .findAll(html)
                .map { m ->
                    val u = m.groupValues[1]
                    if (u.startsWith("//")) "https:$u" else u
                }
                .toList()
            val scripts = listOf(html) + scriptUrls.takeLast(10).mapNotNull { runCatching { httpGetString(it) }.getOrNull() }
            for (script in scripts) {
                val match = Regex("""client_id["']?\s*[:=]\s*["']([a-zA-Z0-9_-]{16,})["']""").find(script)
                    ?: Regex("""client_id(?:=|%3D|["':])([a-zA-Z0-9_-]{16,})""", RegexOption.IGNORE_CASE).find(script)
                if (match != null) {
                    val id = match.groupValues[1]
                    scClientId = id
                    scClientIdExpiry = System.currentTimeMillis() + 3600_000L
                    return@runCatching id
                }
            }
            null
        }.getOrNull()

        if (!scraped.isNullOrBlank()) return scraped

        // Fallback to verified client_ids if web scraping failed
        val workingFallback = FALLBACK_SOUNDCLOUD_CLIENT_IDS.firstOrNull { id ->
            val test = runCatching {
                httpGetString("https://api-v2.soundcloud.com/search/tracks?q=test&limit=1&client_id=$id")
            }.getOrNull()
            !test.isNullOrBlank() && "\"collection\"" in test
        } ?: FALLBACK_SOUNDCLOUD_CLIENT_IDS.first()

        scClientId = workingFallback
        scClientIdExpiry = System.currentTimeMillis() + 1800_000L
        return workingFallback
    }

    private fun importSoundcloudDirect(cleanUrl: String): ImportedTracks {
        val clientId = getSoundcloudClientId() ?: throw IOException("SoundCloud недоступен (не удалось получить client_id)")
        val resolveUrl = "https://api-v2.soundcloud.com/resolve?url=" + encode(cleanUrl) + "&client_id=" + clientId
        val jsonStr = httpGetString(resolveUrl) ?: throw IOException("Плейлист SoundCloud не найден или недоступен")
        val root = runCatching { json.parseToJsonElement(jsonStr).jsonObject }.getOrNull()
            ?: throw IOException("Ошибка разбора данных SoundCloud")

        val kind = root["kind"]?.jsonPrimitive?.contentOrNull
        val title = root["title"]?.jsonPrimitive?.contentOrNull ?: "SoundCloud Playlist"
        val tracksList = mutableListOf<Track>()

        if (kind == "playlist") {
            val tracksArray = root["tracks"]?.jsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())
            val rawEntries = mutableListOf<Pair<Long, kotlinx.serialization.json.JsonObject?>>()
            for (elem in tracksArray) {
                val obj = elem.jsonObject
                val idLong = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                val hasTitle = obj["title"]?.jsonPrimitive?.contentOrNull != null
                rawEntries.add(idLong to (if (hasTitle) obj else null))
            }

            // Hydrate stub tracks (SoundCloud returns full objects for first ~5 tracks and only {id} for the rest)
            val stubIds = rawEntries.filter { it.second == null }.map { it.first }
            val hydratedMap = mutableMapOf<Long, kotlinx.serialization.json.JsonObject>()
            for (chunk in stubIds.chunked(50)) {
                if (tracksList.size + hydratedMap.size >= MAX_IMPORT_ITEMS) break
                val idsParam = chunk.joinToString("%2C")
                val hUrl = "https://api-v2.soundcloud.com/tracks?ids=$idsParam&client_id=$clientId"
                val hJson = httpGetString(hUrl) ?: continue
                val hArr = runCatching { json.parseToJsonElement(hJson).jsonArray }.getOrNull() ?: continue
                for (item in hArr) {
                    val hObj = item.jsonObject
                    val hId = hObj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                    hydratedMap[hId] = hObj
                }
            }

            for ((idLong, initialObj) in rawEntries.take(MAX_IMPORT_ITEMS)) {
                val obj = initialObj ?: hydratedMap[idLong] ?: continue
                val permalink = obj["permalink_url"]?.jsonPrimitive?.contentOrNull
                val tTitle = obj["title"]?.jsonPrimitive?.contentOrNull ?: continue
                val artist = obj["user"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull ?: "Unknown"
                val rawArt = obj["artwork_url"]?.jsonPrimitive?.contentOrNull
                    ?: obj["user"]?.jsonObject?.get("avatar_url")?.jsonPrimitive?.contentOrNull
                var artwork = rawArt?.replace("-large", "-t500x500")?.replace("-badge", "-t500x500") ?: ""
                if (artwork.isBlank() || artwork.contains("default_avatar")) {
                    artwork = fetchCoverFallback(artist, tTitle)
                }
                val duration = ((obj["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L) / 1000L).toInt()
                val id = permalink ?: "sc_$idLong"
                tracksList.add(
                    Track(
                        id = id,
                        title = tTitle,
                        artist = artist,
                        cover = artwork,
                        url = permalink ?: cleanUrl,
                        duration = duration,
                    )
                )
            }
        } else if (kind == "track") {
            val permalink = root["permalink_url"]?.jsonPrimitive?.contentOrNull
            val tTitle = root["title"]?.jsonPrimitive?.contentOrNull ?: "Unknown Track"
            val artist = root["user"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull ?: "Unknown"
            val rawArt = root["artwork_url"]?.jsonPrimitive?.contentOrNull
                ?: root["user"]?.jsonObject?.get("avatar_url")?.jsonPrimitive?.contentOrNull
            var artwork = rawArt?.replace("-large", "-t500x500")?.replace("-badge", "-t500x500") ?: ""
            if (artwork.isBlank() || artwork.contains("default_avatar")) {
                artwork = fetchCoverFallback(artist, tTitle)
            }
            val duration = ((root["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L) / 1000L).toInt()
            val id = permalink ?: root["id"]?.jsonPrimitive?.contentOrNull?.let { "sc_$it" } ?: cleanUrl
            tracksList.add(
                Track(
                    id = id,
                    title = tTitle,
                    artist = artist,
                    cover = artwork,
                    url = permalink ?: cleanUrl,
                    duration = duration,
                )
            )
        }

        if (tracksList.isEmpty()) throw IOException("Плейлист SoundCloud пуст или недоступен")
        return ImportedTracks(name = title, tracks = tracksList)
    }

    private fun resolveSoundcloudStreamDirect(numericId: String, progressiveOnly: Boolean = false): String? {
        val clientId = getSoundcloudClientId() ?: return null
        val trackUrl = "https://api-v2.soundcloud.com/tracks/$numericId?client_id=$clientId"
        val data = httpGetString(trackUrl) ?: return null
        return parseSoundcloudStreamFromTrackJson(data, clientId, progressiveOnly = progressiveOnly)
    }

    private fun resolveSoundcloudStreamByPageUrl(pageUrl: String, progressiveOnly: Boolean = false): String? {
        val clientId = getSoundcloudClientId() ?: return null
        val resolveUrl = "https://api-v2.soundcloud.com/resolve?url=" + encode(pageUrl) + "&client_id=" + clientId
        val data = httpGetString(resolveUrl) ?: return null
        return parseSoundcloudStreamFromTrackJson(data, clientId, progressiveOnly = progressiveOnly)
    }

    private fun parseSoundcloudStreamFromTrackJson(
        jsonStr: String,
        clientId: String,
        progressiveOnly: Boolean = false,
    ): String? {
        val root = runCatching { json.parseToJsonElement(jsonStr).jsonObject }.getOrNull() ?: return null
        val transcodings = root["media"]?.jsonObject?.get("transcodings")?.jsonArray ?: return null

        // Order transcodings by priority: progressive MP3 > HLS AAC/MP4 > general HLS > others
        val sortedTranscodings = transcodings.mapNotNull { runCatching { it.jsonObject }.getOrNull() }.sortedBy { obj ->
            val format = obj["format"]?.jsonObject
            val protocol = format?.get("protocol")?.jsonPrimitive?.contentOrNull ?: ""
            val mime = format?.get("mime_type")?.jsonPrimitive?.contentOrNull ?: ""
            when {
                protocol == "progressive" || "audio/mpeg" in mime -> 0
                protocol == "hls" && ("mp4" in mime || "aac" in mime) -> 1
                protocol == "hls" -> 2
                else -> 3
            }
        }

        for (obj in sortedTranscodings) {
            if (progressiveOnly && (obj["format"]?.jsonObject?.get("protocol")?.jsonPrimitive?.contentOrNull != "progressive" ||
                obj["snipped"]?.jsonPrimitive?.contentOrNull == "true"
            )) continue
            val targetUrl = obj["url"]?.jsonPrimitive?.contentOrNull ?: continue
            val separator = if ("?" in targetUrl) "&" else "?"
            val streamData = httpGetString("$targetUrl${separator}client_id=$clientId") ?: continue
            val streamObj = runCatching { json.parseToJsonElement(streamData).jsonObject }.getOrNull() ?: continue
            val streamUrl = streamObj["url"]?.jsonPrimitive?.contentOrNull
            if (!streamUrl.isNullOrBlank()) {
                return streamUrl
            }
        }
        return null
    }

    // ------------------------------------------------------------------ NewPipe downloader

    /** Bridges NewPipeExtractor to OkHttp (the library itself ships no HTTP client). */
    private class OkHttpDownloader(private val client: OkHttpClient) : Downloader() {

        override fun execute(request: Request): Response {
            val builder = OkHttpRequest.Builder().url(request.url())
            request.headers().forEach { (name, values) ->
                values.forEach { value -> builder.addHeader(name, value) }
            }
            when (request.httpMethod()) {
                "HEAD" -> builder.head()
                "POST" -> builder.post((request.dataToSend() ?: ByteArray(0)).toRequestBody(null))
                else -> builder.get()
            }
            client.sourceCall(builder.build()).execute().use { resp ->
                if (resp.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                }
                return Response(
                    resp.code,
                    resp.message,
                    resp.headers.toMultimap(),
                    resp.body?.string().orEmpty(),
                    request.url(),
                )
            }
        }
    }
}
