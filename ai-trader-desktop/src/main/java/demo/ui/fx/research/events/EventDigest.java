package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarScope;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.ItemBrief;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.function.Function;

/**
 * What counts in the shown days, in a few lines beside them: the dates of the own values and the ones the whole
 * market waits for. Shown while no date is chosen; a click on a line opens its details.
 */
final class EventDigest extends VBox {
    private static final int OWN = 7, OTHERS = 7, OTHERS_OF_WEEKS = 10;

    private final Label heading = new Label();
    private final VBox body = new VBox(12);
    private final Function<CalendarItem, ItemBrief> briefs;
    private final EventTile.Clicks clicks;
    private EventPage page;

    EventDigest(Function<CalendarItem, ItemBrief> briefs, EventTile.Clicks clicks) {
        this.briefs = briefs;
        this.clicks = clicks;
        setId("events-digest");
        getStyleClass().add("event-detail");
        heading.getStyleClass().addAll("title-large", "event-detail-title");
        heading.setWrapText(true);
        VBox head = new VBox(heading);
        head.getStyleClass().add("event-detail-head");
        body.getStyleClass().add("event-detail-body");
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("event-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().addAll(head, scroll);
    }

    /** The dates of the own values that are shown, in the order of time. */
    static List<CalendarItem> own(EventPage page) {
        List<CalendarItem> own = page.within().stream().filter(CalendarSelection.MINE::shows).filter(item -> upcoming(item, page)).toList();
        return own.stream().sorted(CalendarItems.BY_IMPORTANCE).limit(OWN).sorted(CalendarItems.BY_TIME).toList();
    }

    /** What moves the whole market or everybody talks about, in the order of time; of one country or line of business simply what counts most there. */
    static List<CalendarItem> others(EventPage page) {
        boolean everything = page.scope().everything();
        return page.within().stream().filter(item -> !item.mine() && (!everything || item.size() == CalendarItem.Size.LARGE)).filter(item -> upcoming(item, page))
                .sorted(CalendarItems.BY_IMPORTANCE).limit(page.layout() == EventChoices.Layout.WEEK ? OTHERS : OTHERS_OF_WEEKS)
                .sorted(CalendarItems.BY_TIME).toList();
    }

    /** In a longer span only what is still ahead counts; within a week also what has just been. */
    private static boolean upcoming(CalendarItem item, EventPage page) {
        return page.layout() == EventChoices.Layout.WEEK || !page.contains(page.today()) || !item.day().isBefore(page.today());
    }

    void show(EventPage shown) {
        page = shown;
        heading.setText(heading(shown));
        List<CalendarItem> own = own(shown), others = others(shown);
        if (own.isEmpty() && others.isEmpty()) {
            String from = CalendarScope.from(shown.scope());
            Label nothing = new Label(from.isEmpty() ? "Bisher ist nichts Großes bekannt." : Character.toUpperCase(from.charAt(0)) + from.substring(1) + " ist bisher nichts bekannt.");
            nothing.getStyleClass().add("muted");
            nothing.setWrapText(true);
            body.getChildren().setAll(nothing);
            return;
        }
        // One grid for both parts, so the names stand in one line below each other.
        GridPane grid = new GridPane();
        grid.getStyleClass().add("event-digest");
        int row = part(grid, 0, "Deine Werte", own);
        part(grid, row, own.isEmpty() ? "" : shown.scope().everything() ? "Für alle" : "Außerdem", others);
        body.getChildren().setAll(grid);
    }

    /** New answers about former reports. */
    void refresh() {
        if (page != null) show(page);
    }

    /** "Diese Woche zählt", "Nächste Woche zählt", "Das zählt im Januar"; what follows is the list. */
    static String heading(EventPage page) {
        LocalDate monday = page.today().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return switch (page.layout()) {
            case WEEK -> page.from().equals(monday) ? "Diese Woche zählt" : page.from().equals(monday.plusWeeks(1)) ? "Nächste Woche zählt"
                    : "In der Woche ab " + BriefingText.day(page.from(), page.today()) + " zählt";
            case LIST -> page.contains(page.today()) ? "In den nächsten Wochen zählt" : "Ab " + BriefingText.day(page.from(), page.today()) + " zählt";
            case MONTH -> "Im " + page.from().getMonth().getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.GERMAN) + " zählt";
        };
    }

    /** Adds a heading and its dates; gives the next free row. */
    private int part(GridPane grid, int start, String name, List<CalendarItem> items) {
        if (items.isEmpty()) return start;
        int row = start;
        if (!name.isEmpty()) {
            Label heading = new Label(name);
            heading.getStyleClass().add("event-heading");
            if (row > 0) heading.getStyleClass().add("event-next");
            grid.add(heading, 0, row++, 2, 1);
        }
        for (CalendarItem item : items) {
            Label when = new Label(day(item));
            when.getStyleClass().add("caption");
            when.setMinWidth(Region.USE_PREF_SIZE);
            when.setTooltip(new Tooltip(EventTile.tip(item, briefs.apply(item), page.today())));
            GridPane.setValignment(when, VPos.TOP);
            grid.add(when, 0, row);
            grid.add(line(item), 1, row++);
        }
        return row;
    }

    /** "Di, 22:00" in a week, with the day of the month further away. */
    private String day(CalendarItem item) {
        String day = item.day().equals(page.today()) ? "heute" : EventPhrases.weekday(item.day()).substring(0, 2);
        if (page.layout() != EventChoices.Layout.WEEK && !item.day().equals(page.today())) return day + ", " + BriefingText.shortDay(item.day());
        String time = item.moment().shortText();
        return time.isEmpty() ? day : day + ", " + (time.contains("–") ? "im Handel" : time);
    }

    private Node line(CalendarItem item) {
        ItemBrief brief = briefs.apply(item);
        Hyperlink name = new Hyperlink(item.title());
        name.getStyleClass().add("event-link");
        name.setWrapText(true);
        name.setMinHeight(Region.USE_PREF_SIZE);
        name.setOnAction(event -> clicks.choose(item));
        name.setOnContextMenuRequested(event -> {
            clicks.menu(item, name, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        HBox first = new HBox(4);
        first.setAlignment(Pos.CENTER_LEFT);
        EventTile.mark(item).ifPresent(first.getChildren()::add);
        first.getChildren().add(name);
        VBox line = new VBox(0, first);
        HBox second = new HBox(6);
        if (!brief.text().isEmpty()) {
            Label note = new Label(EventTile.together(brief.text()));
            note.getStyleClass().add("caption");
            note.setWrapText(true);
            note.setMinHeight(Region.USE_PREF_SIZE);
            second.getChildren().add(note);
        }
        if (brief.reaction().isPresent()) {
            Label reaction = new Label(BriefingText.signed(brief.reaction().getAsDouble()));
            reaction.getStyleClass().addAll("caption", brief.reaction().getAsDouble() < 0 ? "price-down" : "price-up");
            reaction.setMinWidth(Region.USE_PREF_SIZE);
            second.getChildren().add(reaction);
        }
        if (!second.getChildren().isEmpty()) line.getChildren().add(second);
        return line;
    }
}
