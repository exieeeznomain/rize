package app.votify.mobile.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Enqueue and drain on the same dispatcher. Only the actual I/O switches threads. */
internal class DownloadQueue<T>(private val parallel: Int = 2) {
    private val waiting = ArrayDeque<T>()
    private val pending = mutableSetOf<T>()
    private val deferred = ArrayDeque<T>()
    private val retried = mutableSetOf<T>()
    var done = 0
        private set
    var failed = 0
        private set
    val completed get() = done + failed
    val total get() = completed + pending.size

    fun add(item: T) {
        if (pending.add(item)) waiting.addLast(item)
    }

    suspend fun drain(onFailure: (T, Exception) -> Unit, process: suspend (T) -> Boolean) = coroutineScope {
        repeat(parallel) {
            launch {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val item = waiting.removeFirstOrNull() ?: deferred.removeFirstOrNull() ?: break
                    val success = try {
                        process(item)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (e is java.io.IOException && e.canRetryDownload() && retried.add(item)) {
                            deferred.addLast(item)
                            continue
                        }
                        onFailure(item, e)
                        false
                    }
                    pending.remove(item)
                    retried.remove(item)
                    if (success) done++ else failed++
                }
            }
        }
    }
}

/** A catalog lookup completed without any matching recording. */
internal class NoMatchingRecordingException : java.io.IOException("Нет подходящей записи для этого трека")

// A single-item retry loop may run inside a batch. Do not requeue an
// exhausted operation, but still defer a failed first pass over a playlist.
private class DownloadRetriesExhausted(cause: java.io.IOException) :
    java.io.IOException(cause.message, cause)

private fun java.io.IOException.canRetryDownload() =
    this !is NoMatchingRecordingException && this !is DownloadRetriesExhausted &&
        message?.contains("ENOSPC") != true

internal suspend fun retryDownload(
    wait: suspend (Long) -> Unit = { delay(it) },
    attempt: (Int) -> Unit,
) {
    for (index in 0..2) {
        currentCoroutineContext().ensureActive()
        try {
            attempt(index)
            return
        } catch (e: java.io.IOException) {
            currentCoroutineContext().ensureActive()
            if (!e.canRetryDownload()) throw e
            if (index == 2) throw DownloadRetriesExhausted(e)
            wait(if (index == 0) 1200L else 4000L)
        }
    }
}

/** Never promote a short response or playlist manifest to a playable offline file. */
internal fun copyDownload(
    input: java.io.InputStream,
    output: java.io.OutputStream,
    expected: Long,
    checkHeader: Boolean = true,
    progress: (Long, Long) -> Unit,
) {
    val buffer = ByteArray(64 * 1024)
    var received = 0L
    var lastReportAt = System.nanoTime()
    progress(0, expected)
    val prefix = input.readNBytesCompat(8)
    val header = String(prefix, Charsets.US_ASCII)
    if (checkHeader && (header.startsWith("#EXTM3U") || header.startsWith("<html", ignoreCase = true))) {
        throw java.io.IOException("Вместо аудио получена страница или плейлист")
    }
    output.write(prefix)
    received += prefix.size
    if (received > 0L) progress(received, expected)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        output.write(buffer, 0, n)
        received += n
        val now = System.nanoTime()
        if (now - lastReportAt >= 500_000_000L) {
            progress(received, expected)
            lastReportAt = now
        }
    }
    if (received == 0L || (expected >= 0 && received != expected)) {
        throw java.io.IOException("Неполный файл: $received из $expected")
    }
    progress(received, received)
}

internal fun java.io.InputStream.readNBytesCompat(size: Int): ByteArray {
    val bytes = ByteArray(size)
    var offset = 0
    while (offset < size) {
        val n = read(bytes, offset, size - offset)
        if (n < 0) break
        offset += n
    }
    return bytes.copyOf(offset)
}
