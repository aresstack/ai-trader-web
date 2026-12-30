package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.LeadIndex;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The stock markets laid over the world: per country the daily closes of its index. The globe colours a country
 * by how its index moved on a day, today or any day the closes reach back to.
 *
 * @param byCountry ISO code to the country's index and closes
 * @param asked     indexes asked for so far
 * @param failed    indexes the source failed on; an index it simply does not know is not a failure
 * @param failure   the first failure in the source's words; empty when none failed
 * @param missing   ISO code to why the country's index has no closes: the source's words when it failed, empty when the
 *                  source answered that it has none
 */
public record WorldMarkets(Map<String, Series> byCountry, int asked, int failed, String failure, Map<String, String> missing) {
    /** A close older than this many days before the day asked for says nothing about that day. */
    static final int STALE_DAYS = 6;

    /** One trading day's close. */
    public record DayClose(LocalDate session, BigDecimal close) {
        public DayClose {
            Objects.requireNonNull(session, "session");
            Objects.requireNonNull(close, "close");
        }
    }

    /**
     * @param closes   one close per trading day, oldest first
     * @param currency the currency or unit the index is quoted in; empty when unknown
     */
    public record Series(LeadIndex index, String currency, List<DayClose> closes) {
        public Series {
            Objects.requireNonNull(index, "index");
            currency = currency == null ? "" : currency;
            closes = closes == null ? List.of()
                    : closes.stream().sorted(Comparator.comparing(DayClose::session)).toList();
        }
    }

    /**
     * How an index moved on its last trading day up to a given day.
     *
     * @param session the trading day the move belongs to; earlier than the day asked for at weekends and holidays
     * @param percent change of the close against the trading day before, in percent
     */
    public record Move(LeadIndex index, LocalDate session, BigDecimal close, BigDecimal previousClose, double percent) {
    }

    public WorldMarkets {
        Map<String, Series> copy = new LinkedHashMap<>(byCountry);
        byCountry = Collections.unmodifiableMap(copy);
        failure = failure == null ? "" : failure;
        missing = Map.copyOf(missing);
    }

    public static WorldMarkets none() {
        return new WorldMarkets(Map.of(), 0, 0, "", Map.of());
    }

    /**
     * Ask the source for every index, one after another. A failing index is counted and the others are still read.
     *
     * @param progress told the state after every few indexes, so a first read of many indexes fills the globe
     *                 step by step; may be null
     */
    public static WorldMarkets read(List<LeadIndex> indexes, WorldMarketSource source, int sessions,
                                    Consumer<WorldMarkets> progress) {
        Map<String, Series> byCountry = new LinkedHashMap<>();
        Map<String, String> missing = new HashMap<>();
        int asked = 0;
        int failed = 0;
        String failure = "";
        for (LeadIndex index : indexes) {
            if (Thread.currentThread().isInterrupted()) break;
            asked++;
            try {
                source.closes(index, sessions).filter(series -> !series.closes().isEmpty())
                        .ifPresentOrElse(series -> byCountry.put(index.countryCode(), series), () -> missing.put(index.countryCode(), ""));
            } catch (RuntimeException unreadable) {
                failed++;
                String reason = unreadable.getMessage() == null || unreadable.getMessage().isBlank()
                        ? unreadable.getClass().getSimpleName() : unreadable.getMessage();
                missing.put(index.countryCode(), reason);
                if (failure.isEmpty()) failure = reason;
            }
            if (progress != null && asked % 4 == 0 && asked < indexes.size()) {
                progress.accept(new WorldMarkets(byCountry, asked, failed, failure, missing));
            }
        }
        return new WorldMarkets(byCountry, asked, failed, failure, missing);
    }

    /**
     * The country's move on its last trading day on or before {@code day}; empty when the country has no index,
     * the closes do not reach that day, or the nearest close is too old to stand for it.
     */
    public Optional<Move> move(String countryCode, LocalDate day) {
        Series series = byCountry.get(countryCode);
        if (series == null || day == null) return Optional.empty();
        List<DayClose> closes = series.closes();
        int last = -1;
        for (int i = 0; i < closes.size(); i++) {
            if (!closes.get(i).session().isAfter(day)) last = i;
        }
        if (last < 1) return Optional.empty();
        DayClose close = closes.get(last);
        DayClose before = closes.get(last - 1);
        if (close.session().isBefore(day.minusDays(STALE_DAYS)) || before.close().signum() <= 0) return Optional.empty();
        double percent = close.close().subtract(before.close()).multiply(BigDecimal.valueOf(100))
                .divide(before.close(), MathContext.DECIMAL64).doubleValue();
        return Optional.of(new Move(series.index(), close.session(), close.close(), before.close(), percent));
    }

    /** The moves of all countries on a day, strongest gain first. */
    public List<Move> moves(LocalDate day) {
        List<Move> moves = new ArrayList<>();
        for (String code : byCountry.keySet()) move(code, day).ifPresent(moves::add);
        moves.sort(Comparator.comparingDouble(Move::percent).reversed());
        return moves;
    }

    /** The newest trading day any index has a close for; empty when nothing was read. */
    public Optional<LocalDate> latestSession() {
        return byCountry.values().stream().map(series -> series.closes().get(series.closes().size() - 1).session())
                .max(Comparator.naturalOrder());
    }

    /** The oldest day from which at least one index can show a move. */
    public Optional<LocalDate> earliestSession() {
        return byCountry.values().stream().filter(series -> series.closes().size() > 1)
                .map(series -> series.closes().get(1).session()).min(Comparator.naturalOrder());
    }
}
