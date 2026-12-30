package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Where a report reads: the same prices, depot and services every window uses, so it says nothing a window would show
 * otherwise. Everything is asked anew for each report.
 *
 * @param venues     the venue the user prefers where a security has several
 * @param watchlists the user's lists; one that follows an index does not count, because nobody chose its members
 * @param practising whether the chosen depot is the practice account
 * @param connected  whether the broker answers at the moment
 * @param companies  the members of the collected indexes; may give null
 * @param indexes    the indexes a report tells of, the most important of each region first
 * @param closes     their daily closes
 * @param early      prices before a home market has opened
 * @param headlines  the broker's headlines since a moment
 * @param ratings    what analysts said about a share, by its ISIN, as far as it was read before
 * @param identified completes a security the broker names without its ISIN
 * @param ideas      the program's own trade ideas; empty while there are none
 * @param source     who the prices are from, e.g. "comdirect"
 * @param zone       the zone the reader lives in
 */
public record DailyDesk(MarketOverview overview, ListingPreference venues, Supplier<List<Watchlist>> watchlists, BooleanSupplier practising,
                        BooleanSupplier connected, Supplier<MarketMap> companies, List<LeadIndex> indexes, IndexCloses closes, Early early,
                        Function<Instant, List<NewsHeadline>> headlines, Function<String, List<AnalystRating>> ratings, UnaryOperator<Instrument> identified,
                        Supplier<Optional<TradeIdeas>> ideas, String source, ResearchServices services, ZoneId zone) {
    /** Daily closes of an index. Blocks; empty when the source does not know it. */
    @FunctionalInterface
    public interface IndexCloses {
        Optional<DailySeries> of(LeadIndex index, int sessions);
    }

    /** What is paid before a home market has opened. Blocks; empty when nobody quotes it today. */
    public interface Early {
        /** @param close the last official close */
        Optional<DailyInputs.Ahead> index(LeadIndex index, BigDecimal close);

        /**
         * An American share at a German exchange, in euros.
         *
         * @param close    the last close in New York
         * @param currency its currency
         */
        Optional<DailyInputs.Ahead> share(Instrument share, BigDecimal close, String currency);

        static Early none() {
            return new Early() {
                @Override public Optional<DailyInputs.Ahead> index(LeadIndex index, BigDecimal close) { return Optional.empty(); }
                @Override public Optional<DailyInputs.Ahead> share(Instrument share, BigDecimal close, String currency) { return Optional.empty(); }
            };
        }
    }

    /** The indexes whose names stand for a market. */
    public static List<LeadIndex> worldIndexes() {
        return List.of(new LeadIndex("US", "S&P 500", "US6488151084", ""), new LeadIndex("US", "Nasdaq 100", "US6311011026", ""), new LeadIndex("US", "Dow Jones", "US2605661048", ""),
                new LeadIndex("DE", "DAX", "DE0008469008", ""), new LeadIndex("EU", "Euro Stoxx 50", "EU0009658145", ""), new LeadIndex("JP", "Nikkei 225", "JP9010C00002", ""),
                new LeadIndex("HK", "Hang Seng", "HK0000004322", ""));
    }
}
