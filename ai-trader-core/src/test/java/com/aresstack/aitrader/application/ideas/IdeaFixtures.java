package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** Invented shares, prices and sources for the tests of the ideas. */
public final class IdeaFixtures {
    /** A Tuesday; Xetra closed at 17:30. */
    public static final LocalDate TODAY = LocalDate.of(2026, 3, 10);
    public static final Instant EVENING = Instant.parse("2026-03-10T18:00:00Z");

    private IdeaFixtures() {
    }

    public static IdeaSecurity share(String letter, String sector) {
        return new IdeaSecurity("XX000000000" + letter, "demo-" + letter, "DEM" + letter, "Demo " + letter + " AG", "EUR", "de", sector);
    }

    static Clock at(Instant moment) {
        return Clock.fixed(moment, ZoneOffset.UTC);
    }

    /** Trading days up to and including the last one, oldest first; weekends are left out. */
    public static List<LocalDate> sessions(LocalDate last, int count) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = last; days.size() < count; day = day.minusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) days.add(0, day);
        }
        return days;
    }

    public static DailyBar bar(LocalDate day, double open, double high, double low, double close) {
        return new DailyBar(day, d(open), d(high), d(low), d(close), d(500_000));
    }

    public static BigDecimal d(double value) {
        return BigDecimal.valueOf(value);
    }

    /** That many quiet days at one price, ending on a day. */
    public static List<DailyBar> flat(LocalDate last, int count, double price) {
        List<DailyBar> bars = new ArrayList<>();
        for (LocalDate day : sessions(last, count)) bars.add(bar(day, price, price * 1.005, price * 0.995, price));
        return bars;
    }

    public static IdeaReason reason(String source, ReasonOrigin origin, String text, int points) {
        return new IdeaReason(source, origin, text, "Tageskurse", points);
    }

    /** An idea to buy at 100 with the stop at 95 and the target at 112. */
    static TradeIdea idea(String id, IdeaSecurity security, Instant at, LocalDate session, Horizon horizon) {
        return new TradeIdea(id, security, horizon, at, session, d(100), PriceLevels.of(100, 95, 112), "",
                List.of(reason("ruecksetzer", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend", 30)), List.of(), "Schluss unter 95 €", List.of(),
                null, List.of("ruecksetzer"), TradeIdea.RULES, List.of(), List.of());
    }

    static Candidate lead(String source, IdeaSecurity security, int points, PriceLevels levels) {
        return Candidate.lead(source, security, IdeaDirection.RISING, Horizon.WEEKS).levels(levels).lapses("Schluss unter dem Stopp")
                .because(reason(source, ReasonOrigin.CHART, "Grund aus " + source, points)).build();
    }

    static Candidate support(String source, IdeaSecurity security, ReasonOrigin origin, int points) {
        return Candidate.support(source, security, IdeaDirection.RISING).because(reason(source, origin, "Stütze aus " + source, points)).build();
    }

    /** A source that proposes what it was told to. */
    static IdeaSource source(String id, IdeaSource.Stage stage, List<Candidate> found) {
        return source(id, stage, found, 0);
    }

    /** @param cases how many its figures rest on */
    static IdeaSource source(String id, IdeaSource.Stage stage, List<Candidate> found, long cases) {
        return new IdeaSource() {
            @Override public long basis() {
                return cases;
            }

            @Override public String id() {
                return id;
            }

            @Override public String name() {
                return "Quelle " + id;
            }

            @Override public String description() {
                return "Erfunden für den Test.";
            }

            @Override public Stage stage() {
                return stage;
            }

            @Override public Search begin(IdeaRun run) {
                return () -> found;
            }
        };
    }

    /** Markets held in memory; bars can be changed between two runs. */
    public static class Markets implements IdeaMarkets {
        public final Map<String, List<DailyBar>> bars = new HashMap<>();
        final Map<String, IdeaSecurity> securities = new LinkedHashMap<>();
        public List<DailyBar> index = List.of();
        double turnoverFactor = 1;

        public Markets with(IdeaSecurity security, List<DailyBar> days) {
            securities.put(security.key(), security);
            bars.put(security.key(), days);
            return this;
        }

        @Override public List<Market> choices() {
            return List.of(new Market("demo", "Demo-Index", "de"));
        }

        @Override public List<IdeaSecurity> securities(IdeaPreferences preferences) {
            return List.copyOf(securities.values());
        }

        @Override public Optional<Bars> bars(IdeaSecurity security) {
            return Optional.ofNullable(bars.get(security.key())).map(days -> new Bars(days, true));
        }

        @Override public List<DailyBar> index(String homeMarket) {
            return index;
        }
    }

    /** The typical product of a kind as if somebody issued it: Demobank. */
    public static IdeaProduct issued(TraderProfile.Product kind, TypicalProducts.Need need, String wkn) {
        IdeaProduct typical = TypicalProducts.of(kind, need).orElseThrow();
        DerivativeTerms terms = typical.terms();
        DerivativeTerms real = new DerivativeTerms(new InstrumentRef("", wkn, "XX0000" + wkn, "Demo " + wkn), terms.type(), terms.underlying(), terms.underlyingCurrency(),
                terms.settlementCurrency(), terms.strike(), terms.cap(), terms.barrier(), terms.ratio(), terms.valuationDate(), terms.maturity(), null, false, false, "Demobank",
                Set.of(), "Demo", null, terms.certificate());
        return new IdeaProduct(kind, real, typical.euros(), typical.volatility(), typical.rate(), typical.day(), typical.share(), typical.price(), typical.spread(), typical.until(),
                0, 0).aimedAt(need.levels());
    }

    /** A share that usually fluctuated so much during the last twelve months, as a fraction a year; at its wildest a fifth more. */
    public static VolatilityProfile usually(double fluctuation) {
        return new VolatilityProfile("XX000000000A", TODAY, Stream.of(20, 60, 120).map(sessions -> new VolatilityProfile.Span(sessions, fluctuation * 1.1,
                fluctuation * 0.8, fluctuation, fluctuation * 1.2, 0.7, 230)).toList());
    }

    /** Lets everything run. */
    static final PositionAdvisor PATIENT = (HeldPosition position, Optional<IdeaStock> stock, List<com.aresstack.aitrader.domain.ideas.IdeaDate> dates) ->
            new PositionAdvice(position, stock.isEmpty() ? PositionAdvice.Action.UNKNOWN : PositionAdvice.Action.LET_RUN,
                    stock.isEmpty() ? "Keine Tageskurse bekannt." : "Der Trend trägt.", List.of(), List.of(), null,
                    stock.flatMap(IdeaStock::price).orElse(null), stock.flatMap(IdeaStock::priceDay).orElse(null), dates);

    static TradeIdeas ideas(Clock clock, IdeaStore store, IdeaMarkets markets, IdeaFacts facts, List<IdeaSource> sources) {
        return new TradeIdeas(new TradeIdeas.Parts(clock, store, markets, facts, IdeaPlanner.none(), PATIENT, sources,
                IdeaProducts.none(), () -> IdeaPreferences.of(List.of("demo")), List::of, id -> TradeIdea.RULES.equals(id) ? "Programm" : "Berater " + id));
    }
}
