package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a security has ahead of it while somebody is about to buy it: the next report of its company, the end of a
 * product, for a product on an index the central bank tomorrow. One sentence each, and no room at all while there is
 * nothing to say. A click opens the calendar at that date.
 */
public final class DatesAhead extends VBox implements AutoCloseable {
    private static final int MOST = 3, MOST_OTHERS = 5;

    /** What is shown about one security. */
    private record Answer(LocalDate today, LocalDate until, boolean usual, List<UpcomingEvent> warnings, List<UpcomingEvent> others, boolean unknown) {
    }

    private final EventDesk desk;
    private final Consumer<UpcomingEvent> open;
    private final List<AutoCloseable> subscriptions = new ArrayList<>();
    /** The calendar reads many dates one after the other; the strip looks at them once. */
    private final PauseTransition soon = new PauseTransition(Duration.millis(200));
    private Instrument instrument;
    private LocalDate until;
    private Answer shown;
    private long asked;
    private boolean closed;

    DatesAhead(EventDesk desk, Consumer<UpcomingEvent> open) {
        super(2);
        this.desk = desk;
        this.open = open;
        setId("dates-ahead");
        getStyleClass().add("dates-ahead");
        managedProperty().bind(visibleProperty());
        setVisible(false);
        soon.setOnFinished(event -> load());
        subscriptions.add(desk.upcoming().onChange(this::later));
        desk.context().research().find(TraderProfiles.class).ifPresent(profiles -> subscriptions.add(profiles.onChange(profile -> later())::close));
    }

    /** A security about to be bought, for as long as the user usually holds one; null while nothing is bought. */
    public void show(Instrument bought) {
        show(bought, null);
    }

    /** The same with the day the position is to end. */
    public void show(Instrument bought, LocalDate end) {
        if (bought != null && instrument != null && bought.id().equals(instrument.id()) && Objects.equals(end, until)) return;
        if (bought == null && instrument == null) return;
        boolean another = bought == null || instrument == null || !bought.id().equals(instrument.id());
        instrument = bought;
        until = end;
        // What was said about another security must not stand beside this one, not even for a moment.
        if (another) paint(null);
        load();
    }

    private void later() {
        Platform.runLater(() -> {
            if (!closed && instrument != null && soon.getStatus() != Animation.Status.RUNNING) soon.playFromStart();
        });
    }

    private void load() {
        long number = ++asked;
        Instrument wanted = instrument;
        LocalDate end = until;
        if (closed || wanted == null) return;
        try {
            desk.worker().execute(() -> {
                Answer answer = answer(wanted, end);
                Platform.runLater(() -> {
                    if (!closed && number == asked) paint(answer);
                });
            });
        } catch (RuntimeException rejected) {
            // The program is closing.
        }
    }

    private Answer answer(Instrument wanted, LocalDate end) {
        UpcomingEvents events = desk.upcoming();
        events.prepare(wanted);
        LocalDate today = desk.today(), last = end == null ? today.plusDays(usualDays()) : end;
        List<UpcomingEvent> warnings = events.warnings(wanted, today, last);
        List<UpcomingEvent> others = Stream.concat(events.between(wanted, today, last).stream(), events.market(today, last).stream())
                .filter(event -> !warnings.contains(event)).sorted(Comparator.comparing(UpcomingEvent::day)).limit(MOST_OTHERS).toList();
        boolean report = warnings.stream().anyMatch(event -> event.type() == UpcomingEvent.Type.REPORT);
        return new Answer(today, last, end == null, warnings, others, !report && !events.searching(wanted) && !events.reportsKnown(wanted, last));
    }

    /** Calendar days the user usually holds something, from "Mein Handel". */
    private int usualDays() {
        int trading = desk.context().research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard).horizon().tradingDays();
        return Math.max(1, trading * 7 / 5);
    }

    private void paint(Answer answer) {
        if (answer != null && answer.equals(shown)) return;
        shown = answer;
        List<Node> lines = new ArrayList<>();
        if (answer != null) {
            String more = more(answer);
            answer.warnings().stream().limit(MOST).forEach(event -> lines.add(warning(event, more)));
            if (answer.unknown()) lines.add(unknown(more));
        }
        getChildren().setAll(lines);
        setVisible(!lines.isEmpty());
    }

    private Node warning(UpcomingEvent event, String more) {
        Button line = AdvisorMay.press(new Button(EventTile.together(event.sentence())));
        line.getStyleClass().setAll("dates-ahead-line");
        line.setWrapText(true);
        line.setMinHeight(Region.USE_PREF_SIZE);
        line.setMaxWidth(Double.MAX_VALUE);
        line.setAlignment(Pos.TOP_LEFT);
        line.setOnAction(pressed -> open.accept(event));
        String sure = event.guessed() ? "Angekündigt ist der Tag noch nicht. Die Schätzung stimmt meist auf eine Woche genau.\n" : "";
        line.setTooltip(new Tooltip(sure + (event.entry().isPresent() ? "Klick zeigt den Termin im Kalender." : "Klick zeigt diese Woche im Kalender.") + more));
        Node sign = Icons.of(Icons.ALERT, Ui.ICON_SIZE);
        HBox row = new HBox(6, sign, line);
        row.setAlignment(Pos.TOP_LEFT);
        row.getStyleClass().add("dates-ahead-warning");
        HBox.setHgrow(line, Priority.ALWAYS);
        return row;
    }

    private static Node unknown(String more) {
        Label line = new Label("Wann die nächsten Quartalszahlen kommen, ist nicht bekannt.");
        line.getStyleClass().add("caption");
        line.setWrapText(true);
        line.setMinHeight(Region.USE_PREF_SIZE);
        line.setTooltip(new Tooltip("Der Kalender kennt für diese Firma keinen Termin. Das ist keine Entwarnung:\nBei kurzer Haltedauer lohnt ein Blick auf die Seite der Firma, meist unter „Investor Relations“." + more));
        return line;
    }

    /** The dates that need no warning, for whoever wants to know them, and how far ahead was looked. */
    private static String more(Answer answer) {
        String others = answer.others().stream().map(UpcomingEvent::sentence).collect(Collectors.joining("\n"));
        return "\n\n" + (others.isEmpty() ? "" : "Außerdem:\n" + others + "\n\n") + "Geprüft bis " + EventPhrases.dayName(answer.until(), answer.today())
                + "." + (answer.usual() ? " So lange hältst du laut „Mein Handel“ meistens." : "");
    }

    @Override public void close() {
        closed = true;
        soon.stop();
        for (AutoCloseable subscription : subscriptions) {
            try {
                subscription.close();
            } catch (Exception ignored) {
                // The subscriptions of the calendar throw nothing.
            }
        }
    }
}
