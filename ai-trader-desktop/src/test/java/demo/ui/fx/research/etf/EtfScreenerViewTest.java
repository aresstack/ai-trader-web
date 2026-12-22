package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.EtfVariants;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static demo.ui.fx.research.etf.EtfFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/** The screener window with synthetic funds: it reads by itself, marks the groups and prices every venue. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EtfScreenerViewTest {
    private final Stage[] stage = new Stage[1];

    @Test void readsByItselfAndShowsCostsPerVenueInBothThemes(@TempDir Path home) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        ExecutorService worker = Executors.newCachedThreadPool();
        try {
            for (Theme theme : Theme.values()) {
                String suffix = theme == Theme.DARK ? "dark" : "metal";
                EtfWorkbench bench = bench(home.resolve(suffix), costs());
                EtfScreenerView view = onFx(() -> {
                    EtfScreenerView created = new EtfScreenerView(bench, worker, () -> true, (instrument, listing) -> { });
                    show(created, theme);
                    return created;
                });
                TableView<EtfScreening.Row> results = table(view, "#etf-results");
                TableView<EtfVariants.Variant> variants = table(view, "#etf-variants");
                awaitTrue(() -> onFx(() -> results.getItems().size() == 4 && variants.getItems().size() == 2));
                onFx(() -> {
                    assertEquals("Direkter Treffer", cell(results, 0, "Treffer"));
                    assertEquals("Abweichende Alternative", cell(results, 3, "Treffer"));
                    assertTrue(cell(results, 2, "Hinweis").contains("abweichender Index") || cell(results, 3, "Hinweis").contains("abweichender Index"));
                    assertEquals("Tradegate", cell(variants, 0, "Handelsplatz"));
                    assertEquals("19", cell(variants, 0, "Stück"));
                    assertEquals("12,40 EUR", cell(variants, 0, "Kaufkosten"));
                    assertEquals("87,60 EUR", cell(variants, 0, "Restbudget"));
                    assertEquals("-26,70 EUR", cell(variants, 0, "Sofort verkaufen"));
                    assertEquals("101,31 (+1,41 %)", cell(variants, 0, "Kostendeckung bei"));
                    assertEquals("101,84 (+1,94 %)", cell(variants, 0, "+10,00 bei"));
                    assertTrue(((Label) view.lookup("#etf-sources")).getText().contains("comdirect [automatischer Abruf]: 4 Treffer"));
                    view.applyCss();
                    view.layout();
                    UiPreview.write(view, "etf-screener-" + suffix + ".png");
                    return null;
                });

                // Another budget reprices the same quotes without a new search.
                onFx(() -> {
                    TextField budget = (TextField) view.lookup("#etf-budget");
                    budget.setText("1.000");
                    budget.getOnAction().handle(new javafx.event.ActionEvent());
                    return null;
                });
                awaitTrue(() -> onFx(() -> "9".equals(cell(variants, 0, "Stück"))));

                // A direct search in the broker's universe works without the profile's index.
                onFx(() -> {
                    TextField search = (TextField) view.lookup("#etf-search .text-field");
                    search.setText("ACWI");
                    search.getOnAction().handle(new javafx.event.ActionEvent());
                    return null;
                });
                awaitTrue(() -> onFx(() -> results.getItems().size() == 1 && "Direkter Treffer".equals(cell(results, 0, "Treffer"))));
                onFx(() -> {
                    stage[0].close();
                    view.close();
                    return null;
                });
            }
        } finally {
            worker.shutdownNow();
        }
    }

    @Test void withoutAConfirmedTariffTheFeesReadOpenAndTheViewWaitsForTheLogin(@TempDir Path home) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        ExecutorService worker = Executors.newCachedThreadPool();
        AtomicBoolean connected = new AtomicBoolean(false);
        try {
            EtfWorkbench bench = bench(home, CostPlanning.unavailable("Tarif nicht bestätigt."));
            EtfScreenerView view = onFx(() -> {
                EtfScreenerView created = new EtfScreenerView(bench, worker, connected::get, (instrument, listing) -> { });
                show(created, Theme.DARK);
                return created;
            });
            TableView<EtfScreening.Row> results = table(view, "#etf-results");
            TableView<EtfVariants.Variant> variants = table(view, "#etf-variants");
            onFx(() -> {
                assertTrue(results.getItems().isEmpty(), "nothing is asked before the login");
                assertTrue(((Label) view.lookup("#etf-sources")).getText().contains("Nach der Anmeldung"));
                connected.set(true);
                view.connectionChanged();
                return null;
            });
            awaitTrue(() -> onFx(() -> results.getItems().size() == 4 && variants.getItems().size() == 2));
            onFx(() -> {
                assertEquals("offen", cell(variants, 0, "Kaufkosten"), "an unknown fee is never shown as free");
                assertEquals("offen", cell(variants, 0, "Sofort verkaufen"));
                assertEquals("offen", cell(variants, 0, "Kostendeckung bei"));
                assertEquals("20", cell(variants, 0, "Stück"));
                assertTrue(((Label) view.lookup("#etf-sources")).getText().contains("Tarif nicht bestätigt"));
                view.applyCss();
                view.layout();
                UiPreview.write(view, "etf-screener-fees-open-dark.png");
                stage[0].close();
                view.close();
                return null;
            });
        } finally {
            worker.shutdownNow();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> TableView<T> table(EtfScreenerView view, String id) throws Exception {
        return onFx(() -> (TableView<T>) view.lookup(id));
    }

    private static <T> String cell(TableView<T> table, int row, String column) {
        for (TableColumn<T, ?> candidate : table.getColumns()) {
            if (candidate.getText().equals(column)) return String.valueOf(candidate.getCellData(row));
        }
        throw new AssertionError("no column " + column + " in " + table.getColumns().stream().map(TableColumn::getText).toList());
    }

    private void show(EtfScreenerView root, Theme theme) {
        stage[0] = new Stage();
        Scene scene = new Scene(root, 1500, 560);
        theme.apply(scene);
        scene.getStylesheets().add(EtfScreenerView.class.getResource("/demo/ui/fx/research-etf.css").toExternalForm());
        stage[0].setScene(scene);
        stage[0].show();
        root.applyCss();
        root.layout();
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("condition not met in time");
            Thread.sleep(50);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
