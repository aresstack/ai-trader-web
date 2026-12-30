package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** In the running demo: what the advisors read about the warrants in the depot, and what the user is offered to ask. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductAdvisorTest {
    @TempDir Path home;

    private static void says(String text, String... parts) {
        for (String part : parts) assertTrue(text.contains(part), () -> "missing: " + part + "\n\n" + text);
    }

    @Test void anAdvisorReadsCalculatesAndCompares() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            says(desk.call("product_read", Map.of()), "Scheine und Zertifikate des Nutzers:", "(WKN DEMO01)", "(WKN DEMO04)", "(WKN DEMO06", "im Depot „Übung“ (Spielgeld)");
            says(desk.call("product_read", Map.of("security", "Demo Chemie AG")), "(WKN DEMO06", "\nDahinter: Demo Chemie AG", "\nZeitwert je Tag −", "wie jetzt", "Seine Zeit läuft ab.");
            says(desk.call("product_what_if", Map.of("security", "DEMO06", "change_percent", -5)), "(−5,0 %). Ein Verkauf bringt dann\n- heute ", "- am letzten Tag, dem 20. März, ", "gegenüber deinem Kauf");
            says(desk.call("product_what_if", Map.of("security", "DEMO04", "change_percent", -15)), "Auf dem Weg dorthin ist die Knock-out-Schwelle bei 90,00 € erreicht: Der Schein endet dann sofort.");

            // Without a name it is about the one whose time runs out; the card with the same three comes on the screen.
            assertTrue(onFx(() -> DemoDesk.control("product-what-if-underlying", TextField.class)).isEmpty());
            says(desk.call("product_switch", Map.of("show", true)), "Demo Call (WKN DEMO06", "\nHalten: Die Aktie muss bis 20. März noch ", "\nVerkaufen: bringt jetzt ",
                    "\nWechseln, 3 Nachfolger, der beste zuerst:\n1. Call ", "Der Wechsel kostet etwa ", "steht jetzt auf dem Bildschirm des Nutzers.");
            await("the card", () -> onFx(() -> DemoDesk.control("product-what-if-underlying", TextField.class)).isPresent());
        }
    }

    @Test void theQuestionsOfferedFitTheWarrantTheUserLooksAt() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            onFx(() -> {
                AdvisorComposer.get().clear();
                return null;
            });
            desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.ASSISTANT));
            String depot = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.PORTFOLIO));
            onFx(() -> {
                AdvisorComposer.get().worksIn(depot, PanelKind.PORTFOLIO);
                return null;
            });
            click(desk, "DEMO-G");
            await("the questions about a depot", () -> offered(desk).equals(List.of("Depot einschätzen", "Kurse fallen?")));
            click(desk, "DEMO-OC1");
            await("the questions about the warrant clicked in it", () -> offered(desk).equals(List.of("Aktie fällt?", "Halten oder wechseln?", "Schein erklären", "Depot einschätzen", "Kurse fallen?")));
            onFx(() -> {
                Node row = desk.stage().getScene().getRoot().lookup("#advisor-tags");
                System.out.println("ROW " + ((javafx.scene.layout.Region) row).getWidth());
                desk.stage().getScene().getRoot().lookupAll(".advisor-tag").forEach(tag -> System.out.println("TAG " + ((Button) tag).getText() + " " + tag.prefWidth(-1) + " " + tag.isVisible()));
                return null;
            });
            assertTrue(onFx(() -> AdvisorComposer.get().lastView().orElseThrow().attachment().details()).contains(" · ausgewählt ist Demo Call (Call auf Demo Chemie AG, Basispreis "));
            for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
                onFx(() -> {
                    ThemeManager.get().preview(theme);
                    return null;
                });
                Thread.sleep(300);
                desk.shot("product-advisor-" + theme.name().toLowerCase(java.util.Locale.ROOT) + ".png");
            }

            // One the user only looks at is not theirs to keep or to sell.
            click(desk, "DEMO-DC2");
            await("the questions about a warrant to buy", () -> offered(desk).equals(List.of("Aktie fällt?", "Gibt es Besseres?", "Schein erklären", "Depot einschätzen", "Kurse fallen?")));

            // By a right-click the warrant itself is attached, with what is behind it.
            onFx(() -> {
                InstrumentActions.Target target = new InstrumentActions.Target(desk.instrument("DEMO-OC1"), null, null, PanelKind.PORTFOLIO, desk.stage().getScene().getRoot());
                MenuItem ask = desk.services().find(InstrumentActions.class).orElseThrow().items(target).stream().filter(item -> "Berater fragen".equals(item.getText())).findFirst().orElseThrow();
                ask.fire();
                return null;
            });
            await("the questions about the attached one", () -> offered(desk).equals(List.of("Aktie fällt?", "Halten oder wechseln?", "Schein erklären")));
            onFx(() -> {
                var attached = AdvisorComposer.get().attached().getFirst();
                assertEquals("Schein", attached.kind());
                assertTrue(attached.details().contains("\nCall auf Demo Chemie AG, Basispreis "), attached.details());
                assertTrue(attached.details().contains(", WKN DEMO06, im Depot\n"), attached.details());
                Button tag = (Button) desk.stage().getScene().getRoot().lookupAll(".advisor-tag").iterator().next();
                assertTrue(tag.getTooltip().getText().startsWith("Was wird aus meinem Schein, wenn die Aktie 5 % fällt?"), tag.getTooltip().getText());
                AdvisorComposer.get().clear();
                return null;
            });
        }
    }

    /** As a click on its row in the depot. */
    private static void click(DemoDesk desk, String id) throws Exception {
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, desk.instrument(id)));
    }

    private static List<String> offered(DemoDesk desk) throws Exception {
        return onFx(() -> desk.stage().getScene().getRoot().lookupAll(".advisor-tag").stream().map(Node.class::cast).map(tag -> ((Button) tag).getText()).toList());
    }
}
