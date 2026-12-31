package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import demo.ui.fx.notify.NoticeTimes;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * The alarms as lines in the charts: each at the price it goes off at, to be dragged to another one where it has a
 * price of its own. One that has gone off stays for the rest of the day, so that a click on its notice shows the place.
 */
final class AlertLines implements PriceLines.Source, AutoCloseable {
    private static final String NEW = "alert-new";
    private static final Duration AFTERWARDS = Duration.ofHours(12);

    /** Where an alarm would lie that is just being entered. */
    private record Entered(Instrument instrument, Listing listing, BigDecimal price) {
    }

    private final AlertDesk desk;
    private final PriceLines charts;
    private final Predicate<Alert> elsewhere;
    private final Clock clock;
    private final List<Subscription> subscriptions = new ArrayList<>();
    private volatile Entered entered;
    private volatile List<String> drawn = List.of();
    /** How the alarms stood at the last change. Charts ask often and on the JavaFX thread; working it out each time took it seconds. */
    private volatile List<AlertView> known = List.of();

    /** @param elsewhere alarms another line stands for already, e.g. the stop of a trade plan */
    AlertLines(AlertDesk desk, PriceLines charts, Predicate<Alert> elsewhere, Clock clock) {
        this.desk = desk;
        this.charts = charts;
        this.elsewhere = elsewhere;
        this.clock = clock;
        subscriptions.add(charts.register(this));
        subscriptions.add(desk.onChange(this::look));
        look();
    }

    @Override public List<PriceLines.Line> lines(Instrument instrument, Listing listing) {
        List<PriceLines.Line> lines = new ArrayList<>();
        for (AlertView view : known) {
            if (view.mark() == null || !shown(view) || !fits(view.follows(), instrument, listing) || elsewhere.test(view.alert())) continue;
            Alert alert = view.alert();
            boolean live = view.state() != AlertView.State.PROPOSED && alert.on();
            lines.add(new PriceLines.Line(alert.id(), view.state() == AlertView.State.PROPOSED ? PriceLines.Kind.IDEA : PriceLines.Kind.ALARM,
                    view.mark(), label(view, instrument), live && alert.condition().movable()));
        }
        Entered now = entered;
        if (now != null && fits(now.listing, instrument, listing)) {
            lines.add(new PriceLines.Line(NEW, PriceLines.Kind.ALARM, now.price, "neuer Alarm", false));
        }
        return lines;
    }

    private boolean shown(AlertView view) {
        return switch (view.state()) {
            case ARMED, WAITING, PROPOSED -> true;
            case FRESH, DONE -> view.alert().on() || Duration.between(view.alert().last().time(), clock.instant()).compareTo(AFTERWARDS) < 0;
            case OFF, EXPIRED -> false;
        };
    }

    /** The same security, and a venue whose prices are the same money. */
    private static boolean fits(Listing follows, Instrument instrument, Listing listing) {
        if (follows == null || instrument == null || !follows.instrumentId().equals(instrument.id())) return false;
        return listing == null || listing.id().equals(follows.id()) || listing.currency().equalsIgnoreCase(follows.currency());
    }

    private String label(AlertView view, Instrument charted) {
        Alert alert = view.alert();
        // The barrier of a warrant lies in the chart of its underlying: there it has to say whose alarm it is.
        String text = alert.instrument() == null || alert.instrument().id().equals(charted.id()) ? alert.text() : alert.line();
        if (view.state() == AlertView.State.PROPOSED) return "Vorschlag " + text;
        if (alert.on()) return text;
        Instant when = alert.last().time();
        return "ausgelöst " + NoticeTimes.moment(when, clock.instant(), clock.getZone());
    }

    @Override public void moved(PriceLines.Line line, Instrument instrument, Listing listing, BigDecimal price) {
        desk.move(line.id(), price);
    }

    /** Shows where an alarm would lie while it is being entered; a null price takes that away. */
    void preview(Instrument instrument, Listing listing, BigDecimal price) {
        Entered next = price == null || instrument == null || listing == null ? null : new Entered(instrument, listing, price);
        if (Objects.equals(next, entered)) return;
        entered = next;
        charts.changed();
    }

    /** Some marks move by themselves, e.g. five percent below the highest price. Called every few seconds. */
    synchronized void look() {
        List<AlertView> views = desk.views();
        known = views;
        List<String> now = new ArrayList<>();
        for (AlertView view : views) {
            if (view.mark() != null && shown(view)) now.add(view.alert().id() + ' ' + view.mark() + ' ' + view.state() + ' ' + view.alert().text() + ' ' + view.follows());
        }
        // The order follows the distance and says nothing here.
        now.sort(null);
        if (now.equals(drawn)) return;
        drawn = List.copyOf(now);
        charts.changed();
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
    }
}
