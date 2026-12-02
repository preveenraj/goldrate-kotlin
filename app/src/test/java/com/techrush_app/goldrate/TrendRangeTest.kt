package com.techrush_app.goldrate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rolling 1W / 2W / 1M trend. The live page only holds the month so far,
 * so on the 1st it is a single day; these pin how the previous month's archive
 * is found, joined on, and cut to a range.
 */
class TrendRangeTest {

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!
            .bufferedReader().use { it.readText() }

    private fun days(month: String, range: IntRange, year: String = "26") =
        range.map { RatePoint("$it-$month-$year", 11_000 + it) }

    @Test
    fun `early in a month the previous month is needed`() {
        assertEquals(listOf("November" to 2026), archiveMonthsFor("2-Dec-26", 30))
    }

    @Test
    fun `at the end of a long month nothing earlier is needed`() {
        assertEquals(emptyList<Pair<String, Int>>(), archiveMonthsFor("31-Dec-26", 30))
        assertEquals(emptyList<Pair<String, Int>>(), archiveMonthsFor("30-Dec-26", 30))
    }

    @Test
    fun `the window can cross a year`() {
        assertEquals(listOf("December" to 2026), archiveMonthsFor("5-Jan-27", 30))
    }

    /** 1 Mar 2027 minus 29 days is 31 Jan: February alone would leave a hole. */
    @Test
    fun `a short February pulls in January too`() {
        assertEquals(
            listOf("January" to 2027, "February" to 2027),
            archiveMonthsFor("1-Mar-27", 30),
        )
    }

    @Test
    fun `an unparseable date needs nothing`() {
        assertEquals(emptyList<Pair<String, Int>>(), archiveMonthsFor("not-a-date", 30))
    }

    @Test
    fun `earlier readings go in front`() {
        val joined = prependEarlier(days("Nov", 25..30), days("Dec", 1..2))
        assertEquals(
            listOf("25-Nov-26", "26-Nov-26", "27-Nov-26", "28-Nov-26", "29-Nov-26",
                "30-Nov-26", "1-Dec-26", "2-Dec-26"),
            joined.map { it.date },
        )
    }

    /** The backup's ten days already reach into November: those stay, and only
     *  the archive days before them are added, so no day appears twice. */
    @Test
    fun `an overlap keeps the current history whole`() {
        val backup = days("Nov", 23..30) + days("Dec", 1..2)
        val joined = prependEarlier(days("Nov", 1..30), backup)
        assertEquals(32, joined.size)
        assertEquals(joined.map { it.date }.distinct(), joined.map { it.date })
        assertEquals(backup, joined.takeLast(backup.size))
    }

    @Test
    fun `a week counts the latest day as the first of seven`() {
        val week = (days("Nov", 1..30) + days("Dec", 1..2)).within(TrendRange.WEEK)
        assertEquals("26-Nov-26", week.first().date)
        assertEquals("2-Dec-26", week.last().date)
        assertEquals(7, week.size)
    }

    @Test
    fun `sessions on the same day all stay in the window`() {
        val points = days("Nov", 20..30) + listOf(
            RatePoint("1-Dec-26", 11_550, "Morning"),
            RatePoint("1-Dec-26", 11_670, "Evening"),
        )
        val week = points.within(TrendRange.WEEK)
        assertEquals(listOf("Morning", "Evening"), week.takeLast(2).map { it.session })
        assertEquals("25-Nov-26", week.first().date)
    }

    /**
     * The real pages, 1 Sep 2026: the live page held two readings for the 1st.
     * Joined onto August's per-gram archive, two weeks reach back to 19 Aug.
     */
    @Test
    fun `the live page joins onto last month's archive`() {
        val live = parseDailyPage(fixture("gold-per-gram.html"))!!
        val august = parseDailyPage(fixture("gold-daily-per-gram-august-2026.html"))!!
        assertEquals(listOf("August" to 2026), archiveMonthsFor(live.date, 30))

        val joined = prependEarlier(august.history, live.history)
        val twoWeeks = joined.within(TrendRange.TWO_WEEKS)
        assertEquals("19-Aug-26", twoWeeks.first().date)
        assertEquals(live.history, twoWeeks.takeLast(live.history.size))
        // Per gram throughout: a per-pavan archive slipping in would be ~8x.
        assertTrue(twoWeeks.all { it.rate in 10_000..20_000 })
    }

    /** 2 Dec 2026 on the real page: two sessions a day. The change is against
     *  1 Dec's close (Evening), not 2 Dec's Morning — that's the hero's "vs last". */
    @Test
    fun `day change is measured from the previous day's close`() {
        val points = listOf(
            RatePoint("1-Dec-26", 11_550, "Morning"),
            RatePoint("1-Dec-26", 11_670, "Evening"),
            RatePoint("2-Dec-26", 11_490, "Morning"),
            RatePoint("2-Dec-26", 11_615, "Afternoon"),
        )
        assertEquals(DayChange(-55, "1-Dec-26"), points.changeSincePreviousDay())
    }

    @Test
    fun `with one reading a day it is the change since yesterday`() {
        assertEquals(DayChange(1, "1-Dec-26"), days("Dec", 1..2).changeSincePreviousDay())
    }

    /** The 1st of the month before the archive loads: nothing to compare with,
     *  which the card shows as a dash rather than a made-up zero. */
    @Test
    fun `no earlier day means no day change`() {
        val firstOnly = listOf(
            RatePoint("1-Dec-26", 11_550, "Morning"),
            RatePoint("1-Dec-26", 11_670, "Evening"),
        )
        assertNull(firstOnly.changeSincePreviousDay())
        assertNull(emptyList<RatePoint>().changeSincePreviousDay())
    }
}
