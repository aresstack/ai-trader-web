package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ReportOutcome;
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
import javafx.scene.control.Labeled;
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
 * nothing to say. Of a warrant or knock-out it also says what the figures do to its price, which can fall although the
 * share rises. A click opens the calendar at that date.
 */
public final class DatesAhead extends VBox implements AutoCloseable {
    private static final int MOST = 3, MOST_OTHERS = 5;
    /** What figures do to a product stands there together with them, unless its prices take longer than this. */
    private static final Duration TOGETHER = Duration.millis(600);

    /**
     * What is known about the dates of one security.
     *
     * @param figures whether it is a product and the figures of the company behind it can be put into numbers
     */
    private record Answer(LocalDate today, LocalDate until, boolean usual, List<UpcomingEvent> warnings, List<UpcomingEvent> others, boolean unknown, boolean figures) {
    }

    /**
     * One line as it is read.
     *
     * @param date null for the hint that nobody knows when the figures come
     */
    private record Line(UpcomingEvent date, String text, String tip) {
    }

    private final EventDesk desk;
    private final Consumer<UpcomingEvent> open;
    private final List<AutoCloseable> subscriptions = new ArrayList<>();
    /** The calendar reads many dates one after the other; the strip looks at them once. */
    private final PauseTransition soon = new PauseTransition(Duration.millis(200));
    private final PauseTransition patience = new PauseTransition(TOGETHER);
    private Instrument instrument;
    private LocalDate until;
    private Answer dates;
    /** How one piece of the product stands that is bought now; null while that is not known. */
    private ProductSituation situation;
    private Subscription following;
    private List<Line> shown = List.of();
    /** Where the words of each line stand. */
    private final List<Labeled> texts = new ArrayList<>();
    /** Counts what was asked for and what was put together: only the latest answer is shown. */
    private long asked, turns;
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
        patience.setOnFinished(event -> tell());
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
        if (another) forget();
        load();
    }

    private void forget() {
        if (following != null) following.close();
        following = null;
        dates = null;
        situation = null;
        turns++;
        patience.stop();
        paint(List.of());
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
        background(() -> {
            Answer answer = answer(wanted, end);
            Platform.runLater(() -> {
                if (closed || number != asked) return;
                dates = answer;
                if (answer.figures()) follow();
                tell();
            });
        });
    }

    /** The prices of a product matter only with figures ahead. */
    private void follow() {
        if (following != null) return;
        Instrument wanted = instrument;
        following = desk.context().research().find(ProductSituations.class).map(products -> products.follow(wanted, now -> {
            if (!now.isLoading()) Platform.runLater(() -> stands(wanted, now.of(null)));
        })).orElse(null);
        if (following != null) patience.playFromStart();
    }

    private void stands(Instrument wanted, ProductSituation now) {
        if (closed || wanted != instrument) return;
        situation = now;
        tell();
    }

    /** Puts together what is known; what a product is worth is calculated in the background. */
    private void tell() {
        Answer answer = dates;
        ProductSituation now = situation;
        // A line that grows a moment later would push away the buttons below it.
        if (closed || answer == null || now == null && patience.getStatus() == Animation.Status.RUNNING) return;
        long turn = ++turns;
        background(() -> {
            List<Line> lines = lines(answer, now);
            Platform.runLater(() -> {
                if (!closed && turn == turns) paint(lines);
            });
        });
    }

    private void background(Runnable task) {
        try {
            desk.worker().execute(task);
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
        List<UpcomingEvent> reports = warnings.stream().filter(event -> event.type() == UpcomingEvent.Type.REPORT).toList();
        return new Answer(today, last, end == null, warnings, others, reports.isEmpty() && !events.searching(wanted) && !events.reportsKnown(wanted, last),
                desk.links().of(wanted).product() && reports.stream().anyMatch(event -> event.usualMove().isPresent()));
    }

    /** Calendar days the user usually holds something, from "Mein Handel". */
    private int usualDays() {
        int trading = desk.context().research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard).horizon().tradingDays();
        return Math.max(1, trading * 7 / 5);
    }

    private static List<Line> lines(Answer answer, ProductSituation situation) {
        String more = more(answer);
        List<Line> lines = new ArrayList<>();
        answer.warnings().stream().limit(MOST).map(event -> warning(event, situation, more)).forEach(lines::add);
        if (answer.unknown()) {
            lines.add(new Line(null, "Wann die nächsten Quartalszahlen kommen, ist nicht bekannt.", "Der Kalender kennt für diese Firma keinen Termin. Das ist keine Entwarnung:\n"
                    + "Bei kurzer Haltedauer lohnt ein Blick auf die Seite der Firma, meist unter „Investor Relations“." + more));
        }
        return lines;
    }

    private static Line warning(UpcomingEvent event, ProductSituation situation, String more) {
        ReportOutcome outcome = situation == null ? null : event.outcome(situation).orElse(null);
        List<String> tip = new ArrayList<>();
        if (event.guessed()) tip.add("Angekündigt ist der Tag noch nicht. Die Schätzung stimmt meist auf eine Woche genau.");
        if (outcome != null) {
            if (!outcome.reason().isEmpty()) tip.add(outcome.reason());
            tip.add("Ein Stück bringt " + outcome.amounts() + ".");
        }
        if (event.type() == UpcomingEvent.Type.REPORT && event.moment().filter(GermanMoment::overnight).isPresent()) tip.add(EventPhrases.NO_STOP);
        tip.add(event.entry().isPresent() ? "Klick zeigt den Termin im Kalender." : "Klick zeigt diese Woche im Kalender.");
        String text = outcome == null || outcome.sentence().isEmpty() ? event.sentence() : event.sentence() + " " + outcome.sentence();
        return new Line(event, EventTile.together(text), String.join("\n", tip) + more);
    }

    /** With the same dates only words change: a button that is replaced loses the click that has just begun. */
    private void paint(List<Line> next) {
        if (next.equals(shown)) return;
        if (!dates(next).equals(dates(shown))) {
            texts.clear();
            getChildren().setAll(next.stream().map(this::row).toList());
        }
        for (int k = 0; k < next.size(); k++) {
            Labeled line = texts.get(k);
            if (!next.get(k).text().equals(line.getText())) line.setText(next.get(k).text());
            line.getTooltip().setText(next.get(k).tip());
        }
        shown = next;
        setVisible(!next.isEmpty());
    }

    private static List<UpcomingEvent> dates(List<Line> lines) {
        return lines.stream().map(Line::date).toList();
    }

    private Node row(Line about) {
        UpcomingEvent event = about.date();
        if (event == null) {
            Labeled unknown = line(new Label());
            unknown.getStyleClass().add("caption");
            return unknown;
        }
        Button line = line(AdvisorMay.press(new Button()));
        line.getStyleClass().setAll("dates-ahead-line");
        line.setOnAction(pressed -> open.accept(event));
        HBox row = new HBox(6, Icons.of(Icons.ALERT, Ui.ICON_SIZE), line);
        row.setAlignment(Pos.TOP_LEFT);
        row.getStyleClass().add("dates-ahead-warning");
        HBox.setHgrow(line, Priority.ALWAYS);
        return row;
    }

    private <T extends Labeled> T line(T line) {
        line.setWrapText(true);
        line.setMinHeight(Region.USE_PREF_SIZE);
        line.setMaxWidth(Double.MAX_VALUE);
        line.setAlignment(Pos.TOP_LEFT);
        line.setTooltip(EventTile.tooltip(""));
        texts.add(line);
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
        patience.stop();
        if (following != null) following.close();
        for (AutoCloseable subscription : subscriptions) {
            try {
                subscription.close();
            } catch (Exception ignored) {
                // The subscriptions of the calendar throw nothing.
            }
        }
    }
}
