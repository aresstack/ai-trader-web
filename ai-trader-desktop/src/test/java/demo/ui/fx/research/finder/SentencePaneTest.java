package demo.ui.fx.research.finder;

import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The sentence keeps its lines while a search runs, and what is going on costs only the first line some room. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SentencePaneTest {
    private final Region state = part(32), share = part(280), term = part(120), stop = part(150), kinds = part(290);
    private final SentencePane sentence = new SentencePane(state, 68, List.of(share, term, stop, kinds));

    private static Region part(double width) {
        Region part = new Region();
        part.setPrefSize(width, 24);
        return part;
    }

    private void show(double width) {
        sentence.resize(width, sentence.prefHeight(width));
        sentence.layout();
    }

    @Test void theLinesAreTheSameWhetherASearchRunsOrNot() {
        for (double wide : new double[]{32, 68}) {
            state.setPrefWidth(wide);
            show(506);
            assertEquals(51, sentence.getHeight(), 0.1, "two lines while the state is " + wide + " wide");
            assertEquals(List.of(0.0, 0.0, 27.0, 27.0), List.of(share.getLayoutY(), term.getLayoutY(), stop.getLayoutY(), kinds.getLayoutY()));
            assertEquals(506, state.getLayoutX() + state.getWidth(), 0.1, "at the right edge");
            assertEquals(158, kinds.getLayoutX(), 0.1, "the second line may use the room below the state");
        }
    }

    @Test void whatIsNotAskedForTakesNoRoom() {
        term.setManaged(false);
        show(506);
        assertEquals(27, stop.getLayoutY(), 0.1, "still too long for the first line");
        show(530);
        assertEquals(List.of(0.0, 288.0), List.of(stop.getLayoutY(), stop.getLayoutX()));
        show(2000);
        assertEquals(24, sentence.getHeight(), 0.1, "one line where there is room");
    }

    @Test void aPartWiderThanTheWindowIsCutAndNotLost() {
        show(200);
        assertEquals(200, share.getWidth(), 0.1);
        assertEquals(4 * 24 + 3 * 3, sentence.getHeight(), 0.1);
    }
}
