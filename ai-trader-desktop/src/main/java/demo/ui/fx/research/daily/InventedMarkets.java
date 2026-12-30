package demo.ui.fx.research.daily;

import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.adapter.demo.app.DemoWorldMarkets;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.daily.DailyDesk;
import com.aresstack.aitrader.application.daily.DailyInputs;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.world.LeadIndex;
import com.aresstack.aitrader.domain.world.MarketCentre;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * The great markets of the demo mode. New York and Germany are the two invented indexes every other window shows, Asia
 * is the one of the globe. What is paid before a market opens follows from the day alone, so a report says the same
 * however often it is written.
 */
final class InventedMarkets implements DailyDesk.IndexCloses, DailyDesk.Early {
    private static final String SOURCE = "Demo-Daten";
    /** Nobody has a running price for the markets of the globe: their closes count as read after the day has settled. */
    private static final Duration LAST_WORD = Duration.ofDays(1);
    static final List<LeadIndex> INDEXES = List.of(new LeadIndex("US", DemoIndexes.US_NAME, DemoIndexes.US_ISIN, ""), new LeadIndex("DE", "Demo-Index 12", DemoIndexes.ALL_ISIN, ""),
            new LeadIndex("JP", "Nikkei 225", "JP9010C00002", ""), new LeadIndex("HK", "Hang Seng", "HK0000004322", ""));

    private final ResearchServices services;
    private final Clock clock;
    private final DemoWorldMarkets world;

    InventedMarkets(ResearchServices services, Clock clock) {
        this.services = services;
        this.clock = clock;
        world = new DemoWorldMarkets(clock);
    }

    @Override public Optional<DailySeries> of(LeadIndex index, int sessions) {
        if (index.countryCode().equals("US") || index.countryCode().equals("DE")) {
            return services.find(DailyHistory.class).flatMap(history -> history.series(index.isin(), index.name(), Subject.INDEXES, sessions));
        }
        TradingCalendar calendar = MarketCentres.major().stream().filter(centre -> centre.countryCode().equals(index.countryCode())).findFirst().map(MarketCentre::calendar).orElse(null);
        if (calendar == null) return Optional.empty();
        return world.closes(index, sessions).map(series -> {
            // The globe knows today's close from midnight on; a report must not tell it before the market has opened.
            List<DailyBar> bars = series.closes().stream().filter(day -> !day.session().atTime(calendar.sessionOpen(day.session())).atZone(calendar.zone()).toInstant().isAfter(clock.instant()))
                    .map(day -> new DailyBar(day.session(), null, null, null, day.close(), null)).toList();
            String id = "DEMO-" + index.countryCode();
            return new DailySeries(index.isin(), id, "", index.name(), "", new Listing(new ListingId(id), id, id, index.name(), "PKT", BigDecimal.ONE), true,
                    bars.isEmpty() ? LocalDate.now(clock) : bars.getFirst().session(), bars, clock.instant().plus(LAST_WORD));
        });
    }

    @Override public Optional<DailyInputs.Ahead> index(LeadIndex index, BigDecimal close) {
        return close == null ? Optional.empty() : Optional.of(ahead(index.isin(), close, 0.5));
    }

    @Override public Optional<DailyInputs.Ahead> share(Instrument share, BigDecimal close, String currency) {
        if (close == null) return Optional.empty();
        return services.findOr(CurrencyRates.class, CurrencyRates.none()).rate(currency, "EUR").map(rate -> ahead(share.isin(), rate.convert(close), 1.4));
    }

    /** @param usual how far such a price usually is from the close, in percent */
    private DailyInputs.Ahead ahead(String isin, BigDecimal close, double usual) {
        LocalDate today = clock.instant().atZone(DailyDesks.ZONE).toLocalDate();
        double percent = Math.max(-3 * usual, Math.min(3 * usual, new Random(isin.hashCode() * 31L + today.toEpochDay()).nextGaussian() * usual));
        BigDecimal level = close.multiply(BigDecimal.valueOf(1 + percent / 100)).setScale(2, RoundingMode.HALF_EVEN);
        return new DailyInputs.Ahead(level, percent, SOURCE, clock.instant());
    }
}
