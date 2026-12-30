package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ExtremeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TimeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TrailingCondition;
import com.aresstack.aitrader.domain.alerts.conditions.VolumeCondition;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/** A desk with a market, a clock and a store the test moves by hand. */
final class Bench {
    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    static final Instrument DEMO = new Instrument("demo-a", "Demo Industrie AG", "Demo", "EUR", "DEMO00000001", "DEMO01", BigDecimal.ONE, List.of("DEMO"));
    static final Instrument OTHER = new Instrument("demo-b", "Demo Handel AG", "Demo", "EUR", "DEMO00000002", "DEMO02", BigDecimal.ONE, List.of("DEMO"));
    static final Listing VENUE = listing(DEMO), OTHER_VENUE = listing(OTHER);

    final Time clock = new Time("2027-03-10T10:00");
    final Market market = new Market();
    final Store store = new Store();
    final Lists lists = new Lists();
    final List<List<Alert>> hits = new ArrayList<>();
    final List<List<Alert>> added = new ArrayList<>();
    int changes;
    AlertDesk desk;

    Bench() {
        restart();
    }

    static Listing listing(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + ".DEMO"), instrument.id(), "DEMO", "Demo", "EUR", BigDecimal.ONE);
    }

    static BigDecimal of(double price) {
        return BigDecimal.valueOf(price);
    }

    /** The program is closed, as far as it is running, and started again. */
    AlertDesk restart() {
        if (desk != null) desk.close();
        AlertKinds kinds = new AlertKinds().register(new PriceCondition.Kind()).register(new ChangeCondition.Kind())
                .register(new TrailingCondition.Kind()).register(new ExtremeCondition.Kind()).register(new VolumeCondition.Kind())
                .register(new NewsCondition.Kind()).register(new OrderCondition.Kind()).register(new TimeCondition.Kind(clock));
        desk = new AlertDesk(kinds, store, market, clock, Runnable::run).lists(lists);
        desk.onHit(hits::add);
        desk.onAdded(added::add);
        desk.onChange(() -> changes++);
        return desk;
    }

    AlertDesk start() {
        desk.start();
        return desk;
    }

    /** Lets time pass with the program running. */
    void pass(Duration time) {
        Instant end = clock.instant().plus(time);
        while (clock.instant().isBefore(end)) {
            Instant next = clock.instant().plusSeconds(30);
            clock.set(next.isAfter(end) ? end : next);
            desk.tick();
        }
    }

    /** One price a second later. */
    void price(double price) {
        clock.set(clock.instant().plusSeconds(1));
        market.quote(VENUE, price, clock.instant());
    }

    /** Everything that went off, in order. */
    List<String> told() {
        return hits.stream().flatMap(List::stream).map(alert -> alert.name() + " " + alert.last().headline()).toList();
    }

    static final class Time extends Clock {
        private Instant now;

        Time(String berlin) {
            set(berlin);
        }

        void set(String berlin) {
            now = java.time.LocalDateTime.parse(berlin).atZone(BERLIN).toInstant();
        }

        void set(Instant time) {
            now = time;
        }

        @Override public ZoneId getZone() {
            return BERLIN;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }

    static final class Store implements AlertStore {
        List<Stored> kept = List.of();
        int saves;

        @Override public List<Stored> load() {
            return kept;
        }

        @Override public void save(List<Stored> alerts) {
            kept = List.copyOf(alerts);
            saves++;
        }
    }

    /** The user's lists; each keeps its id while it is filled anew. */
    static final class Lists implements AlertLists {
        private final Map<String, Listed> all = new LinkedHashMap<>();
        private final List<Runnable> listeners = new ArrayList<>();

        @Override public List<Listed> all() {
            return List.copyOf(all.values());
        }

        @Override public Subscription onChange(Runnable changed) {
            listeners.add(changed);
            return () -> listeners.remove(changed);
        }

        void put(Listed list) {
            all.put(list.id(), list);
            List.copyOf(listeners).forEach(Runnable::run);
        }

        /** The user has put exactly these on the list called "Meine Werte". */
        void mine(Instrument... securities) {
            put(Listed.of("mine", "Meine Werte", Arrays.stream(securities).map(security -> new Member(security, listing(security))).toList()));
        }

        void delete(String id) {
            all.remove(id);
            List.copyOf(listeners).forEach(Runnable::run);
        }
    }

    static final class Market implements AlertMarket {
        final Map<String, Consumer<MarketDataSnapshot>> open = new HashMap<>();
        final Map<String, Consumer<Throwable>> errors = new HashMap<>();
        final Map<AggregationPeriod, TreeMap<Instant, Candle>> candles = new HashMap<>();
        final List<HistoryRequest> requests = new ArrayList<>();
        int subscriptions;
        boolean dead;
        boolean historyDead;
        BigDecimal previousClose;
        BigDecimal dayVolume;
        MarketDataSnapshot.Quote newest;
        /** What a venue says the moment somebody listens; null while it waits for the next price. */
        MarketDataSnapshot.Quote first;
        LocalTime opens = LocalTime.of(9, 0), closes = LocalTime.of(17, 30);

        @Override public Subscription quotes(Listing listing, Consumer<MarketDataSnapshot> onQuote, Consumer<Throwable> onError) {
            if (dead) throw new IllegalStateException("kein Kurs");
            subscriptions++;
            String key = listing.id().value();
            open.put(key, onQuote);
            errors.put(key, onError);
            if (first != null) quote(listing, first.price().doubleValue(), first.time());
            return () -> open.remove(key, onQuote);
        }

        void quote(Listing listing, double price, Instant time) {
            Consumer<MarketDataSnapshot> receiver = open.get(listing.id().value());
            if (receiver == null) return;
            receiver.accept(new MarketDataSnapshot(listing, "realtime", Optional.of(new MarketDataSnapshot.Quote(of(price), BigDecimal.TEN, time)),
                    Optional.empty(), Optional.empty(), Optional.ofNullable(previousClose), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.ofNullable(dayVolume), time));
        }

        /** Candles of a period from a time in Berlin on, one after the other: open, high, low, close. */
        void candles(AggregationPeriod period, String berlin, double[]... prices) {
            Instant time = java.time.LocalDateTime.parse(berlin).atZone(BERLIN).toInstant();
            for (double[] price : prices) {
                candles.computeIfAbsent(period, key -> new TreeMap<>())
                        .put(time, new Candle(time, of(price[0]), of(price[1]), of(price[2]), of(price[3]), price.length > 4 ? (long) price[4] : 100L));
                time = period == AggregationPeriod.ONE_DAY ? nextDay(time) : time.plus(period.length());
            }
        }

        private static Instant nextDay(Instant time) {
            LocalDate day = time.atZone(BERLIN).toLocalDate();
            do day = day.plusDays(1); while (day.getDayOfWeek().getValue() > 5);
            return day.atStartOfDay(BERLIN).toInstant();
        }

        @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) {
            requests.add(request);
            if (historyDead) throw new IllegalStateException("kein Verlauf");
            var all = candles.getOrDefault(request.period(), new TreeMap<>());
            return new HistoricalDataSnapshot(listing, request.period(), List.copyOf(all.tailMap(request.startInstant(BERLIN), true).values()), null, null);
        }

        @Override public Optional<MarketDataSnapshot.Quote> newest(Listing listing) {
            return Optional.ofNullable(newest);
        }

        @Override public Optional<Listing> venue(Instrument instrument) {
            return Optional.of(listing(instrument));
        }

        @Override public TradingCalendar calendar(Listing listing) {
            return TradingCalendar.weekdays(BERLIN, opens, closes, Set.of());
        }
    }
}
