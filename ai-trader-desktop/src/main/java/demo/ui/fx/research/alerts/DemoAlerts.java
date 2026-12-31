package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.analysis.alerts.AverageCondition;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.alerts.sources.OwnLists;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import demo.ui.fx.connection.ConnectionController;
import javafx.animation.PauseTransition;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** What only the demo does with alarms: a few of every sort to look at, and one that goes off at a click. */
final class DemoAlerts {
    /** So long the price stays where it was sent; then its invented course goes on. */
    private static final Duration STAY = Duration.seconds(25), TURN = Duration.seconds(1.5);

    private final AlertDesk desk;
    private final DemoMarket market;
    private final Clock clock;

    DemoAlerts(AlertDesk desk, DemoMarket market, Clock clock) {
        this.desk = desk;
        this.market = market;
        this.clock = clock;
    }

    // ── To look at ─────────────────────────────────────────────

    /** Fills the list as soon as the demo names prices. */
    void fill(ConnectionController connection) {
        if (connection == null) return;
        if (connection.state() == ConnectionController.State.CONNECTED) {
            fill();
            return;
        }
        connection.stateProperty().addListener(new ChangeListener<>() {
            @Override public void changed(ObservableValue<? extends ConnectionController.State> state, ConnectionController.State before, ConnectionController.State now) {
                if (now != ConnectionController.State.CONNECTED) return;
                connection.stateProperty().removeListener(this);
                // Working out a dozen prices would hold up the window in the very moment in which everything fills.
                Thread.ofVirtual().name("demo-alerts").start(DemoAlerts.this::fill);
            }
        });
    }

    /** Alarms in every state, near to the prices of the moment. None of them tells anything by itself. */
    private void fill() {
        price("Demo Technologie AG", true, "1.008", "Ausbruch über das letzte Hoch", "", 3, null, true);
        price("Demo Chemie AG", false, "0.97", "Dann nachkaufen", "", 6, null, true);
        price("Demo Discount-Call 2", true, "1.12", "Halbe Position verkaufen", "Handelsideen", 2, clock.instant().plus(30, ChronoUnit.DAYS), true);
        price("Demo Bank AG", false, "0.96", "", "", 9, null, false);
        kind("Demo Software SE", "change", Map.of("percent", "3", "direction", "any"), "", true);
        kind("Demo Automobil AG", "trailing", Map.of("percent", "5"), "Gewinn absichern", false);
        kind("Demo Turbo Long", "knock_out", Map.of("percent", "10"), "", false);
        kind("Demo Pharma AG", "news", Map.of("words", "Zulassung, Studie"), "", true);
        kind("Demo Handel AG", "date", Map.of("days", "1"), "", true);
        proposed("Demo Versicherung AG", "0.955", "Darunter bricht die Unterstützung der letzten Wochen");
        done("Demo Energie AG", "0.99");
        list();
    }

    /** One for all the shares behind the products in the depot; so much none of them falls on an ordinary day. */
    private void list() {
        Instant now = clock.instant();
        AlertCondition fall = new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, BigDecimal.valueOf(8));
        desk.restore(new Alert("demo-list", null, null, new ListCondition(OwnLists.UNDERLYINGS, "Meine Basiswerte", fall), "", "", "", true, null, true, false,
                now.minus(4, ChronoUnit.DAYS), null, AlertMemory.EMPTY, now, null));
    }

    private static Optional<Instrument> named(String name) {
        for (Instrument product : List.of(DemoMarket.PRODUCT, DemoMarket.SECOND_PRODUCT, DemoMarket.TURBO)) if (product.name().equals(name)) return Optional.of(product);
        return DemoCompanies.all().stream().map(DemoCompanies.Company::instrument).filter(instrument -> instrument.name().equals(name)).findFirst();
    }

    private static Listing venue(Instrument instrument) {
        return DemoMarket.listing(instrument, instrument.exchangeIds().getFirst());
    }

    private BigDecimal now(Instrument instrument) {
        return market.load(venue(instrument)).last().orElseThrow().price();
    }

    /** With as many digits as a person would type. */
    private static BigDecimal mark(BigDecimal price, String factor) {
        BigDecimal mark = price.multiply(new BigDecimal(factor));
        return mark.setScale(mark.doubleValue() >= 100 ? 0 : mark.doubleValue() >= 10 ? 1 : mark.doubleValue() >= 1 ? 2 : 3, RoundingMode.HALF_UP);
    }

    private void price(String name, boolean above, String factor, String note, String by, int days, Instant until, boolean on) {
        named(name).ifPresent(instrument -> {
            BigDecimal mark = mark(now(instrument), factor);
            put(instrument, above ? PriceCondition.above(mark) : PriceCondition.below(mark), note, by, false, until, on, false, days, null);
        });
    }

    private void kind(String name, String kind, Map<String, String> settings, String note, boolean repeating) {
        // Not asked whether it is available: the barrier of the turbo is only looked up now, and until then its alarm waits.
        desk.kinds().find(kind).ifPresent(known -> named(name)
                .ifPresent(instrument -> put(instrument, known.read(settings), note, "", repeating, null, true, false, 1, null)));
    }

    private void proposed(String name, String factor, String why) {
        named(name).ifPresent(instrument -> put(instrument, PriceCondition.below(mark(now(instrument), factor)), why, "Handelsberater", false, null, true, true, 0, null));
    }

    private void done(String name, String factor) {
        named(name).ifPresent(instrument -> {
            BigDecimal mark = mark(now(instrument), factor), then = mark.add(BigDecimal.ONE.movePointLeft(2));
            String at = AlertText.price(mark, instrument.currency());
            Instant yesterday = clock.instant().atZone(clock.getZone()).toLocalDate().minusDays(1).atTime(LocalTime.of(15, 42)).atZone(clock.getZone()).toInstant();
            put(instrument, PriceCondition.above(mark), "", "", false, null, false, false, 5,
                    new AlertHit(yesterday, then, "über " + at, "ist über " + at + " gestiegen", "", false, true));
        });
    }

    private void put(Instrument instrument, AlertCondition condition, String note, String by, boolean repeating, Instant until, boolean on, boolean proposed,
                     int days, AlertHit hit) {
        Instant now = clock.instant(), created = now.minus(days, ChronoUnit.DAYS);
        // Watched up to this moment, so that nothing of the time before is looked up and reported.
        desk.restore(new Alert("demo-" + instrument.id(), instrument, venue(instrument), condition, note, by, "", repeating, until, on, proposed,
                created, now(instrument), AlertMemory.EMPTY, now, hit));
    }

    // ── At a click ─────────────────────────────────────────────

    /** Brings about what the alarm waits for, on the JavaFX thread; empty when the demo cannot. */
    Optional<Runnable> trigger(AlertView view) {
        Alert alert = view.alert();
        if (!alert.on() || alert.proposed()) return Optional.empty();
        // Of a whole list the one that is nearest.
        if (!view.parts().isEmpty()) return view.parts().stream().map(this::trigger).flatMap(Optional::stream).findFirst();
        if (alert.condition() instanceof NewsCondition news && alert.instrument() != null) {
            return Optional.of(() -> desk.happened(List.of(new Happening(Happening.NEWS, "demo:" + System.nanoTime(), clock.instant(),
                    "Simulierte Meldung: " + alert.name() + (news.words().isEmpty() ? " legt Zahlen vor" : ", " + news.words().getFirst()), "",
                    Happening.keysOf(alert.instrument())))));
        }
        if (view.mark() == null || view.spot() == null || view.follows() == null) return Optional.empty();
        // What counts at a close cannot be brought about by a single price.
        if ("close".equals(alert.condition().settings().get("when"))) return Optional.empty();
        return Optional.of(() -> push(view));
    }

    /** Sends the price over the mark; one that is there already has to come back first. */
    private void push(AlertView view) {
        BigDecimal mark = view.mark(), now = view.spot().price();
        // An average goes along with the price for a part of the way, so the price has to go further.
        double far = view.alert().condition() instanceof AverageCondition ? 0.012 : 0.002;
        boolean back = view.beyond(), up = back ? now.compareTo(mark) >= 0 : mark.compareTo(now) > 0;
        // A change that has been told counts again once a quarter of it is made up for.
        if (back) quote(view.follows(), beyond(mark, !up, view.alert().condition() instanceof ChangeCondition ? 0.03 : far));
        after(back ? TURN : Duration.millis(1), () -> quote(view.follows(), beyond(mark, up, far)));
        after(STAY, () -> market.release(view.follows()));
    }

    private static BigDecimal beyond(BigDecimal mark, boolean up, double far) {
        return AlertText.rounded(mark.multiply(BigDecimal.valueOf(up ? 1 + far : 1 - far)));
    }

    private void quote(Listing listing, BigDecimal price) {
        market.quote(listing, price.toPlainString(), price.toPlainString());
    }

    private static void after(Duration time, Runnable run) {
        PauseTransition pause = new PauseTransition(time);
        pause.setOnFinished(event -> run.run());
        pause.playFromStart();
    }
}
