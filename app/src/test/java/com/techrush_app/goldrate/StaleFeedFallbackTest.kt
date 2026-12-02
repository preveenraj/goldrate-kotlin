package com.techrush_app.goldrate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Pins the rule that keeps a stale feed off the screen.
 *
 * The feed's own validation only asks how old the *document* is. A publisher that ran before the sources had
 * posted the day's figure produces a document that is minutes old and carries
 * yesterday's rate — which the app once showed all morning, with refreshing
 * powerless to change it. The same trap returns within a day: a morning feed
 * is dated today and still hides the rate posted at midday. These tests pin how
 * [preferNewer] chooses between the feed and the live scrape.
 */
class StaleFeedFallbackTest {

    private fun daysFromToday(days: Int): String {
        val calendar = Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_YEAR, days)
        return SimpleDateFormat("dd-MMM-yy", Locale.US).format(calendar.time)
    }

    /** A reading whose history is just its own rate, unless told otherwise. */
    private fun reading(
        date: String,
        rate: Int = 11_000,
        history: List<RatePoint> = listOf(RatePoint(date, rate)),
    ) = ReadingKey(date, rate, history)

    @Test
    fun `a scrape that has moved on beats a stale feed`() {
        val feed = reading(daysFromToday(-1))
        val scraped = reading(daysFromToday(0))
        assertEquals(scraped, preferNewer(feed, scraped) { it })
    }

    /**
     * Sunday and holidays: no source has a new rate, so both readings carry the
     * same older date. The feed wins, because it carries the fuller history the
     * chart draws.
     */
    @Test
    fun `an equally old scrape loses to the feed`() {
        val feed = reading(daysFromToday(-1))
        val scraped = reading(daysFromToday(-1))
        assertSame(feed, preferNewer(feed, scraped) { it })
    }

    /** The same quiet day, but the scrape fell back to the 10-day backup while
     *  the feed holds the whole month: the fuller history should be drawn. */
    @Test
    fun `on a quiet day the fuller history wins`() {
        val day = daysFromToday(-1)
        val month = (1..20).map { RatePoint(daysFromToday(-20 + it), 11_000) }
        val feed = reading(day, history = month)
        val scraped = reading(day, history = month.takeLast(10))
        assertSame(feed, preferNewer(feed, scraped) { it })
        assertSame(feed, preferNewer(scraped, feed) { it })
    }

    @Test
    fun `an older scrape loses to the feed`() {
        val feed = reading(daysFromToday(-1))
        val scraped = reading(daysFromToday(-3))
        assertSame(feed, preferNewer(feed, scraped) { it })
    }

    @Test
    fun `either side missing falls back to the other`() {
        val reading = reading(daysFromToday(0))
        assertSame(reading, preferNewer(null, reading) { it })
        assertSame(reading, preferNewer(reading, null) { it })
        assertNull(preferNewer<ReadingKey>(null, null) { it })
    }

    @Test
    fun `an unparseable date loses to a real one on either side`() {
        val real = reading(daysFromToday(-1))
        val broken = reading("not-a-date")
        assertSame(real, preferNewer(broken, real) { it })
        assertSame(real, preferNewer(real, broken) { it })
    }

    /**
     * The bug behind "the app doesn't catch the midday change": a feed published
     * in the morning is dated today, so it used to be shown all afternoon. The
     * live page has since added an afternoon session.
     */
    @Test
    fun `a midday session on the live page beats a morning feed`() {
        val today = daysFromToday(0)
        val morning = RatePoint(today, 11_490, "Morning")
        val afternoon = RatePoint(today, 11_615, "Afternoon")
        val feed = reading(today, 11_490, listOf(morning))
        val scraped = reading(today, 11_615, listOf(morning, afternoon))
        assertSame(scraped, preferNewer(feed, scraped) { it })
    }

    /** Silver and the backup publish one figure a day, so there is no session
     *  to compare: a live reading that differs from the snapshot is the newer. */
    @Test
    fun `a live reading that differs from a same-day snapshot wins`() {
        val today = daysFromToday(0)
        val feed = reading(today, 175_000)
        val scraped = reading(today, 170_000)
        assertSame(scraped, preferNewer(feed, scraped) { it })
    }

    /** The other way round: the feed already shows the scraped figure as an
     *  earlier session, and the scraped source hasn't seen the feed's figure. */
    @Test
    fun `a scrape still on the morning rate loses to a feed that has moved on`() {
        val today = daysFromToday(0)
        val morning = RatePoint(today, 11_490, "Morning")
        val afternoon = RatePoint(today, 11_615, "Afternoon")
        val feed = reading(today, 11_615, listOf(morning, afternoon))
        val scraped = reading(today, 11_490, listOf(morning))
        assertSame(feed, preferNewer(feed, scraped) { it })
    }
}
