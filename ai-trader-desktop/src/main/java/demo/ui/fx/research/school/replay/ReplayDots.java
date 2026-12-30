package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.domain.replay.ReplayRecord;
import com.aresstack.aitrader.domain.replay.ReplayResult;
import com.aresstack.aitrader.domain.replay.ReplayWords;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** The cases of a round as a row of dots: filled for a right decision, a ring for a wrong one, faint for those to come. */
final class ReplayDots extends HBox {
    private static final PseudoClass CURRENT = PseudoClass.getPseudoClass("current"), OPEN = PseudoClass.getPseudoClass("open");
    private final double size;
    private Consumer<ReplayRecord> onChosen;
    private Predicate<ReplayRecord> choosable = record -> false;

    ReplayDots(double size) {
        super(Math.round(size * 0.45));
        this.size = size;
        getStyleClass().add("replay-dots");
        setAlignment(Pos.CENTER_LEFT);
        setMinWidth(USE_PREF_SIZE);
    }

    /** Cases that can be looked at again are chosen with a click. */
    void setOnChosen(Predicate<ReplayRecord> choosable, Consumer<ReplayRecord> handler) {
        this.choosable = choosable;
        onChosen = handler;
    }

    /**
     * @param total   how many cases there are
     * @param current position of the case in front of the user, from 0; -1 for none
     */
    void show(List<ReplayRecord> played, int total, int current) {
        getChildren().clear();
        for (int i = 0; i < total; i++) {
            ReplayRecord record = i < played.size() ? played.get(i) : null;
            Region dot = new Region();
            dot.getStyleClass().addAll("dot", record == null ? "to-come" : record.result().right() ? "right" : "wrong");
            dot.setMinSize(size, size);
            dot.setPrefSize(size, size);
            dot.setMaxSize(size, size);
            // The place around it belongs to the dot, so it is easy to hit.
            StackPane place = new StackPane(dot);
            place.getStyleClass().add("place");
            place.setPrefSize(size + (size < 10 ? 2 : 4), size + 8);
            place.pseudoClassStateChanged(CURRENT, i == current);
            if (record != null) {
                Tooltip.install(place, new Tooltip(told(record)));
                if (onChosen != null && choosable.test(record)) {
                    place.pseudoClassStateChanged(OPEN, true);
                    place.setCursor(Cursor.HAND);
                    place.setOnMouseClicked(event -> onChosen.accept(record));
                }
            }
            getChildren().add(place);
        }
    }

    /** "Nordwind Energie: +8,4 %", "Kupferberg Bergbau: ausgelassen, danach −12 %". */
    static String told(ReplayRecord record) {
        ReplayResult result = record.result();
        return record.name() + ": " + switch (result.ending()) {
            case LEFT -> "ausgelassen, " + ReplayWords.signed(result.held()) + (result.held() > 0 ? " verpasst" : " erspart");
            case ANSWERED -> result.right() ? "erkannt" : "nicht erkannt";
            default -> ReplayWords.signed(result.percent()) + (flaw(result).isEmpty() ? "" : ", " + flaw(result));
        };
    }

    /** What was wrong with the warrant the user took, in a word or two; empty for every other result. */
    static String flaw(ReplayResult result) {
        return result.broken() == null ? "" : switch (result.broken()) {
            case TERM -> "zu kurz";
            case DELTA -> "zu weit weg";
            case SPREAD -> "Spanne zu groß";
            case VOLATILITY -> "zu teuer";
            case PRICE, BARRIER -> "zu billig";
        };
    }
}
