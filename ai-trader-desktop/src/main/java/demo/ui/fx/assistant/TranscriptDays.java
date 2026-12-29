package demo.ui.fx.assistant;

import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The marks that divide a written conversation into days, as messengers do: a thin line with the day in its
 * middle. The conversation never ends, so the window shows only its last days; a mark at the top brings the day
 * before back in, and the mark of a day brought back folds it away again.
 */
public final class TranscriptDays {
    private static final DateTimeFormatter THIS_YEAR = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter OTHER_YEAR = DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", Locale.GERMANY);

    private TranscriptDays() {
    }

    /** How a day is called on the day {@code today}: Heute, Gestern, or weekday and date. */
    public static String name(LocalDate day, LocalDate today) {
        if (day.equals(today)) return "Heute";
        if (day.equals(today.minusDays(1))) return "Gestern";
        return (day.getYear() == today.getYear() ? THIS_YEAR : OTHER_YEAR).format(day);
    }

    /** The mark above the messages of a day that is always shown. */
    public static Node mark(LocalDate day, LocalDate today) {
        Label name = new Label(name(day, today));
        name.getStyleClass().add("advisor-day-name");
        return line(name, "advisor-day");
    }

    /**
     * The mark above a day the user brought back in.
     *
     * @param fold hides this day and the older ones again
     */
    public static Node markOpened(LocalDate day, LocalDate today, Runnable fold) {
        Button name = button(name(day, today), Icons.CHEVRON_DOWN, 0, "Bis hierher wieder ausblenden", fold);
        return line(name, "advisor-day");
    }

    /**
     * The mark at the top while older days are hidden.
     *
     * @param before the last hidden day, the one a click brings in
     */
    public static Node markOlder(LocalDate before, LocalDate today, Runnable open) {
        Button name = button("Ältere Nachrichten", Icons.CHEVRON_DOWN, -90,
                name(before, today) + " einblenden", open);
        name.setId("advisor-older");
        return line(name, "advisor-day");
    }

    private static Button button(String text, String icon, double turned, String tooltip, Runnable action) {
        Node arrow = Icons.of(icon, 10);
        arrow.setRotate(turned);
        Button button = new Button(text, arrow);
        button.getStyleClass().addAll("advisor-day-name", "advisor-day-button");
        button.setFocusTraversable(false);
        button.setTooltip(new Tooltip(tooltip));
        button.setOnAction(event -> action.run());
        return button;
    }

    private static Node line(Node name, String style) {
        Region left = new Region(), right = new Region();
        left.getStyleClass().add("advisor-day-line");
        right.getStyleClass().add("advisor-day-line");
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        HBox row = new HBox(8, left, name, right);
        row.setAlignment(Pos.CENTER);
        row.getStyleClass().add(style);
        return row;
    }
}
