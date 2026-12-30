package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * Columns a quote table can show for one watchlist entry, independent of any UI toolkit.
 *
 * <p>Each column extracts a comparable raw value (text, number or time) from the entry and the
 * latest market data snapshot. A missing value is {@code null}: the provider did not deliver it,
 * or no snapshot has arrived yet. Presentation and formatting stay with the frontend.
 */
public enum QuoteColumn {
    NAME("Instrument", "Name des Instruments", Kind.TEXT, true, 104,
            (entry, snapshot) -> entry.instrumentName()),
    WKN("WKN", "Wertpapierkennnummer", Kind.TEXT, false, 64, (entry, snapshot) -> text(entry.wkn())),
    ISIN("ISIN", "International Securities Identification Number", Kind.TEXT, false, 108,
            (entry, snapshot) -> text(entry.isin())),
    EXCHANGE("Börse", "Kürzel des Handelsplatzes", Kind.TEXT, true, 50,
            (entry, snapshot) -> text(entry.listing().exchangeId())),
    VENUE("Handelsplatz", "Name des Handelsplatzes", Kind.TEXT, false, 96,
            (entry, snapshot) -> text(entry.listing().venue())),
    LAST("Letzter", "Letzter Kurs", Kind.PRICE, true, 80,
            (entry, snapshot) -> price(snapshot == null ? Optional.empty() : snapshot.last())),
    CHANGE("+/-", "Veränderung zum Vortag", Kind.CHANGE, false, 64, (entry, snapshot) -> change(snapshot)),
    CHANGE_PERCENT("%", "Veränderung zum Vortag in Prozent", Kind.CHANGE, true, 60,
            (entry, snapshot) -> changePercent(snapshot)),
    BID("Geld", "Geldkurs (Bid)", Kind.PRICE, false, 80,
            (entry, snapshot) -> price(snapshot == null ? Optional.empty() : snapshot.bid())),
    BID_SIZE("G-Menge", "Stückzahl zum Geldkurs", Kind.SIZE, false, 60,
            (entry, snapshot) -> size(snapshot == null ? Optional.empty() : snapshot.bid())),
    ASK("Brief", "Briefkurs (Ask)", Kind.PRICE, false, 80,
            (entry, snapshot) -> price(snapshot == null ? Optional.empty() : snapshot.ask())),
    ASK_SIZE("B-Menge", "Stückzahl zum Briefkurs", Kind.SIZE, false, 60,
            (entry, snapshot) -> size(snapshot == null ? Optional.empty() : snapshot.ask())),
    SPREAD("Spread %", "Abstand zwischen Geld und Brief in Prozent des Briefkurses", Kind.PERCENT, false, 76,
            (entry, snapshot) -> spreadPercent(snapshot)),
    HIGH("Hoch", "Tageshoch", Kind.PRICE, false, 80, (entry, snapshot) -> value(snapshot, MarketDataSnapshot::high)),
    LOW("Tief", "Tagestief", Kind.PRICE, false, 80, (entry, snapshot) -> value(snapshot, MarketDataSnapshot::low)),
    OPEN("Eröffnung", "Eröffnungskurs", Kind.PRICE, false, 80,
            (entry, snapshot) -> value(snapshot, MarketDataSnapshot::open)),
    PREVIOUS_CLOSE("Vortag", "Schlusskurs des Vortags", Kind.PRICE, false, 80,
            (entry, snapshot) -> value(snapshot, MarketDataSnapshot::previousClose)),
    VOLUME("Volumen", "Gehandelte Stückzahl heute", Kind.SIZE, false, 80,
            (entry, snapshot) -> value(snapshot, MarketDataSnapshot::dayVolume)),
    TIME("Zeit", "Zeitpunkt des jüngsten Kurses (Letzter, Geld oder Brief)", Kind.TIME, false, 60, (entry, snapshot) -> time(snapshot)),
    CURRENCY("Währung", "Handelswährung", Kind.TEXT, false, 60, (entry, snapshot) -> text(entry.listing().currency())),
    ALERT("Alarm", "Nächste Kursmarke mit Alarm", Kind.TEXT, false, 90, (entry, snapshot) -> null);

    /** How a frontend should align and format the raw value. */
    public enum Kind { TEXT, PRICE, SIZE, CHANGE, PERCENT, TIME }

    private final String label;
    private final String description;
    private final Kind kind;
    private final boolean defaultVisible;
    private final double defaultWidth;
    private final BiFunction<WatchlistEntry, MarketDataSnapshot, Object> extractor;

    QuoteColumn(String label, String description, Kind kind, boolean defaultVisible, double defaultWidth,
                BiFunction<WatchlistEntry, MarketDataSnapshot, Object> extractor) {
        this.label = label;
        this.description = description;
        this.kind = kind;
        this.defaultVisible = defaultVisible;
        this.defaultWidth = defaultWidth;
        this.extractor = extractor;
    }

    public String label() { return label; }
    public String description() { return description; }
    public Kind kind() { return kind; }
    public boolean defaultVisible() { return defaultVisible; }
    public double defaultWidth() { return defaultWidth; }

    /** The name column identifies the row, cannot be hidden and fills the width the others leave. */
    public boolean hideable() {
        return this != NAME;
    }

    /** Whether the value changes with market data, as opposed to static master data. */
    public boolean live() {
        return kind != Kind.TEXT;
    }

    /** Whether the value comes from another part of the application, not from the entry or its price. */
    public boolean supplied() {
        return this == ALERT;
    }

    /** Stable identifier used in stored layouts. */
    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public static Optional<QuoteColumn> parse(String id) {
        if (id == null) return Optional.empty();
        for (QuoteColumn column : values()) if (column.id().equalsIgnoreCase(id.trim())) return Optional.of(column);
        return Optional.empty();
    }

    /**
     * Raw value for sorting and display: {@link String}, {@link BigDecimal} or {@link Instant},
     * or {@code null} when not available.
     */
    public Object value(WatchlistEntry entry, MarketDataSnapshot snapshot) {
        return extractor.apply(entry, snapshot);
    }

    /** Order raw values of one column; missing values always sort last. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static int compare(Object left, Object right) {
        if (left == null) return right == null ? 0 : 1;
        if (right == null) return -1;
        if (left instanceof String a && right instanceof String b) return String.CASE_INSENSITIVE_ORDER.compare(a, b);
        if (left instanceof Comparable a && left.getClass().equals(right.getClass())) return a.compareTo(right);
        return left.toString().compareTo(right.toString());
    }

    /**
     * Order raw values in the chosen direction; missing values stay last in both directions, so a
     * descending sort does not bring the empty cells to the top.
     */
    public static java.util.Comparator<Object> order(boolean ascending) {
        return (left, right) -> {
            if (left == null || right == null) return compare(left, right);
            int result = compare(left, right);
            return ascending ? result : -result;
        };
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static BigDecimal price(Optional<Quote> quote) {
        return quote.map(Quote::price).orElse(null);
    }

    private static BigDecimal size(Optional<Quote> quote) {
        return quote.map(Quote::size).orElse(null);
    }

    private static BigDecimal value(MarketDataSnapshot snapshot,
                                    java.util.function.Function<MarketDataSnapshot, Optional<BigDecimal>> field) {
        return snapshot == null ? null : field.apply(snapshot).orElse(null);
    }

    private static BigDecimal change(MarketDataSnapshot snapshot) {
        if (snapshot == null || snapshot.last().isEmpty() || snapshot.previousClose().isEmpty()) return null;
        return snapshot.last().get().price().subtract(snapshot.previousClose().get());
    }

    private static BigDecimal changePercent(MarketDataSnapshot snapshot) {
        BigDecimal change = change(snapshot);
        if (change == null || snapshot.previousClose().get().signum() == 0) return null;
        return change.multiply(BigDecimal.valueOf(100)).divide(snapshot.previousClose().get(), MathContext.DECIMAL64);
    }

    private static BigDecimal spreadPercent(MarketDataSnapshot snapshot) {
        if (snapshot == null || snapshot.bid().isEmpty() || snapshot.ask().isEmpty()) return null;
        BigDecimal ask = snapshot.ask().get().price();
        if (ask.signum() <= 0) return null;
        return ask.subtract(snapshot.bid().get().price()).multiply(BigDecimal.valueOf(100)).divide(ask, MathContext.DECIMAL64);
    }

    /** Time of the most recent quote of any side; the receive time is not a market time. */
    private static Instant time(MarketDataSnapshot snapshot) {
        if (snapshot == null) return null;
        Instant latest = null;
        for (Optional<Quote> quote : java.util.List.of(snapshot.last(), snapshot.bid(), snapshot.ask())) {
            Instant time = quote.map(Quote::time).orElse(null);
            if (time != null && (latest == null || time.isAfter(latest))) latest = time;
        }
        return latest;
    }
}
