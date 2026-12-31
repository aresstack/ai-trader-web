package demo.ui.fx.research.finder;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.connection.Offline;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Warrants and certificates opened before the login: the window offers the login and lists the products by itself after it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FinderSignedOutTest {
    @TempDir Path home;

    private static List<CriteriaView> lists(DemoDesk desk) {
        return desk.stage().getScene().getRoot().lookupAll(".criteria").stream().filter(CriteriaView.class::isInstance).map(CriteriaView.class::cast).toList();
    }

    private static boolean says(DemoDesk desk, String text) {
        return lists(desk).stream().anyMatch(list -> FinderProgram.labels(list).contains(text));
    }

    @Test void theWholeListComesWithTheLogin() throws Exception {
        try (DemoDesk desk = DemoDesk.signedOut(home)) {
            Instrument share = DemoCompanies.byInstrumentId("DEMO-D").orElseThrow().instrument();
            Listing venue = DemoMarket.listing(share, share.exchangeIds().getFirst());
            for (PanelKind kind : List.of(PanelKind.WARRANTS, PanelKind.CERTIFICATES)) {
                desk.run(WorkspaceCommand.OpenInstrumentPanel.of(kind, share, venue));
                String waits = Offline.after(kind.label());
                await(waits, () -> onFx(() -> says(desk, waits)));
            }
            assertEquals(2, onFx(() -> lists(desk).size()));
            assertTrue(onFx(() -> lists(desk).stream().allMatch(list -> list.shown() == null)), "nothing to show yet");
            desk.login();
            await("the products", () -> onFx(() -> lists(desk).stream().allMatch(list -> list.shown() != null && !list.shown().hits().isEmpty())));
        }
    }
}
