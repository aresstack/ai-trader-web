package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.insider.InsiderDeal;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;

/**
 * What an insider has done, seen at a glance: a plus where shares were bought, a minus where they were sold, an open
 * circle for a sale that is only announced and a dot for whatever is neither. Green and red belong to the price.
 */
final class DealSign extends Region {
    static final double SIZE = 14;

    DealSign(InsiderDeal deal) {
        boolean bought = deal.purchase(), announced = deal.type() == InsiderTransactionType.PLANNED_SALE, sold = deal.sale() || announced;
        getStyleClass().addAll("deal-sign", bought ? "bought" : announced ? "announced" : sold ? "sold" : "neutral");
        Circle disc = new Circle(SIZE / 2, SIZE / 2, bought || sold ? 6.5 : 2.5);
        disc.getStyleClass().add("disc");
        getChildren().add(disc);
        if (bought || sold) getChildren().add(stroke(4, SIZE / 2, SIZE - 4, SIZE / 2));
        if (bought) getChildren().add(stroke(SIZE / 2, 4, SIZE / 2, SIZE - 4));
        for (var part : getChildren()) part.setManaged(false);
        setMinSize(SIZE, SIZE);
        setPrefSize(SIZE, SIZE);
        setMaxSize(SIZE, SIZE);
    }

    private static Line stroke(double fromX, double fromY, double toX, double toY) {
        Line line = new Line(fromX, fromY, toX, toY);
        line.getStyleClass().add("stroke");
        return line;
    }
}
