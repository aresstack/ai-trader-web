package demo.ui.fx.ui;

import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whole controls leave a row that gets narrow, at once and always at the same width, whatever the row looked like before. */
class FitRowTest {
    private static final double GAP = 8;
    private final FitRow row = new FitRow(GAP);
    private final Region legend = fixed(50), price = fixed(60), change = fixed(70), day = fixed(55), tools = fixed(148);
    private final HBox quote = new HBox(GAP, price, row.givesWay(change, GAP));

    FitRowTest() {
        Node place = row.givesWay(day, GAP);
        row.getChildren().addAll(legend, quote, place, tools);
    }

    @Test void theFirstOneHandedOverLeavesFirst() {
        double all = 50 + GAP + 60 + GAP + 70 + GAP + 55 + GAP + 148;
        for (double width : widths()) {
            layOut(width);
            assertEquals(width >= all, row.shows(change), "the change at " + width);
            assertEquals(width >= all - 70 - GAP, row.shows(day), "the day at " + width);
            if (width >= all - 70 - GAP - 55 - GAP) assertTrue(end(tools) <= width, "the tools at " + width);
        }
    }

    /** As in a chart whose title bar shows price and change: the box is out of the row, and what is in it decides nothing there. */
    @Test void whatABoxOutsideTheRowHoldsDoesNotCount() {
        quote.setManaged(false);
        double all = 50 + GAP + 55 + GAP + 148;
        for (double width : widths()) {
            layOut(width);
            assertEquals(width >= all, row.shows(day), "the day at " + width);
            if (width >= all - 55 - GAP) assertTrue(end(tools) <= width, "the tools at " + width);
        }
        quote.setManaged(true);
        layOut(600);
        assertTrue(row.shows(change), "back in the row");
    }

    /** From wide to narrow and back. */
    private static List<Double> widths() {
        List<Double> widths = new ArrayList<>();
        for (double width = 500; width > 200; width -= 7) widths.add(width);
        for (double width = 200; width < 500; width += 7) widths.add(width);
        return widths;
    }

    private void layOut(double width) {
        row.resize(width, 30);
        row.layout();
    }

    private static double end(Region control) {
        return control.getLayoutX() + control.getWidth();
    }

    private static Region fixed(double width) {
        Region region = new Region();
        region.setMinSize(width, 20);
        region.setPrefSize(width, 20);
        region.setMaxSize(width, 20);
        return region;
    }
}
