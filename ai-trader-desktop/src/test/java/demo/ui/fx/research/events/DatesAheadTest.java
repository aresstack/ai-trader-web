package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.events.MarketPhase;
import demo.ui.fx.OrderPreparationView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static demo.ui.fx.research.events.CalendarBench.await;
import static demo.ui.fx.research.events.CalendarBench.onFx;
import static demo.ui.fx.research.events.CalendarBench.report;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Nobody buys in the evening before the figures without having read it in the order ticket. Invented companies only. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DatesAheadTest {
    private static final LocalDateTime EVENING = LocalDateTime.of(2027, 1, 19, 17, 45);
    private static final LocalDate WEDNESDAY = LocalDate.of(2027, 1, 20);
    private static final Listing LISTING = new Listing(new ListingId("NORD.NYS"), "NORD", "NYS", "New York", "USD", BigDecimal.ONE);
    private static final Instrument OWN = share("NORD.NYS", "Nordlicht Energy", CalendarBench.OWN_ISIN);
    private static final Instrument QUIET = share("STIL.ETR", "Stille Werke AG", "DE000DEMO117");

    @TempDir Path home;

    private static Instrument share(String id, String name, String isin) {
        return new Instrument(id, name, "", "USD", isin, "", BigDecimal.ONE, List.of("NYS"), "", "Aktie");
    }

    @Test void theOrderTicketWarnsOfFiguresInTheHoldingTimeAndLeadsToThem() throws Exception {
        try (CalendarBench bench = new CalendarBench(home, EVENING)) {
            bench.calendar.record(List.of(report("NORD", "Nordlicht Energy", 12, WEDNESDAY, MarketPhase.AFTER_CLOSE, "1.20", null)));
            OrderPreparationView ticket = onFx(() -> {
                OrderPreparationView created = new OrderPreparationView(new MarketOverview(query -> List.of(), i -> List.of(LISTING), null, null, List::of),
                        bench.connection, FXCollections.observableArrayList());
                created.attachDates(new EventViews(bench.desk).ahead(null));
                Scene scene = new Scene(created, 360, 620);
                Theme.DARK.apply(scene);
                bench.stage = new Stage();
                bench.stage.setScene(scene);
                bench.stage.show();
                created.showSelection(OWN, LISTING);
                return created;
            });
            await("the warning with the usual move", () -> onFx(() -> says(ticket).contains("Üblich")));
            assertEquals("Quartalszahlen morgen nach Börsenschluss (ab 22:00 Uhr). Üblich sind danach ±5,5 %.", onFx(() -> says(ticket)));
            onFx(() -> {
                UiPreview.write(ticket, "order-warning.png");
                return null;
            });

            onFx(() -> {
                ((ToggleButton) ticket.lookup("#order-sell")).fire();
                return null;
            });
            assertFalse(onFx(() -> ticket.lookup("#dates-ahead").isVisible()), "whoever sells holds nothing through the report");
            onFx(() -> {
                ((ToggleButton) ticket.lookup("#order-buy")).fire();
                return null;
            });
            await("the warning again", () -> onFx(() -> says(ticket).startsWith("Quartalszahlen morgen")));

            // The calendar stands somewhere else and shows something else; the click brings the report on screen.
            onFx(() -> {
                bench.choices.selection(CalendarSelection.DIVIDENDS);
                ((Button) ticket.lookup(".dates-ahead-line")).fire();
                return null;
            });
            EventCalendarView calendar = bench.open(1180, 640);
            assertEquals("Nordlicht Energy", onFx(() -> calendar.chosen().title()));
            assertTrue(CalendarBench.text(calendar, ".event-detail").contains("Nordlicht Energy"));
            onFx(() -> {
                ticket.close();
                return null;
            });
        }
    }

    @Test void aReportNobodyHasAnnouncedIsWarnedOfAsAGuess() throws Exception {
        try (CalendarBench bench = new CalendarBench(home, EVENING)) {
            DatesAhead strip = onFx(() -> new EventViews(bench.desk).ahead(null));
            onFx(() -> {
                Scene scene = new Scene(strip, 360, 200);
                Theme.DARK.apply(scene);
                strip.show(OWN);
                return null;
            });
            // The former reports are read while the strip is shown, and they tell when the next one is due.
            await("the warning with the usual move", () -> onFx(() -> says(strip).contains("Üblich")));
            assertEquals("Quartalszahlen voraussichtlich in diesen Tagen, vor einem Jahr kamen sie am 21. Januar. Üblich sind danach ±5,5 %.", onFx(() -> says(strip)));
            assertTrue(onFx(() -> ((Button) strip.lookup(".dates-ahead-line")).getTooltip().getText()).startsWith("Angekündigt ist der Tag noch nicht. Die Schätzung stimmt meist auf eine Woche genau.\nKlick"));

            // The company is none of the user's, so no board shows it; the click opens the details all the same.
            onFx(() -> {
                ((Button) strip.lookup(".dates-ahead-line")).fire();
                return null;
            });
            EventCalendarView calendar = bench.open(1180, 640);
            await("the details", () -> onFx(() -> calendar.chosen() != null));
            String detail = CalendarBench.text(calendar, ".event-detail");
            assertTrue(detail.startsWith("Nordlicht Energy\nQuartalszahlen in diesen Tagen\n"), detail);
            onFx(() -> {
                strip.close();
                return null;
            });
        }
    }

    @Test void anUnknownDateIsNoAllClear() throws Exception {
        try (CalendarBench bench = new CalendarBench(home, EVENING)) {
            DatesAhead strip = onFx(() -> new EventViews(bench.desk).ahead(null));
            onFx(() -> {
                strip.show(QUIET);
                return null;
            });
            await("the hint", () -> onFx(strip::isVisible));
            assertEquals("Wann die nächsten Quartalszahlen kommen, ist nicht bekannt.", onFx(() -> says(strip)));
            onFx(() -> {
                strip.show(null);
                return null;
            });
            assertFalse(onFx(strip::isVisible));
            onFx(() -> {
                strip.close();
                return null;
            });
        }
    }

    private static String says(Node window) {
        Node strip = window instanceof DatesAhead ? window : window.lookup("#dates-ahead");
        if (strip == null || !strip.isVisible()) return "";
        if (strip.lookup(".dates-ahead-line") instanceof Button line) return line.getText().replace('\u00A0', ' ');
        return strip.lookup(".caption") instanceof Label label ? label.getText() : "";
    }
}
