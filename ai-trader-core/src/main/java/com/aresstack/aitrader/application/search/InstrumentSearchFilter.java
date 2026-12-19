package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeSet;

/**
 * Optional narrowing of instrument search hits by search field, instrument type and exchange.
 *
 * <p>The filter is applied locally to the instruments the provider search already resolved.
 * The broker search itself stays unfiltered: its type parameter ({@code instrumentTypeIds})
 * has no documented value range, so hits the provider did not resolve (unresolved or omitted
 * because of the result limit) are never checked. {@link Outcome#unchecked()} reports them so
 * that a view can say so instead of implying a complete filtered result.
 *
 * @param field      search field the query has to match; {@link Field#ALL} leaves matching
 *                   to the provider
 * @param type       instrument type as shown in search results; empty for any type
 * @param exchangeId exchange id an instrument has to be listed on; empty for any exchange
 */
public record InstrumentSearchFilter(Field field, String type, String exchangeId) {
    /** No restriction: every resolved hit is kept. */
    public static final InstrumentSearchFilter NONE = new InstrumentSearchFilter(Field.ALL, "", "");

    /** Search fields that a query can be restricted to. */
    public enum Field {
        ALL("Alle Felder"), NAME("Name"), WKN("WKN"), ISIN("ISIN"), SYMBOL("Symbol");

        private final String label;

        Field(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public InstrumentSearchFilter {
        field = field == null ? Field.ALL : field;
        type = type == null ? "" : type.strip();
        exchangeId = exchangeId == null ? "" : exchangeId.strip();
    }

    public InstrumentSearchFilter withField(Field value) {
        return new InstrumentSearchFilter(value, type, exchangeId);
    }

    public InstrumentSearchFilter withType(String value) {
        return new InstrumentSearchFilter(field, value, exchangeId);
    }

    public InstrumentSearchFilter withExchange(String value) {
        return new InstrumentSearchFilter(field, type, value);
    }

    /** Number of restrictions in effect. */
    public int activeCount() {
        return (field == Field.ALL ? 0 : 1) + (type.isEmpty() ? 0 : 1) + (exchangeId.isEmpty() ? 0 : 1);
    }

    public boolean isActive() {
        return activeCount() > 0;
    }

    /** Whether one instrument passes every active restriction for the given query. */
    public boolean matches(Instrument instrument, String query) {
        Objects.requireNonNull(instrument, "instrument");
        if (!type.isEmpty() && !type.equalsIgnoreCase(instrument.type())) return false;
        if (!exchangeId.isEmpty() && exchanges(instrument).stream().noneMatch(exchangeId::equalsIgnoreCase)) {
            return false;
        }
        return matchesField(instrument, query == null ? "" : query.strip());
    }

    /** Narrow a provider result; the provider order is kept. */
    public Outcome apply(InstrumentSearchResult result, String query) {
        InstrumentSearchResult source = result == null ? InstrumentSearchResult.of(List.of()) : result;
        List<Instrument> kept = new ArrayList<>();
        for (Instrument instrument : source.instruments()) if (matches(instrument, query)) kept.add(instrument);
        return new Outcome(this, source, kept);
    }

    /** Distinct non-empty instrument types of the given hits, sorted for display. */
    public static List<String> types(List<Instrument> instruments) {
        TreeSet<String> values = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Instrument instrument : instruments) if (!instrument.type().isBlank()) values.add(instrument.type());
        return List.copyOf(values);
    }

    /** Distinct exchange ids of the given hits, sorted for display. */
    public static List<String> exchanges(List<Instrument> instruments) {
        TreeSet<String> values = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Instrument instrument : instruments) values.addAll(exchanges(instrument));
        return List.copyOf(values);
    }

    private static List<String> exchanges(Instrument instrument) {
        if (!instrument.exchangeIds().isEmpty()) return instrument.exchangeIds();
        // Providers without exchange ids only report a comma separated venue text.
        List<String> values = new ArrayList<>();
        for (String part : instrument.venue().split(",")) if (!part.isBlank()) values.add(part.strip());
        return values;
    }

    private boolean matchesField(Instrument instrument, String query) {
        if (field == Field.ALL || query.isEmpty()) return true;
        return switch (field) {
            case NAME -> containsAllWords(instrument.name(), query);
            case WKN -> containsCompact(instrument.wkn(), query);
            case ISIN -> containsCompact(instrument.isin(), query);
            case SYMBOL -> containsCompact(instrument.symbol(), query);
            case ALL -> true;
        };
    }

    private static boolean containsAllWords(String value, String query) {
        String text = value.toLowerCase(Locale.ROOT);
        for (String word : query.toLowerCase(Locale.ROOT).split("\\s+")) {
            if (!word.isEmpty() && !text.contains(word)) return false;
        }
        return true;
    }

    private static boolean containsCompact(String value, String query) {
        String key = compact(query);
        return !value.isBlank() && compact(value).contains(key);
    }

    private static String compact(String value) {
        return value.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    /**
     * Result of applying a filter to one provider search.
     *
     * @param filter      the filter that was applied
     * @param source      the unfiltered provider result
     * @param instruments the hits that passed the filter, in provider order
     */
    public record Outcome(InstrumentSearchFilter filter, InstrumentSearchResult source, List<Instrument> instruments) {
        public Outcome {
            instruments = List.copyOf(instruments);
        }

        /** Hits the provider resolved and the filter could check. */
        public int checked() {
            return source.instruments().size();
        }

        /** Hits the filter could not check because the provider did not resolve them. */
        public int unchecked() {
            return source.unresolvedIds().size() + source.omittedHits();
        }

        /** The provider found hits, but the active filter removed every one of them. */
        public boolean filteredOut() {
            return instruments.isEmpty() && checked() > 0 && filter.isActive();
        }
    }
}
