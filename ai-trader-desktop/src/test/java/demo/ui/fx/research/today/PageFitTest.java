package demo.ui.fx.research.today;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where the cards go, for every size of window somebody may have. */
class PageFitTest {
    private static final double HEAD = 60;
    /** Movers, depot, practice account, events, news. */
    private static final List<Integer> USUAL = List.of(5, 5, 4, 5, 5);

    /** Nothing covers anything else and nothing leaves the width of the page. */
    private static void sound(PageFit.Plan plan) {
        for (int i = 0; i < plan.cards().size(); i++) {
            PageFit.Box card = plan.cards().get(i);
            assertTrue(card.x() >= 0 && card.x() + card.width() <= plan.width() + 0.5, "card " + i + " leaves the page: " + card);
            assertTrue(card.y() + card.height() <= plan.height() + 0.5, "card " + i + " ends below the page: " + card);
            if (plan.markets() != null) assertTrue(card.y() >= plan.markets().y() + plan.markets().height(), "card " + i + " covers the markets");
            for (int j = 0; j < i; j++) {
                PageFit.Box other = plan.cards().get(j);
                boolean apart = card.x() >= other.x() + other.width() || other.x() >= card.x() + card.width()
                        || card.y() >= other.y() + other.height() || other.y() >= card.y() + card.height();
                assertTrue(apart, "cards " + j + " and " + i + " cover each other");
            }
        }
    }

    @Test void aLargeAndASmallScreenShowEverythingWithoutScrolling() {
        // The room the page has at 1920 × 1080 and at 1366 × 768.
        for (double[] room : new double[][]{{1830, 960}, {1270, 655}}) {
            PageFit.Plan plan = PageFit.plan(room[0], room[1], HEAD, 10, USUAL);
            sound(plan);
            assertFalse(plan.scrolls(), "at " + room[0]);
            assertTrue(plan.height() <= room[1], "at " + room[0]);
            assertTrue(plan.line() >= 36, "lines stay readable at " + room[0]);
        }
    }

    @Test void theFirstCardsAreNeverNarrowerThanThoseBehindThem() {
        PageFit.Plan plan = PageFit.plan(1270, 655, HEAD, 10, USUAL);
        for (int i = 1; i < plan.cards().size(); i++) {
            assertTrue(plan.cards().get(i - 1).width() >= plan.cards().get(i).width() - 1, "card " + i + " is wider than the one before it");
        }
    }

    @Test void aSmallWindowScrollsAndShowsThatItGoesOn() {
        PageFit.Plan plan = PageFit.plan(620, 420, HEAD, 10, USUAL);
        sound(plan);
        assertTrue(plan.scrolls());
        assertTrue(plan.height() > 420);
        assertTrue(plan.cards().stream().allMatch(card -> card.width() >= 360));
        // The edge of the window cuts a card, it does not fall into a gap between two.
        assertTrue(plan.cards().stream().anyMatch(card -> card.y() < 420 && card.y() + card.height() > 420) || plan.markets().y() + plan.markets().height() > 420);
    }

    @Test void everySizeAndNumberOfCardsIsSound() {
        for (int cards = 0; cards <= 9; cards++) {
            List<Integer> lines = IntStream.range(0, cards).map(i -> 2 + i % 5).boxed().toList();
            for (int tiles : new int[]{0, 1, 7, 10, 16}) {
                for (double width = 380; width <= 3800; width += 190) {
                    for (double height = 200; height <= 2000; height += 150) sound(PageFit.plan(width, height, HEAD, tiles, lines));
                }
            }
        }
    }

    @Test void withoutCardsOnlyTheMarketsStandThere() {
        PageFit.Plan plan = PageFit.plan(1270, 655, HEAD, 10, List.of());
        assertTrue(plan.cards().isEmpty());
        assertFalse(plan.scrolls());
        assertEquals(HEAD, plan.markets().y(), 0.5);
    }
}
