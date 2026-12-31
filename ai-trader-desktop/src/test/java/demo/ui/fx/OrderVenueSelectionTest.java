package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.DemoOrderCapabilities;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression: the order ticket took over the chart's venue as its only choice. It must offer
 * every venue of the instrument, use the given one as preselection, and refresh everything
 * venue-dependent when another one is picked.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class OrderVenueSelectionTest {
    private static final Listing XETRA = listing("SYN", "XETRA", "Xetra");
    private static final Listing OTC = listing("SYN", "OTC", "Außerbörslich");
    private static final Listing REGIONAL = listing("SYN", "REGIONAL", "Stuttgart");
    private static final Listing OTHER_XETRA = listing("OTH", "XETRA", "Xetra");
    private static final Listing OTHER_OTC = listing("OTH", "OTC", "Außerbörslich");
    private static final Map<String, String> BIDS = Map.of("XETRA", "10", "OTC", "11", "REGIONAL", "12");

    @Test void offersAllVenuesAndRefreshesVenueDependentDataOnChange() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Instrument synthetic = new Instrument("SYN", "Synthetic AG", "Xetra", "EUR", "", "", BigDecimal.ONE,
                List.of("XETRA", "OTC", "REGIONAL"));
        Instrument other = new Instrument("OTH", "Other AG", "Xetra", "EUR", "", "", BigDecimal.ONE,
                List.of("XETRA", "OTC"));
        CountDownLatch releaseFirstLookup = new CountDownLatch(1);
        CountDownLatch firstLookupStarted = new CountDownLatch(1);
        List<String> lookups = new CopyOnWriteArrayList<>();
        List<Listing> subscribed = new CopyOnWriteArrayList<>();
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { return snapshot(value); }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot,
                                                    Consumer<Throwable> onError) {
                subscribed.add(value);
                onSnapshot.accept(snapshot(value));
                return () -> { };
            }
        };
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return List.of(); }
            // A watchlist entry knows only its own venue; the provider knows the rest.
            @Override public Optional<Instrument> resolve(String id) {
                return "SYN".equals(id) ? Optional.of(synthetic) : Optional.empty();
            }
        };
        MarketOverview overview = new MarketOverview(search, instrument -> {
            lookups.add(instrument.id() + ":" + instrument.exchangeIds().size());
            if (lookups.size() == 1) {
                firstLookupStarted.countDown();
                await(releaseFirstLookup);
            }
            if (instrument.id().equals("SYN") && instrument.exchangeIds().size() == 3) return List.of(XETRA, OTC, REGIONAL);
            if (instrument.id().equals("OTH")) return List.of(OTHER_XETRA, OTHER_OTC);
            return List.of();
        }, null, marketData, List::of);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        OrderPreparationView[] view = new OrderPreparationView[1];
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        List<Listing> chosen = new CopyOnWriteArrayList<>();
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new OrderPreparationView(overview, connection[0], FXCollections.observableArrayList(),
                        new DemoOrderCapabilities());
                view[0].setOnListingChosen(chosen::add);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 750));
                stage[0].show();
                // A stale lookup: the first selection is replaced before its venues arrive.
                view[0].showSelection(other, OTHER_XETRA);
                return null;
            });
            assertTrue(firstLookupStarted.await(60, TimeUnit.SECONDS));
            onFx(() -> {
                view[0].showSelection(synthetic, OTC);
                assertEquals(OTC, listings(view[0]).getValue(), "chart venue is taken over at once");
                return null;
            });
            releaseFirstLookup.countDown();
            awaitTrue(() -> listings(view[0]).getItems().size() == 3);
            onFx(() -> {
                assertEquals(List.of(XETRA, OTC, REGIONAL), listings(view[0]).getItems(),
                        "every venue of the instrument, none of the outdated instrument");
                assertEquals(OTC, listings(view[0]).getValue(), "preselection kept after loading");
                return null;
            });
            awaitTrue(() -> view[0].capabilities().known() && bid(view[0]).contains("11"));
            assertEquals(1, subscribed.stream().filter(OTC::equals).count(), "loading venues does not resubscribe");
            onFx(() -> {
                assertEquals(2, type(view[0]).getItems().size(), "off-exchange forms");
                ((TextField) view[0].lookup("#order-quantity")).setText("5");
                ((Button) view[0].lookup("#order-costs-request")).fire();
                return null;
            });
            awaitTrue(() -> view[0].lookup("#order-costs").isVisible());

            onFx(() -> { listings(view[0]).setValue(XETRA); return null; });
            awaitTrue(() -> view[0].capabilities().known() && type(view[0]).getItems().size() == 6
                    && bid(view[0]).contains("10"));
            onFx(() -> {
                assertTrue(subscribed.contains(XETRA), "quotes follow the new venue");
                String costs = ((Label) view[0].lookup("#order-costs")).getText();
                assertTrue(costs.startsWith("Kostenvorschau verworfen"), "cost preview of the old venue is dropped: " + costs);
                ((Button) view[0].lookup("#order-preview")).fire();
                String review = ((Label) view[0].lookup("#order-review")).getText();
                assertTrue(review.contains("Xetra"), review);
                assertEquals(List.of(XETRA), chosen, "a manual venue change is reported once");
                return null;
            });

            // Opening from a watchlist: the thin instrument is completed before venues are listed.
            onFx(() -> { view[0].openEntry(new WatchlistEntry("Synthetic AG", REGIONAL)); return null; });
            awaitTrue(() -> listings(view[0]).getItems().size() == 3);
            onFx(() -> {
                assertEquals(REGIONAL, listings(view[0]).getValue());
                return null;
            });
            assertTrue(lookups.contains("SYN:3"), lookups.toString());
        } finally {
            onFx(() -> {
                if (view[0] != null) view[0].close();
                if (connection[0] != null) connection[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            Platform.exit();
        }
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<Listing> listings(OrderPreparationView view) {
        return (ComboBox<Listing>) view.lookup("#order-listings");
    }

    private static ComboBox<?> type(OrderPreparationView view) {
        return (ComboBox<?>) view.lookup("#order-type");
    }

    private static String bid(OrderPreparationView view) {
        return ((Button) view.lookup("#order-bid")).getText();
    }

    private static Listing listing(String instrument, String exchange, String venue) {
        return new Listing(new ListingId(instrument + "." + exchange), instrument, exchange, venue, "EUR", BigDecimal.ONE);
    }

    private static MarketDataSnapshot snapshot(Listing listing) {
        String bid = BIDS.getOrDefault(listing.exchangeId(), "9");
        return new MarketDataSnapshot(listing, "realtime", quote(bid), quote(bid), quote(bid + ".5"),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Instant.EPOCH);
    }

    private static Optional<MarketDataSnapshot.Quote> quote(String price) {
        return Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.ONE, Instant.EPOCH));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(50);
        }
        fail("Condition not met within timeout.");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
