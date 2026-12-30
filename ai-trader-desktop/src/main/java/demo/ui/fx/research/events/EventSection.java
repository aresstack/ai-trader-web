package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.research.ResearchViews;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** The dates of the selected share for its overview: what comes next, and what former reports did to its price. */
final class EventSection implements ResearchViews.Section {
    private static final int AHEAD = 120, MOST = 4;

    private final EventDesk desk;
    private final VBox box = new VBox(6);
    private final List<AutoCloseable> subscriptions = new ArrayList<>();
    private Instrument instrument;
    private long asked;

    EventSection(EventDesk desk) {
        this.desk = desk;
        box.getStyleClass().add("event-section");
        subscriptions.add(desk.upcoming().onChange(() -> Platform.runLater(this::load)));
        paint(List.of(), null);
    }

    @Override public Node node() {
        return box;
    }

    @Override public void show(Selection selection) {
        instrument = selection == null ? null : selection.instrument();
        load();
    }

    private void load() {
        long number = ++asked;
        Instrument wanted = instrument;
        if (wanted == null) {
            paint(List.of(), null);
            return;
        }
        desk.worker().execute(() -> {
            LocalDate today = desk.today();
            List<UpcomingEvent> dates = desk.upcoming().between(wanted, today, today.plusDays(AHEAD));
            // Asked for each time: the underlying of a product or a ticker may have become known since.
            desk.upcoming().prepare(wanted);
            EarningsRecord record = desk.upcoming().history(wanted).orElse(null);
            Platform.runLater(() -> {
                if (number == asked) paint(dates, record);
            });
        });
    }

    private void paint(List<UpcomingEvent> dates, EarningsRecord record) {
        List<Node> lines = new ArrayList<>();
        for (UpcomingEvent date : dates.stream().limit(MOST).toList()) {
            lines.add(text(date.sentence(), "event-strong"));
        }
        if (lines.isEmpty()) lines.add(text(instrument == null ? "Kein Wert gewählt." : "In den nächsten Monaten ist kein Termin bekannt.", "muted"));
        if (record != null && !record.sentence().isEmpty()) lines.add(text(record.sentence(), ""));
        if (record != null && record.reports().stream().anyMatch(report -> report.reaction().isPresent())) {
            ReactionBars bars = new ReactionBars();
            bars.show(record.reports(), desk.today());
            lines.add(bars);
        }
        box.getChildren().setAll(lines);
    }

    private static Label text(String text, String style) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        if (!style.isEmpty()) label.getStyleClass().add(style);
        return label;
    }

    @Override public void close() {
        for (AutoCloseable subscription : subscriptions) {
            try {
                subscription.close();
            } catch (Exception ignored) {
                // The subscriptions of the calendar throw nothing.
            }
        }
    }
}
