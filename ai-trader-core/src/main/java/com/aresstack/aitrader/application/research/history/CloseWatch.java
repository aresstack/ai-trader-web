package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Compares two statements about the same close: the stored daily bar, and the day before as the running quote gives it.
 * Where they lie far apart, a split is missing or a price belongs to something else. Then every figure derived from the
 * bars is wrong, so the log says it, once per share and day.
 */
public final class CloseWatch {
    /** Closing auctions, late trades and dividends explain less. */
    private static final double TOLERANCE = 0.05;
    /** Ahead of the opening a quote may still state the close of the day before the last one. */
    private static final int LAST_DAYS = 3;
    private static final System.Logger LOG = System.getLogger(CloseWatch.class.getName());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** @param last the newest days that were over when they were read, oldest first */
    private record Share(String isin, String name, HomeMarket market, List<DailyBar> last) { }

    private final Map<ListingId, Share> shares = new ConcurrentHashMap<>();
    /** The trading day of the last quote that was compared, by listing. */
    private final Map<ListingId, LocalDate> compared = new ConcurrentHashMap<>();

    /** Looks at every series the source answers for from now on. */
    public CloseWatch(CachedDailyHistory history) {
        history.onChecked((market, series, change) -> {
            LocalDate finished = SessionTimes.lastFinalDay(market, series.checkedAt());
            shares.put(series.listing().id(), new Share(series.isin(), series.name(), market,
                    series.recent(LAST_DAYS + 1).stream().filter(bar -> !bar.session().isAfter(finished)).toList()));
        });
    }

    /** Takes every quote of the application, on any thread. */
    public void quoted(MarketDataSnapshot quote) {
        ListingId listing = quote.listing().id();
        Share share = shares.get(listing);
        Instant at = quote.last().map(MarketDataSnapshot.Quote::time).orElse(null);
        BigDecimal stated = quote.previousClose().filter(close -> close.signum() > 0).orElse(null);
        if (share == null || at == null || stated == null) return;
        LocalDate day = at.atZone(share.market().zone()).toLocalDate();
        if (day.equals(compared.get(listing))) return;
        LocalDate before = before(share.market(), day);
        DailyBar stored = share.last().stream().filter(bar -> bar.session().equals(before)).findFirst().orElse(null);
        // That day has not been read yet; a later quote finds it.
        if (stored == null || day.equals(compared.put(listing, day))) return;
        if (share.last().stream().anyMatch(bar -> near(bar.close(), stated))) return;
        LOG.log(System.Logger.Level.WARNING, "Zwei Quellen laufen auseinander: " + share.name() + " (" + share.isin() + ") schloss am "
                + DAY.format(before) + " laut gespeicherten Tageskursen bei " + number(stored.close()) + ", laut Kursanzeige bei " + number(stated)
                + " " + quote.listing().currency() + ".");
    }

    private static LocalDate before(HomeMarket market, LocalDate day) {
        TradingCalendar calendar = SessionTimes.calendar(market);
        LocalDate before = day.minusDays(1);
        while (!calendar.tradingDay(before)) before = before.minusDays(1);
        return before;
    }

    private static boolean near(BigDecimal stored, BigDecimal stated) {
        return Math.abs(stored.doubleValue() / stated.doubleValue() - 1) <= TOLERANCE;
    }

    private static String number(BigDecimal price) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.GERMANY);
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(4);
        return format.format(price);
    }
}
