package tv.own.owntv.posters

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.model.MediaType.MOVIE
import tv.own.owntv.core.model.MediaType.SERIES

class PosterLookupTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private lateinit var cache: PosterCache
    private val movie = PosterTitle(MOVIE, "Dune", 1984, 17)
    private val series = PosterTitle(SERIES, "Dune", 2000, 17)
    private val movieArt = "https://m.media-amazon.com/images/M/1984.jpg"
    private val showArt = "https://static.tvmaze.com/uploads/images/medium_portrait/1/2000.jpg"
    private val allowed = MutableStateFlow<Long?>(2L)
    private val calls = AtomicInteger()
    private val online = MutableStateFlow(true)
    private var warm: String? = null
    private var rows = mapOf(MOVIE to movie, SERIES to series)

    @Before fun init() { cache = PosterCache(folder.root) { now } }
    @After fun close() { cache.close() }

    private fun resolver(
        settle: Long = 0,
        interval: Long = 0,
        search: suspend (PosterQuery) -> String? = { if (it.type == MOVIE) movieArt else showArt },
    ) = PosterLookup(
        cache = cache,
        online = online,
        catalogue = { type, id, profile, useMetadata ->
            rows[type]?.takeIf { id == it.id && profile == 2L }?.let {
                CataloguePoster(it, warm.takeIf { useMetadata })
            }
        },
        settleMs = settle, intervalMs = interval, elapsed = { now },
        search = { calls.incrementAndGet(); search(it) },
    )

    @Test fun `only the original catalogue name leaves the device and missing rows never fall back to the display name`() = runBlocking {
        val renamed = movie.copy(name = "My private nickname", year = null)
        val seen = mutableListOf<PosterQuery>()
        val lookup = resolver { seen.add(it); movieArt }
        assertEquals(movieArt, lookup.find(renamed, 2, allowed))
        assertEquals(listOf(PosterQuery(MOVIE, "Dune", 1984)), seen)
        assertNull(lookup.find(movie.copy(id = null), 2, allowed))
        assertNull(lookup.find(movie.copy(id = 80), 2, allowed))
        rows = emptyMap()
        assertNull(lookup.find(renamed, 2, allowed))
        assertEquals(1, calls.get())
    }

    @Test fun `reuse warm TMDB art then recover from broken links without selecting a failed URL again`() = runBlocking {
        val lookup = resolver()
        val cached = "https://image.tmdb.org/t/p/w500/gone.jpg"
        warm = cached
        assertTrue(PosterResolver.isCachedMetadata(cached))
        assertFalse(PosterResolver.isCachedMetadata(movieArt))
        assertEquals(cached, lookup.find(movie, 2, allowed, failedUrl = "https://panel.invalid/404"))
        assertEquals(0, calls.get())
        assertEquals(movieArt, lookup.find(movie, 2, allowed, failedUrl = cached, useMetadata = false))
        assertEquals(movieArt, lookup.find(movie, 2, allowed, failedUrl = cached))
        assertEquals(cached, lookup.find(movie, 2, allowed))
        warm = null
        assertNull(lookup.find(movie, 2, allowed, failedUrl = movieArt))
        assertEquals(1, calls.get())
    }

    @Test fun `offline uses saved posters and visible uncached titles recover on reconnect`() = runBlocking {
        withTimeout(5_000) {
            val lookup = resolver()
            assertEquals(movieArt, lookup.find(movie, 2, allowed))
            online.value = false
            assertEquals(movieArt, lookup.find(movie, 2, allowed))
            val waiting = async { lookup.find(series, 2, allowed) }
            online.subscriptionCount.first { it > 0 }
            assertEquals(1, calls.get())
            assertNull(cache[series.query()!!])
            online.value = true
            assertEquals(showArt, waiting.await())
            assertEquals(2, calls.get())
        }
    }

    @Test fun `offline lookups leave no queue behind when the user leaves`() = runBlocking {
        withTimeout(5_000) {
            online.value = false
            val lookup = resolver()
            val waiting = async { lookup.find(movie, 2, allowed) }
            online.subscriptionCount.first { it > 0 }
            waiting.cancelAndJoin()
            assertEquals(0, online.subscriptionCount.value)
            online.value = true
            assertEquals(0, calls.get())
            assertEquals(movieArt, lookup.find(movie, 2, allowed))
            assertEquals(1, calls.get())
        }
    }

    @Test fun `a burst of duplicate visible titles shares one completed search`() = runBlocking {
        val lookup = resolver { delay(25); movieArt }
        val results = List(25) { async { lookup.find(movie, 2, allowed) } }.awaitAll()
        assertEquals(List(25) { movieArt }, results)
        assertEquals(1, calls.get())
    }

    @Test fun `the other service can run while a movie is waiting and dismissed requests never run`() = runBlocking {
        withTimeout(5_000) {
            val entered = CompletableDeferred<Unit>()
            val lookup = resolver {
                if (it.type == SERIES) showArt else {
                    entered.complete(Unit)
                    awaitCancellation()
                }
            }
            val first = async { lookup.find(movie, 2, allowed) }
            entered.await()
            val queued = async { lookup.find(movie, 2, allowed) }
            assertEquals(showArt, lookup.find(series, 2, allowed))
            queued.cancelAndJoin()
            first.cancelAndJoin()
            assertEquals(2, calls.get())
            assertNull(cache[movie.query()!!])
        }
    }

    @Test fun `titles scrolling past during the debounce never leave the device`() = runBlocking {
        val lookup = resolver(settle = 500)
        val job = async { lookup.find(movie, 2, allowed) }
        delay(30)
        job.cancelAndJoin()
        assertEquals(0, calls.get())
        assertNull(cache[movie.query()!!])
    }

    @Test fun `changing profile or opting out while searching cancels the lookup and does not cache it`() = runBlocking {
        withTimeout(5_000) {
            val entered = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val lookup = resolver {
                entered.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            val result = async { lookup.find(movie, 2, allowed) }
            entered.await()
            allowed.value = null
            assertNull(result.await())
            cancelled.await()
            assertNull(cache[movie.query()!!])
            assertNull(lookup.find(movie, 2, allowed))
            allowed.value = 7L
            assertNull(lookup.find(movie, 2, allowed))
            assertEquals(1, calls.get())
        }
    }

    @Test fun `a miss expires after seven days but timeouts and malformed responses retry`() = runBlocking {
        val lookup = resolver {
            when (calls.get()) {
                1 -> throw IOException("offline")
                2 -> throw JSONException("invalid")
                3 -> null
                else -> movieArt
            }
        }
        repeat(3) { assertNull(lookup.find(movie, 2, allowed)) }
        now += 7 * DAY - 1
        assertNull(lookup.find(movie, 2, allowed))
        assertEquals(3, calls.get())
        now++
        assertEquals(movieArt, lookup.find(movie, 2, allowed))
        assertEquals(4, calls.get())
    }

    @Test fun `rate limits pause only the affected service without poisoning the title cache`() = runBlocking {
        val lookup = resolver {
            if (calls.get() == 1) throw PosterServiceBusy(60L)
            if (it.type == MOVIE) movieArt else showArt
        }
        assertNull(lookup.find(movie, 2, allowed))
        assertEquals(showArt, lookup.find(series, 2, allowed))
        now += 59_999
        assertNull(lookup.find(movie, 2, allowed))
        assertEquals(2, calls.get())
        now++
        assertEquals(movieArt, lookup.find(movie, 2, allowed))
        assertEquals(3, calls.get())
    }

    @Test fun `positive and negative answers survive restart and expire separately`() {
        val film = movie.query()!!
        val show = series.query()!!
        cache[film] = movieArt
        cache[show] = null
        cache.close()
        cache = PosterCache(folder.root) { now }
        assertEquals(movieArt, cache[film]?.url)
        assertEquals(PosterMatch(null, now), cache[show])
        assertNull(cache[film.copy(year = 2021)])
        assertNull(cache[film.copy(type = SERIES)])
        now += 7 * DAY
        assertNull(cache[show])
        assertEquals(movieArt, cache[film]?.url)
        now += 23 * DAY
        assertNull(cache[film])
    }

    @Test fun `disabled unknown deleted and kids profiles fail closed even when a poster is cached`() = runBlocking {
        val enabled = MutableStateFlow(false)
        val active = MutableStateFlow(2L)
        val kid = MutableStateFlow<Boolean?>(null)
        val observations = AtomicInteger()
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val access = posterProfiles(enabled, active) { observations.incrementAndGet(); kid }
            .stateIn(scope, SharingStarted.Eagerly, null)
        try {
            withTimeout(5_000) {
                val lookup = resolver()
                cache[movie.query()!!] = movieArt
                assertNull(lookup.find(movie, 2, access))
                assertEquals(0, observations.get())
                enabled.value = true
                kid.value = false
                access.first { it == 2L }
                assertEquals(movieArt, lookup.find(movie, 2, access))
                kid.value = true
                access.first { it == null }
                assertNull(lookup.find(movie, 2, access))
                kid.value = false
                access.first { it == 2L }
                kid.value = null
                access.first { it == null }
                active.value = -1
                kid.value = false
                assertNull(lookup.find(movie, -1, access))
                active.value = 2L
                access.first { it == 2L }
                enabled.value = false
                access.first { it == null }
                assertNull(lookup.find(movie, 2, access))
                assertEquals(0, calls.get())
            }
        } finally {
            scope.cancel()
        }
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
