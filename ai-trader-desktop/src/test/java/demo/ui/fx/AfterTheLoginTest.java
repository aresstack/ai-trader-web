package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.present.Stagehand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Exploration: what every window says before the login, after it, and when it is opened anew. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AfterTheLoginTest {
    private static final int AT_A_TIME = 5;

    @TempDir
    Path home;

    @Test
    void everyWindowFillsItselfAfterTheLogin() throws Exception {
        Path out = Path.of(System.getProperty("after.login.out", "build/after-login"));
        Files.createDirectories(out);
        List<PanelKind> kinds = Arrays.stream(PanelKind.values()).filter(PanelKind::inMenu).toList();
        for (int from = 0; from < kinds.size(); from += AT_A_TIME) {
            List<PanelKind> now = kinds.subList(from, Math.min(kinds.size(), from + AT_A_TIME));
            try (DemoDesk desk = DemoDesk.signedOut(Files.createDirectory(home.resolve("start" + from)))) {
                Stagehand hand = Stagehand.get();
                Instrument share = com.aresstack.aitrader.adapter.demo.app.DemoCompanies.byInstrumentId("DEMO-D").orElseThrow().instrument();
                Listing venue = DemoMarket.listing(share, share.exchangeIds().getFirst());
                desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, share, venue));
                Map<PanelKind, String> open = new LinkedHashMap<>();
                for (PanelKind kind : now) {
                    if (!hand.offers(kind.id())) continue;
                    try {
                        open.put(kind, open(desk, kind, share, venue));
                    } catch (Exception failure) {
                        Files.writeString(out.resolve(kind.name() + ".0-failed.txt"), failure.toString());
                    }
                }
                Thread.sleep(4000);
                for (Map.Entry<PanelKind, String> window : open.entrySet()) write(out, window.getKey(), "1-before", read(hand, window.getValue()));
                desk.login();
                Thread.sleep(12000);
                for (Map.Entry<PanelKind, String> window : open.entrySet()) write(out, window.getKey(), "2-after", read(hand, window.getValue()));
                for (String id : new ArrayList<>(open.values())) hand.close(id);
                for (PanelKind kind : open.keySet()) open.put(kind, open(desk, kind, share, venue));
                Thread.sleep(8000);
                for (Map.Entry<PanelKind, String> window : open.entrySet()) write(out, window.getKey(), "3-anew", read(hand, window.getValue()));
            }
        }
    }

    private static String open(DemoDesk desk, PanelKind kind, Instrument share, Listing venue) throws Exception {
        return desk.run(kind.instrumentBound() ? WorkspaceCommand.OpenInstrumentPanel.of(kind, share, venue) : WorkspaceCommand.OpenPanel.of(kind));
    }

    private static String read(Stagehand hand, String window) {
        try {
            return hand.read(window, 12, 1, "");
        } catch (RuntimeException failure) {
            return "FAILED " + failure;
        }
    }

    private static void write(Path out, PanelKind kind, String when, String text) throws Exception {
        Files.writeString(out.resolve(kind.name() + "." + when + ".txt"), text);
    }
}
