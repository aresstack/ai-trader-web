package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Prices before a home market opens, from the broker: a bank quotes the great indexes around the clock, and German
 * exchanges trade American shares from early in the morning. A price of yesterday is never told as one of today.
 */
public final class EarlyQuotes implements DailyDesk.Early {
    /** The indications of Société Générale by the index they follow; the broker lists them like indexes of their own. */
    private static final Map<String, String> INDICATIONS = Map.of("DE0008469008", "DE000GVEDAX4", "US6488151084", "DE000GVESPX0",
            "US6311011026", "DE000GVENDX7", "US2605661048", "DE000GVEDJI6");
    private static final String BANK = "Indikation der Société Générale";

    private final MarketOverview overview;
    private final ListingPreference venues;
    private final ResearchServices services;
    private final Clock clock;

    public EarlyQuotes(MarketOverview overview, ListingPreference venues, ResearchServices services, Clock clock) {
        this.overview = overview;
        this.venues = venues;
        this.services = services;
        this.clock = clock;
    }

    private record Price(BigDecimal value, Instant at) {
    }

    @Override public Optional<DailyInputs.Ahead> index(LeadIndex index, BigDecimal close) {
        String indication = INDICATIONS.get(index.isin());
        DailyHistory history = services.find(DailyHistory.class).orElse(null);
        if (indication == null || history == null) return Optional.empty();
        return history.series(indication, index.name() + " (Indikation)", Subject.INDEXES, 2)
                .flatMap(series -> today(overview.marketData(series.listing())))
                .flatMap(price -> Optional.ofNullable(DayMove.percent(close, price.value())).map(percent -> new DailyInputs.Ahead(price.value(), percent, BANK, price.at())));
    }

    @Override public Optional<DailyInputs.Ahead> share(Instrument share, BigDecimal close, String currency) {
        List<Listing> german = overview.listings(share).stream().filter(listing -> "EUR".equalsIgnoreCase(listing.currency())).toList();
        Listing listing = venues.choose(share, german).or(() -> HomeMarket.GERMANY.choose(german)).orElse(null);
        if (listing == null) return Optional.empty();
        MarketDataSnapshot quote = overview.marketData(listing);
        return today(quote).flatMap(price -> Optional.ofNullable(percent(price.value(), quote, close, currency))
                .map(percent -> new DailyInputs.Ahead(price.value(), percent, listing.venue(), price.at())));
    }

    /**
     * Against the close in New York, converted at the running rate of the dollar. Without one the exchange's own close of the
     * day before has to do; it is a little older where that exchange closed before New York.
     */
    private Double percent(BigDecimal euros, MarketDataSnapshot quote, BigDecimal close, String currency) {
        Optional<ExchangeRate> rate = currency.isBlank() ? Optional.empty()
                : services.findOr(CurrencyRates.class, CurrencyRates.none()).rate("EUR", currency).filter(found -> found.kind() == ExchangeRate.Kind.QUOTED);
        if (close != null && rate.isPresent()) return DayMove.percent(close, rate.get().convert(euros));
        return DayMove.percent(quote.previousClose().orElse(null), euros);
    }

    /** The last trade when it is from today, else the middle of what is bid and asked. */
    private Optional<Price> today(MarketDataSnapshot quote) {
        Optional<Price> last = quote.last().filter(this::today).map(trade -> new Price(trade.price(), trade.time()));
        if (last.isPresent()) return last;
        MarketDataSnapshot.Quote bid = quote.bid().filter(this::today).orElse(null);
        MarketDataSnapshot.Quote ask = quote.ask().filter(this::today).orElse(null);
        return bid == null || ask == null ? Optional.empty() : Optional.of(new Price(bid.price().add(ask.price()).divide(BigDecimal.TWO, MathContext.DECIMAL64), bid.time()));
    }

    private boolean today(MarketDataSnapshot.Quote quote) {
        LocalDate day = quote.time() == null ? null : quote.time().atZone(HomeMarket.GERMANY.zone()).toLocalDate();
        return quote.price().signum() > 0 && LocalDate.now(clock.withZone(HomeMarket.GERMANY.zone())).equals(day);
    }
}
