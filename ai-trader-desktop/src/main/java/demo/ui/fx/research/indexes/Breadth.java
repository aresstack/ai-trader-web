package demo.ui.fx.research.indexes;

import demo.ui.fx.ui.FitRow;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.Collection;

/** How many companies of an index rise and how many fall: whether the whole market moves or only a few large ones do. */
final class Breadth extends HBox {
    private static final double WIDE = 64;

    private final Region up = new Region(), still = new Region(), down = new Region();
    private final HBox bar = new HBox(1, up, still, down);
    private final Label words = new Label();
    private String said = "";

    Breadth() {
        super(6);
        setId("index-breadth");
        setAlignment(Pos.CENTER_LEFT);
        up.getStyleClass().add("breadth-up");
        still.getStyleClass().add("breadth-still");
        down.getStyleClass().add("breadth-down");
        bar.getStyleClass().add("breadth");
        bar.setMinSize(WIDE, 5);
        bar.setMaxSize(WIDE, 5);
        words.getStyleClass().add("caption");
        words.setMinWidth(USE_PREF_SIZE);
        getChildren().addAll(words, bar);
        setMinWidth(USE_PREF_SIZE);
        show(java.util.List.of());
    }

    /** Counts the companies whose change of the day is known; without any there is nothing to see. */
    void show(Collection<ShareRow> companies) {
        int rising = 0, falling = 0, unmoved = 0;
        for (ShareRow company : companies) {
            double change = company.price().get().change();
            if (Double.isNaN(change)) continue;
            // As it is written in the list: 0,00 % is neither.
            long shown = Math.round(change * 100);
            if (shown > 0) rising++;
            else if (shown < 0) falling++;
            else unmoved++;
        }
        int all = rising + falling + unmoved;
        setVisible(all > 0);
        setManaged(all > 0);
        String next = all == 0 ? "" : rising + (rising == 1 ? " steigt, " : " steigen, ") + falling + (falling == 1 ? " fällt" : " fallen");
        if (next.equals(said)) return;
        said = next;
        words.setText(next);
        double room = WIDE - 2;
        width(up, all == 0 ? 0 : room * rising / all);
        width(still, all == 0 ? 0 : room * unmoved / all);
        width(down, all == 0 ? 0 : room * falling / all);
        Tooltip.install(this, new Tooltip(next + (unmoved == 0 ? "" : ", " + unmoved + " unverändert") + (all < companies.size() ? "\nVon " + (companies.size() - all) + " Werten fehlt der Kurs noch." : "")));
    }

    private static void width(Region part, double wide) {
        part.setMinWidth(wide);
        part.setPrefWidth(wide);
        part.setMaxWidth(wide);
    }

    /** "12 steigen, 28 fallen"; empty while nothing is known. */
    String said() {
        return said;
    }

    /** Where there is too little room for both, the words leave, and stand in the tooltip of the bar. */
    void into(FitRow row) {
        getChildren().setAll(row.givesWay(words, 6), bar);
    }
}
