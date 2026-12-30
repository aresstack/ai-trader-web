package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot.Stake;
import com.aresstack.aitrader.domain.replay.ReplayWarrant;
import com.aresstack.aitrader.domain.replay.ReplayWords;
import javafx.geometry.HPos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import static com.aresstack.aitrader.domain.replay.ReplayWords.percent;
import static com.aresstack.aitrader.domain.replay.ReplayWords.price;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signed;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signedEuros;

/**
 * What the two lines in the picture mean: what is left of the amount at the target and at the stop, with the share and,
 * beside it, with a common warrant on it; below them how far the share goes on an ordinary day. While a line is dragged
 * the figures follow it.
 */
final class ReplayStakes extends GridPane {
    private record Line(Label name, Label percent, Label euros, Label warrant) {
        Line(Label name) {
            this(name, ReplaySide.label("figure"), ReplaySide.label("figure"), ReplaySide.label("figure"));
        }
    }

    private final Label share = head("Aktie"), warrant = head("Schein");
    private final Line target = new Line(name("Ziel", "target", "Kurs, bei dem du mit Gewinn verkaufst"));
    private final Line stop = new Line(name("Stopp", "stop", "Kurs, bei dem die Aktie verkauft wird, damit der Verlust klein bleibt"));
    private final Line day = new Line(name("Üblicher Tag", "",
            "So weit schwankt die Aktie an einem gewöhnlichen Tag. Ein Stopp, der näher liegt, wird leicht durch Zufall ausgelöst."));
    private final Tooltip about = ReplaySide.tip("");
    /** Which rows and columns there are, to lay them out anew only when that changes. */
    private String arranged = "";
    private boolean up, down, beside, close;
    private ReplaySnapshot measured;
    /** Distance the share usually goes on a day, in percent. */
    private double usual;

    ReplayStakes() {
        getStyleClass().add("replay-figures");
        warrant.setTooltip(about);
    }

    private static Label head(String text) {
        Label head = ReplaySide.label("caption");
        head.setText(text);
        return head;
    }

    /** The name of a figure, with the colour of its line in the picture before it. */
    private static Label name(String text, String colour, String tip) {
        Label name = ReplaySide.label("replay-name");
        name.setText(text);
        name.setTooltip(ReplaySide.tip(tip));
        if (!colour.isEmpty()) {
            Region key = new Region();
            key.getStyleClass().addAll("key", colour);
            StackPane place = new StackPane(key);
            place.setMinWidth(12);
            name.setGraphic(place);
        }
        return name;
    }

    /**
     * @param stop     where the lines stand right now, which while one is dragged is not yet where the case has them; NaN for
     *                 a line that is not there
     * @param warrants whether the user buys such things at all
     */
    void show(ReplaySnapshot seen, double stop, double target, boolean warrants) {
        Stake stake = seen.stake();
        beside = warrants && stake.warrant() != null;
        up = !Double.isNaN(target);
        down = !Double.isNaN(stop);
        arrange();
        if (up) fill(this.target, stake, target);
        if (down) {
            fill(this.stop, stake, stop);
            if (measured != seen) {
                measured = seen;
                CourseFigures past = CourseFigures.ofSeen(seen.bars());
                int now = past.size() - 1;
                usual = past.usualRange(now) / past.close(now) * 100;
            }
            day.percent().setText("±" + percent(usual));
            day.euros().setText("±" + ReplayWords.euros(stake.euros(usual)));
            if (beside) day.warrant().setText("±" + percent((stake.warrant().swing(usual) - stake.warrant().swing(-usual)) / 2));
        }
        if (beside) {
            about.setText(about(stake.warrant()) + " Ziel und Stopp sind so gerechnet, als stünde die Aktie in etwa " + ReplayWords.forWeeks(stake.ahead())
                    + " dort; bis dahin hat er schon Zeitwert verloren.");
        }
    }

    private static void fill(Line line, Stake stake, double price) {
        line.percent().setText(signed(stake.at(price)));
        line.euros().setText(signedEuros(stake.euros(stake.at(price))));
        line.warrant().setText(signed(stake.warrantAt(price)));
    }

    /** What the warrant is that the figures belong to. */
    static String about(ReplayWarrant warrant) {
        return "Dasselbe Geld in einem üblichen Optionsschein auf diese Aktie: Basispreis " + Math.round(warrant.strike()) + ", noch "
                + ReplayWords.weeks(warrant.left()) + " Wochen, Omega " + price(warrant.leverage()) + ". Ein gerechneter Wert nach Gebühren und Spanne.";
    }

    /** Narrower where there is little room. */
    void setClose(boolean close) {
        this.close = close;
        arrange();
    }

    private void arrange() {
        String wanted = up + " " + down + " " + beside + " " + close;
        if (wanted.equals(arranged)) return;
        arranged = wanted;
        getChildren().clear();
        getColumnConstraints().setAll(names(), figures(44), figures(close ? 46 : 50));
        if (beside) getColumnConstraints().add(figures(44));
        int row = 0;
        if (beside) {
            add(share, 1, row, 2, 1);
            add(warrant, 3, row++);
        }
        for (Line line : new Line[] {up ? target : null, down ? stop : null, down ? day : null}) {
            if (line == null) continue;
            addRow(row, line.name(), line.percent(), line.euros());
            if (beside) add(line.warrant(), 3, row);
            row++;
        }
    }

    private static ColumnConstraints names() {
        ColumnConstraints names = new ColumnConstraints();
        names.setHgrow(Priority.ALWAYS);
        return names;
    }

    /** So wide that nothing moves when a figure gets another digit. */
    private static ColumnConstraints figures(double width) {
        ColumnConstraints figures = new ColumnConstraints();
        figures.setMinWidth(width);
        figures.setHalignment(HPos.RIGHT);
        return figures;
    }
}
