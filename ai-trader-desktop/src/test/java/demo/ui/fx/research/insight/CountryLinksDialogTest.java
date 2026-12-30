package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.AnalysisCatalog;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.insight.InMemoryInsightStore;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.domain.insight.CountryLink;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import demo.ui.fx.UiPreview;
import demo.ui.fx.ui.SearchableChoice;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real dialog: derived links are listed, a link needs country and source before it can be entered. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CountryLinksDialogTest {
    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");

    @Test void listsDerivedLinksAndEntersOneOnlyWithCountryAndSource() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        InMemoryInsightStore store = new InMemoryInsightStore();
        Insights insights = new Insights(AnalysisCatalog.standard(), store, store, store, store, Evidence.none(), InsightModel.none(),
                Clock.fixed(NOW, ZoneOffset.UTC), "");
        Hypothesis.Security share = new Hypothesis.Security("DE0000000001", "", "Demo Chip AG");
        insights.enter(new CountryLink(share.subject(), "TW", CountryLink.Kind.SITE, null, "Werk Hsinchu", "Geschäftsbericht 2025",
                CountryLink.Origin.MACHINE_SUGGESTED, NOW));
        Window[] window = new Window[1];
        try {
            onFx(() -> {
                CountryLinksDialog.show(null, insights, Runnable::run, List.of(share));
                window[0] = Window.getWindows().stream().filter(Window::isShowing).reduce((first, second) -> second).orElseThrow();
                return null;
            });
            settle();
            assertEquals(List.of(CountryLink.Kind.SITE, CountryLink.Kind.SEAT), kinds(window[0]));
            assertTrue(onFx(() -> node(window[0], "#links-add").isDisable()), "nothing to enter yet");
            onFx(() -> {
                ((SearchableChoice) node(window[0], "#links-country")).setText("China");
                return null;
            });
            assertTrue(onFx(() -> node(window[0], "#links-add").isDisable()), "a link without a source cannot be entered");
            onFx(() -> {
                ((TextField) node(window[0], "#links-source")).setText("Geschäftsbericht 2025, Seite 84");
                return null;
            });
            assertFalse(onFx(() -> node(window[0], "#links-add").isDisable()));
            onFx(() -> {
                ((Button) node(window[0], "#links-add")).fire();
                return null;
            });
            settle();
            assertEquals(List.of(CountryLink.Kind.SITE, CountryLink.Kind.SALES, CountryLink.Kind.SEAT), kinds(window[0]));
            CountryLink entered = insights.countries().to("CN").get(0);
            assertEquals(CountryLink.Origin.MANUAL, entered.origin());
            assertEquals(null, (BigDecimal) entered.sharePercent());
            assertTrue(onFx(() -> node(window[0], "#links-confirm").isDisable()), "nothing chosen, nothing to confirm");
            onFx(() -> {
                @SuppressWarnings("unchecked")
                TableView<CountryLink> table = (TableView<CountryLink>) node(window[0], "#links-table");
                table.getSelectionModel().select(0);
                ((Button) node(window[0], "#links-confirm")).fire();
                return null;
            });
            settle();
            assertEquals(CountryLink.Origin.MANUAL, insights.countries().to("TW").get(0).origin(), "a checked suggestion becomes the user's entry");
            onFx(() -> {
                window[0].getScene().getRoot().applyCss();
                UiPreview.write(window[0].getScene().getRoot(), "laenderbezuege-dark.png");
                return null;
            });
        } finally {
            onFx(() -> {
                if (window[0] != null) window[0].hide();
                return null;
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static List<CountryLink.Kind> kinds(Window window) throws Exception {
        return onFx(() -> ((TableView<CountryLink>) node(window, "#links-table")).getItems().stream().map(CountryLink::kind).toList());
    }

    private static Node node(Window window, String id) {
        return window.getScene().getRoot().lookup(id);
    }

    private static void settle() throws Exception {
        for (int round = 0; round < 4; round++) onFx(() -> null);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
