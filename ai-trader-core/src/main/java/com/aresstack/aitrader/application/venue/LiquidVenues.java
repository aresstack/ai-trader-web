package com.aresstack.aitrader.application.venue;

import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.exchanges.Freshness;
import com.aresstack.aitrader.application.exchanges.VenueQuote;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.venue.VenueRanking.Choice;
import com.aresstack.aitrader.application.venue.VenueRanking.Facts;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductKinds;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Asks every venue of a security what {@link VenueRanking} needs to know and keeps the answer for the day, so that all windows
 * agree and none of them changes its venue while prices come in.
 */
public final class LiquidVenues {
    private static final System.Logger LOG = System.getLogger(LiquidVenues.class.getName());
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** Calendar days whose trades are compared: the last week or two of trading, without the running day. */
    private static final int DAYS = 14;
    /** A click waits no longer than this; what comes later counts the next time. */
    private static final Duration PATIENCE = Duration.ofMillis(2500);
    /** A choice made while a venue had not answered is made again after this. */
    private static final Duration PROVISIONAL = Duration.ofMinutes(5);
    private static final int KEPT = 500;

    private record Key(String instrument, Set<String> venues) {
    }

    private record Made(Optional<Choice> choice, LocalDate day, Instant until) {
    }

    private record Answer<T>(T value, boolean came) {
    }

    private final BiFunction<Listing, HistoryRequest, List<Candle>> candles;
    private final Function<Listing, MarketDataSnapshot> quotes;
    private final Clock clock;
    private final Duration patience;
    private final Map<Key, Made> made = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Key, Made> eldest) {
            return size() > KEPT;
        }
    };

    /**
     * @param candles reads the candles of a venue; may wait and may fail
     * @param quotes  reads the price of a venue; may wait and may fail
     */
    public LiquidVenues(BiFunction<Listing, HistoryRequest, List<Candle>> candles, Function<Listing, MarketDataSnapshot> quotes, Clock clock) {
        this(candles, quotes, clock, PATIENCE);
    }

    LiquidVenues(BiFunction<Listing, HistoryRequest, List<Candle>> candles, Function<Listing, MarketDataSnapshot> quotes, Clock clock, Duration patience) {
        this.candles = candles;
        this.quotes = quotes;
        this.clock = clock;
        this.patience = patience;
    }

    /** The best of these venues; waits, so call it from a worker. Venues of another security are never taken. */
    public Optional<Choice> best(Instrument instrument, List<Listing> venues) {
        List<Listing> own = venues.stream().filter(venue -> venue.instrumentId().equals(instrument.id())).toList();
        if (own.size() < 2) return Optional.empty();
        Key key = new Key(instrument.id(), own.stream().map(venue -> venue.id().value()).collect(Collectors.toUnmodifiableSet()));
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, ZONE);
        synchronized (made) {
            Made known = made.get(key);
            if (known != null && known.day().equals(today) && now.isBefore(known.until())) return known.choice();
        }
        long deadline = System.nanoTime() + patience.toNanos();
        boolean product = ProductKinds.issued(instrument);
        List<Boolean> direct = own.stream().map(venue -> DirectTrading.at(venue, instrument.issuer())).toList();
        // The issuer of a product counts no trades, so there is nothing to compare and nothing to ask for.
        boolean counted = !(product && direct.contains(true));
        List<Answer<BigDecimal>> traded = counted ? ask(own, venue -> traded(instrument, venue, today), deadline) : List.of();
        boolean known = traded.stream().anyMatch(answer -> answer.value() != null && answer.value().signum() > 0);
        List<Answer<VenueQuote>> quoted = known ? List.of() : ask(own, venue -> VenueQuote.of(venue, quotes.apply(venue), now), deadline);
        List<Facts> facts = new ArrayList<>();
        for (int k = 0; k < own.size(); k++) {
            VenueQuote quote = quoted.isEmpty() ? null : quoted.get(k).value();
            boolean current = quote != null && (quote.freshness() == Freshness.CURRENT || quote.freshness() == Freshness.DELAYED);
            facts.add(new Facts(own.get(k), direct.get(k), traded.isEmpty() ? null : traded.get(k).value(),
                    current ? quote.bid().map(MarketDataSnapshot.Quote::price).orElse(null) : null,
                    current ? quote.ask().map(MarketDataSnapshot.Quote::price).orElse(null) : null));
        }
        Optional<Choice> choice = VenueRanking.best(product, facts);
        // Without a price nobody can tell the venues of a product apart for good: at night all of them are silent.
        boolean settled = traded.stream().allMatch(Answer::came) && quoted.stream().allMatch(Answer::came)
                && (known || facts.stream().anyMatch(fact -> fact.bid() != null));
        synchronized (made) {
            made.put(key, new Made(choice, today, settled ? Instant.MAX : now.plus(PROVISIONAL)));
        }
        LOG.log(System.Logger.Level.INFO, () -> "Handelsplatz für " + instrument.name() + ": " + choice.map(found -> found.listing().venue() + " (" + found.basis() + ")").orElse("offen")
                + ", zur Wahl " + facts.stream().map(LiquidVenues::told).collect(Collectors.joining(", ")));
        return choice;
    }

    /** What was chosen for a security today, without asking anybody. */
    public List<Choice> known(Instrument instrument) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZONE);
        synchronized (made) {
            return made.entrySet().stream().filter(entry -> entry.getKey().instrument().equals(instrument.id()) && entry.getValue().day().equals(today))
                    .flatMap(entry -> entry.getValue().choice().stream()).toList();
        }
    }

    private static String told(Facts facts) {
        return facts.listing().venue() + " [" + facts.listing().exchangeId() + "]" + (facts.direct() ? " direkt" : "")
                + (facts.traded() == null ? "" : " " + facts.traded().toBigInteger() + " Stück") + (facts.bid() == null ? "" : " Geld") + (facts.ask() == null ? "" : " Brief");
    }

    private BigDecimal traded(Instrument instrument, Listing venue, LocalDate today) {
        LocalDate from = today.minusDays(DAYS);
        VenueHours hours = VenueHours.of(instrument, venue);
        return candles.apply(venue, new HistoryRequest(from, AggregationPeriod.ONE_DAY)).stream().filter(candle -> {
            LocalDate day = hours.dateOf(candle.time());
            return candle.volume() != null && !day.isBefore(from) && day.isBefore(today);
        }).map(Candle::volume).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** All at once. A question that takes too long is left to itself: ending it could cost the connection. */
    private static <T> List<Answer<T>> ask(List<Listing> venues, Function<Listing, T> question, long deadline) {
        List<CompletableFuture<T>> pending = venues.stream().map(venue -> {
            Supplier<T> asked = () -> question.apply(venue);
            return CompletableFuture.supplyAsync(asked, Thread::startVirtualThread);
        }).toList();
        List<Answer<T>> answers = new ArrayList<>();
        for (CompletableFuture<T> each : pending) {
            try {
                answers.add(new Answer<>(each.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS), true));
            } catch (TimeoutException | ExecutionException missing) {
                answers.add(new Answer<>(null, false));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                answers.add(new Answer<>(null, false));
            }
        }
        return answers;
    }
}
