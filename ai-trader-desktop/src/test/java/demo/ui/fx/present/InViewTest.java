package demo.ui.fx.present;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where a pane has to stand for something in it to be seen: 1000 pixels of content behind 200 pixels of window. */
class InViewTest {
    private static double top(double from, double length, double covered, double now) {
        double to = InView.place(from, length, 1000, 200, covered, now / 800);
        return to < 0 ? now : to * 800;
    }

    @Test void whatCanBeSeenStaysWhereItIs() {
        assertEquals(0, top(0, 20, 0, 0), 0.01);
        assertEquals(0, top(180, 20, 0, 0), 0.01, "at the lower edge");
        assertEquals(300, top(300, 20, 0, 300), 0.01, "at the upper edge");
        assertEquals(-1, InView.place(50, 20, 150, 200, 0, 0), "everything is in sight");
        assertEquals(-1, InView.place(50, 20, 1000, 0, 0, 0), "nothing has a size yet");
    }

    @Test void whatIsOutOfSightComesToAQuarterOfTheHeight() {
        assertEquals(450, top(500, 20, 0, 0), 0.01);
        assertEquals(450, top(500, 20, 0, 700), 0.01, "from below as well");
        assertEquals(140, top(190, 20, 0, 0), 0.01, "half of it was seen");
        assertEquals(800, top(980, 20, 0, 0), 0.01, "no further than the content goes");
        assertEquals(0, top(10, 20, 0, 700), 0.01);
        assertEquals(480, top(500, 180, 0, 0), 0.01, "all of it, though there is no room for a quarter above");
    }

    @Test void ofWhatIsHigherThanTheWindowTheBeginningIsSeen() {
        assertEquals(392, top(400, 500, 0, 0), 0.01);
        assertEquals(350, top(400, 500, 0, 350), 0.01, "it is seen already");
        assertEquals(392, top(400, 500, 0, 600), 0.01, "only its middle was");
    }

    @Test void whatLiesOverTheLowerEdgeCounts() {
        assertEquals(0, top(130, 20, 50, 0), 0.01);
        double to = top(140, 20, 50, 0);
        assertEquals(140 - 150 * 0.25, to, 0.01, "it would be behind the buttons there");
        assertTrue(140 + 20 - to <= 150);
    }
}
