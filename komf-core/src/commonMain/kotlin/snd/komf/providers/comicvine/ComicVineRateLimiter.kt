package snd.komf.providers.comicvine

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import io.ktor.client.plugins.ClientRequestException
import snd.komf.ktor.SlidingWindowRateLimiter
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private val logger = KotlinLogging.logger {}

private const val RATE_LIMITED_STATUS = 420

class ComicVineRateLimiter(
    timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    // The first cooldown, then 12 five-minute rechecks: up to an hour past the first estimate.
    private val maxCooldowns: Int = 13,
) {
    private val searchLimiter = apiLimiter(timeSource)
    private val volumeLimiter = apiLimiter(timeSource)
    private val issueLimiter = apiLimiter(timeSource)
    private val storyArcLimiter = apiLimiter(timeSource)
    private val keyGate = SlidingWindowRateLimiter(
        capacity = 3600,
        window = 60.minutes,
        minSpacing = 1.seconds,
        timeSource = timeSource,
    )
    // Cover images come from the static image host, not the API: they don't use the API key and are not
    // counted by the API limits, so only cap how many are downloaded at once.
    private val coverPermits = Semaphore(4)

    suspend fun <T> search(request: suspend () -> T): T = withLimit("search", searchLimiter, request)
    suspend fun <T> volume(request: suspend () -> T): T = withLimit("volume", volumeLimiter, request)
    suspend fun <T> issue(request: suspend () -> T): T = withLimit("issue", issueLimiter, request)
    suspend fun <T> storyArc(request: suspend () -> T): T = withLimit("story_arc", storyArcLimiter, request)
    suspend fun <T> cover(request: suspend () -> T): T = coverPermits.withPermit { request() }

    private suspend fun <T> withLimit(
        resource: String,
        limiter: SlidingWindowRateLimiter,
        request: suspend () -> T,
    ): T {
        while (true) {
            limiter.acquire()
            keyGate.acquire()
            try {
                return request().also { limiter.onSuccess() }
            } catch (e: ClientRequestException) {
                if (e.response.status.value != RATE_LIMITED_STATUS || limiter.consecutiveCooldowns() >= maxCooldowns) throw e
                val pause = limiter.onRateLimited()
                val cooldowns = limiter.consecutiveCooldowns()
                logger.warn { "ComicVine $resource rate limit hit, pausing ${pause.inWholeMinutes}m (cooldown $cooldowns of $maxCooldowns)" }
            }
        }
    }

    // ComicVine allows 200 requests per resource per hour, but its reset timer can move back and keep the count,
    // so a 420 can still arrive under this cap. Other clients may share the API key.
    // Calls are also spaced key-wide (keyGate): velocity detection blocks the whole key, not one resource.
    private fun apiLimiter(timeSource: TimeSource.WithComparableMarks) = SlidingWindowRateLimiter(
        capacity = 190,
        window = 60.minutes,
        burst = 10,
        timeSource = timeSource,
    )
}
