package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.WatchHint;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.TextWidths;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.ArrayList;
import java.util.List;

/**
 * The small grey box at the beginning of a row: there is a reason to look at this value. It shows what the reason is about, orange
 * when it asks for attention today, and says it in its tooltip; so the reason costs no column, and a glance down the left edge of
 * the table is enough. A click opens the window the most urgent reason leads to.
 */
final class HintBox extends RowMark {
    static final double SIZE = 17;
    private static final double ICON = 13, WIDTH = 330;
    /** The fonts of the tooltip as they stand in the style sheet, to know how wide it has to be. */
    private static final Font WORDS = Font.font("Segoe UI", FontWeight.BOLD, 11.5), SENTENCE = Font.font("Segoe UI", 11.5);
    /** More than that nobody reads in a tooltip; the most urgent ones come first. */
    private static final int MOST = 4;

    private WatchRow row;
    private List<WatchHint> hints = List.of();

    HintBox(WatchActions actions) {
        super("hint-box", SIZE);
        appear(false);
        tip().setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        // Drawn when somebody wants to read it: a list has many boxes, and their reasons change with the prices.
        tip().setOnShowing(event -> tip().setGraphic(reasons()));
        HintLook.follow(this, () -> hints.isEmpty() ? null : hints.getFirst(), hint -> actions.follow(row, hint));
    }

    /** The row whose reasons these are; without any reason, or with null, there is no box. */
    void show(WatchRow next) {
        row = next;
        List<WatchHint> all = next == null ? List.of() : next.value().hints();
        List<WatchHint> now = all.size() > MOST ? all.subList(0, MOST) : all;
        if (now.equals(hints)) return;
        WatchHint before = hints.isEmpty() ? null : hints.getFirst();
        hints = now;
        appear(!now.isEmpty());
        if (now.isEmpty()) return;
        WatchHint first = now.getFirst();
        if (before == null || before.symbol() != first.symbol()) picture(Icons.of(HintLook.icon(first.symbol()), ICON));
        pseudoClassStateChanged(HintLook.URGENT, first.attention());
        setCursor(first.open() == null ? Cursor.DEFAULT : Cursor.HAND);
        say(words());
        if (tip().isShowing()) tip().setGraphic(reasons());
    }

    /** What is said about one reason: a few words, and the whole sentence where it says more. */
    private record Reason(String words, String sentence, WatchHint hint) {
        private static Reason of(WatchHint hint, boolean first) {
            // A sentence that begins with the few words says them itself.
            boolean whole = hint.detail().startsWith(hint.text());
            return new Reason((first ? "Hinweis: " : "Außerdem: ") + (whole ? hint.detail() : hint.text()), whole ? "" : hint.detail(), hint);
        }
    }

    private List<Reason> all() {
        List<Reason> all = new ArrayList<>();
        for (WatchHint hint : hints) all.add(Reason.of(hint, all.isEmpty()));
        return all;
    }

    /** E.g. "Hinweis: Zahlen heute Abend", with the whole sentence below. */
    String words() {
        return String.join("\n", all().stream().map(reason -> reason.sentence().isEmpty() ? reason.words() : reason.words() + "\n" + reason.sentence()).toList());
    }

    private Node reasons() {
        VBox box = new VBox(6);
        box.getStyleClass().add("watch-reasons");
        for (Reason reason : all()) {
            VBox says = new VBox(1, line(Ui.unitsKept(reason.words()), "reason-words", WORDS));
            if (!reason.sentence().isEmpty()) says.getChildren().add(line(Ui.unitsKept(reason.sentence()), "reason-sentence", SENTENCE));
            HBox line = new HBox(6, HintLook.symbol(reason.hint()), says);
            line.getStyleClass().add("reason");
            line.pseudoClassStateChanged(HintLook.URGENT, reason.hint().attention());
            line.setAlignment(Pos.TOP_LEFT);
            box.getChildren().add(line);
        }
        return box;
    }

    private static Label line(String text, String style, Font font) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        // A text that may wrap asks for the height of its narrowest form unless its width is certain.
        double width = Math.min(WIDTH, Math.ceil(TextWidths.of(text, font)) + 3);
        label.setMinWidth(width);
        label.setPrefWidth(width);
        label.setMaxWidth(width);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
