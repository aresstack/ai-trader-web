package demo.ui.fx.research.journal;

import com.aresstack.aitrader.adapter.demo.trading.history.HistoryFixtures;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.journal.JournalReason;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The trading journal in the running demo: it is filled by itself, keeps what is written, and finds a costly habit. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class JournalWindowTest {
    private static final int SOLD = 14;

    @TempDir
    Path home;

    @Test
    void theJournalFillsItselfAndKeepsWhatIsWritten() throws Exception {
        String id;
        try (DemoDesk desk = DemoDesk.open(home)) {
            desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.JOURNAL));
            JournalView view = view();
            JournalDesk journal = desk.services().find(JournalDesk.class).orElseThrow();
            String demo = "DEMO-DEPOT-1";
            await("the demo's trades are there", () -> journal.journal().page(demo).filter(page -> page.trades().trades().stream().filter(JournalTrade::closed).count() >= SOLD).isPresent());
            String wanted = journal.journal().page(demo).orElseThrow().trades().trades().stream().filter(JournalTrade::closed).findFirst().orElseThrow().id();
            onFx(() -> {
                journal.show(wanted);
                return null;
            });
            await("they are on the list", () -> onFx(() -> {
                return wanted.equals(view.detail().shown() == null ? "" : view.detail().shown().id()) && trades(view).getItems().stream().filter(JournalTrade::closed).count() >= SOLD;
            }));
            assertTrue(onFx(() -> !view.lookupAll(".habit-row").isEmpty()), "a habit is found");
            await("the chart has its candles", () -> onFx(() -> view.detail().chart().filled()));
            String journalPanel = desk.workspace().state().panels().stream().filter(one -> one.kind() == PanelKind.JOURNAL).findFirst().orElseThrow().panelId();
            String read = desk.call("view_read", Map.of("panel", journalPanel));
            assertTrue(read.contains("trade-0") && read.contains("Kauf von "), read);
            assertTrue(desk.call("view_point", Map.of("panel", journalPanel, "target", "trade-0")).startsWith("Hervorgehoben: "));
            Thread.sleep(700);
            desk.shot("journal-small");
            onFx(() -> {
                desk.stage().setWidth(1700);
                desk.stage().setHeight(1000);
                return null;
            });
            String panel = desk.workspace().state().panels().stream().filter(one -> one.kind() == PanelKind.JOURNAL).findFirst().orElseThrow().panelId();
            desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
            Thread.sleep(500);
            desk.shot("journal-metal");
            onFx(() -> {
                ThemeManager.get().select(Theme.DARK);
                return null;
            });
            Thread.sleep(400);
            desk.shot("journal-dark");
            onFx(() -> {
                ((ButtonBase) view.lookup("#journal-compare")).fire();
                return null;
            });
            Thread.sleep(300);
            desk.shot("journal-compare");
            onFx(() -> {
                ((ButtonBase) view.lookup("#journal-compare")).fire();
                return null;
            });
            JournalTrade first = onFx(() -> view.detail().shown());
            id = first.id();
            onFx(() -> {
                TextArea why = (TextArea) view.lookup("#journal-why");
                why.setText("Ausbruch über die alte Spitze");
                return null;
            });
            await("the sentence is kept by itself", () -> journal.journal().trade(id).filter(trade -> trade.why().startsWith("Ausbruch")).isPresent());
            assertEquals(JournalReason.BREAKOUT, journal.journal().trade(id).orElseThrow().reason());

            String told = desk.call("journal_read", Map.of("count", 3));
            assertTrue(told.contains("Trefferquote") && told.contains("ECHTES GELD") || told.contains("ÜBUNG"), told);
            assertTrue(told.contains("Ausbruch über die alte Spitze"), told);
            desk.call("journal_note", Map.of("trade", id, "lesson", "Geduld hat sich gelohnt"));
            assertEquals("Geduld hat sich gelohnt", journal.journal().trade(id).orElseThrow().note().lesson());
            await("the window shows it", () -> onFx(() -> ((TextArea) view.lookup("#journal-lesson")).getText().startsWith("Geduld")));

            // A file of the bank is looked at first and taken over only with a click.
            int books = journal.journal().pages().size();
            onFx(() -> {
                view.read("umsaetze.csv", HistoryFixtures.windows(HistoryFixtures.turnoverOverview()));
                return null;
            });
            await("it says what is new", () -> onFx(() -> notice(view).contains("gefunden")));
            assertEquals(books, journal.journal().pages().size());
            onFx(() -> {
                view.lookup("#journal-notice").lookupAll(".quiet-link").stream().map(ButtonBase.class::cast).filter(link -> link.getText().equals("Übernehmen")).findFirst().orElseThrow().fire();
                return null;
            });
            await("the old depot has a page", () -> journal.journal().pages().stream().anyMatch(page -> page.book().id().contains(HistoryFixtures.DEPOT)));
        }
        assertTrue(written().contains("Geduld"), "written down");
    }

    private String written() throws Exception {
        try (var files = Files.walk(home)) {
            return Files.readString(files.filter(file -> file.endsWith(Path.of("journal", "journal.json"))).findFirst().orElseThrow());
        }
    }

    private static JournalView view() throws Exception {
        await("the journal is open", () -> onFx(() -> control("journal-view", JournalView.class).isPresent()));
        return onFx(() -> control("journal-view", JournalView.class).orElseThrow());
    }

    @SuppressWarnings("unchecked")
    private static TableView<JournalTrade> trades(JournalView view) {
        Node table = view.lookup("#journal-trades");
        return table == null ? new TableView<>() : (TableView<JournalTrade>) table;
    }

    private static String notice(JournalView view) {
        return ((HBox) view.lookup("#journal-notice")).getChildren().stream().filter(Label.class::isInstance).map(Label.class::cast).map(Label::getText).findFirst().orElse("");
    }
}
