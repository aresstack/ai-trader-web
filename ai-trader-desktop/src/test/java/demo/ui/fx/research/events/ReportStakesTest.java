package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Figures of a company, and what they mean for what the user has of it. Invented companies and positions only. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ReportStakesTest {
    private static final String COMPANY = "Lumoptic Devices";

    @TempDir Path home;

    // ── In the whole program ────────────────────────────────────

    /** The demo depot holds a call on a company that reports the next evening. */
    @Test void beforeTheFiguresTheUserReadsWhatTheyDoToTheWarrant() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home, "2026-12-29T17:30:00Z")) {
            desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.EVENT_CALENDAR));
            await("the report of the company", () -> onFx(() -> tile(desk) != null));
            onFx(() -> {
                desk.stage().setWidth(1600);
                desk.stage().setHeight(1000);
                calendar(desk).point(tile(desk).item());
                return null;
            });
            await("the prices of the warrant", () -> detail(desk).contains("Verkauf bringt etwa"));
            String detail = detail(desk);
            assertTrue(detail.contains("\nWas das für dich heißt\nCall "), detail);
            assertTrue(detail.matches("(?s).*\\n600 Stück, jetzt [\\d.]+ €\\nErst wenn die Aktie danach um etwa [\\d,]+ % steigt, ist der Schein mehr wert als jetzt\\.\\n.*"), detail);
            assertTrue(detail.matches("(?s).*\\nAktie danach\\nVerkauf bringt etwa\\ngegen jetzt\\n\\+[\\d,]+ %\\n[\\d.]+ €\\n\\+\\d+ €\\nohne Bewegung\\n[\\d.]+ €\\n−\\d+ €\\n−[\\d,]+ %\\n[\\d.]+ €\\n−\\d+ €\\n.*"), detail);
            desk.shot("report-stakes.png");

            // Nothing happened and still it lost: that has a lesson of its own.
            Hyperlink why = onFx(() -> (Hyperlink) calendar(desk).lookup(".event-why"));
            assertEquals("Warum verliert er ohne Bewegung?", why.getText());
            assertTrue(onFx(() -> why.getTooltip().getText()).startsWith("Vor den Zahlen rechnen alle mit einem Sprung, und das macht den Schein teurer."));
            onFx(() -> {
                why.fire();
                return null;
            });
            await("the lesson", () -> onFx(() -> desk.stage().getScene().getRoot().lookup("#step-card") instanceof Node card && card.isVisible()));
            desk.call("school_control", Map.of("action", "beenden"));

            // Whoever is about to buy the warrant reads it in the order window.
            AccountPosition held = desk.context().trading().data().account().positions().stream()
                    .filter(position -> position.quantity().compareTo(new BigDecimal("600")) == 0).findFirst().orElseThrow();
            Instrument warrant = desk.instrument(held.instrumentId());
            desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
            desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, warrant));
            await("the warning in the order window", () -> !ahead(desk).isEmpty());
            String line = ahead(desk);
            assertTrue(line.matches("Quartalszahlen von " + COMPANY + " morgen nach Börsenschluss \\(ab 22:00 Uhr\\)\\. Üblich sind danach ±[\\d,]+ % bei der Aktie\\. "
                    + "Kaufst du vorher, muss die Aktie danach um etwa [\\d,]+ % steigen, damit du im Plus bist\\."), line);
            assertTrue(onFx(() -> line(desk).getTooltip().getText()).contains("Ein Stopp hält den Sprung dann nicht auf"));
        }
    }

    private static EventCalendarView calendar(DemoDesk desk) {
        return (EventCalendarView) desk.stage().getScene().getRoot().lookup(".event-calendar");
    }

    private static EventTile tile(DemoDesk desk) {
        return calendar(desk) == null ? null : calendar(desk).lookupAll(".event-tile").stream().map(EventTile.class::cast)
                .filter(tile -> tile.item() != null && tile.item().title().equals(COMPANY)).findFirst().orElse(null);
    }

    private static String detail(DemoDesk desk) throws Exception {
        return CalendarBench.text(onFx(() -> calendar(desk)), ".event-detail");
    }

    private static Button line(DemoDesk desk) {
        return (Button) desk.stage().getScene().getRoot().lookup(".dates-ahead-line");
    }

    private static String ahead(DemoDesk desk) throws Exception {
        return onFx(() -> line(desk) == null ? "" : line(desk).getText().replace('\u00A0', ' '));
    }

    // ── By itself ───────────────────────────────────────────────

    @Test void sharesAreToldInMoneyAndNothingIsSaidWithoutFormerReports() throws Exception {
        try (CalendarBench bench = new CalendarBench(home, LocalDateTime.of(2027, 1, 19, 17, 45))) {
            EarningsRecord record = record(bench);
            GermanMoment moment = GermanMoment.of(CalendarBench.report("NORD", "Nordlicht Energy", 12, LocalDate.of(2027, 1, 20), MarketPhase.AFTER_CLOSE, null, null).timing()).orElseThrow();
            Instrument share = new Instrument("NORD.NYS", "Nordlicht Energy", "NYS", "USD", CalendarBench.OWN_ISIN, "", null, List.of(), "NORD", "Aktie");
            OwnValues.Stake held = new OwnValues.Stake(share, ProductLink.itself(share), new Holding(new BigDecimal("25"), Optional.empty()), Money.eur("4000"));
            OwnValues.Stake unvalued = new OwnValues.Stake(share, ProductLink.itself(share), new Holding(BigDecimal.TEN, Optional.empty()), null);
            ReportStakes stakes = onFx(() -> {
                ReportStakes created = new ReportStakes(bench.desk);
                Scene scene = new Scene(created, 360, 200);
                Theme.DARK.apply(scene);
                return created;
            });
            assertTrue(onFx(() -> stakes.show(List.of(held), moment, record)));
            Label line = onFx(() -> (Label) stakes.getChildren().getFirst());
            assertEquals("Deine 25 Aktien: üblich sind danach etwa ±220 €.", line.getText().replace('\u00A0', ' '));
            assertEquals("""
                    Jetzt sind sie 4.000 € wert.
                    Beim größten Sprung der letzten Berichte, −9 %, wären es −360 €.
                    Die Zahlen kommen, während hier niemand handelt. Ein Stopp hält den Sprung dann nicht auf: Verkauft wird erst am Morgen danach, zum neuen Kurs.""",
                    line.getTooltip().getText());
            assertTrue(onFx(() -> stakes.show(List.of(unvalued), moment, record)));
            assertEquals("Deine Aktien: üblich sind danach ±5,5 %.", onFx(() -> ((Labeled) stakes.getChildren().getFirst()).getText()).replace('\u00A0', ' '));

            // The value of the shares changes with every price; the warrant below them must not be built again for that.
            Instrument warrant = new Instrument("DEMO-CALL", "Call Nordlicht 100", "STU", "EUR", "", "DEMO9", null, List.of(), "", "Optionsschein");
            OwnValues.Stake call = new OwnValues.Stake(warrant, ProductLink.searching(warrant).to(share, Optional.empty()), new Holding(new BigDecimal("600"), Optional.empty()), null);
            Node before = onFx(() -> {
                stakes.show(List.of(held, call), moment, record);
                return stakes.getChildren().get(1);
            });
            Node after = onFx(() -> {
                stakes.show(List.of(new OwnValues.Stake(share, held.link(), held.holding(), Money.eur("4100")), call), moment, record);
                return stakes.getChildren().get(1);
            });
            assertSame(before, after);
            assertEquals(2, onFx(() -> stakes.getChildren().size()));

            assertFalse(onFx(() -> stakes.show(List.of(held), moment, null)), "nobody knows how far the price usually jumps");
            assertFalse(onFx(() -> stakes.show(List.of(), moment, record)), "the user has nothing of the company");
            assertTrue(onFx(() -> stakes.getChildren().isEmpty()));
            onFx(() -> {
                stakes.close();
                return null;
            });
        }
    }

    /** The former reports of the own company of the bench. */
    private static EarningsRecord record(CalendarBench bench) throws Exception {
        EventSubject company = EventSubject.company("NORD", CalendarBench.OWN_ISIN, "Nordlicht Energy");
        bench.desk.history().request(company);
        await("the former reports", () -> bench.desk.history().known(company).filter(known -> known.usual().isPresent()).isPresent());
        return bench.desk.history().known(company).orElseThrow();
    }
}
