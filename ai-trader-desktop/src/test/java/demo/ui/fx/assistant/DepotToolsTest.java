package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an advisor learns about the depot at the bank, and what it never does. Synthetic figures only. */
class DepotToolsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday, 16:30 in Berlin. */
    private static final Instant NOW = Instant.parse("2026-03-04T15:30:00Z");
    private static final AccountId ACCOUNT = new AccountId("DEMO-DEPOT-4711");
    private static final Instrument CAR = new Instrument("DE0000000085", "Demo Auto AG", "", "EUR", "DE0000000085", "DEMO85", BigDecimal.ONE, List.of(), "", "Aktie", "");
    private static final Instrument SHIP = new Instrument("DE0000000086", "Demo Schiff AG", "", "EUR", "DE0000000086", "DEMO86", BigDecimal.ONE, List.of(), "", "Aktie", "");

    private final Map<String, String> prices = new HashMap<>(Map.of(CAR.id(), "55.00", SHIP.id(), "9.00"));
    private final CountDownLatch never = new CountDownLatch(1);
    private volatile DepotTools.Depot depot = new DepotTools.Depot(true, "", portfolio(position(CAR, "20", "50.00", "1100.00"), position(SHIP, "100", "10.00", "900.00")),
            List.of(new AccountCash("EUR", new BigDecimal("1234.5600000001"))), orders(OwnOrderFeed.Status.LIVE));

    private static AccountPortfolio portfolio(AccountPosition... positions) {
        return new AccountPortfolio(new BigDecimal("2000.00"), "EUR", List.of(positions));
    }

    private static AccountPosition position(Instrument instrument, String pieces, String cost, String value) {
        return new AccountPosition(instrument.id(), new BigDecimal(pieces), new BigDecimal(cost), new BigDecimal(value));
    }

    private static BrokerOrder order(String id, Instrument instrument, OrderDraft.Side side, String pieces, String limit, OrderLifecycleStatus status, OrderExecution... fills) {
        return new BrokerOrder(id, instrument.id(), "ETR", side, "Limit", new BigDecimal(pieces), new BigDecimal(limit), null, "bis 31.03.2026", status, OrderActionState.NONE,
                null, List.of(fills), Instant.parse("2026-03-02T08:00:00Z"), NOW);
    }

    private static OrderExecution fill(String pieces, String price, String time) {
        return new OrderExecution(new BigDecimal(pieces), new BigDecimal(price), Instant.parse(time), ExecutionBookingStatus.BOOKED);
    }

    private static OwnOrderFeed.State orders(OwnOrderFeed.Status status, BrokerOrder... orders) {
        return new OwnOrderFeed.State(ACCOUNT, status, List.of(orders), List.of(), null);
    }

    private String read(String part) {
        MarketOverview market = new MarketOverview(new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { throw new UnsupportedOperationException(); }
            @Override public Optional<Instrument> resolve(String id) { return Stream.of(CAR, SHIP).filter(one -> one.id().equals(id)).findFirst(); }
        }, instrument -> List.of(new Listing(new ListingId(instrument.id() + "@ETR"), instrument.id(), "ETR", "Xetra", "EUR", BigDecimal.ONE)), new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribe(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                throw new UnsupportedOperationException();
            }
        }, new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing listing) {
                String price = prices.get(listing.instrumentId());
                if (price == null) {
                    try {
                        never.await(20, TimeUnit.SECONDS);
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                    throw new IllegalStateException("Kein Kurs.");
                }
                var quote = Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.TEN, NOW.minusSeconds(60)));
                return new MarketDataSnapshot(listing, "realtime", quote, quote, quote, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NOW);
            }

            @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) { throw new UnsupportedOperationException(); }
        }, List::of);
        DeskToolbox toolbox = new DeskToolbox();
        new DepotTools(() -> depot, market, ListingPreference.exchange("ETR"), instrument -> Optional.empty(), (depot, situations, patience) -> "", Executors.newVirtualThreadPerTaskExecutor(),
                Clock.fixed(NOW, BERLIN), BERLIN).waiting(Duration.ofMillis(500)).register(toolbox);
        try {
            return ((DeskToolResult.Text) toolbox.find("depot_read").orElseThrow().handler().call(part.isEmpty() ? Map.of() : Map.of("part", part))).text();
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    @Test
    void positionsAreValuedLikeInTheDepotWindow() {
        String text = read("");
        assertTrue(text.startsWith("Depot bei der Bank: 2 Positionen, Wert laut Broker 2.000,00 €, gekauft für 2.000,00 €, offen 0,00 € (0 %); Guthaben 1.234,56 €."), text);
        assertTrue(text.contains("- Demo Auto AG (WKN DEMO85): 20 Stück, gekauft zu 50,00 €, Kurs 55,00 € (Xetra, 16:29), Wert 1.100,00 €, +100,00 € (+10 %)"), text);
        assertTrue(text.contains("- Demo Schiff AG (WKN DEMO86): 100 Stück, gekauft zu 10,00 €, Kurs 9,00 € (Xetra, 16:29), Wert 900,00 €, −100,00 € (−10 %)"), text);
        assertTrue(text.endsWith("Keine offene Order."), text);
        assertFalse(text.contains("4711"), "The number of the depot is nobody's business: " + text);
    }

    @Test
    void openAndExecutedOrdersAreTold() {
        depot = new DepotTools.Depot(true, "", depot.portfolio(), depot.cash(), orders(OwnOrderFeed.Status.LIVE,
                order("A-1", CAR, OrderDraft.Side.SELL, "20", "60", OrderLifecycleStatus.ACTIVE),
                order("A-2", SHIP, OrderDraft.Side.BUY, "100", "10", OrderLifecycleStatus.FILLED, fill("100", "9.98", "2026-03-04T09:15:00Z")),
                order("A-3", SHIP, OrderDraft.Side.BUY, "50", "8", OrderLifecycleStatus.FILLED, fill("50", "8", "2026-03-03T09:15:00Z")),
                order("A-4", CAR, OrderDraft.Side.BUY, "5", "45", OrderLifecycleStatus.CANCELED)));
        String text = read("orders");
        assertEquals("""
                Eine offene Order:
                - Verkauf 20 Stück Demo Auto AG (WKN DEMO85), Limit 60,00 €, gültig bis 31.03.2026, Handelsplatz ETR, Aktiv, vom 02.03. 09:00
                Heute ausgeführt:
                - Kauf Demo Schiff AG (WKN DEMO86): 100 Stück zu 9,98 € um 10:15""", text);
        depot = new DepotTools.Depot(true, "", depot.portfolio(), depot.cash(), orders(OwnOrderFeed.Status.INTERRUPTED));
        assertEquals("Keine offene Order. Letzter bekannter Stand, er kann überholt sein.", read("orders"));
    }

    @Test
    void aSlowPriceHidesNothingTheBankKnows() {
        prices.remove(SHIP.id());
        try {
            String text = read("positions");
            assertTrue(text.contains("Demo Auto AG (WKN DEMO85): 20 Stück, gekauft zu 50,00 €, Kurs 55,00 €"), text);
            assertTrue(text.contains("100 Stück, gekauft zu 10,00 €, Wert 900,00 €"), text);
            assertFalse(text.contains("Order"), text);
        } finally {
            never.countDown();
        }
    }

    @Test
    void rightAfterTheLoginItWaitsForTheBank() {
        DepotTools.Depot known = depot;
        depot = new DepotTools.Depot(true, "Depot und Guthaben werden geladen …", null, List.of(), orders(OwnOrderFeed.Status.LOADING));
        CompletableFuture.delayedExecutor(60, TimeUnit.MILLISECONDS).execute(() -> depot = known);
        assertTrue(read("").startsWith("Depot bei der Bank: 2 Positionen"));
        depot = new DepotTools.Depot(true, "Depot: Zeitüberschreitung.", null, List.of(), orders(OwnOrderFeed.Status.LIVE));
        assertEquals("Depot bei der Bank: Depot: Zeitüberschreitung.", read("positions"));
    }

    @Test
    void whilePractisingTheBanksDepotIsStillMeant() {
        depot = new DepotTools.Depot(true, "", depot.portfolio(), null, depot.orders());
        assertTrue(read("positions").lines().findFirst().orElseThrow()
                .endsWith("Das Guthaben zeigt das Programm nur, wenn dieses Depot gewählt ist statt des Übungskontos."), read("positions"));
        depot = new DepotTools.Depot(false, "Bitte mit dem Broker verbinden.", null, null, orders(OwnOrderFeed.Status.DISCONNECTED));
        assertEquals("Depot bei der Bank: Bitte mit dem Broker verbinden.\n\nOrders: keine Orderdaten.", read(""));
    }
}
