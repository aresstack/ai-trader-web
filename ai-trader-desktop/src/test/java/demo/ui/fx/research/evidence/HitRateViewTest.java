package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.research.screener.DemoMarkets;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.MultiChoiceMenu;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The window "Trefferquoten" as somebody uses it: invented track records, shares of the invented American market. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HitRateViewTest {
    private static final Situation FALLEN = new Situation(Situation.Market.US, Situation.Trend.DOWN, Situation.Phase.FALLING);
    private static final LocalDate TODAY = InventedRecords.TODAY;
    private static final javafx.css.PseudoClass PICKED = javafx.css.PseudoClass.getPseudoClass("picked");
    private static final String DEAL = "pullback/deal", BOTTOM = "chart/bottom", RSI = "indicator/rsi", MACD = "indicator/macd", BREAKOUT = "strategy/breakout",
            HAMMER = "candle/hammer", UPSIDE_DOWN = "candle/upside-down", FLAG = "chart/flag";

    private final InventedRecords records = new InventedRecords();
    private final List<HitRateView> open = new ArrayList<>();
    private DemoMarkets demo;
    private FxWorkspace workspace;
    private List<IndexMember> members;
    private Stage stage;
    @TempDir Path folder;

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    @BeforeEach void market() throws Exception {
        records.subject(DEAL, EvidenceFamily.PULLBACK, "Rückgang um 10 % vom Hoch", Expectation.HIGHER)
                .subject(BOTTOM, EvidenceFamily.CHART_PATTERN, "Doppelboden", Expectation.HIGHER)
                .subject(FLAG, EvidenceFamily.CHART_PATTERN, "Flagge", Expectation.HIGHER)
                .subject(HAMMER, EvidenceFamily.CANDLE_PATTERN, "Hammer", Expectation.HIGHER)
                .subject(UPSIDE_DOWN, EvidenceFamily.CANDLE_PATTERN, "Umgekehrter Hammer", Expectation.HIGHER)
                .subject(RSI, EvidenceFamily.INDICATOR, "RSI steigt wieder über 30", Expectation.HIGHER)
                .subject(MACD, EvidenceFamily.INDICATOR, "MACD fällt unter seine Signallinie", Expectation.LOWER)
                .subject(BREAKOUT, EvidenceFamily.STRATEGY, "Ausbruch auf ein 52-Wochen-Hoch bei hohem Volumen", Expectation.HIGHER);
        for (Situation all : List.of(Situation.ANY, InventedRecords.AMERICA)) {
            records.record(DEAL, all, 4812, Verdict.BETTER, 1.7, 9).record(BOTTOM, all, 1204, Verdict.BETTER, 0.6, 1)
                    .record(RSI, all, 2210, Verdict.BETTER, 0.9, -1).record(HAMMER, all, 940, Verdict.NO_DIFFERENCE, 0.1, -3)
                    .record(UPSIDE_DOWN, all, 610, Verdict.NO_DIFFERENCE, -0.1, -3).record(MACD, all, 3120, Verdict.WORSE, -0.8, -9)
                    .record(BREAKOUT, all, 860, Verdict.WORSE, -1.2, -12).record(FLAG, all, 12, Verdict.TOO_FEW, 3, 20);
        }
        records.record(HAMMER, new Situation(Situation.Market.US, Situation.Trend.DOWN, null), 214, Verdict.BETTER, 2.4, 14);
        demo = DemoMarkets.open(DemoMarkets.EVENING);
        demo.full(DemoMarkets.US);
        members = demo.services.find(IndexUniverses.class).orElseThrow().find(DemoMarkets.US).orElseThrow().members();
        for (int i = 0; i < 3; i++) records.shows(members.get(i).isin(), members.get(i).name(), DEAL, TODAY.minusDays(new int[] {0, 1, 7}[i]));
        records.shows(members.get(0).isin(), members.get(0).name(), HAMMER, TODAY).shows(members.get(7).isin(), members.get(7).name(), MACD, LocalDate.of(2026, 12, 8));
        for (IndexMember member : members) records.situations.put(member.isin(), FALLEN);
        demo.services.provide(Evidence.class, records);
        demo.services.provide(HitRateDesk.class, new HitRateDesk());
    }

    @AfterEach void tidy() throws Exception {
        fx(() -> {
            open.forEach(HitRateView::close);
            if (stage != null) stage.hide();
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        demo.close();
    }

    // ---- the hands of the user

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!fx(condition)) {
            assertTrue(System.nanoTime() < until, "waited in vain for " + what);
            Thread.sleep(25);
        }
    }

    private HitRateView window(String panel, double width, double height) throws Exception {
        if (workspace == null) workspace = fx(() -> demo.workspace(folder.resolve("desk.json")));
        HitRateView view = fx(() -> {
            HitRateView created = new HitRateView(demo.services, demo.worker, workspace, panel);
            Scene scene = new Scene(created, width, height);
            ThemeManager.get().style(scene);
            if (stage == null) stage = new Stage();
            stage.setScene(scene);
            stage.show();
            stage.setWidth(width);
            stage.setHeight(height);
            // The linked windows hand over what is looked at, as the workspace does.
            workspace.stateProperty().addListener((observable, before, now) -> workspace.focusSelection().ifPresent(selection -> created.selected(selection.instrument())));
            return created;
        });
        open.add(view);
        return view;
    }

    @SuppressWarnings("unchecked") private static TableView<HitRateLine> table(HitRateView view) {
        return (TableView<HitRateLine>) view.lookup("#hit-rates-table");
    }

    private static List<String> signals(HitRateView view) {
        return table(view).getItems().stream().map(HitRateLine::id).toList();
    }

    private static TableView<?> shares(HitRateView view) {
        return (TableView<?>) view.lookup("#signal-shares");
    }

    /** What stands in a line of the list of shares, from left to right. */
    private static List<String> cells(TableView<?> table, int row) {
        return table.getVisibleLeafColumns().stream().map(column -> table.lookupAll(".table-row-cell").stream().map(node -> (javafx.scene.control.TableRow<?>) node)
                .filter(line -> line.getIndex() == row).findFirst().flatMap(line -> line.lookupAll(".table-cell").stream().map(node -> (javafx.scene.control.TableCell<?, ?>) node)
                        .filter(cell -> cell.getTableColumn() == column).findFirst()).map(cell -> cell.getText() == null ? "" : cell.getText()).orElse("?")).toList();
    }

    @SuppressWarnings("unchecked") private static <T> ChoiceMenu<T> choice(HitRateView view, String id) {
        return (ChoiceMenu<T>) view.lookup("#hit-rates-" + id);
    }

    private static void pick(HitRateView view, String id, String entry) {
        MenuItem item = choice(view, id).getItems().stream().filter(one -> one.getText() != null && one.getText().startsWith(entry)).findFirst().orElseThrow(() -> new AssertionError(entry));
        assertFalse(item.isDisable(), entry + " can be chosen");
        item.fire();
    }

    private static String text(HitRateView view, String id) {
        return ((Labeled) view.lookup(id)).getText();
    }

    private static void click(Node node) {
        click(node, 1);
    }

    /** @param count which of several quick clicks it is */
    private static void click(Node node, int count) {
        javafx.event.Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, count, false, false, false, false, true, false, false, true, false, true, null));
    }

    private static Node row(TableView<?> table, int index) {
        return table.lookupAll(".table-row-cell").stream().filter(node -> ((javafx.scene.control.TableRow<?>) node).getIndex() == index).findFirst().orElseThrow();
    }

    private static void press(EmptyState empty) {
        ((Button) empty.lookup(".empty-action")).fire();
    }

    private void pictures(String name) throws Exception {
        for (Theme theme : Theme.values()) {
            fx(() -> {
                ThemeManager.get().preview(theme);
                return null;
            });
            Thread.sleep(300);
            fx(() -> {
                UiPreview.write(stage.getScene().getRoot(), "trefferquoten-" + name + "-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
                return null;
            });
        }
    }

    // ---- what he does

    @Test void theBestSignalStandsOnTopWithItsRecordAndTheSharesThatShowIt() throws Exception {
        HitRateView view = window("one", 1160, 700);
        fx(() -> {
            assertEquals(List.of(DEAL, RSI, BOTTOM, BREAKOUT, MACD, HAMMER, UPSIDE_DOWN, FLAG), signals(view));
            assertEquals(List.of("messbar besser", "messbar besser", "messbar besser", "messbar schlechter", "messbar schlechter", "kein Vorteil", "kein Vorteil", "zu wenige Fälle"),
                    table(view).getItems().stream().map(line -> line.verdict().above()).toList());
            assertEquals(List.of("auch nach Kosten", "für einen Schein zu wenig", "weniger als die Kosten", "anders als erwartet", "wie erwartet", "messbar", "messbar", "bisher 12"),
                    table(view).getItems().stream().map(line -> line.verdict().below()).toList());
            assertEquals("3 besser, 2 schlechter, 3 weder noch", text(view, "#hit-rates-summary"));
            assertEquals(DEAL, table(view).getSelectionModel().getSelectedItem().id());
            assertEquals("Rückgang um 10 % vom Hoch", text(view, "#evidence-title"));
            assertEquals("Alle gemessenen Aktien", text(view, "#evidence-place"));
            assertEquals("Gerade bei 2 Aktien", text(view, "#signal-shares-title"), "the third gave it longer ago than three trading days");
            return null;
        });
        await("the prices of the shares", () -> !cells(shares(view), 1).getLast().equals("–"));
        fx(() -> {
            assertEquals(members.get(0).name(), cells(shares(view), 0).getFirst());
            assertEquals("Di 29.12.", cells(shares(view), 0).get(1));
            assertEquals("–", cells(shares(view), 0).getLast(), "nothing has come after the newest day");
            assertTrue(cells(shares(view), 1).getLast().matches("[+−]\\d+,\\d %|0,0 %"), cells(shares(view), 1).toString());
            return null;
        });
        pictures("breit");

        // As in every list one click only marks the share; the second one hands it to the linked windows and does not change what is read here.
        fx(() -> {
            shares(view).getSelectionModel().select(1);
            click(row(shares(view), 1));
            return null;
        });
        Thread.sleep(200);
        fx(() -> {
            assertNotEquals(members.get(1).isin(), DemoMarkets.picked(workspace));
            assertFalse(row(shares(view), 1).getPseudoClassStates().contains(PICKED));
            click(row(shares(view), 1), 2);
            return null;
        });
        await("the linked windows", () -> DemoMarkets.picked(workspace).equals(members.get(1).isin()));
        await("the dotted frame", () -> row(shares(view), 1).getPseudoClassStates().contains(PICKED));
        fx(() -> {
            assertEquals(DEAL, table(view).getSelectionModel().getSelectedItem().id());
            assertEquals(1, shares(view).getSelectionModel().getSelectedIndex());
            assertTrue(choice(view, "place").getItems().stream().anyMatch(item -> (members.get(1).name() + "  ·  1 Signal").equals(item.getText())), "its own signals are offered");
            return null;
        });
    }

    private static TableView<?> cases(HitRateView view) {
        return (TableView<?>) view.lookup("#signal-cases");
    }

    /** Chooses in the heading of the lists. */
    @SuppressWarnings("unchecked") private static void list(HitRateView view, String entry) {
        ((ChoiceMenu<SignalFinds.Kind>) view.lookup("#signal-shares-title")).getItems().stream().filter(item -> entry.equals(item.getText())).findFirst()
                .orElseThrow(() -> new AssertionError(entry)).fire();
    }

    @Test void theCasesBehindAHitRateCanBeLookedThrough() throws Exception {
        IndexMember first = members.get(0), second = members.get(1);
        records.happened(first.isin(), first.name(), DEAL, 0).happened(first.isin(), first.name(), DEAL, 4).happened(first.isin(), first.name(), DEAL, 41);
        for (int ago : new int[] {70, 95, 120, 141, 160}) records.happened(first.isin(), first.name(), DEAL, ago);
        for (int ago : new int[] {12, 33, 64}) records.happened(second.isin(), second.name(), DEAL, ago);
        records.more = 4800;
        HitRateView view = window("one", 1160, 700);
        fx(() -> {
            assertFalse(cases(view).getParent().isVisible());
            assertEquals(List.of(), records.asked, "nobody looks for what nobody wants to see");
            list(view, "Frühere Fälle");
            return null;
        });
        await("the cases", () -> cases(view).getItems().size() == 9);
        await("their lines", () -> cells(cases(view), 1).getFirst().equals(second.name()));
        fx(() -> {
            assertFalse(shares(view).getParent().isVisible());
            assertEquals("Frühere Fälle", text(view, "#signal-shares-title"));
            assertEquals("Die neuesten 9 Fälle, 10 Tage gehalten", text(view, "#signal-cases-note"));
            assertEquals(List.of("Aktie", "Signal am", "Verlauf", "Danach", "Schein"), cases(view).getVisibleLeafColumns().stream().map(javafx.scene.control.TableColumn::getText).toList());
            assertEquals(List.of(second.name(), "11.12.2026", "", "+4,0 %", "+36 %"), cells(cases(view), 0), "the newest one that has lasted ten days");
            return null;
        });
        pictures("faelle");
        fx(() -> {
            // How long the share is held is chosen above, and the cases follow.
            pick(view, "days", "nach 20 Tagen");
            return null;
        });
        await("the cases after twenty days", () -> text(view, "#signal-cases-note").equals("Die neuesten 8 Fälle, 20 Tage gehalten"));

        // A double click hands the share of a case on; from now on its own cases can be listed.
        fx(() -> {
            assertEquals(first.name(), cells(cases(view), 1).getFirst());
            cases(view).getSelectionModel().select(1);
            click(row(cases(view), 1));
            click(row(cases(view), 1), 2);
            return null;
        });
        await("the linked windows", () -> DemoMarkets.picked(workspace).equals(first.isin()));
        await("the dotted frame", () -> row(cases(view), 1).getPseudoClassStates().contains(PICKED));
        fx(() -> {
            pick(view, "days", "nach 10 Tagen");
            list(view, "Frühere Fälle bei " + demo.instrument(first.isin()).name());
            return null;
        });
        await("the cases of the share", () -> cases(view).getItems().size() == 8 && cells(cases(view), 0).size() == 4);
        await("their lines", () -> cells(cases(view), 0).getFirst().equals("29.12.2026"));
        fx(() -> {
            assertEquals("Nach 10 Tagen stand der Kurs in 3 von 6 Fällen höher, üblich wären 3.", text(view, "#signal-cases-note"));
            assertEquals(List.of("29.12.2026", "", "–", "–"), cells(cases(view), 0));
            assertEquals(List.of("23.12.2026", "", "bisher +1,6 %", "–"), cells(cases(view), 1));
            return null;
        });
        pictures("faelle-aktie");
        fx(() -> {
            // A share that never gave it says so, and so does one while new rules are at work.
            view.selected(demo.instrument(members.get(20).isin()));
            return null;
        });
        await("the answer that there is none", () -> cases(view).getItems().isEmpty());
        fx(() -> {
            assertEquals(demo.instrument(members.get(20).isin()).name() + " hat dieses Signal in den gemessenen Kursen nie gezeigt.", ((EmptyState) cases(view).getPlaceholder()).text());
            records.current = false;
            table(view).getSelectionModel().select(signals(view).indexOf(MACD));
            return null;
        });
        await("the reason", () -> ((EmptyState) cases(view).getPlaceholder()).text().startsWith("Gerade wird nach geänderten Regeln neu gemessen"));

        // After a restart the same list is open; until the other windows say which share is looked at it is the one of all shares.
        records.current = true;
        HitRateView again = window("two", 1160, 700);
        fx(() -> {
            assertEquals("Frühere Fälle", text(again, "#signal-shares-title"));
            again.selected(demo.instrument(first.isin()));
            assertEquals("Frühere Fälle bei " + demo.instrument(first.isin()).name(), text(again, "#signal-shares-title"));
            table(again).getSelectionModel().select(signals(again).indexOf(DEAL));
            return null;
        });
        await("the cases of the share after a restart", () -> cases(again).getItems().size() == 8);
    }

    @Test void whereAndHowLongAreChosenAboveAndAlsoInTheCard() throws Exception {
        HitRateView view = window("one", 1160, 700);
        fx(() -> {
            MenuItem germany = choice(view, "place").getItems().get(2);
            assertEquals("Deutschland (noch nicht gemessen)", germany.getText());
            assertTrue(germany.isDisable());
            assertTrue(choice(view, "phase").getItems().stream().anyMatch(item -> "Gesamtmarkt fällt (gerade)".equals(item.getText())));
            pick(view, "place", "USA");
            pick(view, "trend", "Im Abwärtstrend");
            assertEquals(HAMMER, signals(view).getFirst(), "the only one with enough cases there");
            assertEquals(HAMMER, table(view).getSelectionModel().getSelectedItem().id(), "nobody has turned to a signal yet, so the best one is shown");
            assertEquals("US-Aktien im Abwärtstrend", text(view, "#evidence-place"));

            // The user turns to a signal; from now on it stays the shown one.
            table(view).getSelectionModel().select(signals(view).indexOf(MACD));
            pick(view, "trend", "Jeder Trend");
            assertEquals(MACD, table(view).getSelectionModel().getSelectedItem().id());
            // Where a search leaves it out the best one that is found is shown, and afterwards it is back.
            SearchField search = (SearchField) view.lookup("#hit-rates-search");
            search.setText("hammer");
            assertEquals(HAMMER, table(view).getSelectionModel().getSelectedItem().id());
            search.setText("");
            assertEquals(MACD, table(view).getSelectionModel().getSelectedItem().id());
            assertEquals("MACD fällt unter seine Signallinie", text(view, "#evidence-title"));
            // A column of the card and the drop-down are the same choice.
            click(view.lookup("#evidence-days-20"));
            assertEquals("nach 20 Tagen", choice(view, "days").getText());
            assertEquals("Nach 20 Handelstagen messbar schlechter als sonst", text(view, "#evidence-verdict"));
            assertEquals("Gerade bei keiner Aktie", text(view, "#signal-shares-title"));
            assertEquals("In den letzten 60 Handelstagen bei einer:", text(view, "#signal-shares-note"));
            return null;
        });

        // After a restart the window is as it was, although it goes by another id then and the figures come after it.
        EvidenceStatus ready = records.status;
        records.status = new EvidenceStatus(EvidenceStatus.State.WAITING, 0, 0, 0, null, null, "");
        HitRateView again = window("two", 1160, 700);
        fx(() -> {
            records.state(ready);
            return null;
        });
        fx(() -> {
            assertEquals("USA", choice(again, "place").getText());
            assertEquals("nach 20 Tagen", choice(again, "days").getText());
            assertEquals(MACD, table(again).getSelectionModel().getSelectedItem().id());
            // The state of the market can be one in which no share is now; the way to the present one is offered.
            pick(again, "phase", "Gesamtmarkt steigt");
            EmptyState nobody = (EmptyState) shares(again).getPlaceholder();
            assertEquals("Der Gesamtmarkt fällt gerade, in dieser Lage ist jetzt keine Aktie.", nobody.text());
            press(nobody);
            assertEquals("Gesamtmarkt fällt (gerade)", choice(again, "phase").getText());
            return null;
        });
    }

    @Test void aSignalIsFoundByItsNameAndByItsKind() throws Exception {
        HitRateView view = window("one", 1160, 700);
        fx(() -> {
            SearchField search = (SearchField) view.lookup("#hit-rates-search");
            search.setText("hammer");
            assertEquals(List.of(HAMMER, UPSIDE_DOWN), signals(view));
            search.setText("kerzenmuster");
            assertEquals(List.of(HAMMER, UPSIDE_DOWN), signals(view));
            search.setText("gibt es nicht");
            assertEquals(List.of(), signals(view));
            assertTrue(view.lookup("#hit-rates-detail").isVisible(), "what is read stays");
            EmptyState none = (EmptyState) table(view).getPlaceholder();
            assertEquals("Kein Signal heißt hier „gibt es nicht“.", none.text());
            press(none);
            assertEquals(8, signals(view).size());

            @SuppressWarnings("unchecked") MultiChoiceMenu<EvidenceFamily> kinds = (MultiChoiceMenu<EvidenceFamily>) view.lookup("#hit-rates-kinds");
            CheckMenuItem indicators = (CheckMenuItem) kinds.choices().stream().filter(item -> EvidenceFamily.INDICATOR.label().equals(item.getText())).findFirst().orElseThrow();
            indicators.setSelected(true);
            indicators.fire();
            assertEquals(List.of(RSI, MACD), signals(view));
            // Somebody else's card leads to a signal the filter would hide, in the situation and after the days it shows.
            demo.services.find(HitRateDesk.class).orElseThrow().ask(new HitRateDesk.Wish(HAMMER, new Situation(Situation.Market.US, Situation.Trend.DOWN, null), 60));
            return null;
        });
        fx(() -> {
            assertEquals(8, signals(view).size());
            assertEquals(HAMMER, table(view).getSelectionModel().getSelectedItem().id());
            assertEquals("Im Abwärtstrend", choice(view, "trend").getText());
            assertEquals("Nach 60 Handelstagen messbar besser als sonst", text(view, "#evidence-verdict"));
            return null;
        });
    }

    @Test void onlyTheSignalsOfTheShareThatIsLookedAt() throws Exception {
        HitRateView view = window("one", 1160, 700);
        Instrument first = demo.instrument(members.get(0).isin()), quiet = demo.instrument(members.get(20).isin());
        fx(() -> {
            view.selected(first);
            pick(view, "place", first.name());
            assertEquals(List.of(HAMMER, DEAL), signals(view), "both it gave today; the hammer is measured in a downtrend");
            assertEquals("am Di 29.12., Kerzenmuster", table(view).getItems().getFirst().name().below());
            assertEquals("Im Abwärtstrend", choice(view, "trend").getText());
            assertEquals("Gesamtmarkt fällt (gerade)", choice(view, "phase").getText());
            assertTrue(choice(view, "trend").getItems().getFirst().isDisable(), "the share says which trend it is in");
            assertEquals("US-Aktien im Abwärtstrend", text(view, "#evidence-place"), "the narrowest situation with enough cases");
            return null;
        });
        pictures("aktie");
        fx(() -> {
            // Another share in the other windows: its signals now.
            view.selected(quiet);
            assertEquals(List.of(), signals(view));
            EmptyState none = (EmptyState) table(view).getPlaceholder();
            assertEquals(quiet.name() + " hat in den letzten 3 Handelstagen kein Signal gezeigt.", none.text());
            assertFalse(view.lookup("#hit-rates-detail").isVisible());
            press(none);
            assertEquals(8, signals(view).size());
            assertEquals("Alle Märkte", choice(view, "place").getText());
            assertFalse(choice(view, "trend").getItems().getFirst().isDisable());
            return null;
        });
    }

    @Test void beforeAnythingIsMeasuredItSaysWhatItIsDoing() throws Exception {
        EvidenceStatus ready = records.status;
        records.status = new EvidenceStatus(EvidenceStatus.State.MEASURING, 40, 512, 0, null, null, "");
        HitRateView view = window("one", 900, 600);
        fx(() -> {
            EmptyState nothing = (EmptyState) view.lookup("#hit-rates-nothing");
            assertTrue(nothing.isVisible());
            assertFalse(view.lookup("#hit-rates-split").isVisible());
            assertEquals("Die Trefferquoten werden gemessen: 40 von 512 Aktien", nothing.text());
            assertFalse(view.lookup("#evidence-progress").getParent().isVisible(), "and not once more in the toolbar");
            return null;
        });
        pictures("misst");
        fx(() -> {
            press((EmptyState) view.lookup("#hit-rates-nothing"));
            return null;
        });
        fx(() -> {
            EmptyState nothing = (EmptyState) view.lookup("#hit-rates-nothing");
            assertEquals("Die Messung ist angehalten.", nothing.text());
            press(nothing);
            assertEquals(EvidenceStatus.State.MEASURING, records.status.state());
            records.state(ready);
            return null;
        });
        fx(() -> {
            assertFalse(view.lookup("#hit-rates-nothing").isVisible());
            assertEquals(8, signals(view).size());
            // New figures change what is shown by themselves.
            records.record(FLAG, Situation.ANY, 40, Verdict.BETTER, 5, 30);
            records.state(new EvidenceStatus(EvidenceStatus.State.READY, 0, 0, 512, TODAY, Instant.parse("2026-12-30T06:00:00Z"), ""));
            return null;
        });
        assertEquals(FLAG, fx(() -> signals(view).getFirst()));
    }

    /** Upper and lower edge as somebody sees them in the window. */
    private static double[] edges(Node node) {
        var place = node.localToScene(node.getLayoutBounds());
        return new double[] {place.getMinY(), place.getMaxY()};
    }

    @Test void beneathOtherWindowsTheSharesAreSeenWithoutScrolling() throws Exception {
        // As large as a window that shares the desk with others.
        HitRateView view = window("one", 660, 600);
        Thread.sleep(300);
        fx(() -> {
            double[] room = edges(view.lookup("#hit-rates-detail")), list = edges(shares(view));
            assertTrue(list[1] <= room[1] && list[1] - list[0] >= 120, "four shares have room: the list ends at " + list[1] + " of " + room[1] + " and is " + (list[1] - list[0]) + " high");
            assertTrue(edges(view.lookup(".evidence-table"))[0] >= list[1], "the figures come after them");
            return null;
        });
        pictures("niedrig");
        fx(() -> {
            // The line above the list, which says that nobody shows the signal right now, takes nothing away from it.
            table(view).getSelectionModel().select(signals(view).indexOf(MACD));
            return null;
        });
        Thread.sleep(200);
        fx(() -> {
            assertTrue(view.lookup("#signal-shares-note").isVisible());
            double[] list = edges(shares(view));
            assertTrue(list[1] - list[0] >= 120, "is " + (list[1] - list[0]) + " high");
            return null;
        });
        double[] before = fx(() -> edges(shares(view)));
        fx(() -> {
            table(view).getSelectionModel().select(signals(view).indexOf(RSI));
            return null;
        });
        Thread.sleep(200);
        assertEquals(before[1] - before[0], fx(() -> edges(shares(view))[1] - edges(shares(view))[0]), 24, "the list keeps its size from one signal to the next");
        fx(() -> {
            stage.setHeight(1300);
            return null;
        });
        Thread.sleep(300);
        fx(() -> {
            assertTrue(edges(view.lookup(".evidence-table"))[1] <= edges(shares(view))[0], "with more room the record stands in one piece, the shares below it");
            assertTrue(edges(shares(view))[1] <= view.getHeight());
            return null;
        });
        pictures("hoch");
    }

    /** Whether a table could be scrolled sideways, although its columns take no more room than it has. */
    private static boolean sideways(TableView<?> table) {
        return table.lookupAll(".scroll-bar").stream().map(node -> (javafx.scene.control.ScrollBar) node)
                .anyMatch(bar -> bar.getOrientation() == javafx.geometry.Orientation.HORIZONTAL && bar.isVisible());
    }

    @Test void columnsThatHaveNoRoomLeaveNothingBehind() throws Exception {
        // As many as there are in the program, so that the table has an upright bar that takes room from its columns.
        for (int i = 0; i < 180; i++) records.subject("candle/more-" + i, EvidenceFamily.CANDLE_PATTERN, "Kerze " + i, Expectation.HIGHER);
        for (double width : new double[] {1700, 1160, 900, 760, 640, 580}) {
            HitRateView view = window("opened at " + width, width, 600);
            for (double then : new double[] {width, 760, 1160}) {
                fx(() -> {
                    stage.setWidth(then);
                    return null;
                });
                // The columns are put right in the pulse after the window has got its size; on a busy computer that takes a while.
                String wrong = "";
                for (int tries = 0, calm = 0; tries < 60 && calm < 2; tries++) {
                    Thread.sleep(100);
                    wrong = fx(() -> {
                        double taken = table(view).getVisibleLeafColumns().stream().mapToDouble(column -> column.getWidth()).sum();
                        return sideways(table(view)) ? "the signals can be scrolled sideways" : sideways(shares(view)) ? "the shares can be scrolled sideways"
                                : taken > table(view).getWidth() ? "the columns take " + taken + " of " + table(view).getWidth() : "";
                    });
                    calm = wrong.isEmpty() ? calm + 1 : 0;
                }
                assertEquals("", wrong, "in a window " + then + " wide that was opened " + width + " wide");
            }
        }
    }

    @Test void inANarrowWindowEveryChoiceStaysInReach() throws Exception {
        HitRateView view = window("one", 580, 760);
        fx(() -> {
            pick(view, "trend", "Ohne klaren Trend");
            pick(view, "phase", "Gesamtmarkt unentschieden");
            return null;
        });
        Thread.sleep(200);
        fx(() -> {
            for (String id : Set.of("place", "trend", "phase", "days", "kinds")) {
                Node menu = view.lookup("#hit-rates-" + id);
                double right = view.sceneToLocal(menu.localToScene(menu.getBoundsInLocal())).getMaxX();
                assertTrue(menu.isVisible() && right <= view.getWidth(), id + " ends at " + right + " of " + view.getWidth());
            }
            pick(view, "trend", "Jeder Trend");
            pick(view, "phase", "Jede Marktphase");
            return null;
        });
        pictures("schmal");
        fx(() -> {
            stage.setWidth(1700);
            stage.setHeight(900);
            return null;
        });
        Thread.sleep(200);
        pictures("sehr-breit");
    }
}
