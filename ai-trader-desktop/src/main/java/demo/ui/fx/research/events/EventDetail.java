package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.MarketReactions;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * One date in full. Before it: when it is, how sure that is, what is expected, how far the price usually jumps and what
 * that means for the shares and warrants of the user. After it: what came out and what the price made of it. An economic
 * figure says what it measures, why it counts and what Dow, Dax and the dollar did the last time. The last day of an own
 * warrant says what the warrant still needs.
 */
final class EventDetail extends VBox implements AutoCloseable {
    private final EventDesk desk;
    private final EventActions actions;
    private final EventTile.Clicks clicks;
    private final Label title = new Label();
    private final StackPane mark = new StackPane();
    private final Label own = new Label();
    private final IconButton chart = new IconButton(Icons.CANDLES, "Chart öffnen");
    private final StackPane chartPlace = new StackPane(chart);
    private final Tooltip chartTip = new Tooltip("Chart öffnen");
    private final IconButton bell = new IconButton(Icons.BELL, "Erinnere mich");
    private final ContextMenu bellMenu = new ContextMenu();
    private final VBox body = new VBox(10);
    private final ScrollPane scroll = new ScrollPane(body);
    /** How an own product stands, beside its last day. */
    private final ProductView product;
    /** What a report ahead means for what the user has of the company. */
    private final ReportStakes stakes;
    private CalendarItem item;
    private EventFacts facts;
    /** Counts what was asked for: an answer about a date shown before is dropped. */
    private long asked;

    EventDetail(EventDesk desk, EventActions actions, EventTile.Clicks clicks, Runnable onClose) {
        this.desk = desk;
        this.actions = actions;
        this.clicks = clicks;
        product = ProductView.of(desk.context().research(), ProductView.Size.SMALL);
        stakes = new ReportStakes(desk);
        setId("events-detail");
        getStyleClass().add("event-detail");
        title.getStyleClass().addAll("title-large", "event-detail-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        own.getStyleClass().add("event-detail-own");
        own.setWrapText(true);
        own.setMinHeight(Region.USE_PREF_SIZE);
        chart.setId("events-chart");
        chart.setOnAction(event -> actions.pick(item, Chart.IN_FRONT));
        chart.setTooltip(null);
        Tooltip.install(chartPlace, chartTip);
        bell.setId("events-remind");
        bell.setOnAction(event -> {
            bellMenu.getItems().setAll(actions.reminders(item));
            bellMenu.show(bell, Side.BOTTOM, 0, 2);
        });
        IconButton save = new IconButton(Icons.CALENDAR, "Als Kalenderdatei speichern, für Outlook, Google oder das Handy");
        save.setOnAction(event -> actions.export(List.of(item), item.title(), getScene().getWindow()));
        IconButton close = new IconButton(Icons.CLOSE, "Schließen");
        close.setId("events-close");
        close.setOnAction(event -> onClose.run());
        mark.setMinWidth(Region.USE_PREF_SIZE);
        HBox tools = new HBox(1, chartPlace, bell, save, close);
        tools.setMinWidth(Region.USE_PREF_SIZE);
        tools.setAlignment(Pos.TOP_RIGHT);
        HBox head = new HBox(6, mark, title, tools);
        head.setAlignment(Pos.TOP_LEFT);
        VBox top = new VBox(1, head, own);
        top.getStyleClass().add("event-detail-head");
        body.getStyleClass().add("event-detail-body");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("event-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().addAll(top, scroll);
    }

    CalendarItem item() {
        return item;
    }

    /** Shows a date with what is known at once; the rest is gathered in the background and comes in below. */
    void show(CalendarItem shown) {
        boolean other = item == null || !item.id().equals(shown.id());
        item = shown;
        if (other) {
            facts = null;
            scroll.setVvalue(0);
            if (shown.group() == CalendarItem.Group.REPORT) desk.history().request(shown.entry().subject());
            product.show(shown.group() == CalendarItem.Group.PRODUCT_END ? shown.own().instrument() : null);
        }
        paintHead();
        if (facts == null) paint(EventFacts.quick(desk, shown));
        gather();
    }

    /** Something it shows may have changed: prices, a reminder, the connection. */
    void refresh() {
        if (item == null) return;
        paintHead();
        gather();
    }

    private void gather() {
        CalendarItem wanted = item;
        long number = ++asked;
        desk.worker().execute(() -> {
            EventFacts found;
            try {
                found = EventFacts.of(desk, wanted);
            } catch (RuntimeException unavailable) {
                found = EventFacts.quick(desk, wanted);
            }
            EventFacts answer = found;
            Platform.runLater(() -> {
                if (number == asked && item == wanted) paint(answer);
            });
        });
    }

    @Override public void close() {
        product.close();
        stakes.close();
    }

    // --- Painting ------------------------------------------------------------------------------

    private void paintHead() {
        title.setText(item.title());
        mark.getChildren().setAll(EventTile.mark(item).stream().toList());
        mark.setManaged(item.mine());
        own.setText(item.mine() ? EventTile.first(item.own().text()) : "");
        own.setManaged(item.mine());
        own.setVisible(item.mine());
        boolean security = item.group().security();
        chartPlace.setManaged(security);
        chartPlace.setVisible(security);
        String gap = security ? actions.chartGap(item) : "";
        chart.setDisable(!gap.isEmpty());
        chartTip.setText(gap.isEmpty() ? "Chart öffnen" : gap);
        boolean reminded = actions.reminded(item);
        bell.getStyleClass().remove("event-reminded");
        if (reminded) bell.getStyleClass().add("event-reminded");
        bell.setTooltipText(reminded ? "Erinnerung ist gestellt" : "Erinnere mich");
    }

    private void paint(EventFacts known) {
        if (known.equals(facts)) return;
        facts = known;
        List<Node> parts = new ArrayList<>();
        parts.add(when());
        switch (item.group()) {
            case REPORT -> report(parts);
            case EX_DIVIDEND, DIVIDEND_PAYMENT, MEETING, SPLIT, CAPITAL, LISTING -> holder(parts);
            case PRODUCT_END -> end(parts);
            case HOLIDAY -> holiday(parts);
            default -> economic(parts);
        }
        sources().ifPresent(parts::add);
        body.getChildren().setAll(parts);
    }

    private Node when() {
        String on = CalendarText.on(item, desk.today());
        // "heute" and "morgen" alone leave the reader counting.
        if (!CalendarText.guessed(item) && !on.startsWith("am ")) on += ", " + BriefingText.day(item.day(), desk.today());
        Label day = text(item.group().security() ? item.group().label() + " " + on : EventTile.first(on));
        day.getStyleClass().add("event-detail-when");
        VBox box = new VBox(1, day);
        if (!item.moment().phrase().isEmpty()) {
            Label time = text(EventTile.first(item.moment().phrase()));
            if (!item.moment().local().isEmpty()) time.setTooltip(new Tooltip(item.moment().local()));
            box.getChildren().add(time);
        }
        String habit = item.day().isBefore(desk.today()) ? "" : CalendarText.habit(item, facts.record());
        if (!habit.isEmpty()) box.getChildren().add(text(habit));
        String certainty = CalendarText.certainty(item);
        if (!certainty.isEmpty()) {
            Label warn = text(certainty);
            warn.getStyleClass().add("event-certainty");
            warn.setGraphic(Icons.of(Icons.ALERT, 12));
            box.getChildren().add(warn);
        }
        return box;
    }

    private void report(List<Node> parts) {
        EventSubject subject = item.entry().subject();
        EarningsRecord record = facts.record();
        PastReport report = facts.report().orElse(null);
        String happened = report == null ? "" : report.sentence();
        if (!happened.isEmpty()) parts.add(strong(happened));
        String usual = record == null ? "" : record.sentence();
        if (!usual.isEmpty()) parts.add(happened.isEmpty() ? strong(usual) : text(usual));
        if (stakes.show(facts.stakes(), item.moment(), record)) parts.add(section("Was das für dich heißt", stakes));
        figures(CalendarText.earnings(item)).ifPresent(parts::add);
        long moves = record == null ? 0 : record.reports().stream().filter(past -> past.reaction().isPresent()).count();
        // The bar of this very report alone says no more than the sentence above.
        if (moves > (report != null && report.reaction().isPresent() ? 1 : 0)) {
            ReactionBars bars = new ReactionBars();
            bars.show(record.reports(), desk.today());
            parts.add(section("Kurs nach den letzten Berichten, in Prozent", bars));
        } else if (record == null && desk.history().loading(subject)) {
            parts.add(small("Frühere Berichte werden gelesen …"));
        } else if (record != null && !record.gap().isEmpty()) {
            parts.add(small(record.gap()));
        }
        if (!facts.peers().isEmpty()) {
            VBox lines = new VBox(1);
            facts.peers().forEach(peer -> lines.getChildren().add(line(peer)));
            parts.add(section("Bald berichten aus derselben Branche", lines));
        }
        portrait(parts);
    }

    private void holder(List<Node> parts) {
        String amount = EventPhrases.dividend(item.entry().details()), wording = CalendarText.wording(item);
        if (!amount.isEmpty()) parts.add(strong(amount));
        else if (!wording.isEmpty()) parts.add(strong(wording));
        parts.add(consequence());
        portrait(parts);
    }

    private Label consequence() {
        return text(CalendarText.consequence(item, VenueCalendars.of("ETR"), desk.today()));
    }

    /** Closed exchanges one by one with the name of the holiday; what another source calls a holiday is told like any date of a country. */
    private void holiday(List<Node> parts) {
        List<String> closed = CalendarText.closed(item);
        if (closed.isEmpty()) {
            economic(parts);
            return;
        }
        VBox lines = new VBox(1);
        closed.forEach(exchange -> lines.getChildren().add(text(exchange)));
        parts.add(lines);
        parts.add(consequence());
    }

    /** The day itself says little; what the product still needs until then says whether to wait for it. */
    private void end(List<Node> parts) {
        parts.add(text(item.day().isBefore(desk.today()) ? "Der Schein ist ausgelaufen. Der Emittent zahlt aus, was er an diesem Tag wert war."
                : "Dann endet der Schein. Der Emittent zahlt aus, was er an diesem Tag noch wert ist, und das kann auch nichts sein. Wer das nicht abwarten will, verkauft vorher."));
        parts.add(product);
    }

    private void portrait(List<Node> parts) {
        if (!facts.portrait().isEmpty()) parts.add(section("Was " + item.title() + " macht", text(facts.portrait())));
    }

    private void economic(List<Node> parts) {
        List<CalendarText.Row> rows = CalendarText.rows(item);
        boolean figures = rows.stream().anyMatch(row -> !row.previous().isEmpty() || !row.consensus().isEmpty() || !row.actual().isEmpty());
        String meaning = CalendarText.meaning(item), story = CalendarText.story(item);
        if (!meaning.isEmpty()) parts.add(strong(meaning));
        if (!story.isEmpty()) parts.add(section("Worum es geht", text(story)));
        if (figures || rows.size() > 1) parts.add(table(rows));
        // What politics is in general nobody needs to read below what this very date is about.
        if (item.topic() != null && (story.isEmpty() || item.group() != CalendarItem.Group.POLITICS)) {
            if (!item.topic().what().isEmpty()) parts.add(section("Was das ist", text(item.topic().what())));
            VBox why = new VBox(4);
            if (!item.topic().why().isEmpty()) why.getChildren().add(text(item.topic().why()));
            if (meaning.isEmpty() && figures) {
                if (!item.topic().higher().isEmpty()) why.getChildren().add(text("Mehr als erwartet: " + item.topic().higher()));
                if (!item.topic().lower().isEmpty()) why.getChildren().add(text("Weniger als erwartet: " + item.topic().lower()));
            }
            if (!why.getChildren().isEmpty()) parts.add(section("Warum es zählt", why));
        }
        if (facts.before() != null) {
            VBox last = new VBox(3);
            String came = CalendarText.published(facts.before()) ? CalendarText.note(facts.before()) : "";
            if (!came.isEmpty()) last.getChildren().add(text(EventTile.first(came)));
            HBox moves = new HBox(14);
            for (MarketReactions.Move move : facts.moves()) {
                Label name = small(move.market());
                Label percent = new Label(BriefingText.signed(move.percent()));
                percent.getStyleClass().add(move.percent() < 0 ? "price-down" : "price-up");
                percent.setMinWidth(Region.USE_PREF_SIZE);
                moves.getChildren().add(new VBox(name, percent));
            }
            if (!moves.getChildren().isEmpty()) last.getChildren().add(moves);
            if (!last.getChildren().isEmpty()) {
                parts.add(section("Beim letzten Mal, " + EventPhrases.on(facts.before().day(), desk.today()), last));
            }
        }
    }

    // --- Tables --------------------------------------------------------------------------------

    private Optional<Node> figures(EventDetails.Earnings earnings) {
        if (earnings == null) return Optional.empty();
        boolean published = earnings.epsActual() != null || earnings.revenueActual() != null;
        List<String[]> rows = new ArrayList<>();
        row(rows, "Gewinn je Aktie", earnings.epsEstimate(), earnings.epsActual(), earnings.currency(), BriefingText::price);
        row(rows, "Umsatz", earnings.revenueEstimate(), earnings.revenueActual(), earnings.currency(), BriefingText::money);
        if (rows.isEmpty()) return Optional.empty();
        GridPane grid = grid(published ? List.of("", "Erwartet", "Ergebnis", "Differenz") : List.of("", "Erwartet"));
        for (int index = 0; index < rows.size(); index++) {
            String[] row = rows.get(index);
            for (int column = 0; column < (published ? 4 : 2); column++) {
                // In a narrow pane the name goes on in a second line, the figures never.
                Label cell = column == 0 ? text(row[column]) : new Label(row[column]);
                if (column > 0) cell.setMinWidth(Region.USE_PREF_SIZE);
                if (column == 0) cell.getStyleClass().add("event-row-name");
                if (column == 2) cell.getStyleClass().add("event-actual");
                grid.add(cell, column, index + 1);
            }
        }
        return Optional.of(grid);
    }

    private static void row(List<String[]> rows, String name, BigDecimal expected, BigDecimal actual, String currency, BiFunction<BigDecimal, String, String> text) {
        if (expected == null && actual == null) return;
        String difference = expected == null || actual == null || expected.signum() == 0 ? ""
                : BriefingText.signed(actual.subtract(expected).doubleValue() / Math.abs(expected.doubleValue()) * 100);
        rows.add(new String[] {name, expected == null ? "–" : text.apply(expected, currency), actual == null ? "–" : text.apply(actual, currency), difference});
    }

    private static GridPane table(List<CalendarText.Row> rows) {
        boolean published = rows.stream().anyMatch(row -> !row.actual().isEmpty());
        boolean expected = rows.stream().anyMatch(row -> !row.consensus().isEmpty());
        List<String> titles = new ArrayList<>(List.of("", "Zuletzt"));
        if (expected) titles.add("Erwartet");
        if (published) titles.add("Ergebnis");
        GridPane grid = grid(titles);
        for (int index = 0; index < rows.size(); index++) {
            CalendarText.Row row = rows.get(index);
            Label name = text(row.name() + (row.time().isEmpty() ? "" : ", " + row.time() + " Uhr"));
            name.getStyleClass().add("event-row-name");
            grid.add(name, 0, index + 1);
            int column = 1;
            grid.add(value(row.previous()), column++, index + 1);
            if (expected) grid.add(value(row.consensus()), column++, index + 1);
            if (published) {
                Label actual = value(row.actual());
                actual.getStyleClass().add("event-actual");
                grid.add(actual, column, index + 1);
            }
        }
        return grid;
    }

    private static Label value(String text) {
        Label label = new Label(text.isEmpty() ? "–" : text);
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    private static GridPane grid(List<String> titles) {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("event-figures");
        for (int index = 0; index < titles.size(); index++) {
            ColumnConstraints column = new ColumnConstraints();
            if (index == 0) column.setHgrow(Priority.ALWAYS);
            else column.setHalignment(HPos.RIGHT);
            grid.getColumnConstraints().add(column);
            Label title = small(titles.get(index));
            title.setWrapText(false);
            title.setMinWidth(Region.USE_PREF_SIZE);
            if (titles.get(index).equals("Differenz")) title.setTooltip(new Tooltip("Die Überraschung: so weit lag das Ergebnis über oder unter der Erwartung"));
            grid.add(title, index, 0);
        }
        return grid;
    }

    // --- Pieces --------------------------------------------------------------------------------

    /** Another date in one clickable line. */
    private Node line(CalendarItem other) {
        Hyperlink name = new Hyperlink(other.title());
        name.setOnAction(event -> clicks.choose(other));
        name.setOnContextMenuRequested(event -> {
            clicks.menu(other, name, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        name.getStyleClass().add("event-link");
        Label day = small(EventPhrases.weekday(other.day()).substring(0, 2) + ", " + BriefingText.shortDay(other.day()));
        day.setMinWidth(72);
        HBox line = new HBox(4, day, name);
        line.setAlignment(Pos.BASELINE_LEFT);
        return line;
    }

    /** Who names the date; a source whose page is known can be read there. */
    private Optional<Node> sources() {
        Map<String, String> pages = new LinkedHashMap<>();
        for (CalendarEntry entry : item.entries()) {
            for (EventSource source : entry.sources()) pages.merge(source.name(), source.url(), (known, other) -> known.isEmpty() ? other : known);
        }
        VBox lines = new VBox(1);
        String bare = String.join(", ", pages.keySet().stream().filter(name -> !pages.get(name).startsWith("http")).toList());
        if (!bare.isEmpty()) lines.getChildren().add(small("Quelle: " + bare));
        pages.forEach((name, address) -> {
            if (address.startsWith("http")) lines.getChildren().add(page(name, address));
        });
        return lines.getChildren().isEmpty() ? Optional.empty() : Optional.of(lines);
    }

    /** "Quelle: Politik-Kalender (ecb.europa.eu)", opened in the browser. */
    private static Hyperlink page(String name, String address) {
        String host = host(address);
        boolean told = host.isEmpty() || host.startsWith(name.toLowerCase(Locale.ROOT));
        Hyperlink page = new Hyperlink("Quelle: " + name + (told ? "" : " (" + host + ")"));
        page.getStyleClass().addAll("caption", "event-link");
        page.setWrapText(true);
        page.setTooltip(new Tooltip(address));
        page.setOnAction(event -> {
            page.setVisited(false);
            MarketIntelUi.browse(address);
        });
        return page;
    }

    private static String host(String address) {
        try {
            return Objects.requireNonNullElse(URI.create(address).getHost(), "").replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException unreadable) {
            return "";
        }
    }

    private static Node section(String heading, Node content) {
        Label label = new Label(heading);
        label.getStyleClass().add("event-heading");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return new VBox(3, label, content);
    }

    private static Label strong(String text) {
        Label label = text(text);
        label.getStyleClass().add("event-strong");
        return label;
    }

    private static Label small(String text) {
        Label label = text(text);
        label.getStyleClass().add("caption");
        return label;
    }

    private static Label text(String text) {
        Label label = new Label(EventTile.together(text));
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
