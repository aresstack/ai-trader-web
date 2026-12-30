package demo.ui.fx.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What fits into a bar: parts give way only while it is too full, and freed room goes back to what got narrower. */
class BarFitTest {
    private final BarFit.Part name = new BarFit.Part(100, 0, 0);
    private final BarFit.Part venue = new BarFit.Part(160, 90, 6);
    private final BarFit.Part button = new BarFit.Part(24, 24, 2);

    @Test void everythingStaysAsItIsWhereThereIsRoom() {
        BarFit fit = new BarFit(400, List.of(name, venue, button));
        fit.leave(button).narrow(List.of(venue)).leave(venue).narrow(List.of(name));
        assertTrue(button.in() && venue.in());
        assertEquals(160, venue.width());
        assertEquals(100, name.width());
        assertEquals(400 - 100 - 166 - 26, fit.spare());
    }

    @Test void aStepIsOnlyTakenWhileTheBarIsStillTooFull() {
        // Ten too much: the button alone makes enough room.
        BarFit fit = new BarFit(282, List.of(name, venue, button));
        fit.leave(button).narrow(List.of(venue)).leave(venue);
        assertFalse(button.in());
        assertTrue(venue.in());
        assertEquals(160, venue.width());
        assertEquals(16, fit.spare());
    }

    @Test void aChoiceGetsNarrowerBeforeItLeaves() {
        BarFit fit = new BarFit(230, List.of(name, venue, button));
        fit.leave(button).narrow(List.of(venue)).leave(venue);
        assertTrue(venue.in());
        assertEquals(124, venue.width());
        assertEquals(0, fit.spare());
    }

    @Test void roomOfAPartThatLeftGoesBackToWhatGotNarrower() {
        BarFit.Part other = new BarFit.Part(160, 90, 6);
        BarFit fit = new BarFit(250, List.of(name, venue, other));
        fit.narrow(List.of(venue, other)).leave(other).leave(venue).narrow(List.of(name));
        assertEquals(0, fit.spare());
        assertFalse(other.in(), "two of them do not fit even at their least width");
        assertEquals(144, venue.width(), "the other one takes the room again");
        assertEquals(100, name.width());
    }

    @Test void theWidestGetsNarrowerFirst() {
        BarFit.Part small = new BarFit.Part(100, 90, 0), wide = new BarFit.Part(200, 90, 0);
        BarFit fit = new BarFit(220, List.of(small, wide));
        fit.narrow(List.of(small, wide));
        assertEquals(100, small.width());
        assertEquals(120, wide.width());
        assertEquals(0, fit.spare());
    }

    @Test void whatIsTooNarrowToBeOfUseIsDroppedWhateverTheRoom() {
        BarFit fit = new BarFit(126, List.of(name, button));
        fit.drop(name);
        assertFalse(name.in());
        assertEquals(0, name.width());
        assertEquals(100, fit.spare());
    }
}
