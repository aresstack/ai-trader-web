package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.daily.DailyText;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * What a part of a report stands on, as a small table: one line for every subject with its price and its move, or a date with
 * its time. Whoever wants to know more points at a line to read the statements with their source, and clicks to see it.
 */
final class EvidenceRows extends VBox {
    /** So many lines are there at once; the others come with a click. */
    private static final int FEW = 7;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN);
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("d.M., HH:mm", Locale.GERMAN);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EE d.M.", Locale.GERMAN);

    /** What a line does when somebody clicks it. */
    interface Clicks {
        void open(DailyFact fact);

        void menu(DailyFact fact, Node at, double screenX, double screenY);
    }

    /** Everything a report knows about one subject. */
    private record Line(String subject, List<DailyFact> facts) {
        /** The figures to show: those the text speaks of, for an index may have closed and be quoted for the next opening too. */
        Optional<DailyFact> priced(List<String> cited) {
            Comparator<DailyFact> read = Comparator.comparingInt(fact -> cited.contains(fact.id()) ? cited.indexOf(fact.id()) : Integer.MAX_VALUE);
            return facts.stream().filter(fact -> !fact.level().isEmpty() || fact.change() != null).min(read);
        }
    }

    private EvidenceRows(List<? extends Node> rows, String others) {
        getStyleClass().add("evidence");
        setMinWidth(0);
        boolean all = rows.size() <= FEW + 1;
        getChildren().addAll(all ? rows : rows.subList(0, FEW));
        if (all) return;
        Hyperlink more = AdvisorMay.press(new Hyperlink((rows.size() - FEW) + " weitere"));
        more.getStyleClass().add("evidence-more");
        more.setTooltip(new Tooltip(others));
        more.setOnAction(event -> {
            getChildren().remove(more);
            getChildren().addAll(rows.subList(FEW, rows.size()));
        });
        getChildren().add(more);
    }

    /** Null when the part has nothing to show beside its text. */
    static EvidenceRows of(DailyReport report, DailySection section, ZoneId zone, Clicks clicks) {
        List<String> cited = report.part(section).stream().flatMap(part -> part.sentences().stream()).flatMap(sentence -> sentence.facts().stream()).distinct().toList();
        List<? extends Node> rows = switch (section) {
            case MARKETS, MINE -> lines(report.facts(section)).stream().flatMap(line -> line.priced(cited).map(price -> priced(line, price, zone, clicks)).stream()).toList();
            case WORLD -> lines(report.facts(section)).stream().map(line -> topic(line, zone, clicks)).toList();
            case DATES -> report.facts(section).stream().filter(fact -> fact.day() != null).sorted(Comparator.comparing(DailyFact::day).thenComparing(fact -> fact.time() == null ? LocalTime.MAX : fact.time()))
                    .map(fact -> date(fact, report, zone, clicks)).toList();
            case REVIEW -> report.outcomes().stream().map(EvidenceRows::outcome).toList();
            // What to look at says everything itself, until it is known what became of it.
            case WATCH -> List.<Node>of();
        };
        if (rows.isEmpty()) return null;
        return new EvidenceRows(rows, section == DailySection.MINE ? "Deine übrigen Werte" : "Der Rest der Liste");
    }

    /** What became of the points a report named, read in it later; null while nobody knows. */
    static EvidenceRows became(List<WatchOutcome> outcomes) {
        return outcomes.isEmpty() ? null : new EvidenceRows(outcomes.stream().map(EvidenceRows::outcome).toList(), "Der Rest der Liste");
    }

    private static List<Line> lines(List<DailyFact> facts) {
        Map<String, List<DailyFact>> bySubject = new LinkedHashMap<>();
        for (DailyFact fact : facts) if (!fact.subject().isEmpty()) bySubject.computeIfAbsent(fact.subject(), subject -> new ArrayList<>()).add(fact);
        return bySubject.entrySet().stream().map(entry -> new Line(entry.getKey(), entry.getValue())).toList();
    }

    private static Node priced(Line line, DailyFact price, ZoneId zone, Clicks clicks) {
        Label level = cell(price.level(), "evidence-level");
        Label change = cell(price.change() == null ? "" : DailyText.signed(price.change()), "evidence-change");
        if (price.change() != null && !change.getText().startsWith("±")) change.getStyleClass().add(price.change() > 0 ? "up" : "down");
        return row(price, line.facts(), zone, clicks, name(line.subject()), level, change);
    }

    private static Node topic(Line line, ZoneId zone, Clicks clicks) {
        Label name = name(line.subject());
        long sources = line.facts().stream().map(DailyFact::url).filter(url -> !url.isEmpty()).distinct().count();
        Label news = cell(sources == 0 ? "" : sources == 1 ? "1 Quelle" : sources + " Quellen", "evidence-note");
        return row(line.facts().getFirst(), line.facts(), zone, clicks, name, news);
    }

    private static Node date(DailyFact fact, DailyReport report, ZoneId zone, Clicks clicks) {
        String day = fact.day().equals(report.day()) ? "" : DAY.format(fact.day());
        String when = fact.time() == null ? day : (day + " " + TIME.format(fact.time())).strip();
        Label time = cell(when.isEmpty() ? "heute" : when, "evidence-time");
        return row(fact, List.of(fact), zone, clicks, time, name(fact.subject()));
    }

    private static Node outcome(WatchOutcome outcome) {
        Label state = cell(outcome.state().label(), "evidence-note");
        String icon = switch (outcome.state()) {
            case CAME_TRUE -> Icons.CHECK;
            case CAME_DIFFERENTLY -> Icons.CLOSE;
            case OPEN -> Icons.CLOCK;
        };
        Label name = name(outcome.point().subject());
        name.setGraphic(Icons.of(icon, 13));
        name.getStyleClass().add("outcome-" + outcome.state().name().toLowerCase(Locale.ROOT).replace('_', '-'));
        HBox row = line(name, state);
        Tooltip.install(row, tip("Gesagt: " + DailyText.plain(outcome.point().text()) + (outcome.text().isEmpty() ? "" : "\nGeworden: " + DailyText.plain(outcome.text()))));
        return row;
    }

    private static Node row(DailyFact leads, List<DailyFact> facts, ZoneId zone, Clicks clicks, Node... cells) {
        HBox row = line(cells);
        Tooltip.install(row, tip(statements(facts, zone)));
        if (leads.place() != null) {
            row.getStyleClass().add("clickable");
            row.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) clicks.open(leads);
            });
        }
        row.setOnContextMenuRequested(event -> {
            clicks.menu(leads, row, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        return row;
    }

    private static HBox line(Node... cells) {
        HBox row = new HBox(8, cells);
        row.getStyleClass().add("evidence-row");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(0);
        return row;
    }

    /** Every statement with who says so and when, which is what makes a number a fact. */
    private static String statements(List<DailyFact> facts, ZoneId zone) {
        return facts.stream().map(fact -> DailyText.plain(fact.statement()) + "\n" + source(fact, zone)).collect(Collectors.joining("\n\n"));
    }

    static String source(DailyFact fact, ZoneId zone) {
        String from = fact.source().isEmpty() ? "eigene Auswertung" : fact.source();
        return "Quelle: " + from + (fact.at() == null ? "" : ", " + MOMENT.format(fact.at().atZone(zone)) + " Uhr");
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(430);
        return tip;
    }

    private static Label name(String text) {
        Label name = new Label(text);
        name.getStyleClass().add("evidence-name");
        name.setMinWidth(0);
        // "Discount-Call auf …" says nothing without its end, so a long name takes a second line.
        name.setWrapText(true);
        name.setMinHeight(Region.USE_PREF_SIZE);
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);
        return name;
    }

    private static Label cell(String text, String style) {
        Label cell = new Label(text);
        cell.getStyleClass().add(style);
        cell.setMinWidth(Region.USE_PREF_SIZE);
        return cell;
    }
}
