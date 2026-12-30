package demo.ui.fx.research.company;

import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;

/** An analyst's advice as a plain arrow: up to buy, right to hold, down to sell. */
final class Verdict extends StackPane {
    private static final double SIZE = 15;

    Verdict(Recommendation advice) {
        getStyleClass().add("verdict");
        setMinSize(SIZE + 1, SIZE + 1);
        setMaxSize(SIZE + 1, SIZE + 1);
        setPrefSize(SIZE + 1, SIZE + 1);
        setAccessibleText(advice.label());
        if (advice == Recommendation.OTHER) {
            getChildren().add(Bits.text("–", "missing"));
            return;
        }
        Node arrow = Icons.of(Icons.ARROW_RIGHT, SIZE);
        arrow.setRotate(switch (advice) {
            case BUY -> -90;
            case SELL -> 90;
            default -> 0;
        });
        getStyleClass().add(switch (advice) {
            case BUY -> "buy";
            case SELL -> "sell";
            default -> "hold";
        });
        getChildren().add(arrow);
    }
}
