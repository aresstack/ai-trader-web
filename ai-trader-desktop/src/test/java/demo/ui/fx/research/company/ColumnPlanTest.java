package demo.ui.fx.research.company;

import demo.ui.fx.research.company.ColumnPlan.Column;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which columns a list keeps when it gets narrow, and that a number is never cut. */
class ColumnPlanTest {
    private static final double NAMES = 100, YEAR = 50, OLDER = 45;

    private final ColumnPlan plan = new ColumnPlan(Column.words(0, 60, 400), Column.numbers(1, 40, 90), Column.numbers(3, 40, 90));

    private static Line line(ColumnPlan plan, double... widths) {
        return new Line(plan, 28, Arrays.stream(widths).mapToObj(ColumnPlanTest::cell).toArray(Region[]::new));
    }

    private static Region cell(double width) {
        Region cell = new Region();
        cell.setPrefWidth(width);
        return cell;
    }

    @Test void theLeastImportantColumnLeavesFirstAndTheNamesStay() {
        plan.measure(List.of(line(plan, 30, 20, 45), line(plan, NAMES, YEAR, OLDER)));

        plan.fit(NAMES + YEAR + OLDER + 2 * ColumnPlan.GAP);
        assertTrue(plan.shown(0) && plan.shown(1) && plan.shown(2), "exactly enough for all of them");
        assertEquals(NAMES, plan.width(0));

        plan.fit(170);
        assertFalse(plan.shown(2), "the older year goes before a name is cut below its least");
        assertTrue(plan.shown(1));
        assertTrue(plan.width(0) >= NAMES, "the names are read whole");
        assertEquals(plan.width(0) + ColumnPlan.LEAST_GAP, plan.x(1), "the gap gives way before a name does");

        plan.fit(100);
        assertFalse(plan.shown(1));
        assertTrue(plan.shown(0), "a column that always stays is there in the narrowest list, too");
    }

    @Test void theGapsGetNarrowerBeforeANameIsCut() {
        plan.measure(List.of(line(plan, NAMES, YEAR, OLDER)));
        plan.fit(NAMES + YEAR + OLDER + 2 * ColumnPlan.LEAST_GAP);
        assertEquals(List.of(NAMES, YEAR, OLDER), List.of(plan.width(0), plan.width(1), plan.width(2)));
        assertEquals(NAMES + ColumnPlan.LEAST_GAP, plan.x(1));
        plan.fit(NAMES + YEAR + OLDER + 2 * 10);
        assertEquals(NAMES + 10, plan.x(1));
    }

    @Test void onlyTheNamesAreCutNeverANumber() {
        plan.measure(List.of(line(plan, 300, YEAR, OLDER)));
        for (int room = 80; room < 600; room += 7) {
            plan.fit(room);
            assertTrue(!plan.shown(1) || plan.width(1) >= YEAR, room + ": " + plan.width(1));
            assertTrue(!plan.shown(2) || plan.width(2) >= OLDER, room + ": " + plan.width(2));
            int last = plan.shown(2) ? 2 : plan.shown(1) ? 1 : 0;
            assertTrue(plan.x(last) + plan.width(last) <= room + 0.001, "nothing stands outside at " + room);
        }
    }

    @Test void roomToSpareGoesToEveryColumnUpToItsMost() {
        plan.measure(List.of(line(plan, NAMES, YEAR, OLDER)));
        plan.fit(2_000);
        assertEquals(List.of(400.0, 90.0, 90.0), List.of(plan.width(0), plan.width(1), plan.width(2)));
    }

    @Test void ofTwoEquallyUnimportantColumnsTheLaterOneLeaves() {
        ColumnPlan years = new ColumnPlan(Column.words(0, 40, 40), Column.numbers(2, 40, 40), Column.numbers(2, 40, 40));
        years.measure(List.of(line(years, 40, 40, 40)));
        years.fit(100);
        assertTrue(years.shown(1));
        assertFalse(years.shown(2));
    }

    @Test void aColumnWithNothingToSayHasNoPlaceAndTheNamesMayStandAnywhere() {
        ColumnPlan ratings = new ColumnPlan(1, Column.words(0, 16, 16), Column.words(0, 50, 300), Column.NONE, Column.numbers(0, 40, 60));
        ratings.measure(List.of(line(ratings, 16, 120, 80, 50)));
        ratings.fit(230);
        assertFalse(ratings.shown(2));
        assertEquals(16 + ColumnPlan.GAP, ratings.x(1));
        assertEquals(ratings.x(1) + ratings.width(1) + ColumnPlan.GAP, ratings.x(3), "no gap is left for it");
        int before = ratings.layout();
        ratings.fit(400);
        assertNotEquals(before, ratings.layout(), "the lines hear that a column moved");
    }
}
