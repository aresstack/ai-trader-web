package demo.ui.fx.ui;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How columns share the width: the important ones whole, the others one by one as far as there is room. */
class ColumnFitTest {
    private static final ColumnFit.Column TIME = figure(60, 0);
    private static final ColumnFit.Column HEADLINE = new ColumnFit.Column(80, 520, 0, 0, false, true, 0);
    private static final ColumnFit.Column SOURCE = text(90, 1);
    private static final ColumnFit.Column CATEGORY = text(100, 2);

    @Test void theLeastImportantColumnLeavesFirstAndComesBackLast() {
        List<ColumnFit.Column> news = List.of(TIME, SOURCE, HEADLINE, CATEGORY);
        assertArrayEquals(new boolean[]{true, true, true, true}, ColumnFit.staying(news, 480));
        assertArrayEquals(new boolean[]{true, true, true, false}, ColumnFit.staying(news, 460));
        assertArrayEquals(new boolean[]{true, false, true, false}, ColumnFit.staying(news, 340));
        assertArrayEquals(new boolean[]{true, false, true, false}, ColumnFit.staying(news, 100), "what is important never leaves");
    }

    @Test void theWidthsAlwaysFillTheTableToThePixel() {
        List<ColumnFit.Column> news = List.of(TIME, SOURCE, HEADLINE, CATEGORY);
        for (double room : new double[]{90, 251, 333, 470, 481, 771, 1200, 1933}) {
            double[] widths = ColumnFit.widths(news, room);
            assertEquals(room, Arrays.stream(widths).sum(), 0.001, "room " + room);
            for (double width : widths) assertEquals(Math.rint(width), width, 0.001, "whole pixels");
        }
    }

    @Test void theColumnMadeForItTakesTheRestUntilNothingIsCutAnyMore() {
        List<ColumnFit.Column> news = List.of(TIME, SOURCE, HEADLINE);
        double[] narrow = ColumnFit.widths(news, 500);
        assertArrayEquals(new double[]{60, 90, 350}, narrow, 0.001);
        // Wide enough for every entry: from here on all columns grow alike.
        double[] wide = ColumnFit.widths(news, 1340);
        assertArrayEquals(new double[]{120, 180, 1040}, wide, 1);
    }

    @Test void figuresKeepTheirWidthWhenEvenTheImportantColumnsDoNotFit() {
        ColumnFit.Column name = new ColumnFit.Column(70, 180, 0, 0, false, true, 0);
        ColumnFit.Column price = figure(64, 0);
        ColumnFit.Column change = figure(58, 0);
        double[] widths = ColumnFit.widths(List.of(name, price, change), 230);
        assertEquals(64, widths[1], 0.5);
        assertEquals(58, widths[2], 0.5);
        assertEquals(108, widths[0], 0.5, "the name gives way first");
    }

    @Test void aTitleWiderThanItsEntriesGivesBeforeAFigureIsCut() {
        ColumnFit.Column venue = new ColumnFit.Column(60, 70, 0, 0, false, true, 0);
        ColumnFit.Column volume = new ColumnFit.Column(120, 50, 0, 0, true, false, 0);
        double[] widths = ColumnFit.widths(List.of(venue, volume), 140);
        assertTrue(widths[1] >= 50, "entries whole: " + widths[1]);
        assertTrue(widths[0] >= 68, "the venue stays readable: " + widths[0]);
    }

    @Test void aWidthSetByTheUserIsKeptAndTheOthersShareTheRest() {
        ColumnFit.Column name = new ColumnFit.Column(70, 180, 240, 0, false, true, 0);
        double[] widths = ColumnFit.widths(List.of(name, figure(60, 0), figure(60, 0)), 500);
        assertArrayEquals(new double[]{240, 130, 130}, widths, 0.001);
        // All widths set: the column made for it takes what is left, so that nothing gapes.
        double[] all = ColumnFit.widths(List.of(name, new ColumnFit.Column(40, 60, 100, 0, true, false, 0)), 500);
        assertArrayEquals(new double[]{400, 100}, all, 0.001);
    }

    @Test void aTableWithoutColumnsOrWithoutRoomIsNoProblem() {
        assertEquals(0, ColumnFit.widths(List.of(), 300).length);
        assertEquals(0, ColumnFit.staying(List.of(), 300).length);
        assertEquals(20, Arrays.stream(ColumnFit.widths(List.of(TIME, HEADLINE), 20)).sum(), 0.001);
    }

    private static ColumnFit.Column figure(double width, int rank) {
        return new ColumnFit.Column(40, width, 0, rank, true, false, 0);
    }

    private static ColumnFit.Column text(double width, int rank) {
        return new ColumnFit.Column(40, width, 0, rank, false, false, 0);
    }
}
