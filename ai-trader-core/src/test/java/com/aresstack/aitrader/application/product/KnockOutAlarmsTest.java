package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertKinds;
import com.aresstack.aitrader.application.alerts.AlertMarket;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.alerts.AlertStore;
import com.aresstack.aitrader.application.alerts.sources.ProductBarriers;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.KnockOutCondition;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.product.ProductWorld.*;
import static org.junit.jupiter.api.Assertions.*;

class KnockOutAlarmsTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final Instrument TURBO = product("DEMO-T", "Demo Turbo", "DEMOT1");
    private static final String KEY = "knockout:";

    private final ProductWorld world = new ProductWorld();
    private final ProductMemory memory = ProductMemory.forgetful();
    private final Map<String, Consumer<MarketDataSnapshot>> prices = new HashMap<>();
    private final List<List<Alert>> announced = new ArrayList<>();
    private Instant now = NOW;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private AlertDesk desk;
    private KnockOutAlarms alarms;

    @BeforeEach void desk() {
        world.tradedNow();
        world.links.put("DEMO-T", link(TURBO, terms(TURBO, ProductType.TURBO_LONG, "90", "90", null)));
        AlertMarket market = new AlertMarket() {
            @Override public Subscription quotes(Listing listing, Consumer<MarketDataSnapshot> onQuote, Consumer<Throwable> onError) {
                prices.put(listing.exchangeId(), onQuote);
                return () -> prices.remove(listing.exchangeId());
            }
            @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) { return new HistoricalDataSnapshot(listing, request.period(), List.of(), null, null); }
            @Override public Optional<Listing> venue(Instrument instrument) { return Optional.of(ProductWorld.venue(instrument.id(), "STU", "EUR")); }
            @Override public TradingCalendar calendar(Listing listing) { return TradingCalendar.weekdays(ZoneOffset.UTC, LocalTime.MIN, LocalTime.MAX, Set.of()); }
        };
        AlertStore nowhere = new AlertStore() {
            @Override public List<Stored> load() { return List.of(); }
            @Override public void save(List<Stored> alerts) { }
        };
        desk = new AlertDesk(new AlertKinds().register(new KnockOutCondition.Kind(new ProductBarriers(() -> world.service))), nowhere, market,
                clock, Runnable::run);
        desk.onAdded(announced::add);
        desk.start();
        restarted();
    }

    private void restarted() {
        alarms = new KnockOutAlarms(() -> Optional.of(desk), memory);
    }

    private void trades(String price) {
        now = now.plusSeconds(10);
        world.quotes.put("NAS", quote(HOME, null, null, price, DataQuality.LIVE, NOW));
        if (prices.containsKey("NAS")) prices.get("NAS").accept(new MarketDataSnapshot(HOME, "realtime",
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.TEN, NOW)), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NOW));
    }

    private void holding(LocalDate day, Instrument... products) {
        holding(day, Set.of("bank"), products);
    }

    private void holding(LocalDate day, Set<String> read, Instrument... products) {
        ProductSituations situations = world.situations();
        alarms.look(Arrays.stream(products).map(product -> new OwnProduct(key(product), "bank", "",
                situations.now(product, new Holding(BigDecimal.TEN, Optional.of(BigDecimal.ONE))))).toList(), read, day);
    }

    private static String key(Instrument product) {
        return InstrumentRef.of(product).key();
    }

    private Optional<Alert> alarm() {
        return desk.find(KEY + key(TURBO));
    }

    private void wanting(double percent) {
        memory.change(state -> state.with(new ProductReminders(30, 1.5, percent, 3, true)));
    }

    @Test void everyKnockOutProductGetsItsAlarmOnce() {
        holding(TODAY, TURBO, WARRANT);
        assertEquals(1, desk.all().size(), "a warrant has no barrier");
        assertEquals("Demo Turbo 5 % vor dem Knock-out (90,00 $)", alarm().orElseThrow().line());
        assertEquals("Depot", alarm().orElseThrow().by());
        holding(TODAY, TURBO, WARRANT);
        restarted();
        holding(TODAY.plusDays(1), TURBO, WARRANT);
        assertEquals(List.of(), announced, "nobody has asked for it just now, so it only stands in the list");
        desk.remove(KEY + key(TURBO));
        holding(TODAY.plusDays(1), TURBO);
        assertEquals(Optional.empty(), alarm(), "deleted is deleted");
    }

    @Test void anotherDistanceMovesTheAlarmUnlessItIsTheUsersOwn() {
        holding(TODAY, TURBO);
        wanting(3);
        holding(TODAY, TURBO);
        assertEquals("3 % vor dem Knock-out (90,00 $)", alarm().orElseThrow().text());
        wanting(5);
        holding(TODAY, TURBO);
        assertEquals("5 % vor dem Knock-out (90,00 $)", alarm().orElseThrow().text(), "and back");
        assertEquals(List.of(), announced);
        desk.change(alarm().orElseThrow().id(), AlertRequest.of(TURBO, null, desk.kinds().create(KnockOutCondition.KIND, Map.of("percent", "2"))));
        wanting(8);
        holding(TODAY, TURBO);
        assertEquals("2 % vor dem Knock-out (90,00 $)", alarm().orElseThrow().text());
        wanting(0);
        holding(TODAY, TURBO);
        assertTrue(alarm().isPresent(), "what the user has set stays");
    }

    @Test void withoutAWishThereIsNone() {
        holding(TODAY, TURBO);
        wanting(0);
        holding(TODAY, TURBO);
        assertEquals(List.of(), desk.all());
        wanting(5);
        holding(TODAY, TURBO);
        assertEquals(1, desk.all().size());
    }

    @Test void theAlarmGoesWithTheProduct() {
        holding(TODAY, TURBO);
        holding(TODAY, Set.of(), new Instrument[0]);
        assertEquals(1, desk.all().size(), "the depot could not be read");
        holding(TODAY, Set.of("another account"));
        assertEquals(1, desk.all().size(), "another account says nothing about this one");
        holding(TODAY, Set.of("bank"));
        assertEquals(List.of(), desk.all());
        holding(TODAY, TURBO);
        assertEquals(1, desk.all().size(), "bought again");
    }

    @Test void whatWasSoldWhileTheProgramWasOffLosesItsAlarmAfterAWeek() {
        holding(TODAY, TURBO);
        restarted();
        holding(TODAY.plusDays(7), Set.of("bank"));
        assertEquals(1, desk.all().size());
        holding(TODAY.plusDays(8), Set.of("bank"));
        assertEquals(List.of(), desk.all());
        assertEquals(Map.of(), memory.current().told());
    }

    @Test void itWarnsAgainOnceThePriceHasRecovered() {
        holding(TODAY, TURBO);
        trades("96");
        assertTrue(alarm().orElseThrow().on());
        trades("94");
        Alert off = alarm().orElseThrow();
        assertFalse(off.on());
        assertEquals("Demo Turbo nur noch 4,3 % bis Knock-out", off.name() + " " + off.last().headline());
        trades("100");
        holding(TODAY, TURBO);
        assertFalse(alarm().orElseThrow().on(), "the user has not seen it yet");
        desk.seen(off.id());
        trades("95");
        holding(TODAY, TURBO);
        assertFalse(alarm().orElseThrow().on(), "still close");
        trades("97");
        holding(TODAY, TURBO);
        assertTrue(alarm().orElseThrow().on());
        desk.disarm(off.id());
        holding(TODAY, TURBO);
        assertFalse(alarm().orElseThrow().on(), "switched off by the user");
    }

    @Test void aProductThatHasEndedGetsNone() {
        trades("89");
        holding(TODAY, TURBO);
        assertEquals(List.of(), desk.all());
    }
}
