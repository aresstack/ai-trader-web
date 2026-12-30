package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.ItemBrief;
import com.aresstack.aitrader.application.events.OwnValue;
import demo.ui.fx.toolwindow.Icons;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * One date in the week or month: the name, below it the time where it is documented to the minute and what to expect
 * or what came out. Big names are bigger, own securities carry a mark. A long name goes on in a second line, broken
 * where its words or their parts meet; it is never cut.
 */
final class EventTile extends VBox {
    private static final PseudoClass CHOSEN = PseudoClass.getPseudoClass("chosen");
    private static final double ICON = 11, GAP = 5;
    private static final Text RULER = new Text();
    /** The space between a number and its unit, a day and its month, and the one in "je Aktie". */
    private static final Pattern UNIT = Pattern.compile("(?<=\\d) (?=%|€|\\$|£|Mrd\\.|Mio\\.|Tsd\\.|Uhr)|(?<=Mrd\\.|Mio\\.) (?=€|\\$|£)|(?<=\\d\\.) (?=\\p{Lu})|(?<=\\bje) (?=Aktie)");

    /** What a click on a date does; the same in every view. Two pass its security on, see {@link demo.ui.fx.panel.ListPick}. */
    interface Clicks {
        void choose(CalendarItem item);

        void menu(CalendarItem item, Node owner, double screenX, double screenY);
    }

    private final CalendarItem item;
    private final Label title = new Label();
    private final Label note = new Label();
    private final Label time = new Label();
    private final Label reaction = new Label();
    private final HBox second = new HBox(6, note, reaction);
    private final HBox first = new HBox(GAP);
    private final boolean oneLine;
    private final LocalDate today;
    private ItemBrief brief;
    /** Whether no heading says which part of the day it is. */
    private boolean timed;
    private double room;

    /** @param oneLine only the name and the answer of the price, for a small name or a narrow cell */
    EventTile(CalendarItem item, ItemBrief brief, boolean oneLine, boolean reminded, LocalDate today, Clicks clicks) {
        this.item = item;
        this.oneLine = oneLine;
        this.today = today;
        getStyleClass().addAll("event-tile", item.size().name().toLowerCase(Locale.ROOT), family(item));
        if (oneLine) getStyleClass().add("one-line");
        if (item.mine()) getStyleClass().add("mine");
        if (item.estimated()) getStyleClass().add("estimated");
        if (item.day().isBefore(today)) getStyleClass().add("past");
        setAccessibleRole(AccessibleRole.BUTTON);
        setAccessibleText(CalendarText.line(item, today));

        title.setText(item.title());
        title.getStyleClass().add("event-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        title.setMaxWidth(Double.MAX_VALUE);
        // The size of the letters comes from the style sheet, which is applied after the tile was made.
        title.fontProperty().addListener((observable, before, font) -> breakName());
        HBox.setHgrow(title, Priority.ALWAYS);
        first.setAlignment(Pos.TOP_LEFT);
        mark(item).ifPresent(first.getChildren()::add);
        first.getChildren().add(title);
        if (reminded) {
            Node bell = Icons.of(Icons.BELL, ICON);
            bell.getStyleClass().add("event-reminder");
            first.getChildren().add(bell);
        }
        time.getStyleClass().add("event-time");
        time.setMinWidth(Region.USE_PREF_SIZE);
        note.getStyleClass().add("event-note");
        note.setWrapText(true);
        note.setMinHeight(Region.USE_PREF_SIZE);
        reaction.getStyleClass().add("event-reaction");
        reaction.setMinWidth(Region.USE_PREF_SIZE);
        second.setAlignment(Pos.TOP_LEFT);
        getChildren().add(first);
        brief(brief);
        setOnMouseClicked(event -> clicked(event, clicks));
        setOnContextMenuRequested(event -> {
            clicks.menu(item, this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
    }

    private void clicked(MouseEvent event, Clicks clicks) {
        if (event.getButton() != MouseButton.PRIMARY) return;
        if (event.getClickCount() == 1) clicks.choose(item);
        event.consume();
    }

    CalendarItem item() {
        return item;
    }

    /** A documented minute is always told; the part of the day only where no heading says it. */
    void alwaysTimed(boolean always) {
        if (always == timed) return;
        timed = always;
        brief(brief);
    }

    /** The width the tile gets: a name that is too long for it is broken where that reads well. */
    void fit(double width) {
        if (Math.abs(width - room) < 0.5) return;
        room = width;
        breakName();
    }

    private void breakName() {
        if (room <= 0) return;
        double taken = 0;
        for (Node node : first.getChildren()) if (node != title && node.isManaged()) taken += node.prefWidth(-1) + GAP;
        // One pixel more than the letters need, because a label rounds.
        String fitted = WordBreak.fit(item.title(), room - snappedLeftInset() - snappedRightInset() - taken - 1, this::drawn);
        if (!fitted.equals(title.getText())) title.setText(fitted);
    }

    private double drawn(String text) {
        RULER.setFont(title.getFont());
        RULER.setText(text);
        return RULER.getLayoutBounds().getWidth();
    }

    void chosen(boolean chosen) {
        pseudoClassStateChanged(CHOSEN, chosen);
    }

    /** What is known about the price now; it often arrives after the tile. */
    void brief(ItemBrief known) {
        brief = known;
        String when = timed || item.moment().exact() ? item.moment().shortText() : "";
        // In one line there is room for the name; the time stands there only when nothing else tells the part of the day.
        time.setText(oneLine && timed ? when : "");
        time.setVisible(!time.getText().isEmpty());
        time.setManaged(time.isVisible());
        String what = known.text();
        note.setText(together(when.isEmpty() ? what : what.isEmpty() ? when : when + " · " + what));
        note.setVisible(!oneLine && !note.getText().isEmpty());
        note.setManaged(note.isVisible());
        boolean moved = known.reaction().isPresent();
        reaction.setText(moved ? BriefingText.signed(known.reaction().getAsDouble()) : "");
        reaction.setVisible(moved);
        reaction.setManaged(moved);
        reaction.getStyleClass().removeAll("price-up", "price-down");
        if (moved) reaction.getStyleClass().add(known.reaction().getAsDouble() < 0 ? "price-down" : "price-up");
        if (oneLine) {
            if (time.isManaged() && !first.getChildren().contains(time)) first.getChildren().add(time);
            if (moved && !first.getChildren().contains(reaction)) first.getChildren().add(reaction);
            breakName();
        } else if (note.isManaged() || moved) {
            if (!getChildren().contains(second)) getChildren().add(second);
        } else {
            getChildren().remove(second);
        }
        String tip = tip(item, brief, today);
        if (getProperties().get("tip") instanceof Tooltip shown) {
            shown.setText(tip);
        } else {
            Tooltip tooltip = tooltip(tip);
            getProperties().put("tip", tooltip);
            Tooltip.install(this, tooltip);
        }
    }

    /** Everything the tile leaves out: the day with its time here and there, whose value it is and how sure the day is. */
    static String tip(CalendarItem item, ItemBrief brief, LocalDate today) {
        StringBuilder text = new StringBuilder(item.title());
        if (item.group().security()) text.append(": ").append(item.group().label());
        text.append('\n').append(EventPhrases.dayName(item.day(), today));
        if (!item.moment().phrase().isEmpty()) text.append(", ").append(item.moment().phrase());
        if (!item.moment().local().isEmpty()) text.append(" (").append(item.moment().local()).append(')');
        if (item.mine()) text.append('\n').append(first(item.own().text()));
        String note = CalendarText.note(item);
        if (!note.isEmpty() && !note.equals(item.group().label())) text.append('\n').append(first(note));
        if (!brief.usual().isEmpty()) text.append('\n').append(first(brief.usual())).append(" nach Zahlen");
        if (brief.reaction().isPresent()) text.append('\n').append("Kurs danach ").append(BriefingText.signed(brief.reaction().getAsDouble()));
        CalendarText.closed(item).forEach(exchange -> text.append('\n').append(exchange));
        String story = CalendarText.story(item);
        if (!story.isEmpty()) text.append('\n').append(story);
        String certainty = CalendarText.certainty(item);
        if (!certainty.isEmpty()) text.append('\n').append(certainty);
        String sources = CalendarText.sources(item);
        if (!sources.isEmpty()) text.append("\nQuelle: ").append(sources);
        return text.toString();
    }

    /** For whole sentences: they are read in several lines, not in one across the screen. */
    static Tooltip tooltip(String text) {
        Tooltip tooltip = new Tooltip(text);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(380);
        return tooltip;
    }

    /** A number and its unit stay in one line: "um 2,4 / %" reads badly. */
    static String together(String text) {
        return UNIT.matcher(text).replaceAll("\u00A0");
    }

    static String first(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /** The mark of an own value: a briefcase for the depot, a star for a watchlist, as everywhere in the program. */
    static java.util.Optional<Node> mark(CalendarItem item) {
        if (!item.mine()) return java.util.Optional.empty();
        Node icon = Icons.of(item.own().relation() == OwnValue.Relation.WATCHED ? Icons.STAR : Icons.BRIEFCASE, ICON);
        icon.getStyleClass().add(item.own().relation() == OwnValue.Relation.WATCHED ? "event-star" : "event-depot");
        return java.util.Optional.of(icon);
    }

    /** What the thin line at the left tells apart; colours stay quiet, red and green belong to prices. */
    static String family(CalendarItem item) {
        return switch (item.group()) {
            case REPORT -> "report";
            case EX_DIVIDEND, DIVIDEND_PAYMENT, MEETING, SPLIT, CAPITAL, LISTING -> "holder";
            case CENTRAL_BANK -> "bank";
            case ECONOMY, POLITICS -> "economy";
            case EXPIRY, HOLIDAY, PRODUCT_END -> "exchange";
        };
    }
}
