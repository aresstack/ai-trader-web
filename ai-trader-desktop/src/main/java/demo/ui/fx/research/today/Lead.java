package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayLine;
import demo.ui.fx.ui.Sparkline;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * One place on the start page that says something and leads somewhere: a line of a card, the value of a depot, a market.
 * The mouse and the keyboard reach it alike; what else is worth knowing is its tooltip.
 */
abstract class Lead extends Region {
    private static final PseudoClass LEADS = PseudoClass.getPseudoClass("leads");
    /** Named by an advisor. */
    private static final PseudoClass NAMED = PseudoClass.getPseudoClass("named");

    /** What the page does for its places. */
    interface Host {
        boolean leads(TodayLine line);

        void go(TodayLine line);

        /** The right-click menu of the security the line is about. */
        void menu(TodayLine line, Node owner, double screenX, double screenY);
    }

    private final Host host;
    private Tooltip tip;
    private TodayLine line;

    Lead(Host host, String style) {
        this.host = host;
        getStyleClass().addAll("today-lead", style);
        setAccessibleRole(AccessibleRole.BUTTON);
        setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress() && line != null) host.go(line);
        });
        setOnKeyPressed(event -> {
            if (line == null || event.getCode() != KeyCode.ENTER && event.getCode() != KeyCode.SPACE) return;
            host.go(line);
            event.consume();
        });
        setOnContextMenuRequested(event -> {
            if (line == null) return;
            host.menu(line, this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
    }

    final TodayLine line() {
        return line;
    }

    /** Shows this line from now on; what stays the same is not touched. */
    final void show(TodayLine next) {
        if (next.equals(line)) return;
        line = next;
        boolean leads = host.leads(next);
        pseudoClassStateChanged(LEADS, leads);
        setCursor(leads ? Cursor.HAND : null);
        setFocusTraversable(leads);
        setAccessibleText(words(next));
        tooltip(next.detail());
        update(next);
        requestLayout();
    }

    abstract void update(TodayLine line);

    final void name(boolean named) {
        pseudoClassStateChanged(NAMED, named);
    }

    private void tooltip(String text) {
        if (text.isBlank()) {
            if (tip != null) Tooltip.uninstall(this, tip);
            tip = null;
            return;
        }
        if (tip == null) {
            tip = new Tooltip();
            tip.setWrapText(true);
            tip.setMaxWidth(420);
            Tooltip.install(this, tip);
        }
        tip.setText(text);
    }

    /** The whole line in reading order, for whoever hears it instead of seeing it. */
    static String words(TodayLine line) {
        List<String> parts = new ArrayList<>();
        for (String part : List.of(line.lead(), line.text(), line.note(), line.value(), line.change())) if (!part.isBlank()) parts.add(part);
        return String.join(", ", parts);
    }

    // ── Helpers for the layout ─────────────────────────────────

    static Label label(String style) {
        Label label = new Label();
        label.getStyleClass().add(style);
        label.setMinSize(0, 0);
        label.setMouseTransparent(true);
        return label;
    }

    static void text(Label label, String text) {
        label.setText(text);
        label.setVisible(!text.isEmpty());
    }

    /** Red and green belong to prices that moved and to nothing else. */
    static void colour(Label label, TodayLine.Trend trend) {
        label.getStyleClass().removeAll("price-up", "price-down");
        if (trend == TodayLine.Trend.UP) label.getStyleClass().add("price-up");
        else if (trend == TodayLine.Trend.DOWN) label.getStyleClass().add("price-down");
    }

    /** Without a price to measure it against the course only shows how things went; its colour must not contradict the change beside it. */
    static void draw(Sparkline line, TodayLine.Course course) {
        line.getStyleClass().remove("unmeasured");
        if (course == null) line.clear();
        else {
            line.show(course.places(), course.values(), course.reference());
            if (course.reference() == null) line.getStyleClass().add("unmeasured");
        }
        line.setVisible(course != null);
    }

    static double width(Label label) {
        return label.isVisible() ? Math.ceil(label.prefWidth(-1)) : 0;
    }

    static double height(Label label) {
        return label.isVisible() ? Math.ceil(label.prefHeight(-1)) : 0;
    }
}
