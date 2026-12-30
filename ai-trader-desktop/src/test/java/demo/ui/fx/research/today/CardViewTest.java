package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayOverview;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.ui.Sparkline;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What cards and markets do when the page gets another size, e.g. because another window is opened beside it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CardViewTest {
    private static final TodayLine.Course DAY = new TodayLine.Course(List.of(0.0, 0.3, 0.6, 1.0), List.of(75.0, 74.0, 71.5, 70.17), 72.69);

    private final CardFrame.Host nobody = new CardFrame.Host() {
        @Override public void open(CardFrame card) { }
        @Override public boolean opens(CardFrame card) { return true; }
        @Override public List<MenuItem> offers(CardFrame card) { return List.of(); }
        @Override public void held(CardFrame card, MouseEvent event) { }
        @Override public boolean leads(TodayLine line) { return true; }
        @Override public void go(TodayLine line) { }
        @Override public void menu(TodayLine line, Node owner, double screenX, double screenY) { }
    };

    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
    }

    @Test void theDayLineGoesWhereTheCardGetsNarrowAndComesBackWithTheRoom() throws Exception {
        DemoDesk.onFx(() -> {
            CardView card = new CardView(nobody);
            Pane page = page(card);
            TodayContent content = TodayContent.of(List.of(
                    TodayLine.of("a", "Demo Chemie AG").note("Gewinnwarnung bei Demo Chemie AG: Die Prognose wird gesenkt").value("70,17 €").change("−3,47 %", TodayLine.Trend.DOWN).course(DAY),
                    TodayLine.of("b", "Demo Bank AG").value("41,20 €").change("−2,10 %", TodayLine.Trend.DOWN)));
            card.show(new TodayOverview.Shown("pullbacks", "Stark gefallen", "", null, content, Instant.EPOCH, false, false, ""), true, LocalDate.EPOCH);
            for (double width : new double[]{600, 365, 600, 300}) {
                size(page, card, width, 120);
                assertEquals(width >= 400 ? 1 : 0, courses(card).size(), "day lines on a card of " + width);
                for (Node part : parts(card)) {
                    Bounds place = card.sceneToLocal(part.localToScene(part.getLayoutBounds()));
                    assertTrue(place.getMinX() >= 0 && place.getMaxX() <= width, part + " reaches out of a card of " + width + ": " + place);
                }
            }
            return null;
        });
    }

    @Test void aMarketGetsItsDayLineBackWhenItsTileGrows() throws Exception {
        DemoDesk.onFx(() -> {
            MarketTile tile = new MarketTile(nobody);
            Pane page = page(tile);
            tile.show(TodayLine.of("dax", "Demo-Index 12").value("10.348,97").note("gestern").change("−0,64 %", TodayLine.Trend.DOWN).course(DAY));
            size(page, tile, 130, 44);
            assertEquals(0, courses(tile).size(), "beside the price there is no room for it");
            size(page, tile, 130, 100);
            assertEquals(1, courses(tile).size(), "below the price there is");
            size(page, tile, 220, 44);
            assertEquals(1, courses(tile).size());
            return null;
        });
    }

    private static Pane page(Region content) {
        Pane page = new Pane(content);
        new Scene(page, 1000, 400);
        return page;
    }

    private static void size(Pane page, Region part, double width, double height) {
        part.setPrefSize(width, height);
        page.applyCss();
        page.layout();
        assertEquals(width, part.getWidth());
    }

    /** What is to be seen of the lines, whatever it is. */
    private static List<Node> parts(CardView card) {
        return card.getChildrenUnmodifiable().stream().filter(LineView.class::isInstance).filter(Node::isVisible).map(LineView.class::cast)
                .flatMap(line -> line.getChildrenUnmodifiable().stream()).filter(Node::isVisible).toList();
    }

    private static List<Node> courses(Region region) {
        return region.lookupAll(".sparkline").stream().filter(Sparkline.class::isInstance).filter(Node::isVisible).toList();
    }
}
