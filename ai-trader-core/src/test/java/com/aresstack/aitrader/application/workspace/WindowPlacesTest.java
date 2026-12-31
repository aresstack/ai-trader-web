package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.workspace.WindowPlaces.Arrangement;
import com.aresstack.aitrader.application.workspace.WindowPlaces.Side;
import com.aresstack.aitrader.application.workspace.WindowPlaces.Window;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class WindowPlacesTest {
    /** What a full HD screen leaves between two side columns. */
    private static final double W = 1240, H = 900;

    /** Opens windows one after another, as the user does, and keeps the places of all of them. */
    private static List<Window> open(WindowPlaces places, PanelKind... kinds) {
        List<Window> open = new ArrayList<>();
        for (int i = 0; i < kinds.length; i++) {
            Map<String, PanelBounds> answer = places.open(open, "w" + i, kinds[i]);
            open = moved(open, answer);
            open.add(new Window("w" + i, kinds[i], answer.get("w" + i)));
        }
        return open;
    }

    private static List<Window> moved(List<Window> windows, Map<String, PanelBounds> places) {
        List<Window> result = new ArrayList<>();
        for (Window window : windows) {
            result.add(new Window(window.id(), window.kind(), places.getOrDefault(window.id(), window.place())));
        }
        return result;
    }

    private static void assertInOrder(List<Window> windows, double width, double height, double gap, boolean coveringAllowed) {
        for (int i = 0; i < windows.size(); i++) {
            PanelBounds a = windows.get(i).place().in(width, height, gap);
            assertTrue(a.x() >= 0 && a.y() >= 0 && a.right() <= width && a.bottom() <= height, windows.get(i) + " leaves the area: " + a);
            for (int j = i + 1; j < windows.size(); j++) {
                PanelBounds b = windows.get(j).place().in(width, height, gap);
                // Without room a new window may hide others, but completely: a cut-off one looks broken.
                boolean covers = coveringAllowed && b.covers(a);
                assertTrue(covers || !a.overlaps(b), windows.get(i).kind() + " " + a + " lies on " + windows.get(j).kind() + " " + b);
            }
        }
    }

    @Test
    void tenWindowsOpenedOneAfterAnotherStandSideBySide() {
        List<Window> open = open(new WindowPlaces(W, H, 0), PanelKind.CHART, PanelKind.CHART, PanelKind.QUOTE, PanelKind.SCREENER,
                PanelKind.TIME_AND_SALES, PanelKind.DEPTH, PanelKind.NEWS, PanelKind.EXCHANGES, PanelKind.CHART, PanelKind.COMPANY);
        assertInOrder(open, W, H, 0, false);
        for (Window window : open) {
            PanelBounds place = window.place().in(W, H);
            assertTrue(PanelSize.of(window.kind()).fits(place.width() + 1, place.height() + 1), window.kind() + " is cut: " + place);
        }
        double used = open.stream().map(window -> window.place().in(W, H)).mapToDouble(place -> place.width() * place.height()).sum();
        assertEquals(W * H, used, W * H * 0.02, "no hole is left between them");
    }

    @Test
    void anyMixOfWindowsStaysInOrderOnEveryScreen() {
        Random random = new Random(7);
        for (int round = 0; round < 300; round++) {
            double width = 600 + random.nextInt(1700), height = 420 + random.nextInt(1000);
            double gap = random.nextInt(3) * 6;
            PanelKind[] kinds = new PanelKind[2 + random.nextInt(11)];
            for (int i = 0; i < kinds.length; i++) kinds[i] = PanelKind.values()[random.nextInt(PanelKind.values().length)];
            WindowPlaces places = new WindowPlaces(width, height, gap);
            List<Window> open = open(places, kinds);
            assertInOrder(open, width, height, gap, true);
            // The same shares on another screen, e.g. after the main window was made smaller.
            assertInOrder(open, width * 0.7, height * 0.8, gap, true);
            while (!open.isEmpty()) {
                Window gone = open.remove(random.nextInt(open.size()));
                open = moved(open, places.closed(open, gone.place()));
                assertInOrder(open, width, height, gap, true);
            }
        }
    }

    @Test
    void theDeskIsAlwaysFullAndTheNextWindowTakesWhatASmallOneCannotUse() {
        WindowPlaces places = new WindowPlaces(W, H, 0);
        List<Window> open = open(places, PanelKind.QUOTE);
        assertEquals(new PanelBounds(0, 0, W, H, W, H), open.get(0).place().in(W, H), "a single window leaves no hole beside it");
        open = open(places, PanelKind.QUOTE, PanelKind.CHART);
        PanelBounds quote = open.get(0).place().in(W, H), chart = open.get(1).place().in(W, H);
        assertTrue(quote.width() <= 480 || quote.height() <= 340, "prices keep no more than they can show: " + quote);
        assertEquals(W * H, quote.width() * quote.height() + chart.width() * chart.height(), 1, "and the chart has all the rest");
        open = open(places, PanelKind.QUOTE, PanelKind.CHART, PanelKind.TIME_AND_SALES);
        assertEquals(chart, open.get(1).place().in(W, H), "the third one goes beside the prices, the chart stays as large as it is");
        assertTrue(open.get(0).place().in(W, H).width() <= 480 + 1, "" + open.get(0).place());
    }

    @Test
    void theNeighbourTakesBackWhatAClosedWindowHad() {
        WindowPlaces places = new WindowPlaces(W, H, 0);
        List<Window> open = open(places, PanelKind.CHART, PanelKind.SCREENER, PanelKind.NEWS);
        Window news = open.remove(2);
        open = moved(open, places.closed(open, news.place()));
        Window screener = open.remove(1);
        open = moved(open, places.closed(open, screener.place()));
        assertEquals(new PanelBounds(0, 0, W, H, W, H), open.get(0).place().in(W, H), "the first chart is alone again");
    }

    @Test
    void severalNeighboursTogetherCloseAGap() {
        WindowPlaces places = new WindowPlaces(1000, 800, 0);
        List<Window> open = List.of(new Window("a", PanelKind.CHART, PanelBounds.share(0, 0, 0.5, 0.5)),
                new Window("b", PanelKind.CHART, PanelBounds.share(0, 0.5, 0.5, 0.5)));
        Map<String, PanelBounds> grown = places.closed(open, PanelBounds.share(0.5, 0, 0.5, 1));
        assertEquals(PanelBounds.share(0, 0, 1, 0.5), grown.get("a"));
        assertEquals(PanelBounds.share(0, 0.5, 1, 0.5), grown.get("b"));
    }

    @Test
    void aSmallWindowFillsTheGapWhenNobodyElseCan() {
        // As in the market overview: the chart above both, prices and the calendar side by side below it.
        WindowPlaces places = new WindowPlaces(1100, 1000, 0);
        List<Window> open = List.of(new Window("chart", PanelKind.CHART, PanelBounds.share(0, 0, 1, 0.6)),
                new Window("quote", PanelKind.QUOTE, PanelBounds.share(0, 0.6, 0.4, 0.4)));
        assertEquals(Map.of("quote", PanelBounds.share(0, 0.6, 1, 0.4)), places.closed(open, PanelBounds.share(0.4, 0.6, 0.6, 0.4)),
                "wider than prices need, but no hole in the desk");
        List<Window> beside = List.of(new Window("chart", PanelKind.CHART, PanelBounds.share(0, 0, 0.5, 1)),
                new Window("quote", PanelKind.QUOTE, PanelBounds.share(0.5, 0, 0.5, 0.3)));
        assertEquals(Map.of("quote", PanelBounds.share(0.5, 0, 0.5, 1)), places.closed(beside, PanelBounds.share(0.5, 0.3, 0.5, 0.7)));
    }

    @Test
    void aWindowPlacedByHandNeverGrowsByItself() {
        WindowPlaces places = new WindowPlaces(1000, 800, 0);
        List<Window> open = List.of(new Window("mine", PanelKind.CHART, new PanelBounds(0, 0, 500, 800, 1000, 800)));
        assertTrue(places.closed(open, PanelBounds.share(0.5, 0, 0.5, 1)).isEmpty());
        assertEquals(Map.of("new", PanelBounds.share(0.5, 0, 0.5, 1)), places.open(open, "new", PanelKind.CHART),
                "but its free neighbourhood is used");
    }

    @Test
    void withoutRoomForAnotherReadableWindowTheNewOneCoversAnOpenOneExactly() {
        WindowPlaces places = new WindowPlaces(520, 420, 0);
        List<Window> open = open(places, PanelKind.CHART, PanelKind.CHART);
        assertEquals(open.get(0).place(), open.get(1).place());
        assertEquals(PanelBounds.share(0, 0, 1, 1), open.get(1).place());
    }

    @Test
    void aTabTakenOutOfAWindowDoesNotHideThatWindowWhileThereIsAnotherOne() {
        WindowPlaces places = new WindowPlaces(800, 480, 0);
        PanelBounds left = PanelBounds.share(0, 0, 0.5, 1), right = PanelBounds.share(0.5, 0, 0.5, 1);
        List<Window> open = List.of(new Window("a", PanelKind.COMPANY, left), new Window("b", PanelKind.CHART, right));
        assertEquals(Map.of("new", right), places.open(open, "new", PanelKind.COMPANY, "a"));
        assertEquals(Map.of("new", left), places.open(open, "new", PanelKind.COMPANY, "b"));
        WindowPlaces small = new WindowPlaces(400, 480, 0);
        PanelBounds all = PanelBounds.share(0, 0, 1, 1);
        assertEquals(Map.of("new", all), small.open(List.of(new Window("a", PanelKind.COMPANY, all)), "new", PanelKind.COMPANY, "a"));
    }

    /** The derivatives on a small screen: the chart is lower than a list of warrants has to be, by a few pixels. */
    @Test
    void besideAWindowThatIsTooSmallForTwoAllMoveTogetherAndTheNewOneStandsWhereTheUserPoints() {
        double width = 1046, height = 695;
        WindowPlaces places = new WindowPlaces(width, height, 0);
        Window chart = new Window("chart", PanelKind.CHART, PanelBounds.share(0, 0, 1, 0.45));
        List<Window> open = List.of(chart, new Window("warrants", PanelKind.WARRANTS, PanelBounds.share(0, 0.45, 0.5, 0.55)),
                new Window("certificates", PanelKind.CERTIFICATES, PanelBounds.share(0.5, 0.45, 0.5, 0.55)));
        for (Side side : Side.values()) {
            Map<String, PanelBounds> placed = places.beside(open, chart, side, "new", PanelKind.WARRANTS).orElseThrow();
            List<Window> all = new ArrayList<>(moved(open, placed));
            all.add(new Window("new", PanelKind.WARRANTS, placed.get("new")));
            assertInOrder(all, width, height, 0, false);
            for (Window window : all) {
                PanelBounds place = window.place().in(width, height);
                assertTrue(PanelSize.of(window.kind()).fits(place.width(), place.height()), side + ": " + window.id() + " is cut: " + place);
            }
            assertBeside(placed.get("new").in(width, height), side, placed.get("chart").in(width, height));
        }
        Map<String, PanelBounds> right = places.beside(open, chart, Side.RIGHT, "new", PanelKind.WARRANTS).orElseThrow();
        assertEquals(0, right.get("chart").y(), "the others keep their order: the chart above, the two lists below");
        assertEquals(right.get("chart").bottom(), right.get("warrants").y());
        assertEquals(right.get("warrants").right(), right.get("certificates").x());
        assertTrue(places.beside(open, open.get(1), Side.RIGHT, "new", PanelKind.WARRANTS).isEmpty(), "three lists do not fit into a row");
        List<Window> byHand = List.of(new Window("chart", PanelKind.CHART, new PanelBounds(0, 0, 1046, 313, 1046, 695)), open.get(1), open.get(2));
        assertTrue(places.beside(byHand, byHand.getFirst(), Side.RIGHT, "new", PanelKind.WARRANTS).isEmpty(), "what the user placed by hand stays");
    }

    private static void assertBeside(PanelBounds place, Side side, PanelBounds other) {
        String what = place + " " + side + " " + other;
        switch (side) {
            case LEFT -> assertTrue(place.right() <= other.x(), what);
            case RIGHT -> assertTrue(place.x() >= other.right(), what);
            case ABOVE -> assertTrue(place.bottom() <= other.y(), what);
            case BELOW -> assertTrue(place.y() >= other.bottom(), what);
        }
        boolean across = side == Side.LEFT || side == Side.RIGHT;
        assertTrue(across ? place.y() < other.bottom() && other.y() < place.bottom() : place.x() < other.right() && other.x() < place.right(), what);
    }

    @Test
    void whereverTheUserPointsTheNewWindowStandsThereOrNowhere() {
        Random random = new Random(11);
        int halves = 0, together = 0;
        for (int round = 0; round < 400; round++) {
            double width = 600 + random.nextInt(1700), height = 420 + random.nextInt(1000), gap = random.nextInt(3) * 6;
            PanelKind[] kinds = new PanelKind[1 + random.nextInt(7)];
            for (int i = 0; i < kinds.length; i++) kinds[i] = PanelKind.values()[random.nextInt(PanelKind.values().length)];
            WindowPlaces places = new WindowPlaces(width, height, gap);
            List<Window> open = open(places, kinds);
            Window chosen = open.get(random.nextInt(open.size()));
            PanelKind kind = PanelKind.values()[random.nextInt(PanelKind.values().length)];
            for (Side side : Side.values()) {
                Map<String, PanelBounds> placed = places.beside(open, chosen, side, "new", kind).orElse(Map.of());
                if (placed.isEmpty()) continue;
                assertBeside(placed.get("new").in(width, height, gap), side, placed.get(chosen.id()).in(width, height, gap));
                if (placed.size() == 2) halves++;
                else together++;
                if (placed.size() == 2 && open.size() > 1) continue;
                List<Window> all = new ArrayList<>(moved(open, placed));
                all.add(new Window("new", kind, placed.get("new")));
                assertInOrder(all, width, height, gap, false);
            }
        }
        assertTrue(halves > 100 && together > 100, halves + " " + together);
    }

    /** The chart of a market overview is lower than a list of strategies has to be; nothing may shrink to a stamp. */
    @Test
    void whereNoOpenWindowIsLargeEnoughSeveralAreCoveredTogether() {
        WindowPlaces places = new WindowPlaces(677, 640, 0);
        List<Window> open = List.of(new Window("chart", PanelKind.CHART, PanelBounds.share(0, 0, 1, 0.62)),
                new Window("quote", PanelKind.QUOTE, PanelBounds.share(0, 0.62, 0.4, 0.38)),
                new Window("calendar", PanelKind.EVENT_CALENDAR, PanelBounds.share(0.4, 0.62, 0.6, 0.38)));
        for (PanelKind kind : PanelKind.values()) {
            Map<String, PanelBounds> placed = places.open(open, "new", kind);
            PanelBounds place = placed.get("new").in(677, 640, 0);
            PanelSize need = PanelSize.of(kind);
            assertTrue(place.width() >= Math.min(677, need.leastWidth()) - 1 && place.height() >= Math.min(640, need.leastHeight()) - 1,
                    kind + " is too small to read: " + place);
            for (Window window : open) {
                PanelBounds other = placed.getOrDefault(window.id(), window.place()).in(677, 640, 0);
                assertTrue(!place.overlaps(other) || place.covers(other), kind + " " + place + " hides half of " + window.id() + " " + other);
            }
        }
    }

    @Test
    void betweenWindowsPlacedByHandTheNewOneIsStillLargeEnoughAndInside() {
        WindowPlaces places = new WindowPlaces(700, 500, 0);
        List<Window> open = List.of(new Window("a", PanelKind.QUOTE, new PanelBounds(500, 350, 300, 200)),
                new Window("b", PanelKind.QUOTE, new PanelBounds(380, 280, 300, 200)), new Window("c", PanelKind.QUOTE, new PanelBounds(20, 20, 300, 200)),
                new Window("d", PanelKind.QUOTE, new PanelBounds(200, 120, 300, 200)));
        PanelBounds place = places.open(open, "new", PanelKind.PORTFOLIO).get("new").in(700, 500, 0);
        assertTrue(place.x() >= -0.5 && place.y() >= -0.5 && place.right() <= 700.5 && place.bottom() <= 500.5, "inside: " + place);
        assertTrue(PanelSize.of(PanelKind.PORTFOLIO).fits(place.width(), place.height()), "readable: " + place);
    }

    @Test
    void everyArrangementShowsAllWindowsWithoutOverlap() {
        for (double gap : new double[]{0, 8}) {
            WindowPlaces places = new WindowPlaces(W, H, gap);
            for (int count = 1; count <= 12; count++) {
                List<Window> open = new ArrayList<>();
                for (int i = 0; i < count; i++) open.add(new Window("w" + i, PanelKind.CHART, PanelBounds.share(0, 0, 1, 1)));
                for (Arrangement arrangement : Arrangement.values()) {
                    Map<String, PanelBounds> arranged = places.arrange(arrangement, open);
                    assertEquals(count, arranged.size());
                    assertInOrder(moved(open, arranged), W, H, gap, false);
                }
            }
        }
    }

    @Test
    void theArrangementsLookAsTheyAreCalled() {
        WindowPlaces places = new WindowPlaces(1200, 800, 0);
        List<Window> three = new ArrayList<>();
        for (int i = 0; i < 3; i++) three.add(new Window("w" + i, PanelKind.CHART, PanelBounds.share(0, 0, 1, 1)));
        assertEquals(new PanelBounds(400, 0, 400, 800, 1200, 800), places.arrange(Arrangement.COLUMNS, three).get("w1").in(1200, 800));
        PanelBounds main = places.arrange(Arrangement.MAIN_AND_STACK, three).get("w0").in(1200, 800);
        assertTrue(main.width() > 600 && main.height() == 800, "the main window is the largest: " + main);
        three.add(new Window("w3", PanelKind.CHART, PanelBounds.share(0, 0, 1, 1)));
        assertEquals(new PanelBounds(600, 400, 600, 400, 1200, 800), places.arrange(Arrangement.GRID, three).get("w3").in(1200, 800));
    }

    @Test
    void placesKeepTheirShareOfTheAreaAndNeighboursKeepTouching() {
        PanelBounds left = new PanelBounds(0, 0, 401, 700, 1201, 700), right = new PanelBounds(401, 0, 800, 700, 1201, 700);
        for (int width = 500; width < 2600; width += 37) {
            assertEquals(left.in(width, 600).right(), right.in(width, 600).x(), "no gap and no overlap at " + width);
            assertEquals(width, right.in(width, 600).right());
        }
        assertSame(left, left.in(1201, 700), "back at the old size everything is exactly where it was");
    }

    @Test
    void aPlaceFromAnOlderFileKeepsItsPixelsAndMovesInsideTheArea() {
        PanelBounds old = new PanelBounds(900, 100, 600, 400);
        assertEquals(new PanelBounds(900, 100, 600, 400, 1600, 900), old.in(1600, 900));
        assertEquals(new PanelBounds(600, 100, 600, 400, 1200, 900), old.in(1200, 900));
        assertEquals(new PanelBounds(0, 0, 500, 300, 500, 300), old.in(500, 300));
    }
}
