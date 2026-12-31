package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.EventTableImport;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import demo.ui.fx.UiPreview;
import demo.ui.fx.present.Presentable;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static demo.ui.fx.research.events.CalendarBench.await;
import static demo.ui.fx.research.events.CalendarBench.click;
import static demo.ui.fx.research.events.CalendarBench.closed;
import static demo.ui.fx.research.events.CalendarBench.dated;
import static demo.ui.fx.research.events.CalendarBench.economic;
import static demo.ui.fx.research.events.CalendarBench.onFx;
import static demo.ui.fx.research.events.CalendarBench.pick;
import static demo.ui.fx.research.events.CalendarBench.press;
import static demo.ui.fx.research.events.CalendarBench.report;
import static demo.ui.fx.research.events.CalendarBench.settle;
import static demo.ui.fx.research.events.CalendarBench.text;
import static demo.ui.fx.research.events.CalendarBench.tile;
import static demo.ui.fx.research.events.CalendarBench.tiles;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The calendar window as a user operates it, in a week of January 2027 with invented companies. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EventCalendarViewTest {
    /** A Tuesday evening, New York trades; the Monday before was a holiday there. */
    private static final LocalDateTime EVENING = LocalDateTime.of(2027, 1, 19, 17, 45);
    private static final LocalDate TUESDAY = LocalDate.of(2027, 1, 19), WEDNESDAY = TUESDAY.plusDays(1), THURSDAY = TUESDAY.plusDays(2);

    @TempDir Path home;

    /** One own report on Wednesday evening, one that is out, a giant, twenty small ones and the inflation of today and of last time. */
    private static CalendarBench bench(Path home) throws Exception {
        CalendarBench bench = new CalendarBench(home, EVENING);
        List<MarketEvent> events = new ArrayList<>(List.of(
                report("NORD", "Nordlicht Energy", 12, WEDNESDAY, MarketPhase.AFTER_CLOSE, "1.20", null),
                report("MITT", "Mittelwerk Maschinen", 40, TUESDAY, MarketPhase.BEFORE_OPEN, "0.50", "0.45"),
                report("GROS", "Grossmann Optik", 900, THURSDAY, MarketPhase.BEFORE_OPEN, "4.10", null),
                economic("Inflation Rate YoY", "USA", WEDNESDAY, LocalTime.of(8, 30), "2.7", "2.6", null),
                economic("Inflation Rate YoY", "USA", LocalDate.of(2026, 12, 15), LocalTime.of(8, 30), "2.6", "2.8", "2.7")));
        IntStream.range(0, 20).forEach(index -> events.add(report("S" + index, "Betrieb " + (index + 1), 1, THURSDAY, MarketPhase.AFTER_CLOSE, "0.10", null)));
        bench.calendar.record(events);
        return bench;
    }

    @Test void aWeekStandsSideBySideWithTheOwnValuesFirst() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.watch();
            EventCalendarView view = bench.open(1180, 640);

            assertEquals(List.of("Nordlicht Energy"), tiles(view), "own values are the preset as soon as there are some");
            assertEquals("18. – 22. Januar", onFx(view::periodText));
            String week = text(view, ".week-board");
            assertTrue(week.contains("Nach Schluss (ab 22:00 Uhr)"), week);
            assertFalse(week.contains("Vor der Eröffnung"), "a part of the day nothing happens in takes no room: " + week);
            assertTrue(week.contains("heute, 19.01.27"), week);
            assertTrue(week.contains("New York geschlossen"), "the holiday of Monday: " + week);
            await("the usual move", () -> text(view, ".week-board").contains("üblich ±5,5 %"));

            pick(view, "#events-selection", "Alles");
            assertTrue(tiles(view).containsAll(List.of("Nordlicht Energy", "Mittelwerk Maschinen", "Grossmann Optik", "US-Inflation")), tiles(view).toString());
            week = text(view, ".week-board");
            assertTrue(week.contains("Vor der Eröffnung (bis 15:30 Uhr)") && week.contains("schlechter als erwartet") && week.contains("14:30 · erwartet 2,6 %"), week);
            double small = onFx(() -> tile(view, "Betrieb 1").getHeight()), large = onFx(() -> tile(view, "Grossmann Optik").getHeight());
            assertTrue(large > small, "a big name is bigger: " + large + " and " + small);

            // Twenty small companies on one evening: a few are shown, the rest opens in place.
            Hyperlink more = onFx(() -> view.lookupAll(".event-more").stream().filter(CalendarBench::seen).map(Hyperlink.class::cast)
                    .filter(link -> link.getText().contains("weitere")).findFirst().orElseThrow());
            long before = tiles(view).stream().filter(title -> title.startsWith("Betrieb")).count();
            assertEquals("+ " + (20 - before) + " weitere", onFx(more::getText));
            onFx(() -> {
                more.fire();
                return null;
            });
            settle(view);
            assertEquals(20, tiles(view).stream().filter(title -> title.startsWith("Betrieb")).count());

            String digest = text(view, "#events-digest");
            assertTrue(digest.startsWith("Diese Woche zählt\nDeine Werte\n") && digest.contains("Mi, ab 22:00") && digest.contains("Für alle")
                    && digest.contains("Mi, 14:30\nUS-Inflation\nerwartet 2,6 %") && digest.contains("Grossmann Optik"), digest);
            onFx(() -> {
                UiPreview.write(view, "events-week-dark.png");
                return null;
            });
        }
    }

    @Test void aClickExplainsAReportAndItsHistory() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.watch();
            EventCalendarView view = bench.open(1180, 640);
            click(view, tile(view, "Nordlicht Energy"));
            await("the former reports", () -> text(view, "#events-detail").contains("Kurs nach den letzten Berichten"));

            String detail = text(view, "#events-detail");
            assertTrue(detail.startsWith("Nordlicht Energy\nAuf der Watchlist „Beobachtet“\n"), detail);
            assertTrue(detail.contains("Quartalszahlen morgen, 20. Januar\nNach Börsenschluss (ab 22:00 Uhr)"), detail);
            assertTrue(detail.contains("Der Kurs bewegt sich nach Zahlen meist um 5,5 %, zuletzt um −9 %. Nach 5 der letzten 8 Berichte ging es aufwärts."), detail);
            assertTrue(detail.contains("Gewinn je Aktie\n1,20 $"), detail);
            assertTrue(onFx(() -> CalendarBench.seen(view.lookup(".week-board"))), "the week stays beside it");
            assertFalse(onFx(() -> view.lookup("#events-digest") != null), "the details take the place of the digest");
            assertTrue(onFx(() -> view.lookup("#events-chart").isDisabled()), "without a login there is no chart, and the button says so");

            onFx(() -> {
                view.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
                return null;
            });
            settle(view);
            assertTrue(text(view, "#events-digest").startsWith("Diese Woche zählt"));

            pick(view, "#events-selection", "Quartalszahlen");
            click(view, tile(view, "Mittelwerk Maschinen"));
            detail = text(view, "#events-detail");
            assertTrue(detail.contains("Quartalszahlen heute, 19. Januar") && detail.contains("0,50 $\n0,45 $\n−10 %"), detail);
            assertTrue(detail.contains("Bald berichten aus derselben Branche\nMi, 20.01.27\nNordlicht Energy"), detail);
        }
    }

    @Test void anEconomicFigureSaysWhatItIsAndWhatTheMarketsDidLastTime() throws Exception {
        try (CalendarBench bench = bench(home)) {
            EventCalendarView view = bench.open(1180, 640);
            assertTrue(tiles(view).contains("US-Inflation"), "without own values the important dates are the preset");
            click(view, tile(view, "US-Inflation"));
            await("the last time", () -> text(view, "#events-detail").contains("Beim letzten Mal"));

            String detail = text(view, "#events-detail");
            assertTrue(detail.contains("Morgen, 20. Januar\nUm 14:30 Uhr"), detail);
            assertTrue(detail.contains("Was das ist") && detail.contains("Warum es zählt") && detail.contains("Mehr als erwartet: "), detail);
            assertTrue(detail.contains("Beim letzten Mal, am 15. Dezember\n2,7 %, erwartet 2,8 %") || detail.contains("15. Dezember\n2,7 %, erwartet 2,8 %"), detail);
            assertTrue(detail.contains("Dow Jones\n−1 %") && detail.contains("DAX\n−1 %") && detail.contains("US-Dollar\n+1 %"), detail);
        }
    }

    @Test void inASmallWindowTheDaysStandBelowEachOtherAndADateTakesTheWindow() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.watch();
            EventCalendarView view = bench.open(480, 230);
            settle(view);
            String week = text(view, ".week-board");
            assertTrue(week.contains("ab 22:00 · üblich ±5,5 %") || week.contains("ab 22:00 · erwartet 1,20 $ je Aktie"), "every tile says itself when it is: " + week);
            assertFalse(week.contains("Nach Schluss (ab"), "no bands: " + week);
            EventTile tile = tile(view, "Nordlicht Energy");
            assertTrue(onFx(() -> inside(view, tile)), "the coming date can be seen without scrolling, the days before today are above it");

            click(view, tile);
            assertTrue(text(view, "#events-detail").startsWith("Nordlicht Energy"));
            assertFalse(onFx(() -> view.lookup(".week-board") != null && CalendarBench.seen(view.lookup(".week-board"))), "the details have the whole window");
            press(view, "#events-close");
            assertEquals(List.of("Nordlicht Energy"), tiles(view));

            bench.size(1180, 640);
            settle(view);
            assertTrue(text(view, ".week-board").contains("Nach Schluss (ab 22:00 Uhr)"));
        }
    }

    @Test void aDateAnotherWindowAsksForIsOpenAtOnceAndTheDaysComeBackWhereItStands() throws Exception {
        try (CalendarBench bench = bench(home)) {
            LocalDate friday = THURSDAY.plusDays(1);
            bench.calendar.record(List.of(CalendarBench.report("LAST", "Letzte Werke", 3, friday, MarketPhase.AFTER_CLOSE, "0.40", null)));
            EventCalendarView view = bench.open(480, 230);
            pick(view, "#events-selection", "Alles");
            assertFalse(onFx(() -> inside(view, tile(view, "Letzte Werke"))), "Friday is far below in a small window");

            CalendarItem item = bench.desk.between(friday, friday).stream().filter(found -> found.title().equals("Letzte Werke")).findFirst().orElseThrow();
            new EventViews(bench.desk).open(null, item.key());
            CalendarBench.await("its details", () -> onFx(() -> view.chosen() != null && view.chosen().id().equals(item.id())));
            settle(view);
            assertTrue(text(view, "#events-detail").startsWith("Letzte Werke"), text(view, "#events-detail"));
            press(view, "#events-close");
            assertTrue(onFx(() -> inside(view, tile(view, "Letzte Werke"))), "the days are scrolled to it");
        }
    }

    private static boolean inside(Node window, Node node) {
        var shown = window.localToScene(window.getBoundsInLocal());
        var at = node.localToScene(node.getBoundsInLocal());
        return at.getMinY() >= shown.getMinY() && at.getMaxY() <= shown.getMaxY();
    }

    @Test void turningTheWeeksAndTheViewsKeepsTheChoice() throws Exception {
        try (CalendarBench bench = bench(home)) {
            EventCalendarView view = bench.open(1180, 640);
            assertTrue(onFx(() -> view.lookup("#events-today").isDisabled()), "this is the running week already");
            press(view, "#events-forward");
            assertEquals("25. – 29. Januar", onFx(view::periodText));
            assertTrue(text(view, ".empty-state").contains("In dieser Woche ist kein wichtiger Termin bekannt."), text(view, ".empty-state"));
            press(view, "#events-today");
            assertEquals("18. – 22. Januar", onFx(view::periodText));

            pick(view, "#events-layout", "Monat");
            assertEquals("Januar 2027", onFx(view::periodText));
            assertTrue(tiles(view).containsAll(List.of("Grossmann Optik", "US-Inflation")), tiles(view).toString());
            assertTrue(text(view, "#events-digest").startsWith("Im Januar zählt"));

            pick(view, "#events-selection", "Alles");
            pick(view, "#events-layout", "Liste");
            TableView<?> list = onFx(() -> (TableView<?>) view.lookup("#events-list"));
            assertEquals(24, onFx(() -> list.getItems().size()));
            assertEquals("Mittelwerk Maschinen", onFx(() -> ((com.aresstack.aitrader.application.events.CalendarItem) list.getItems().get(0)).title()));
            onFx(() -> {
                list.getSelectionModel().select(0);
                return null;
            });
            settle(view);
            assertTrue(text(view, "#events-detail").startsWith("Mittelwerk Maschinen"), "a row of the list opens its details like a tile");

            // Another start of the program: a new window, the same folder.
            EventChoices kept = new EventChoices(home.resolve("view.properties"));
            assertEquals(EventChoices.Layout.LIST, kept.layout());
            assertEquals(CalendarSelection.ALL, kept.selection());
        }
    }

    @Test void aWeekWithoutOwnDatesNamesTheNextOne() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.calendar.record(List.of(report("NORD", "Nordlicht Energy", 12, LocalDate.of(2027, 4, 21), MarketPhase.AFTER_CLOSE, "1.25", null)));
            bench.watch();
            EventCalendarView view = bench.open(1180, 640);
            press(view, "#events-forward");
            String empty = text(view, ".empty-state");
            assertTrue(empty.contains("In dieser Woche hat keiner deiner Werte einen Termin. Als Nächstes: Nordlicht Energy, Quartalszahlen am Mittwoch, 21. April."), empty);
            onFx(() -> {
                ((javafx.scene.control.Button) view.lookup(".empty-state .button")).fire();
                return null;
            });
            settle(view);
            assertEquals("19. – 23. April", onFx(view::periodText));
            assertTrue(text(view, "#events-detail").startsWith("Nordlicht Energy"));
        }
    }

    @Test void aReportNobodyHasAnnouncedStandsInTheWeekItIsDue() throws Exception {
        try (CalendarBench bench = new CalendarBench(home, LocalDateTime.of(2026, 12, 8, 17, 45))) {
            bench.calendar.addSource(new EventCalendarSource() {
                @Override public String name() { return "Testquelle"; }
                @Override public EventFeed load(EventQuery query) {
                    return EventFeed.of(List.of(report("GROS", "Grossmann Optik", 900, LocalDate.of(2026, 12, 9), MarketPhase.BEFORE_OPEN, "4.10", null)));
                }
            });
            bench.watch();
            EventCalendarView view = bench.open(1180, 640);
            await("the estimate", () -> text(view, ".empty-state").contains("Als Nächstes"));
            String empty = text(view, ".empty-state");
            assertTrue(empty.contains("Als Nächstes: Nordlicht Energy, Quartalszahlen um den 20. Januar."), empty);
            onFx(() -> {
                ((javafx.scene.control.Button) view.lookup(".empty-state .button")).fire();
                return null;
            });
            settle(view);
            assertEquals("18. – 22. Januar", onFx(view::periodText));
            await("the usual move", () -> text(view, ".week-board").contains("Tag geschätzt · üblich ±5,5 %"));
            assertTrue(onFx(() -> tile(view, "Nordlicht Energy").getStyleClass().contains("estimated")));
            String detail = text(view, "#events-detail");
            assertTrue(detail.startsWith("Nordlicht Energy\nAuf der Watchlist „Beobachtet“\nQuartalszahlen um den 20. Januar\n"), detail);
            assertTrue(detail.contains("Der Tag ist geschätzt, weil die Zahlen vor einem Jahr am 21. Januar kamen. Meist stimmt das auf eine Woche genau."), detail);
            assertTrue(detail.contains("Quelle: eigene Schätzung"), detail);

            // The company announces another day: the estimate is gone.
            bench.calendar.record(List.of(report("NORD", "Nordlicht Energy", 12, LocalDate.of(2027, 1, 27), MarketPhase.AFTER_CLOSE, "1.20", null)));
            await("the announced day", () -> tiles(view).isEmpty());
        }
    }

    /** The source guesses a quarter after the last report; the company has reported three weeks later every year. */
    @Test void aLargeCompanyStandsWhereItReportsEveryYearNotWhereASourceGuessesIt() throws Exception {
        try (CalendarBench bench = new CalendarBench(home, LocalDateTime.of(2026, 12, 29, 17, 45))) {
            MarketEvent guess = report("NORD", "Nordlicht Energy", 120, LocalDate.of(2026, 12, 30), MarketPhase.UNKNOWN, "1.20", null);
            bench.calendar.addSource(new EventCalendarSource() {
                @Override public String name() { return guess.source().name(); }
                @Override public EventFeed load(EventQuery query) {
                    return EventFeed.of(List.of(new MarketEvent(guess.kind(), guess.subject(), guess.timing(), EventStatus.ESTIMATED, guess.source(), "", guess.details())));
                }
            });
            EventCalendarView view = bench.open(1180, 640);
            await("the former reports", () -> !bench.desk.between(LocalDate.of(2027, 1, 20), LocalDate.of(2027, 1, 20)).isEmpty());
            assertTrue(bench.desk.between(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3)).stream().noneMatch(item -> item.title().equals("Nordlicht Energy")));
            await("the empty week", () -> !tiles(view).contains("Nordlicht Energy"));

            CalendarItem item = bench.desk.between(LocalDate.of(2027, 1, 20), LocalDate.of(2027, 1, 20)).getFirst();
            assertTrue(item.estimated());
            assertEquals("Der Tag ist geschätzt, weil die Zahlen vor einem Jahr am 21. Januar kamen. Meist stimmt das auf eine Woche genau.", CalendarText.certainty(item));
            assertEquals(new BigDecimal("1.20"), CalendarText.earnings(item).epsEstimate(), "what the source expects stays");
        }
    }

    @Test void pricesThatComeWithTheLoginCompleteWhatIsShown() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.prices = false;
            bench.watch();
            EventCalendarView view = bench.open(1180, 640);
            await("the answer without prices", () -> bench.desk.history().known(EventSubject.company("NORD", "", "Nordlicht Energy")).isPresent());
            settle(view);
            assertTrue(text(view, ".week-board").contains("erwartet 1,20 $ je Aktie"), text(view, ".week-board"));

            bench.prices = true;
            onFx(() -> {
                bench.connection.connect();
                return null;
            });
            await("the usual move", () -> text(view, ".week-board").contains("üblich ±5,5 %"));
        }
    }

    @Test void aMovedDateAndAFailingSourceAreSaid() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.watch();
            EventCalendarView view = bench.open(1180, 640);
            // The same source gives another day for the report.
            bench.at(EVENING.plusHours(1));
            bench.calendar.record(List.of(MarketEvent.earnings(EventSubject.company("NORD", "", "Nordlicht Energy"), EventTiming.us(THURSDAY, MarketPhase.AFTER_CLOSE),
                    EventStatus.CONFIRMED, EventSource.of("Testquelle", bench.clock.instant()))));
            await("the new day", () -> onFx(() -> view.page().chosen().stream().anyMatch(item -> item.day().equals(THURSDAY))));
            settle(view);
            click(view, tile(view, "Nordlicht Energy"));
            String detail = text(view, "#events-detail");
            assertTrue(detail.contains("Quartalszahlen am Donnerstag, 21. Januar") && detail.contains("20. Januar"), "the day it was meant for is told: " + detail);

            bench.calendar.addSource(new EventCalendarSource() {
                @Override public String name() {
                    return "Kaputte Quelle";
                }

                @Override public EventFeed load(EventQuery query) {
                    throw new IllegalStateException("nicht erreichbar");
                }
            });
            bench.desk.upkeep().read(EventQuery.between(TUESDAY, THURSDAY));
            await("the warning sign", () -> onFx(() -> view.lookup("#events-stand").getStyleClass().contains("warning")));
            assertTrue(tiles(view).contains("Nordlicht Energy"), "what is known stays");
        }
    }

    @Test void aCopiedTableIsTakenAndARefusedOneIsNamed() throws Exception {
        try (CalendarBench bench = bench(home)) {
            EventCalendarView view = bench.open(1180, 640);
            String table = """
                    Ticker\tCompany\tSector\tIndustry\tMarket Cap\tEarnings
                    TESTL\tTestlab Inc\tTechnologie\tTestbranche\t90B\tJan 21, 2027/b
                    """;
            var request = new EventTableImport.Request(EventTableImport.Table.EARNINGS, "Eingefügt", "", MarketSession.NEW_YORK, null, bench.clock.instant());
            assertTrue(onFx(() -> view.importTable(table, request).ok()));
            assertTrue(text(view, "#events-note").startsWith("Eingefügt: "), text(view, "#events-note"));
            pick(view, "#events-selection", "Quartalszahlen");
            await("the imported date", () -> tiles(view).contains("Testlab"));
            assertFalse(onFx(() -> view.importTable("nur eine Zeile", request).ok()));
        }
    }

    @Test void anAdvisorReadsTheDatesPointsAtOneAndTurnsTheWeek() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.watch();
            EventCalendarView view = bench.open(1180, 640);
            Presentable told = view.presentable();
            assertFalse(onFx(told::loading));
            List<Presentable.Item> items = onFx(told::all);
            assertEquals(1, items.size());
            assertTrue(items.get(0).text().contains("Nordlicht Energy"), items.get(0).text());

            Presentable.Spot spot = onFx(() -> told.show(items.get(0).id()).orElseThrow());
            settle(view);
            assertEquals(tile(view, "Nordlicht Energy"), spot.node());
            assertTrue(text(view, "#events-detail").startsWith("Nordlicht Energy"));
            onFx(() -> {
                told.release();
                return null;
            });
            settle(view);
            assertTrue(text(view, "#events-digest").startsWith("Diese Woche zählt"), "afterwards the window is as the user had it");

            Presentable.Choice period = onFx(() -> told.choices().get(0));
            assertEquals("18. – 22. Januar", period.value());
            onFx(() -> {
                period.choose().accept("Nächste Woche");
                return null;
            });
            settle(view);
            assertEquals("25. – 29. Januar", onFx(view::periodText));
        }
    }

    @Test void theOverviewOfAShareNamesItsNextDateAndWhatFormerOnesDid() throws Exception {
        try (CalendarBench bench = bench(home)) {
            EventSection section = onFx(() -> new EventSection(bench.desk));
            Instrument share = new Instrument("NORD", "Nordlicht Energy", "NYS", "USD", CalendarBench.OWN_ISIN, "", null, List.of());
            onFx(() -> {
                section.show(new Selection(share, null));
                return null;
            });
            await("the next date", () -> onFx(() -> section(section).contains("Quartalszahlen morgen nach Börsenschluss (ab 22:00 Uhr)")));
            await("the former reports", () -> onFx(() -> section(section).contains("Der Kurs bewegt sich nach Zahlen meist um 5,5 %")));
            onFx(() -> {
                section.close();
                return null;
            });
        }
    }

    private static String section(EventSection section) {
        return ((Pane) section.node()).getChildren().stream().filter(Label.class::isInstance).map(node -> ((Label) node).getText()).collect(Collectors.joining("\n"));
    }

    @Test void theLastDayOfAnOwnWarrantStandsAmongTheDates() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.watchWarrant("Call Nordlicht 100", THURSDAY);
            EventCalendarView view = bench.open(1180, 640);
            // Whoever has the warrant is concerned by the report of the company behind it as well.
            assertEquals(List.of("Nordlicht Energy", "Call Nordlicht 100"), tiles(view));
            assertTrue(text(view, ".week-board").contains("Call Nordlicht 100\nLetzter Tag"), text(view, ".week-board"));

            click(view, tile(view, "Call Nordlicht 100"));
            String detail = text(view, "#events-detail");
            assertTrue(detail.startsWith("Call Nordlicht 100\nAuf der Watchlist „Scheine“\n"), detail);
            assertTrue(detail.contains("Letzter Tag am Donnerstag, 21. Januar\n"), detail);
            assertTrue(detail.contains("Wer das nicht abwarten will, verkauft vorher.") && detail.contains("Quelle: Bedingungen des Scheins"), detail);

            pick(view, "#events-selection", "Verfallstage");
            assertTrue(tiles(view).contains("Call Nordlicht 100"), tiles(view).toString());
            pick(view, "#events-selection", "Quartalszahlen");
            assertFalse(tiles(view).contains("Call Nordlicht 100"));
        }
    }

    @Test void splitsListingsAndClosedExchangesAreExplainedAndNameTheirSource() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.calendar.record(List.of(
                    dated(EventKind.STOCK_SPLIT, EventSubject.company("NORD", CalendarBench.OWN_ISIN, "Nordlicht Energy"), THURSDAY, "Aktiensplit 5:1"),
                    dated(EventKind.LISTING, EventSubject.company("", "", "Neuland Robotik AG"), WEDNESDAY, ""),
                    closed("Großbritannien", THURSDAY, "Testfeiertag"), closed("Japan", THURSDAY, "")));
            EventCalendarView view = bench.open(1180, 640);
            pick(view, "#events-selection", "Weitere Firmentermine");
            assertEquals(List.of("Neuland Robotik", "Nordlicht Energy"), tiles(view).stream().sorted().toList());
            assertTrue(text(view, ".week-board").contains("Neuland Robotik\nBörsengang"), "a small name says what happens: " + text(view, ".week-board"));
            pick(view, "#events-layout", "Liste");
            assertEquals(List.of("Tag", "Name", "Termin", "Erwartet oder Ergebnis", "Quelle"), columns(view), "none of them has a time");
            pick(view, "#events-selection", "Alles");
            assertTrue(columns(view).containsAll(List.of("Zeit", "Üblich", "Kurs danach")), columns(view).toString());
            pick(view, "#events-selection", "Weitere Firmentermine");
            pick(view, "#events-layout", "Woche");
            click(view, tile(view, "Nordlicht Energy"));
            String detail = text(view, "#events-detail");
            assertTrue(detail.contains("Aktiensplit am Donnerstag, 21. Januar") && detail.contains("Aktiensplit 5:1\nAus einer Aktie werden mehrere"), detail);
            assertTrue(detail.strip().endsWith("Quelle: comdirect"), detail);
            String tip = onFx(() -> ((Tooltip) tile(view, "Nordlicht Energy").getProperties().get("tip")).getText());
            assertTrue(tip.contains("Aktiensplit 5:1") && tip.endsWith("Quelle: comdirect"), tip);

            onFx(() -> {
                bench.connection.connect();
                return null;
            });
            click(view, tile(view, "Neuland Robotik"));
            assertTrue(text(view, "#events-detail").contains("Die Aktie wird zum ersten Mal an einer Börse gehandelt."), text(view, "#events-detail"));
            assertTrue(onFx(() -> view.lookup("#events-chart").isDisabled()), "nobody has traded the share yet");

            pick(view, "#events-selection", "Notenbanken und Konjunktur");
            click(view, tile(view, "London und Tokio geschlossen"));
            detail = text(view, "#events-detail");
            assertTrue(detail.contains("London: Testfeiertag\nTokio\n") && detail.contains("keinen neuen Kurs"), detail);
        }
    }

    private static List<String> columns(EventCalendarView view) throws Exception {
        return onFx(() -> ((TableView<?>) view.lookup("#events-list")).getVisibleLeafColumns().stream().map(TableColumnBase::getText).toList());
    }

    @Test void aDividendSaysUntilWhenOneHasToBuy() throws Exception {
        try (CalendarBench bench = bench(home)) {
            bench.calendar.record(List.of(MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.company("NORD", "", "Nordlicht Energy"),
                    EventTiming.us(THURSDAY, MarketPhase.UNKNOWN), EventStatus.CONFIRMED, EventSource.of("Testquelle", Instant.EPOCH))
                    .withDetails(new EventDetails.Dividend(new BigDecimal("0.50"), "USD"))));
            EventCalendarView view = bench.open(1180, 640);
            pick(view, "#events-selection", "Dividenden");
            click(view, tile(view, "Nordlicht Energy"));
            String detail = text(view, "#events-detail");
            assertTrue(detail.contains("0,50 $ je Aktie") && detail.contains("Wer die Aktie spätestens am Handelstag davor kauft"), detail);
        }
    }
}
