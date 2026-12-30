package demo.ui.fx.trading;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.trading.position.PositionNotices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.DemoDesk;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** With the window closed the user hears that a plan wants to be out, and the notice leads to the position and to its sale. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PositionNoticesInProgramTest {
    private static final AccountId BANK = new AccountId("DEMO-DEPOT-1");

    @TempDir Path home;

    @Test void theStopOfAPlanIsToldOnceAndLeadsToThePosition() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            var ordered = List.copyOf(desk.account().orders(BANK));
            PositionNotices notices = desk.services().find(PositionNotices.class).orElseThrow();
            Notifications told = desk.services().find(Notifications.class).orElseThrow();
            // The share stands at 78.20: below the stop of this plan.
            plan(desk, "DEMO-G", "80", "85", "95", null);
            await("the stop is told", () -> {
                notices.look();
                return find(told, "position:depot:DEMO-G").isPresent();
            });
            Notice notice = find(told, "position:depot:DEMO-G").orElseThrow();
            assertEquals("Demo Automobil AG: Stopp unterschritten", notice.title());
            assertEquals("Die Aktie steht bei 78,20 €, dein Stopp liegt bei 80,00 €. Es geht um 30 Stück in deinem Depot.", notice.text());
            assertEquals(Notice.Kind.ALARM, notice.kind());
            Thread.sleep(700);
            desk.shot("position-notice.png");

            // A click on it: the window opens at this position.
            notice.open().run();
            await("the window is open", () -> desk.workspace().state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.POSITIONS)
                    || onFx(() -> control("positions-view", javafx.scene.Node.class).isPresent()));
            await("it shows the position", () -> "Demo Automobil AG".equals(text("position-title")));

            // Its button fills in the sale of all pieces; sending it is up to the user.
            assertEquals(List.of("Verkaufen"), notice.actions().stream().map(Notice.Action::label).toList());
            notice.actions().getFirst().run().run();
            await("the sale is filled in", () -> "30".equals(text("order-quantity")));
            Thread.sleep(300);
            assertEquals(ordered, desk.account().orders(BANK), "nothing was sent");
        }
        // Known from the last time, so it is not told again after a restart.
        try (DemoDesk desk = DemoDesk.open(home)) {
            PositionNotices notices = desk.services().find(PositionNotices.class).orElseThrow();
            Notifications told = desk.services().find(Notifications.class).orElseThrow();
            plan(desk, "DEMO-J", "10", "20", "900", LocalDate.of(2026, 2, 27));
            await("another plan is over", () -> {
                notices.look();
                return told.recent().stream().anyMatch(notice -> notice.title().endsWith(": Geplante Zeit ist um") && notice.text().endsWith("Es geht um 10 Stück im Übungskonto."));
            });
            assertTrue(find(told, "position:depot:DEMO-G").isEmpty(), "told before the restart");
        }
    }

    private static Optional<Notice> find(Notifications told, String id) {
        return told.recent().stream().filter(notice -> notice.id().equals(id)).findFirst();
    }

    private static TradePlan plan(DemoDesk desk, String share, String stop, String entry, String target, LocalDate deadline) {
        Thesis thesis = new Thesis("Erholung nach dem Rücksetzer", null, desk.context().trading().environment().clock().instant(), "", "", "", "", List.of(), Direction.LONG, null, null,
                deadline, "", 0, Thesis.Origin.MANUAL);
        return desk.context().trading().plans().open(InstrumentRef.of(desk.instrument(share)), thesis, TradePlan.OpenedFrom.CHART,
                new PlanChange(null, null, null, null, null, null, null, null, null, new PlanLevels(new BigDecimal(entry), new BigDecimal(stop), new BigDecimal(target), "EUR", "XETRA", null, null)));
    }

    private static String text(String id) throws Exception {
        return onFx(() -> control(id, javafx.scene.Node.class).map(node -> node instanceof TextInputControl field ? field.getText() : node instanceof Labeled label ? label.getText() : "").orElse(""));
    }
}
