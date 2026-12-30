package demo.ui.fx.research.lab;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** An advisor calculates in the assembled application: real Python, the demo's data, and the user sees the result. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
@EnabledIf("browser")
class LabApplicationTest {
    @TempDir Path home;

    static boolean browser() {
        return BrowserChoice.get().current().installed();
    }

    @Test void whatAnAdvisorCalculatesStandsInTheWindow() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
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

            await("the result is in the window", () -> desk.call("view_read", Map.of("panel", "lab")).contains("Rendite und Schwankung"));
            String read = desk.call("view_read", Map.of("panel", "lab"));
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
}
