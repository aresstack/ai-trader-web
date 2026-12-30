package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.DaySlot;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.ItemBrief;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.domain.events.EventSubject;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/** The dates one below the other, five weeks of them: to sort, to look through and to find the day a company reports. */
final class EventList extends TableView<CalendarItem> {
    private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today"), PAST = PseudoClass.getPseudoClass("past"), MINE = PseudoClass.getPseudoClass("mine");

    private final Function<EventSubject, EarningsRecord> records;
    private final TableColumns columns;
    /** Columns only some dates have a value for, each with the question whether a date can have one. */
    private final Map<TableColumn<CalendarItem, CalendarItem>, Predicate<CalendarItem>> occasional;
    /** Those of them that left because no date listed has a value. */
    private final Set<TableColumn<CalendarItem, CalendarItem>> away = new HashSet<>();
    private LocalDate today = LocalDate.EPOCH;
    private boolean filling;

    /** @param records the last reports of a company as far as they are known, else null */
    EventList(Function<EventSubject, EarningsRecord> records, EventTile.Clicks clicks) {
        this.records = records;
        setId("events-list");
        getStyleClass().add("event-list");
        TableColumn<CalendarItem, CalendarItem> day = column("Tag", CalendarItems.BY_TIME, item -> dayText(item.day()));
        TableColumn<CalendarItem, CalendarItem> time = column("Zeit", Comparator.comparing((CalendarItem item) -> item.moment().slot())
                .thenComparing(item -> item.moment().shortText()), item -> item.moment().shortText());
        TableColumn<CalendarItem, CalendarItem> name = column("Name", Comparator.comparing(CalendarItem::title, String.CASE_INSENSITIVE_ORDER), CalendarItem::title);
        TableColumn<CalendarItem, CalendarItem> kind = column("Termin", Comparator.comparing((CalendarItem item) -> item.group().label()),
                item -> item.group().label());
        TableColumn<CalendarItem, CalendarItem> note = column("Erwartet oder Ergebnis", Comparator.comparing(this::note), this::note);
        TableColumn<CalendarItem, CalendarItem> usual = column("Üblich", Comparator.comparingDouble(item -> usual(item).orElse(-1)),
                item -> usual(item).isPresent() ? "±" + BriefingText.percent(usual(item).getAsDouble()) : "");
        TableColumn<CalendarItem, CalendarItem> after = column("Kurs danach",
                Comparator.comparingDouble(item -> reaction(item).orElse(Double.NEGATIVE_INFINITY)),
                item -> reaction(item).isPresent() ? BriefingText.signed(reaction(item).getAsDouble()) : "");
        TableColumn<CalendarItem, CalendarItem> source = column("Quelle", Comparator.comparing(CalendarText::sources), CalendarText::sources);
        day.getStyleClass().add("event-day-cell");
        name.setCellFactory(column -> new NameCell());
        after.setCellFactory(column -> new ReactionCell());
        getColumns().setAll(List.of(day, time, name, kind, note, usual, after, source));
        columns = TableColumns.of(this, "event-list").always(day, time).fills(name, 210).optional(kind, note, after, usual, source).numbers(usual, after)
                .explain(time, "Deutsche Zeit. Vor der Eröffnung und nach Schluss meinen die Börse in New York, wenn der Termin aus den USA kommt.")
                .explain(usual, "So weit bewegt sich der Kurs nach Quartalszahlen gewöhnlich, in beide Richtungen. Aus den letzten acht Berichten.")
                .explain(after, "Was der Kurs an dem Handelstag gemacht hat, der auf die Zahlen geantwortet hat.").install();

        Predicate<CalendarItem> report = item -> item.group() == CalendarItem.Group.REPORT;
        occasional = Map.of(time, item -> !item.moment().shortText().isEmpty(), usual, report, after, report);

        setRowFactory(view -> new Row(clicks));
        getSelectionModel().selectedItemProperty().addListener((observable, before, item) -> {
            if (!filling && item != null) clicks.choose(item);
        });
        setOnKeyPressed(event -> {
            CalendarItem item = getSelectionModel().getSelectedItem();
            if (event.getCode() == KeyCode.ENTER && item != null) {
                clicks.open(item);
                event.consume();
            }
        });
    }

    private static TableColumn<CalendarItem, CalendarItem> column(String title, Comparator<CalendarItem> order, Function<CalendarItem, String> text) {
        TableColumn<CalendarItem, CalendarItem> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setComparator(order);
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(CalendarItem item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : text.apply(item));
            }
        });
        return column;
    }

    private String dayText(LocalDate day) {
        String when = day.equals(today) ? "heute" : day.equals(today.plusDays(1)) ? "morgen" : EventPhrases.weekday(day).substring(0, 2);
        return when + ", " + BriefingText.shortDay(day);
    }

    private ItemBrief brief(CalendarItem item) {
        return ItemBrief.of(item, record(item));
    }

    private EarningsRecord record(CalendarItem item) {
        return item.group() == CalendarItem.Group.REPORT ? records.apply(item.entry().subject()) : null;
    }

    private String note(CalendarItem item) {
        // The usual move has a column of its own here, so this one keeps to the figures.
        String figures = ItemBrief.of(item, null).text();
        if (figures.equals(item.group().label())) return "";
        return figures.isEmpty() ? ItemBrief.report(item, record(item)).map(PastReport::verdict).orElse("") : figures;
    }

    private OptionalDouble usual(CalendarItem item) {
        EarningsRecord record = record(item);
        return record == null ? OptionalDouble.empty() : record.usual();
    }

    private OptionalDouble reaction(CalendarItem item) {
        return brief(item).reaction();
    }

    TableColumns columns() {
        return columns;
    }

    void show(EventPage page, String chosen) {
        today = page.today();
        filling = true;
        try {
            List<TableColumn<CalendarItem, ?>> order = List.copyOf(getSortOrder());
            getItems().setAll(page.chosen());
            leaveEmpty(page.chosen());
            if (!order.isEmpty()) sort();
            choose(chosen);
        } finally {
            filling = false;
        }
    }

    /** Columns nobody has a value for leave, and come back with the first date that has one unless the user has switched them off. */
    private void leaveEmpty(List<CalendarItem> listed) {
        occasional.forEach((column, has) -> {
            boolean needed = listed.isEmpty() || listed.stream().anyMatch(has);
            if (needed ? !away.remove(column) : away.contains(column) || !columns.isWanted(column)) return;
            if (!needed) away.add(column);
            columns.show(column, needed);
        });
    }

    /** Marks a date without counting that as a click. */
    void choose(String id) {
        boolean before = filling;
        filling = true;
        try {
            for (CalendarItem item : getItems()) {
                if (item.id().equals(id)) {
                    getSelectionModel().select(item);
                    return;
                }
            }
            getSelectionModel().clearSelection();
        } finally {
            filling = before;
        }
    }

    /** Scrolls to the first date of a day, or of a part of it. */
    void reveal(LocalDate day, DaySlot slot) {
        for (int index = 0; index < getItems().size(); index++) {
            CalendarItem item = getItems().get(index);
            if (item.day().isBefore(day) || item.day().equals(day) && slot != null && item.moment().slot().compareTo(slot) < 0) continue;
            scrollTo(index);
            return;
        }
    }

    /** New answers about former reports. */
    void refreshBriefs() {
        refresh();
        columns.refresh();
    }

    private final class NameCell extends TableCell<CalendarItem, CalendarItem> {
        @Override protected void updateItem(CalendarItem item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : item.title());
            Node mark = empty || item == null ? null : EventTile.mark(item).orElse(null);
            setGraphic(mark);
        }
    }

    private final class ReactionCell extends TableCell<CalendarItem, CalendarItem> {
        @Override protected void updateItem(CalendarItem item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("price-up", "price-down");
            OptionalDouble reaction = empty || item == null ? OptionalDouble.empty() : reaction(item);
            setText(reaction.isEmpty() ? null : BriefingText.signed(reaction.getAsDouble()));
            if (reaction.isPresent() && reaction.getAsDouble() != 0) getStyleClass().add(reaction.getAsDouble() < 0 ? "price-down" : "price-up");
        }
    }

    private final class Row extends TableRow<CalendarItem> {
        private final Tooltip tip = new Tooltip();

        Row(EventTile.Clicks clicks) {
            tip.setWrapText(true);
            tip.setMaxWidth(380);
            setOnMouseClicked(event -> {
                if (isEmpty() || event.getButton() != MouseButton.PRIMARY) return;
                if (event.getClickCount() == 2) clicks.open(getItem());
                // The row stays marked after its details were closed; a click on it opens them again.
                else if (event.getClickCount() == 1) clicks.choose(getItem());
            });
            setOnContextMenuRequested(event -> {
                if (isEmpty()) return;
                clicks.menu(getItem(), this, event.getScreenX(), event.getScreenY());
                event.consume();
            });
        }

        @Override protected void updateItem(CalendarItem item, boolean empty) {
            super.updateItem(item, empty);
            boolean there = !empty && item != null;
            pseudoClassStateChanged(TODAY, there && item.day().equals(today));
            pseudoClassStateChanged(PAST, there && item.day().isBefore(today));
            pseudoClassStateChanged(MINE, there && item.mine());
            if (there) tip.setText(EventTile.tip(item, brief(item), today));
            setTooltip(there ? tip : null);
        }
    }
}
