package snd.komf.providers.comicvine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Remembers cover urls that came back in volume search results, so that showing the covers of a
 * search result page doesn't need one extra ComicVine API call (and rate limit slot) per volume.
 * Shared by all provider instances because they all use the same API key.
 */
internal object ComicVineCoverUrlCache {
    private const val MAX_ENTRIES = 1000
    private val mutex = Mutex()
    private val urls = LinkedHashMap<Int, String>()

    suspend fun put(volumeId: Int, url: String?) {
        if (url == null) return
        mutex.withLock {
            urls.remove(volumeId)
            urls[volumeId] = url
            while (urls.size > MAX_ENTRIES) urls.remove(urls.keys.first())
        }
    }

    suspend fun get(volumeId: Int): String? = mutex.withLock { urls[volumeId] }
}
