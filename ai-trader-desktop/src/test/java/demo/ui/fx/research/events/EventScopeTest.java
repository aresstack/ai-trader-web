package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Part;
import com.aresstack.aitrader.domain.MarketScope.Place;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.MenuTips;
import javafx.scene.control.Button;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.research.events.CalendarBench.economic;
import static demo.ui.fx.research.events.CalendarBench.onFx;
import static demo.ui.fx.research.events.CalendarBench.pick;
import static demo.ui.fx.research.events.CalendarBench.press;
import static demo.ui.fx.research.events.CalendarBench.report;
import static demo.ui.fx.research.events.CalendarBench.settle;
import static demo.ui.fx.research.events.CalendarBench.text;
import static demo.ui.fx.research.events.CalendarBench.tiles;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The calendar narrowed to a country and a line of business, in a week of January 2027 with invented companies. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EventScopeTest {
    private static final LocalDate TUESDAY = LocalDate.of(2027, 1, 19), WEDNESDAY = TUESDAY.plusDays(1), THURSDAY = TUESDAY.plusDays(2), APRIL = LocalDate.of(2027, 4, 21);

    @TempDir Path home;

    /** The own company from the USA builds machines; two chip makers, a large one in Japan and a small one in Germany, and figures of both countries. */
    private CalendarBench bench() throws Exception {
        CalendarBench bench = new CalendarBench(home, LocalDateTime.of(2027, 1, 19, 17, 45));
        bench.calendar.record(List.of(report("NORD", "Nordlicht Energy", 12, WEDNESDAY, MarketPhase.AFTER_CLOSE, "1.20", null),
                chips("JP000DEMO016", "Kirsche Chips", 300, THURSDAY), chips("DE000DEMO015", "Rhein Chips", 5, WEDNESDAY), chips("JP000DEMO016", "Kirsche Chips", 300, APRIL),
                economic("Inflation Rate YoY", "Japan", WEDNESDAY, LocalTime.of(8, 30), "2.7", "2.6", null),
                economic("Inflation Rate YoY", "USA", THURSDAY, LocalTime.of(8, 30), "2.7", "2.6", null)));
        bench.watch();
        return bench;
    }

    private static MarketEvent chips(String isin, String name, double billions, LocalDate day) {
        return MarketEvent.earnings(EventSubject.company("", isin, name).withClassification("Technologie", "Halbleiter").withMarketCap(BigDecimal.valueOf(billions * 1e9), "USD"),
                EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN), EventStatus.CONFIRMED, EventSource.of("Testquelle", Instant.EPOCH));
    }

    private static Menu list(EventCalendarView view, String name) throws Exception {
        return onFx(() -> ((ChoiceMenu<?>) view.lookup("#events-selection")).getItems().stream().filter(Menu.class::isInstance).map(Menu.class::cast)
                .filter(menu -> menu.getText().equals(name) || menu.getText().startsWith(name + "  ·  ")).findFirst().orElseThrow(() -> new AssertionError("no list " + name)));
    }

    private static List<String> entries(EventCalendarView view, String name) throws Exception {
        Menu list = list(view, name);
        return onFx(() -> list.getItems().stream().map(MenuItem::getText).filter(text -> text != null).toList());
    }

    private static List<String> marked(EventCalendarView view, String name) throws Exception {
        Menu list = list(view, name);
        return onFx(() -> list.getItems().stream().filter(RadioMenuItem.class::isInstance).map(RadioMenuItem.class::cast).filter(RadioMenuItem::isSelected).map(MenuItem::getText).toList());
    }

    private static void choose(EventCalendarView view, String name, String entry) throws Exception {
        Menu list = list(view, name);
        onFx(() -> {
            list.getItems().stream().filter(item -> item.getText() != null && item.getText().replaceFirst("\\s{2,}.*$", "").equals(entry)).findFirst()
                    .orElseThrow(() -> new AssertionError(name + " has no entry " + entry)).fire();
            return null;
        });
        settle(view);
    }

    private static String selection(EventCalendarView view) throws Exception {
        return onFx(() -> ((ChoiceMenu<?>) view.lookup("#events-selection")).getText());
    }

    @Test void aCountryWithoutOwnValuesShowsWhatMattersThereAndTheOwnValuesComeBackByThemselves() throws Exception {
        try (CalendarBench bench = bench()) {
            EventCalendarView view = bench.open(1180, 640);
            assertEquals(List.of("Nordlicht Energy"), tiles(view));
            assertEquals(List.of("Alle Länder", "USA  ·  1", "Deutschland", "Europa", "Japan"), entries(view, "Land"));
            assertEquals(List.of("Alle Länder"), marked(view, "Land"));

            choose(view, "Land", "Japan");
            assertEquals("Wichtiges", selection(view));
            assertEquals("Keiner deiner Werte kommt aus Japan, deshalb steht hier „Wichtiges“.\n", text(view, "#events-note"));
            assertEquals(List.of("Kirsche Chips"), tiles(view));
            assertEquals("Land  ·  Japan", onFx(list(view, "Land")::getText));
            assertEquals(List.of("Alle Länder", "USA  ·  2", "Deutschland", "Europa", "Japan  ·  1"), entries(view, "Land"), "own dates count as important ones");
            assertEquals(List.of("Japan  ·  1"), marked(view, "Land"));
            RadioMenuItem mine = onFx(() -> (RadioMenuItem) ((ChoiceMenu<?>) view.lookup("#events-selection")).getItems().get(0));
            assertTrue(onFx(mine::isDisable) && "Meine Werte (keiner aus Japan)".equals(onFx(mine::getText)), onFx(mine::getText));
            String digest = text(view, "#events-digest");
            assertTrue(digest.contains("Kirsche Chips") && !digest.contains("Nordlicht") && !digest.contains("Für alle"), digest);
            assertNull(bench.choices.selection(), "the user has chosen a country and no other dates");

            choose(view, "Land", "Alle Länder");
            assertEquals("", text(view, "#events-note"), "what was said about Japan is gone");
            assertEquals("Meine Werte", selection(view));
            assertEquals(List.of("Nordlicht Energy"), tiles(view));
            assertEquals("Land", onFx(list(view, "Land")::getText));
        }
    }

    @Test void aLineOfBusinessCountsWithinTheCountryAndAnEmptyWeekLeadsToTheNextDate() throws Exception {
        try (CalendarBench bench = bench()) {
            EventCalendarView view = bench.open(1180, 640);
            pick(view, "#events-selection", "Alles");
            List<String> groups = entries(view, "Branche");
            assertEquals("Alle Branchen", groups.getFirst());
            assertTrue(groups.contains("Halbleiter  ·  2") && groups.contains("Maschinenbau  ·  1") && groups.contains("Autos"), groups.toString());
            assertTrue(onFx(() -> list(view, "Branche").getItems().stream().filter(item -> "Autos".equals(item.getText())).findFirst().orElseThrow().getGraphic() != null),
                    "the sign it has on the globe");

            choose(view, "Branche", "Halbleiter");
            assertEquals(List.of("Kirsche Chips", "Rhein Chips"), tiles(view).stream().sorted().toList());
            assertEquals(List.of("Alle Länder", "USA", "Deutschland  ·  1", "Europa  ·  1", "Japan  ·  1"), entries(view, "Land"), "counted within the line of business");
            choose(view, "Land", "Deutschland");
            assertEquals(List.of("Rhein Chips"), tiles(view));

            // Nothing until April, and that is said together with what was looked for.
            choose(view, "Land", "Japan");
            press(view, "#events-forward");
            assertTrue(text(view, ".empty-state").contains("In dieser Woche ist aus Japan und der Branche Halbleiter kein Termin bekannt. "
                    + "Als Nächstes: Kirsche Chips, Quartalszahlen am Mittwoch, 21. April."), text(view, ".empty-state"));
            assertEquals(List.of("Japan"), marked(view, "Land"), "what holds stands in the list although nothing happens there");
            button(view, "Dorthin");
            assertEquals("19. – 23. April", onFx(view::periodText));
            assertTrue(text(view, "#events-detail").startsWith("Kirsche Chips"));

            press(view, "#events-forward");
            button(view, "Filter entfernen");
            assertEquals(List.of("Alle Länder"), marked(view, "Land"));
            assertEquals(List.of("Alle Branchen"), marked(view, "Branche"));
        }
    }

    private static void button(EventCalendarView view, String label) throws Exception {
        onFx(() -> {
            Button button = (Button) view.lookup(".empty-state .button");
            assertEquals(label, button.getText());
            button.fire();
            return null;
        });
        settle(view);
    }

    @Test void figuresBelongToNoLineOfBusinessAndTheTitleSaysSo() throws Exception {
        try (CalendarBench bench = bench()) {
            EventCalendarView view = bench.open(1180, 640);
            pick(view, "#events-selection", "Alles");
            choose(view, "Branche", "Halbleiter");
            assertEquals(Map.of(), onFx(() -> Map.copyOf(view.gaps())));

            pick(view, "#events-selection", "Notenbanken und Konjunktur");
            String reason = "Notenbanken und Konjunktur gelten für alle Branchen.";
            assertEquals(Map.of(Part.BRANCH, reason), onFx(() -> Map.copyOf(view.gaps())));
            assertEquals(List.of("Inflation Japan", "US-Inflation"), tiles(view).stream().sorted().toList());
            Menu branches = list(view, "Branche");
            assertTrue(onFx(branches::isDisable) && reason.equals(MenuTips.of(branches)));
            Presentable.Choice told = onFx(() -> view.presentable().choices().getLast());
            assertEquals("Halbleiter", told.value());
            assertTrue(onFx(() -> assertThrows(IllegalArgumentException.class, () -> told.choose().accept("Autos"))).getMessage().startsWith(reason),
                    "an advisor hears why nothing would change");
            choose(view, "Land", "Japan");
            assertEquals(List.of("Inflation Japan"), tiles(view), "the country holds all the same");

            pick(view, "#events-selection", "Quartalszahlen");
            assertEquals(List.of("Kirsche Chips"), tiles(view));
            assertEquals(Map.of(), onFx(() -> Map.copyOf(view.gaps())));
            assertFalse(onFx(list(view, "Branche")::isDisable));
        }
    }

    @Test void whatAnotherWindowIsNarrowedToHoldsHereAndAnAdvisorChoosesByName() throws Exception {
        try (CalendarBench bench = bench()) {
            bench.watchWarrant("Call auf Nordlicht", THURSDAY);
            EventCalendarView view = bench.open(1180, 640);
            onFx(() -> {
                view.narrow(MarketScope.ALL.withPlace(Place.country("US", "USA")));
                return null;
            });
            settle(view);
            assertEquals(List.of("Call auf Nordlicht", "Nordlicht Energy"), tiles(view).stream().sorted().toList(), "a warrant belongs where its share does");
            assertEquals("", text(view, "#events-note"), "nobody asks here why something else is shown");
            // A part of the world the list does not have stands there while it holds.
            onFx(() -> {
                view.narrow(MarketScope.ALL.withPlace(Place.region("Asien-Pazifik", List.of("JP", "KR", "AU"))));
                return null;
            });
            settle(view);
            assertEquals(List.of("Asien-Pazifik"), marked(view, "Land"));
            assertEquals("Wichtiges", selection(view));
            assertEquals("", text(view, "#events-note"));

            Presentable told = view.presentable();
            List<Presentable.Choice> choices = onFx(told::choices);
            assertEquals(List.of("Zeitraum", "Land", "Branche"), choices.stream().map(Presentable.Choice::name).toList());
            assertEquals("Asien-Pazifik", choices.get(1).value());
            assertEquals("Welche Termine > Land", choices.get(1).where());
            onFx(() -> {
                choices.get(1).choose().accept("Deutschland");
                choices.get(2).choose().accept("Halbleiter");
                return null;
            });
            settle(view);
            pick(view, "#events-selection", CalendarSelection.REPORTS.label());
            assertFalse(onFx(told::loading));
            assertEquals(List.of("Rhein Chips"), tiles(view));
        }
    }
}
