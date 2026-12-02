package com.techrush_app.goldrate

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.techrush_app.goldrate.ui.theme.CardBg
import com.techrush_app.goldrate.ui.theme.CardBorder
import com.techrush_app.goldrate.ui.theme.Gold
import com.techrush_app.goldrate.ui.theme.GoldSoft
import com.techrush_app.goldrate.ui.theme.GradientBackground
import com.techrush_app.goldrate.ui.theme.MonoFont
import com.techrush_app.goldrate.ui.theme.Silver
import com.techrush_app.goldrate.ui.theme.SilverSoft
import com.techrush_app.goldrate.ui.theme.TextPrimary
import com.techrush_app.goldrate.ui.theme.TextSecondary
import com.techrush_app.goldrate.ui.theme.TextTertiary
import com.techrush_app.goldrate.ui.theme.TrendDown
import com.techrush_app.goldrate.ui.theme.TrendDownBg
import com.techrush_app.goldrate.ui.theme.TrendFlat
import com.techrush_app.goldrate.ui.theme.TrendFlatBg
import com.techrush_app.goldrate.ui.theme.TrendUp
import com.techrush_app.goldrate.ui.theme.TrendUpBg
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** The two metals the app tracks. Each tab owns its own data and back stack. */
enum class MetalTab(val label: String, val accent: Color, val accentSoft: Color) {
    GOLD("Gold", Gold, GoldSoft),
    SILVER("Silver", Silver, SilverSoft),
}

/** A destination pushed onto the in-app navigation stack. Home is the base. */
sealed interface Screen {
    data object TrendDetail : Screen
    data object ThisYear : Screen
    data object AllTime : Screen
    data object Forecast : Screen
    data object Calculator : Screen
    data object HistoryYears : Screen
    data object SilverTrend : Screen
    data class HistoryYear(val year: Int) : Screen
    data class HistoryMonth(val label: String, val url: String) : Screen
}

/** Routes a [Screen] to its composable. Screens needing today's rate render
 *  nothing if it's somehow absent (they're only reachable once it has loaded). */
@Composable
private fun AppScreen(
    screen: Screen,
    data: Result?,
    trend: List<RatePoint>,
    range: TrendRange,
    onRangeChange: (TrendRange) -> Unit,
    silver: SilverResult?,
    purity: Purity,
    onNavigate: (Screen) -> Unit,
    onBack: () -> Unit,
) {
    when (screen) {
        Screen.TrendDetail -> RateDetailScreen(trend, range, onRangeChange, purity, onBack)
        Screen.ThisYear -> ThisYearScreen(purity, onBack)
        Screen.AllTime -> AllTimeScreen(purity, onBack)
        Screen.Forecast -> ForecastScreen(purity, onBack)
        Screen.Calculator -> data?.let {
            CalculatorScreen(purity.applyTo(it.rate), purity, onBack)
        }
        Screen.HistoryYears -> HistoryYearsScreen(onBack) { onNavigate(Screen.HistoryYear(it)) }
        Screen.SilverTrend -> silver?.let { SilverTrendScreen(it, onBack) }
        is Screen.HistoryYear ->
            HistoryYearScreen(screen.year, purity, onBack) { label, url ->
                onNavigate(Screen.HistoryMonth(label, url))
            }
        is Screen.HistoryMonth -> HistoryMonthScreen(screen.label, screen.url, purity, onBack)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Preview
fun Container() {
    val backgroundGradient = Brush.verticalGradient(GradientBackground)

    val isPreview = LocalInspectionMode.current
    var tab by remember { mutableStateOf(MetalTab.GOLD) }
    var purity by remember { mutableStateOf(Purity.K22) }

    var data by remember { mutableStateOf<Result?>(null) }
    var isLoading by remember { mutableStateOf(!isPreview) }
    var isRefreshing by remember { mutableStateOf(false) }
    // When each metal last finished a fetch, so returning to the app can tell
    // whether what's on screen is worth re-checking. 0 = never.
    var goldFetchedAt by remember { mutableLongStateOf(0L) }
    var silverFetchedAt by remember { mutableLongStateOf(0L) }

    // Readings from the months before the live page's, so the trend's rolling
    // ranges reach back past the 1st. Empty until loaded, or if it fails.
    var earlier by remember { mutableStateOf<List<RatePoint>>(emptyList()) }
    var range by remember { mutableStateOf(TrendRange.MONTH) }

    var silver by remember { mutableStateOf<SilverResult?>(null) }
    var silverLoading by remember { mutableStateOf(false) }
    var silverRefreshing by remember { mutableStateOf(false) }
    // Distinguishes "not fetched yet" from "fetched and failed", so opening the
    // tab shows a spinner rather than flashing the error state for a frame.
    var silverTried by remember { mutableStateOf(false) }

    // One stack per tab, so switching metals doesn't lose where you were.
    val goldStack = remember { mutableStateListOf<Screen>() }
    val silverStack = remember { mutableStateListOf<Screen>() }
    val navStack = if (tab == MetalTab.GOLD) goldStack else silverStack
    val scope = rememberCoroutineScope()

    if (isPreview) {
        val previewRates = listOf(
            14320, 14310, 14275, 14000, 13905, 14040, 13645, 13545, 13350,
            13620, 13665, 13890, 13850, 13705, 13370, 13390, 13430, 13255,
            13230, 13100, 12845, 12955, 12980, 13085,
        )
        data = Result(
            rate = 13085,
            date = "26-Jun-26",
            session = "Evening",
            dayStatus = "Today",
            change = 105,
            high = RatePoint("1-Jun-26", 14320),
            low = RatePoint("25-Jun-26", 12845, "Morning"),
            history = previewRates.mapIndexed { i, r -> RatePoint("${i + 1}-Jun-26", r) },
        )
    } else {
        LaunchedEffect(Unit) {
            data = fetchData()
            goldFetchedAt = System.currentTimeMillis()
            isLoading = false
        }
    }

    // Silver is fetched the first time its tab is opened, not on launch — the
    // gold screen shouldn't wait on a second website it isn't showing.
    if (!isPreview) {
        LaunchedEffect(tab) {
            if (tab == MetalTab.SILVER && silver == null && !silverTried) {
                silverLoading = true
                silver = fetchSilver()
                silverFetchedAt = System.currentTimeMillis()
                silverTried = true
                silverLoading = false
            }
        }
    }

    // Re-fetch on demand (pull-to-refresh / retry). Keeps the existing data if
    // the fetch fails, so a transient network blip doesn't wipe the screen.
    val refreshGold: () -> Unit = {
        scope.launch {
            isRefreshing = true
            val fresh = fetchData()
            if (fresh != null) data = fresh
            goldFetchedAt = System.currentTimeMillis()
            isLoading = false
            isRefreshing = false
        }
    }
    val refreshSilver: () -> Unit = {
        scope.launch {
            // With nothing on screen yet, a retry should show the spinner, not
            // the pull-to-refresh indicator the error state can't display.
            if (silver == null) silverLoading = true else silverRefreshing = true
            val fresh = fetchSilver()
            if (fresh != null) silver = fresh
            silverFetchedAt = System.currentTimeMillis()
            silverTried = true
            silverLoading = false
            silverRefreshing = false
        }
    }

    if (!isPreview) {
        // The app can sit in the background for hours and come back showing
        // whatever it loaded in the morning — after Kerala's midday rate
        // change, that's the wrong rate with nothing to say so. Coming back to
        // it re-checks anything older than a few minutes. Skips the catch-up
        // ON_START at first composition, when nothing has loaded yet.
        LifecycleEventEffect(Lifecycle.Event.ON_START) {
            val now = System.currentTimeMillis()
            if (goldFetchedAt > 0 && !isRefreshing && now - goldFetchedAt > RECHECK_AFTER_MILLIS) {
                refreshGold()
            }
            if (silverFetchedAt > 0 && !silverRefreshing && !silverLoading &&
                now - silverFetchedAt > RECHECK_AFTER_MILLIS
            ) {
                refreshSilver()
            }
        }

        LaunchedEffect(data) {
            data?.let { earlier = fetchEarlierHistory(it) }
        }
    }

    // The rolling history at the chosen purity, cut to the chosen range. The
    // dashboard card and the detail screen share it, so the range carries over.
    // Day Change reads the uncut history: on the 1st, yesterday is in the archive.
    val history = data?.let { prependEarlier(earlier, it.history).at(purity) }.orEmpty()
    val trend = history.within(range)
    val dayChange = history.changeSincePreviousDay()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundGradient)
    ) {
        val top = navStack.lastOrNull()
        BackHandler(enabled = navStack.isNotEmpty()) { navStack.removeAt(navStack.lastIndex) }

        if (top != null) {
            AppScreen(
                screen = top,
                data = data,
                trend = trend,
                range = range,
                onRangeChange = { range = it },
                silver = silver,
                purity = purity,
                onNavigate = { navStack.add(it) },
                onBack = { navStack.removeAt(navStack.lastIndex) },
            )
        } else {
            // Tab roots share the chrome: scrollable body above, metal switcher below.
            Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
                Box(modifier = Modifier.weight(1f)) {
                    when (tab) {
                        MetalTab.GOLD -> {
                            val currentData = data
                            when {
                                isLoading -> LoadingState(Gold)
                                currentData == null -> ErrorState("gold rate", Gold, refreshGold)
                                else -> PullToRefreshBox(
                                    isRefreshing = isRefreshing,
                                    onRefresh = refreshGold,
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    RateDashboard(
                                        data = currentData.at(purity),
                                        dayChange = dayChange,
                                        trend = trend,
                                        range = range,
                                        onRangeChange = { range = it },
                                        purity = purity,
                                        onPurityChange = { purity = it },
                                        onNavigate = { navStack.add(it) },
                                    )
                                }
                            }
                        }

                        MetalTab.SILVER -> {
                            val currentSilver = silver
                            when {
                                silverLoading || !silverTried -> LoadingState(Silver)
                                currentSilver == null -> ErrorState("silver rate", Silver, refreshSilver)
                                else -> PullToRefreshBox(
                                    isRefreshing = silverRefreshing,
                                    onRefresh = refreshSilver,
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    SilverDashboard(
                                        data = currentSilver,
                                        onNavigate = { navStack.add(it) },
                                    )
                                }
                            }
                        }
                    }
                }
                MetalTabBar(selected = tab, onSelect = { tab = it })
            }
        }
    }
}

/** The bottom metal switcher. Shown on the tab roots only; drill-down screens
 *  carry their own Back affordance and use the full height. */
@Composable
private fun MetalTabBar(selected: MetalTab, onSelect: (MetalTab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardBg)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MetalTab.entries.forEach { entry ->
            val active = entry == selected
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (active) entry.accentSoft else CardBorder.copy(alpha = 0.35f))
                    .clickable { onSelect(entry) }
                    .padding(vertical = 12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (active) entry.accent else TextTertiary)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = entry.label,
                    color = if (active) TextPrimary else TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

/** How long the app may sit in the background before coming back re-fetches. */
private const val RECHECK_AFTER_MILLIS = 5L * 60 * 1000

/** The two purities the gold screen can show. Order matches [Purity.entries]. */
private val PURITY_LABELS = Purity.entries.map { it.label }

@Composable
private fun RateDashboard(
    data: Result,
    dayChange: DayChange?,
    trend: List<RatePoint>,
    range: TrendRange,
    onRangeChange: (TrendRange) -> Unit,
    purity: Purity,
    onPurityChange: (Purity) -> Unit,
    onNavigate: (Screen) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 28.dp, bottom = 28.dp)
    ) {
        Header(date = data.date, session = data.session, dayStatus = data.dayStatus)
        Spacer(Modifier.height(24.dp))

        HeroCard(
            rate = data.rate,
            change = data.change,
            purity = purity,
            onPurityChange = onPurityChange,
        )
        Spacer(Modifier.height(14.dp))

        val pavan = data.rate * 8
        val changeText = dayChange?.let { signedRupees(it.amount) } ?: "—"
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            StatCard(
                label = "Pavan · 8g · " + purity.label,
                value = "₹" + formatINR(pavan),
                modifier = Modifier.weight(1f),
            )
            StatCard(
                label = "Day Change",
                value = changeText,
                sub = dayChange?.let { "vs " + formatShortDate(it.since) },
                valueColor = trendColor(dayChange?.amount ?: 0),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            StatCard(
                label = data.periodLabel + " High",
                value = "₹" + formatINR(data.high.rate),
                sub = formatDisplayDate(data.high.date),
                modifier = Modifier.weight(1f),
            )
            StatCard(
                label = data.periodLabel + " Low",
                value = "₹" + formatINR(data.low.rate),
                sub = formatDisplayDate(data.low.date),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(14.dp))

        TrendCard(
            points = trend,
            range = range,
            onRangeChange = onRangeChange,
            onClick = { onNavigate(Screen.TrendDetail) },
        )
        Spacer(Modifier.height(24.dp))

        Text(
            text = "EXPLORE",
            color = TextTertiary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
        )
        Spacer(Modifier.height(12.dp))
        NavCard("This Year", "Month-by-month, this year") { onNavigate(Screen.ThisYear) }
        Spacer(Modifier.height(12.dp))
        NavCard("All-Time", "1925 → today · the long view") { onNavigate(Screen.AllTime) }
        Spacer(Modifier.height(12.dp))
        NavCard("Forecast", "Where the trend points next") { onNavigate(Screen.Forecast) }
        Spacer(Modifier.height(12.dp))
        NavCard("Jewellery Calculator", "Shop price · making + GST") { onNavigate(Screen.Calculator) }
        Spacer(Modifier.height(12.dp))
        NavCard("History", "Browse 2009–2025 archives") { onNavigate(Screen.HistoryYears) }
        Spacer(Modifier.height(20.dp))

        Text(
            text = purity.caratLabel + " gold  ·  Source: keralagold.com" +
                if (purity == Purity.K24) "  ·  24K derived at 24/22" else "",
            color = TextTertiary,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Header(date: String, session: String?, dayStatus: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Kerala Gold",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Live gold rate",
                color = TextSecondary,
                fontSize = 13.sp,
            )
        }
        DatePill(date = date, session = session, dayStatus = dayStatus)
    }
}

@Composable
private fun DatePill(date: String, session: String?, dayStatus: String) {
    Column(
        horizontalAlignment = Alignment.End,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(GoldSoft)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(Gold)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = dayStatus + (session?.let { " · $it" } ?: ""),
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = formatDisplayDate(date),
            color = TextSecondary,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun HeroCard(
    rate: Int,
    change: Int,
    purity: Purity,
    onPurityChange: (Purity) -> Unit,
) {
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "PER GRAM · " + purity.label,
                color = TextTertiary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                modifier = Modifier.weight(1f),
            )
            SegmentedToggle(
                options = PURITY_LABELS,
                selectedIndex = purity.ordinal,
                onSelect = { onPurityChange(Purity.entries[it]) },
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "₹" + formatINR(rate),
            color = TextPrimary,
            fontFamily = MonoFont,
            fontSize = 52.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "₹" + formatINR(rate * 8) + " per pavan · 8g",
            color = TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(12.dp))
        TrendChip(rate = rate, change = change)
    }
}

@Composable
private fun TrendChip(rate: Int, change: Int) {
    val previous = rate - change
    val pct = if (previous != 0) change * 100.0 / previous else 0.0
    val arrow = when {
        change > 0 -> "▲"
        change < 0 -> "▼"
        else -> "▬"
    }
    val color = trendColor(change)
    val bg = when {
        change > 0 -> TrendUpBg
        change < 0 -> TrendDownBg
        else -> TrendFlatBg
    }
    val amount = signedRupees(change)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(text = arrow, color = color, fontSize = 11.sp)
        Spacer(Modifier.width(6.dp))
        Text(
            text = "$amount  (${String.format(java.util.Locale.US, "%+.2f", pct)}%)",
            color = color,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = MonoFont,
        )
        Spacer(Modifier.width(6.dp))
        Text(text = "vs last", color = color.copy(alpha = 0.7f), fontSize = 12.sp)
    }
}

@Composable
private fun TrendCard(
    points: List<RatePoint>,
    range: TrendRange,
    onRangeChange: (TrendRange) -> Unit,
    onClick: () -> Unit,
) {
    val rates = points.map { it.rate }
    SurfaceCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = range.title.uppercase(java.util.Locale.US),
                color = TextTertiary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "Details ›",
                color = Gold,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(12.dp))
        TrendRangeToggle(range = range, onRangeChange = onRangeChange)
        Spacer(Modifier.height(12.dp))
        Sparkline(
            points = rates,
            lineColor = Gold,
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Low ₹" + formatINR(rates.minOrNull() ?: 0),
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "High ₹" + formatINR(rates.maxOrNull() ?: 0),
                color = TextSecondary,
                fontSize = 12.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LoadingState(accent: Color) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
        CircularProgressIndicator(color = accent)
    }
}

@Composable
private fun ErrorState(what: String, accent: Color, onRetry: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(32.dp),
    ) {
        Text(
            text = "Unable to load the $what.\nCheck your connection and try again.",
            color = TextSecondary,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = "Try again",
            color = TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.12f))
                .clickable(onClick = onRetry)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}

/** "+₹125", "-₹55" or "₹0". */
private fun signedRupees(change: Int): String =
    (if (change > 0) "+" else if (change < 0) "-" else "") + "₹" + formatINR(change.absoluteValue)

private fun trendColor(change: Int): Color = when {
    change > 0 -> TrendUp
    change < 0 -> TrendDown
    else -> TrendFlat
}
