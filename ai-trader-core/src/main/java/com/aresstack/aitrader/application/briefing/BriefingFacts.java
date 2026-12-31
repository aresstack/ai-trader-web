package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Everything a page about one security is made of, as far as it is known at the moment. Each part comes
 * from its own source and in its own time; what is known stays while it is read again. Immutable.
 */
public final class BriefingFacts {
    /** One kind of information with the type it comes in. */
    public static final class Part<T> {
        private final String label;

        private Part(String label) {
            this.label = label;
        }

        /** What is read, in words for the user, e.g. "Nachrichten". */
        public String label() {
            return label;
        }

        @Override public String toString() {
            return label;
        }
    }

    /** Daily prices at the home market. */
    public static final Part<DailySeries> PRICES = new Part<>("Kurse");
    /** Daily prices of the index the security is compared with. */
    public static final Part<Compared> MARKET = new Part<>("Vergleichsindex");
    /** The industry and the similar companies, each with prices and figures as far as they are known. */
    public static final Part<Neighbourhood> PEERS = new Part<>("Ähnliche Werte");
    /** Every stored snapshot of the company's figures. */
    public static final Part<List<SecurityFundamentals>> COMPANY = new Part<>("Geschäftszahlen");
    public static final Part<AnalystOpinions> ANALYSTS = new Part<>("Analysten");
    public static final Part<List<InsiderRecord>> INSIDERS = new Part<>("Insidergeschäfte");
    /** Headlines about the security, ranked. */
    public static final Part<List<NewsRanking.Ranked>> NEWS = new Part<>("Nachrichten");
    public static final Part<List<CalendarEntry>> CALENDAR = new Part<>("Termine");
    /** The former reports of the company and what they did to its price, from every source the program has. */
    public static final Part<EarningsRecord> REPORTS = new Part<>("Frühere Berichte");
    /** What goes on in the world and reaches the company. */
    public static final Part<WorldAround> WORLD = new Part<>("Weltlage");
    /** An index: its members and how each of them moved. */
    public static final Part<IndexPulse> MEMBERS = new Part<>("Zusammensetzung");
    /** A fund: what it holds and costs. */
    public static final Part<EtfMasterFacts> FUND = new Part<>("Fondsdaten");
    /** A derivative: how the product stands. */
    public static final Part<ProductState> PRODUCT = new Part<>("Produktdaten");

    /** An index with its prices. */
    public record Compared(String isin, String name, DailySeries series) {
    }

    /** @param figures null when nothing is stored about this company */
    public record Neighbour(String isin, String name, DailySeries series, com.aresstack.aitrader.application.fundamentals.CompanyFigures figures) {
    }

    /** @param industry empty when unknown */
    public record Neighbourhood(String industry, List<Neighbour> neighbours) {
        public Neighbourhood {
            industry = industry == null ? "" : industry;
            neighbours = neighbours == null ? List.of() : List.copyOf(neighbours);
        }
    }

    /**
     * @param value   null when nothing is known yet
     * @param loading true while a source is being asked
     * @param problem why the last attempt brought nothing, in words for the user; empty when it went well
     * @param at      when the value was read; null when unknown
     */
    public record Fact<T>(T value, boolean loading, String problem, Instant at) {
        public Fact {
            problem = problem == null ? "" : problem;
        }

        public boolean known() {
            return value != null;
        }
    }

    private static final Fact<?> NOTHING = new Fact<>(null, false, "", null);
    private static final BriefingFacts EMPTY = new BriefingFacts(Map.of());
    private final Map<Part<?>, Fact<?>> facts;

    private BriefingFacts(Map<Part<?>, Fact<?>> facts) {
        this.facts = facts;
    }

    public static BriefingFacts none() {
        return EMPTY;
    }

    @SuppressWarnings("unchecked") // the only way in is with(part, value) with the part's own type
    public <T> Fact<T> fact(Part<T> part) {
        return (Fact<T>) facts.getOrDefault(part, NOTHING);
    }

    public <T> Optional<T> value(Part<T> part) {
        return Optional.ofNullable(fact(part).value());
    }

    /** A list, empty when nothing is known. */
    public <E> List<E> list(Part<List<E>> part) {
        return value(part).orElse(List.of());
    }

    public <T> BriefingFacts with(Part<T> part, T value, Instant at) {
        return set(part, new Fact<>(value, false, "", at));
    }

    /** What was known stays; it is only being read again. */
    public <T> BriefingFacts loading(Part<T> part) {
        Fact<T> before = fact(part);
        return set(part, new Fact<>(before.value(), true, "", before.at()));
    }

    /** A value while its source is still being asked: what was stored, or a part of the answer. */
    public <T> BriefingFacts partly(Part<T> part, T value, Instant at) {
        return set(part, new Fact<>(value, fact(part).loading(), "", at));
    }

    /** The source has said everything it knows. */
    public <T> BriefingFacts finished(Part<T> part) {
        Fact<T> before = fact(part);
        return set(part, new Fact<>(before.value(), false, "", before.at()));
    }

    /** The source brought nothing; what was known before stays. */
    public <T> BriefingFacts failed(Part<T> part, String problem) {
        Fact<T> before = fact(part);
        return set(part, new Fact<>(before.value(), false, problem, before.at()));
    }

    private BriefingFacts set(Part<?> part, Fact<?> fact) {
        Map<Part<?>, Fact<?>> next = new HashMap<>(facts);
        next.put(part, fact);
        return new BriefingFacts(Map.copyOf(next));
    }

    /** True while any of the parts is being read. */
    public boolean loading() {
        return facts.values().stream().anyMatch(Fact::loading);
    }

    public boolean loadingAny(Part<?>... parts) {
        for (Part<?> part : parts) if (fact(part).loading()) return true;
        return false;
    }
}
