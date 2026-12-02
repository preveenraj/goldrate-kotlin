package com.techrush_app.goldrate

/** A single dated rate reading from the monthly table. */
data class RatePoint(
    val date: String,
    val rate: Int,
    val session: String? = null,
)

/**
 * The windows the gold trend can be viewed over. Rolling rather than calendar:
 * on the 1st of a month "this month" is a single day, and the month just gone
 * is what anyone wants to see.
 */
enum class TrendRange(val label: String, val days: Int, val title: String) {
    WEEK("1W", 7, "Last 7 days"),
    TWO_WEEKS("2W", 14, "Last 14 days"),
    MONTH("1M", 30, "Last 30 days"),
}

/** The readings within [range] of the latest one, counting its day as the first. */
fun List<RatePoint>.within(range: TrendRange): List<RatePoint> {
    val latest = lastOrNull()?.let { epochDay(it.date) } ?: return this
    val start = latest - (range.days - 1)
    return filter { point -> epochDay(point.date)?.let { it >= start } ?: false }
}

/** A move measured against the last reading of an earlier day, dated [since]. */
data class DayChange(val amount: Int, val since: String)

/**
 * How far the latest reading has moved since the previous rate day closed —
 * its *last* reading, not this morning's session. On a day Kerala posts a
 * second rate, the change since the morning is a different number (2 Dec 2026:
 * +₹125 since the morning, −₹55 since 1 Dec closed), and "Day Change" read as
 * the first while meaning the second. Null when no earlier day is present.
 */
fun List<RatePoint>.changeSincePreviousDay(): DayChange? {
    val latest = lastOrNull() ?: return null
    val latestDay = epochDay(latest.date) ?: return null
    val previous = lastOrNull { point -> epochDay(point.date)?.let { it < latestDay } ?: false }
        ?: return null
    return DayChange(latest.rate - previous.rate, previous.date)
}

/** The full set of data shown on the screen, derived from the monthly table. */
data class Result(
    val rate: Int,
    val date: String,
    val session: String?,
    val dayStatus: String,
    val change: Int,
    val high: RatePoint,
    val low: RatePoint,
    val history: List<RatePoint>,
    /**
     * The window [high] and [low] cover, for their card labels. The primary
     * source publishes a full month; the backup only ten days, and saying
     * "Month High" over ten days would overstate it.
     */
    val periodLabel: String = "Month",
)

/**
 * Gold purity the dashboard is showing. The scraped source quotes 22K (916);
 * 24K is the same metal at full fineness, so it scales by 24/22 — the ratio
 * every Kerala jeweller and rate aggregator uses.
 */
enum class Purity(val label: String, val caratLabel: String, val factor: Double) {
    K22("22K", "22 Carat · 916", 1.0),
    K24("24K", "24 Carat · 999", 24.0 / 22.0);

    /** Converts a scraped 22K rupee figure into this purity. */
    fun applyTo(rate22k: Int): Int = kotlin.math.round(rate22k * factor).toInt()
}

/** One month's silver movement, as published on the source's history accordion. */
data class SilverMonth(
    val label: String,
    val open: Int,
    val close: Int,
    val high: Int,
    val low: Int,
    val trendPct: Double,
)

/**
 * Today's silver picture. Rates are held per kilogram (the unit silver is
 * actually quoted and published in); per-gram figures are derived for display.
 */
data class SilverResult(
    val perKg: Int,
    val date: String,
    val dayStatus: String,
    val change: Int,
    val history: List<RatePoint>,
    val months: List<SilverMonth>,
    /**
     * The window [history] covers, for the high/low card labels. The primary
     * source publishes ten days; the backup only today and yesterday.
     */
    val periodLabel: String = "10-Day",
) {
    val perGram: Int get() = kotlin.math.round(perKg / 1000.0).toInt()
    val changePerGram: Int get() = kotlin.math.round(change / 1000.0).toInt()
}

/** Rescales a scraped 22K series to another purity. Identity for 22K itself. */
fun List<RatePoint>.at(purity: Purity): List<RatePoint> =
    if (purity == Purity.K22) this else map { it.copy(rate = purity.applyTo(it.rate)) }

/**
 * Rescales a whole 22K reading to another purity, so every figure on the screen
 * — the hero, the stats and the chart — moves together when the toggle flips.
 */
fun Result.at(purity: Purity): Result = if (purity == Purity.K22) this else copy(
    rate = purity.applyTo(rate),
    change = purity.applyTo(change),
    high = high.copy(rate = purity.applyTo(high.rate)),
    low = low.copy(rate = purity.applyTo(low.rate)),
    history = history.at(purity),
)
