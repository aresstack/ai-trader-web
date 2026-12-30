package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.research.screener.SymbolMatcher;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;
import demo.ui.fx.BrokerInstruments;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The broker's security for a company the calendar names, for its prices and its chart. A search asks the broker,
 * so what was found is remembered; a company that was not found is asked for again after a while, because the
 * connection may have come up in the meantime.
 */
final class CompanyFinder {
    private static final Duration RETRY = Duration.ofMinutes(3);

    private record Found(Optional<Instrument> instrument, Instant at) {
    }

    private final MarketOverview overview;
    private final Supplier<? extends Collection<OwnValue>> own;
    private final Function<String, String> isinOfTicker;
    private final Clock clock;
    private final Map<String, Found> known = new ConcurrentHashMap<>();

    /**
     * @param overview     null in places without a broker
     * @param own          securities the user holds or watches; they need no search
     * @param isinOfTicker ISIN of a US ticker as far as the application's own lists know it, else empty; may block
     */
    CompanyFinder(MarketOverview overview, Supplier<? extends Collection<OwnValue>> own, Function<String, String> isinOfTicker, Clock clock) {
        this.overview = overview;
        this.own = own;
        this.isinOfTicker = isinOfTicker;
        this.clock = clock;
    }

    private static String key(EventSubject subject) {
        return subject.isin().isEmpty() ? subject.symbol() : subject.isin();
    }

    /** What is known at once; never blocks. */
    Optional<Instrument> known(EventSubject subject) {
        for (OwnValue value : own.get()) {
            // The instrument of an underlying is the product in the depot, not the share.
            if (value.instrument() != null && value.relation() != OwnValue.Relation.UNDERLYING && value.is(subject)) return Optional.of(value.instrument());
        }
        Found found = known.get(key(subject));
        return found == null ? Optional.empty() : found.instrument();
    }

    /** Whether a search has been made lately and brought nothing. */
    boolean missing(EventSubject subject) {
        Found found = known.get(key(subject));
        return found != null && found.instrument().isEmpty() && clock.instant().isBefore(found.at().plus(RETRY));
    }

    /** The broker can be asked now: what was not found without it may be found. */
    void again() {
        known.values().removeIf(found -> found.instrument().isEmpty());
    }

    /** Blocking; empty when the broker does not know the company or the match would be a guess. */
    Optional<Instrument> find(EventSubject subject) {
        Optional<Instrument> before = known(subject);
        if (before.isPresent() || overview == null || missing(subject)) return before;
        Optional<Instrument> found = search(subject);
        known.put(key(subject), new Found(found, clock.instant()));
        return found;
    }

    private Optional<Instrument> search(EventSubject subject) {
        String isin = subject.isin().isEmpty() ? isinOfTicker.apply(subject.symbol()) : subject.isin();
        if (isin != null && !isin.isBlank()) {
            Optional<Instrument> exact = BrokerInstruments.byIsin(overview, isin);
            if (exact.isPresent()) return exact;
        }
        if (subject.symbol().isEmpty()) return Optional.empty();
        ScreenerRow row = new ScreenerRow(1, subject.symbol(), "", subject.name(), null, Map.of());
        for (String query : List.of(subject.symbol(), subject.name())) {
            if (query.isBlank()) continue;
            List<Instrument> hits = overview.findInstruments(query).instruments();
            Optional<SymbolLink> link = SymbolMatcher.match(row, hits, Set.of()).link();
            if (link.isEmpty()) continue;
            Optional<Instrument> hit = hits.stream().filter(candidate -> candidate.id().equals(link.get().instrumentId())).findFirst();
            // German exchanges give the same letters to other companies: the letters alone count for a US security only.
            if (link.get().origin() != SymbolLink.Origin.SYMBOL || hit.map(Instrument::isin).orElse("").startsWith("US")) return hit;
        }
        return Optional.empty();
    }
}
