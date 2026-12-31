package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.PullbackText;
import demo.ui.fx.ui.StyleSwitch;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** The small building blocks of the window, so that its parts look and answer alike. */
final class PullbackUi {
    private static final double TIP_WIDTH = 420;
    /** Smaller moves are shown as 0,0 and have no direction. */
    private static final double VISIBLE = 0.05;

    private PullbackUi() {
    }

    static Label text(String text, String... styles) {
        Label label = new Label(text);
        label.getStyleClass().addAll(styles);
        return label;
    }

    /** A text that takes as many lines as it needs. A figure and its unit stay on one of them. */
    static Label wrapped(String text, String... styles) {
        Label label = text(together(text), styles);
        label.textProperty().addListener((observable, before, now) -> {
            if (now != null && !now.equals(together(now))) label.setText(together(now));
        });
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    static String together(String text) {
        return text.replaceAll("(?<=\\d) (?=[%€$])", "\u00A0");
    }

    /** A number or a short word that is never cut. */
    static Label whole(String text, String... styles) {
        Label label = text(text, styles);
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    static Label title(String text) {
        return whole(text, "part-title");
    }

    static void move(Label label, Double percent) {
        label.setText(percent == null ? "" : PullbackText.percent(percent));
        colour(label, percent);
    }

    static void colour(Label label, Double percent) {
        StyleSwitch.move(label, percent == null || Math.abs(percent) < VISIBLE ? 0 : percent);
    }

    static Hyperlink link(String text, Runnable run) {
        Hyperlink link = new Hyperlink(text);
        link.getStyleClass().add("quiet-link");
        link.setFocusTraversable(false);
        link.setOnAction(event -> {
            link.setVisited(false);
            run.run();
        });
        return link;
    }

    static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(TIP_WIDTH);
        return tip;
    }

    /** A tooltip for any node; none for an empty text. The one a control has is used again, since the prices change every few seconds. */
    static <N extends Node> N tip(N node, String text) {
        boolean none = text == null || text.isBlank();
        if (!(node instanceof Control control)) {
            if (!none) Tooltip.install(node, tip(text));
        } else if (none) {
            control.setTooltip(null);
        } else if (control.getTooltip() == null) {
            control.setTooltip(tip(text));
        } else if (!control.getTooltip().getText().equals(text)) {
            control.getTooltip().setText(text);
        }
        return node;
    }

    static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /**
     * Rows of a fixed height are measured before they know which columns are left. Where columns have made room, the
     * table would go on offering to scroll sideways to what is gone.
     */
    static void measureAgain(TableView<?> table) {
        boolean[] waiting = {false};
        table.getVisibleLeafColumns().addListener((InvalidationListener) shown -> {
            if (waiting[0]) return;
            waiting[0] = true;
            Platform.runLater(() -> {
                waiting[0] = false;
                // Not refresh(), which builds every row anew.
                table.lookupAll(".table-row-cell").forEach(row -> ((Region) row).requestLayout());
            });
        });
    }

    /** Takes the room that is left in a line. */
    static Region space() {
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }
}
