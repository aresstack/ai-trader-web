package demo.ui.fx.research.lab;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The user and an advisor calculate in the assembled application: real Python, the demo's data, and the user sees the result. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
@EnabledIf("browser")
class LabApplicationTest {
    @TempDir static Path home;
    private static DemoDesk desk;

    static boolean browser() {
        return BrowserChoice.get().current().installed();
    }

    @BeforeAll static void open() throws Exception {
        desk = DemoDesk.open(home);
    }

    @AfterAll static void close() throws Exception {
        desk.close();
    }

    /** What the window shows, as an advisor reads it. */
    private static String shown() throws Exception {
        return desk.call("view_read", Map.of("panel", "lab"));
    }

    /** No script, no advisor and no key: a click, and the first thing the user reads is a sentence with the answer. */
    @Test void oneClickAnswersAQuestionAboutTheShareTheUserLooksAt() throws Exception {
        Stagehand.get().open(PanelKind.CHART, desk.instrument("DEMO-A"));
        Stagehand.get().open(PanelKind.LAB, null);
        if (onFx(() -> control("lab-ask-moves", Button.class).isEmpty())) DemoDesk.press("lab-add");
        await("the share of the chart", () -> onFx(() -> control("lab-subject", Label.class).map(Label::getText).filter("Demo Industrie AG"::equals).isPresent()));
        DemoDesk.press("lab-ask-moves");
        await("the answer", () -> shown().contains("Nach einem Monat stand Demo Industrie AG in 8 von 10 Fällen zwischen "));
        assertTrue(shown().contains("Diagramm „Demo Industrie AG: So weit ging es bisher in 3 Monaten“"), shown());

        // The index of the demo stands for the market here, as in the windows that compare a share with it.
        DemoDesk.press("lab-add");
        DemoDesk.press("lab-ask-market");
        await("the comparison", () -> shown().contains("Bewegt sich der Demo-Index 12 in einer Woche um 1 %"));
        // Behind the warrants in the depot stand shares; those are compared.
        DemoDesk.press("lab-add");
        await("the depot among the lists", () -> onFx(() -> control("lab-lists", ComboBox.class).map(ComboBox::getValue).filter("Mein Depot"::equals).isPresent()));
        DemoDesk.press("lab-ask-together");
        await("the depot", () -> shown().contains("Werte aus „Mein Depot“ laufen "));
        assertFalse(shown().contains("(nan)"), shown());
        // One question is about the warrant itself, with its own terms and prices.
        Stagehand.get().open(PanelKind.CHART, desk.instrument("DEMO-DC1"));
        Stagehand.get().open(PanelKind.LAB, null);
        DemoDesk.press("lab-add");
        await("the warrant of the chart", () -> onFx(() -> control("lab-subject", Label.class).map(Label::getText).filter("Demo Industrie AG · DEMO01"::equals).isPresent()));
        DemoDesk.press("lab-ask-product");
        await("how it would have done", () -> shown().contains("hätte sich dieser Discount-Call auf Demo Industrie AG gelohnt, jetzt gekauft und bis zum letzten Tag, dem 19.06.2026, gehalten."));
        // The price list of the demo and what the user usually puts into one trade: buying that much is free at the issuer itself.
        assertTrue(shown().contains("bei 2000 € Einsatz 3,90 € für den Verkauf, die Auszahlung am letzten Tag ist frei."), shown());
        // The right-click menu of any list leads to the questions about what was clicked, whatever the other windows show.
        Instrument chemistry = desk.instrument("DEMO-C");
        onFx(() -> {
            var clicked = new InstrumentActions.Target(chemistry, null, null, PanelKind.WATCHLIST, null);
            desk.services().find(InstrumentActions.class).orElseThrow().items(clicked).stream().filter(item -> "lab-about".equals(item.getId())).findFirst().orElseThrow().fire();
            return null;
        });
        await("the questions about it", () -> onFx(() -> control("lab-ask-moves", Button.class).isPresent()
                && control("lab-subject", Label.class).map(Label::getText).filter("Demo Chemie AG"::equals).isPresent()));
        // What the instructions of the trading school point at is there under these names.
        for (String target : List.of("Neue Auswertung", "Forschungslabor")) assertEquals(Optional.empty(), Stagehand.get().missing("lab", target), target);
    }

    @Test void whatAnAdvisorCalculatesStandsInTheWindow() throws Exception {
        assertTrue(desk.call("python_help", Map.of()).contains("desk.prices("));
        String answer = desk.call("python_run", Map.of("title", "Wer schwankt am meisten?", "code", """
                names = ["Demo Bank AG", "Demo Industrie AG", "Demo Chemie AG", "Demo Auto AG", "DEMO"]
                closes = desk.closes(names, days=365)
                daily = closes.pct_change(fill_method=None)
                table = pd.DataFrame({"Rendite %": (closes.ffill().iloc[-1] / closes.bfill().iloc[0] - 1) * 100,
                                      "Schwankung % im Jahr": daily.std() * 252 ** 0.5 * 100,
                                      "größter Rückgang %": (closes / closes.cummax() - 1).min() * 100})
                show(table.sort_values("Schwankung % im Jahr", ascending=False), "Rendite und Schwankung in zwölf Monaten")
                import matplotlib.pyplot as plt
                (closes / closes.bfill().iloc[0] * 100).plot(title="Kurse der letzten zwölf Monate")
                plt.ylabel("Start = 100")
                print("Gerechnet mit", len(closes), "Handelstagen.")
                """));
        assertTrue(answer.contains("ist fertig"), answer);
        assertTrue(answer.contains("[Tabelle „Rendite und Schwankung in zwölf Monaten“"), answer);
        assertTrue(answer.contains("[Diagramm „Kurse der letzten zwölf Monate“]"), answer);

        await("the result is in the window", () -> shown().contains("Rendite und Schwankung"));
        String read = shown();
        assertTrue(read.contains("Kurse der letzten zwölf Monate"), read);
        assertTrue(Stagehand.get().window(PanelKind.LAB.id()).isPresent());
        for (Theme theme : Theme.values()) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                return null;
            });
            Thread.sleep(400);
            desk.shot("lab-" + theme.name().toLowerCase(java.util.Locale.ROOT) + ".png");
        }
    }
}
