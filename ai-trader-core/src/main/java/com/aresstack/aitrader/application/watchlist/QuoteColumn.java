package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;

/**
 * What a watchlist can show for one value, independent of any UI toolkit.
 *
 * <p>Each column reads one comparable raw value (text, number, time, date or hint) from what is known about the
 * value. A missing one is {@code null}: the provider did not deliver it, or it has not arrived yet. Presentation
 * and formatting stay with the frontend.
 */
public enum QuoteColumn {
    NAME("Name", "Name des Wertpapiers", Kind.TEXT, true, 104, value -> value.entry().instrumentName()),
    WKN("WKN", "Wertpapierkennnummer", Kind.TEXT, false, 64, value -> text(value.entry().wkn())),
    ISIN("ISIN", "International Securities Identification Number", Kind.TEXT, false, 108, value -> text(value.entry().isin())),
    LINE("Verlauf", "Der Kurs als kleine Linie: heute oder die letzten vier Wochen", Kind.PICTURE, true, 72, value -> null),
    EXCHANGE("Börse", "Kürzel des Handelsplatzes", Kind.TEXT, false, 50, value -> text(value.entry().listing().exchangeId())),
    VENUE("Handelsplatz", "Name des Handelsplatzes", Kind.TEXT, false, 96, value -> text(value.entry().listing().venue())),
    LAST("Kurs", "Letzter Kurs", Kind.PRICE, true, 80, value -> price(quote(value, MarketDataSnapshot::last))),
    CHANGE("+/-", "Veränderung zum Vortag", Kind.CHANGE, false, 64, value -> change(value.price())),
    CHANGE_PERCENT("%", "Veränderung zum Vortag in Prozent", Kind.CHANGE, true, 60, value -> changePercent(value.price())),
    BID("Geld", "Geldkurs (Bid)", Kind.PRICE, false, 80, value -> price(quote(value, MarketDataSnapshot::bid))),
    BID_SIZE("G-Menge", "Stückzahl zum Geldkurs", Kind.SIZE, false, 60, value -> size(quote(value, MarketDataSnapshot::bid))),
    ASK("Brief", "Briefkurs (Ask)", Kind.PRICE, false, 80, value -> price(quote(value, MarketDataSnapshot::ask))),
    ASK_SIZE("B-Menge", "Stückzahl zum Briefkurs", Kind.SIZE, false, 60, value -> size(quote(value, MarketDataSnapshot::ask))),
    SPREAD("Spanne %", "Abstand zwischen Geld und Brief in Prozent des Briefkurses", Kind.PERCENT, false, 76,
            value -> spreadPercent(value.price())),
    HIGH("Hoch", "Tageshoch", Kind.PRICE, false, 80, value -> value(value.price(), MarketDataSnapshot::high)),
    LOW("Tief", "Tagestief", Kind.PRICE, false, 80, value -> value(value.price(), MarketDataSnapshot::low)),
    OPEN("Eröffnung", "Eröffnungskurs", Kind.PRICE, false, 80, value -> value(value.price(), MarketDataSnapshot::open)),
    PREVIOUS_CLOSE("Vortag", "Schlusskurs des Vortags", Kind.PRICE, false, 80,
            value -> value(value.price(), MarketDataSnapshot::previousClose)),
    VOLUME("Volumen", "Gehandelte Stückzahl heute", Kind.SIZE, false, 80, value -> value(value.price(), MarketDataSnapshot::dayVolume)),
    VOLUME_RATIO("Volumen ×", "Gehandelte Stückzahl gegen einen üblichen Tag: 2× heißt doppelt so viel", Kind.FACTOR, false, 72,
            Watched::volumeRatio),
    YEAR_RANGE("52 Wochen", "Wo der Kurs zwischen dem Tief (links) und dem Hoch (rechts) der letzten 52 Wochen steht",
            Kind.PICTURE, false, 84, Watched::yearPosition),
    NEXT_DATE("Termin", "Der nächste Termin: Quartalszahlen oder Tag ohne Dividende", Kind.DATE, false, 104,
            value -> value.nextDate().orElse(null)),
    SINCE_ADDED("Seit Aufnahme", "Veränderung, seit der Wert auf der Liste steht", Kind.CHANGE, false, 88, Watched::sinceAdded),
    TIME("Zeit", "Zeitpunkt des jüngsten Kurses (letzter Handel, Geld oder Brief)", Kind.TIME, false, 60, value -> time(value.price())),
    CURRENCY("Währung", "Handelswährung", Kind.TEXT, false, 60, value -> text(value.entry().listing().currency())),
    ALERT("Alarm", "Nächste Kursmarke mit Alarm", Kind.TEXT, false, 90, value -> null),
    WISH("Wunschkurs", "Der Kurs, auf den du wartest, und wie weit es bis dahin noch ist. Ein Klick trägt ihn ein, die Glocke setzt einen Alarm darauf",
            Kind.PRICE, true, 112, value -> value.wish().orElse(null)),
    NOTE("Notiz", "Deine Notiz zu dem Wert. Ein Klick schreibt oder ändert sie", Kind.TEXT, true, 150, value -> text(value.own().note())),
    /** Only to sort by, never shown: how far a price moved, whatever the direction. */
    MOVE("Bewegung", "Veränderung zum Vortag, egal in welche Richtung", Kind.PERCENT, false, 60, value -> {
        BigDecimal change = changePercent(value.price());
        return change == null ? null : change.abs();
    }),
    /** Only to sort by, never shown: the hints that ask for attention today. All other values keep the user's order. */
    URGENT("Wichtigkeit", "Zuerst die Werte, die heute Aufmerksamkeit brauchen", Kind.HINT, false, 60,
            value -> value.hint().filter(WatchHint::attention).orElse(null));

    /** How a frontend should align and format the raw value. */
    public enum Kind { TEXT, PRICE, SIZE, CHANGE, PERCENT, FACTOR, TIME, DATE, HINT, PICTURE }

    private final String label;
    private final String description;
    private final Kind kind;
    private final boolean defaultVisible;
    private final double defaultWidth;
    private final Function<Watched, Object> extractor;

    QuoteColumn(String label, String description, Kind kind, boolean defaultVisible, double defaultWidth,
                Function<Watched, Object> extractor) {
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

    /** Whether it tells which value a row is about; one of these columns always stays, whatever the user hides. */
    public boolean names() {
        return this == NAME || this == WKN || this == ISIN;
    }

    /**
     * Whether it is for what the user writes himself. As long as he has written nothing it takes no room; then it is there by
     * itself, unless he has switched it off.
     */
    public boolean personal() {
        return this == WISH || this == NOTE;
    }

    /** Whether a table can show it; the others only decide an order. */
    public boolean shown() {
        return this != MOVE && this != URGENT;
    }

    /** Whether a list can be sorted by it; a line of prices has no order. */
    public boolean sortable() {
        return this != LINE;
    }

    /** Whether the value changes with market data, as opposed to static master data. */
    public boolean live() {
        return switch (kind) {
            case TEXT, DATE -> false;
            default -> true;
        };
    }

    /** Whether the value comes from another part of the application, not from what is known about the value here. */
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
     * Raw value for sorting and display: {@link String}, {@link BigDecimal}, {@link Instant}, {@link NextDate}, {@link WishWay}
     * or {@link WatchHint}, or {@code null} when not available.
     */
    public Object value(Watched value) {
        return extractor.apply(value);
    }

    /** The raw value as far as the entry and its price alone tell it. */
    public Object value(WatchlistEntry entry, MarketDataSnapshot snapshot) {
        return value(Watched.of(entry, snapshot));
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

    private static Optional<Quote> quote(Watched value, Function<MarketDataSnapshot, Optional<Quote>> side) {
        return value.price() == null ? Optional.empty() : side.apply(value.price());
    }

    private static BigDecimal price(Optional<Quote> quote) {
        return quote.map(Quote::price).orElse(null);
    }

    private static BigDecimal size(Optional<Quote> quote) {
        return quote.map(Quote::size).orElse(null);
    }

    private static BigDecimal value(MarketDataSnapshot snapshot, Function<MarketDataSnapshot, Optional<BigDecimal>> field) {
        return snapshot == null ? null : field.apply(snapshot).orElse(null);
    }

    private static BigDecimal change(MarketDataSnapshot snapshot) {
        if (snapshot == null || snapshot.last().isEmpty() || snapshot.previousClose().isEmpty()) return null;
        return snapshot.last().get().price().subtract(snapshot.previousClose().get());
    }

    static BigDecimal changePercent(MarketDataSnapshot snapshot) {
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
