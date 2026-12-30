package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.insider.InsiderChoice;
import com.aresstack.aitrader.application.insider.InsiderColumn;
import com.aresstack.aitrader.application.insider.InsiderPeriod;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.research.company.ListUser.click;
import static demo.ui.fx.research.company.ListUser.cut;
import static demo.ui.fx.research.company.ListUser.key;
import static demo.ui.fx.research.company.ListUser.names;
import static demo.ui.fx.research.company.ListUser.offered;
import static demo.ui.fx.research.company.ListUser.row;
import static demo.ui.fx.research.company.ListUser.texts;
import static demo.ui.fx.research.company.ListUser.unfolded;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window "Insidergeschäfte" in the running program, used with the mouse, with the keyboard and by an advisor. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class InsiderWindowTest {
    private static final Instant NOW = Instant.parse("2026-03-02T15:00:00Z");
    @TempDir static Path home;
    private static DemoDesk desk;

    private final List<String> opened = new ArrayList<>();

    @BeforeAll static void start() throws Exception {
        desk = DemoDesk.open(home, NOW.toString());
    }

    @AfterAll static void stop() throws Exception {
        desk.close();
    }

    /** Every test begins with the usual view, for a window begins with the one chosen last. */
    @AfterEach void shut() throws Exception {
        for (String panel : opened) {
            if (onFx(() -> desk.workspace().state().panel(panel).isEmpty())) continue;
            if (onFx(() -> window(panel).lookup("#insider-period") != null)) {
                choose(panel, "insider-period", InsiderPeriod.QUARTER.label());
                choose(panel, "insider-choice", InsiderChoice.TRADES.label());
                choose(panel, "insider-sorting", InsiderColumn.DATE.label());
            }
            desk.run(new WorkspaceCommand.ClosePanel(panel));
        }
    }

    // ── The user ──────────────────────────────────────────────

    private String open(Instrument security) throws Exception {
        String panel = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.INSIDER_TRADES, security, null));
        opened.add(panel);
        desk.run(new WorkspaceCommand.MoveTool(panel, ToolArrangement.CENTER, 0));
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        return panel;
    }

    private String open(String security) throws Exception {
        return open(desk.instrument(security));
    }

    private static Parent window(String panel) {
        return (Parent) desk.stage().getScene().getRoot().lookup("#insiders-" + panel);
    }

    private static Node part(String panel, String id) throws Exception {
        await(id, () -> onFx(() -> window(panel) != null && window(panel).lookup("#" + id) != null));
        return onFx(() -> window(panel).lookup("#" + id));
    }

    /** Waits until the window says this, wherever. */
    private static void says(String panel, String text) throws Exception {
        await("the window says " + text, () -> onFx(() -> texts(window(panel)).stream().anyMatch(line -> plain(line).contains(text))));
    }

    private static String plain(String text) {
        return text.replace('\u00a0', ' ');
    }

    private static String summary(String panel) throws Exception {
        return plain(onFx(() -> texts(window(panel).lookup("#insider-summary")).getFirst()));
    }

    private static void choose(String panel, String menu, String entry) throws Exception {
        onFx(() -> {
            ((ChoiceMenu<?>) window(panel).lookup("#" + menu)).getItems().stream().filter(item -> item.getText().equals(entry)).findFirst().orElseThrow(() -> new AssertionError("no " + entry)).fire();
            return null;
        });
    }

    private static String chosen(String panel, String menu) throws Exception {
        return onFx(() -> ((ChoiceMenu<?>) window(panel).lookup("#" + menu)).getText());
    }

    // ── What the user sees and does ───────────────────────────

    @Test void oneSentenceAnswersAndARowExplainsItself() throws Exception {
        String panel = open("DEMO-ARVX");
        Node list = part(panel, "insider-deals");
        says(panel, "Example Robert");
        assertTrue(summary(panel).matches("In 90 Tagen haben 3 Insider für zusammen .* gekauft, einer hat für .* verkauft\\. Ein Verkauf ist angekündigt\\."), summary(panel));
        assertEquals(List.of("Henry T. Mockup", "Example Robert", "Tester Claire", "Sample Alice M", "Placeholder Partners LP / Pattern David"), names(list), "the newest first, without pay and taxes");
        assertTrue(onFx(() -> texts(window(panel).lookup("#insider-rest"))).contains("3 weitere Meldungen: Aktien erhalten, Optionen eingelöst, Steuern bezahlt"));

        click(list, "Example Robert");
        List<String> details = onFx(() -> texts(row(list, "Example Robert")));
        assertTrue(details.containsAll(List.of("Freiwillig gekauft und mit eigenem Geld bezahlt.", "Finanzvorstand (EVP and Chief Financial Officer)", "Gehandelt", "25. Februar", "27. Februar, 2 Tage später",
                "Weitere Geschäfte von Example Robert", "Verkauf")), details.toString());
        assertTrue(details.stream().anyMatch(text -> text.matches("[\\d.]+ Aktien zu durchschnittlich .* \\$, zusammen .* \\$, in 3 Teilen zu .* bis .* \\$")), details.toString());
        assertTrue(details.stream().anyMatch(text -> text.matches("[\\d.]+ Aktien, .* % mehr als vorher")), details.toString());
        desk.shot("insider-open.png");
        click(list, "Henry T. Mockup");
        assertEquals(1, onFx(() -> unfolded(list).size()), "one row is open at a time");
        details = onFx(() -> texts(row(list, "Henry T. Mockup")));
        assertTrue(details.containsAll(List.of("Angekündigt", "27. Februar", "Geplant für", "5. März")), details.toString());
        assertFalse(details.contains("Gehandelt"), "nothing has been sold yet");
    }

    @Test void thePeriodAndTheChoiceDecideWhatIsListedAndAreKept() throws Exception {
        String panel = open("DEMO-ARVX");
        Node list = part(panel, "insider-deals");
        says(panel, "Example Robert");
        click(onFx(() -> window(panel).lookup("#insider-all")));
        assertEquals(InsiderChoice.ALL.label(), chosen(panel, "insider-choice"));
        assertEquals(8, names(list).size());
        assertFalse(onFx(() -> window(panel).lookup("#insider-rest").isVisible()), "nothing is left out any more");
        assertTrue(onFx(() -> texts(row(list, "Steuern bezahlt"))).contains("Sample Alice M"));

        choose(panel, "insider-choice", InsiderChoice.PURCHASES.label());
        choose(panel, "insider-period", InsiderPeriod.YEAR.label());
        assertEquals(List.of("Example Robert", "Tester Claire", "Placeholder Partners LP / Pattern David", "Tester Claire"), names(list));
        assertTrue(summary(panel).startsWith("In einem Jahr haben 3 Insider"), summary(panel));

        // The next window, and the next start, begin with what was chosen last.
        String next = open("DEMO-LMOD");
        says(next, "Example Robert");
        assertEquals(InsiderPeriod.YEAR.label(), chosen(next, "insider-period"));
        await("the choice is stored", () -> {
            String kept = Files.readString(home.resolve("research").resolve("briefing").resolve("insiders.json"));
            return kept.contains(InsiderPeriod.YEAR.name()) && kept.contains(InsiderChoice.PURCHASES.name());
        });
    }

    @Test void whereNothingHappenedTheNextLongerPeriodIsOneClickAway() throws Exception {
        String panel = open("DEMO-LMOD");
        says(panel, "In 90 Tagen hat kein Insider gekauft oder verkauft.");
        assertEquals(List.of(), names(part(panel, "insider-deals")));
        assertFalse(onFx(() -> window(panel).lookup("#sort-date").getParent().isVisible()), "no names of columns over nothing");
        assertEquals("1 Jahr ansehen", onFx(() -> texts(window(panel).lookup("#insider-wider")).getFirst()));
        desk.shot("insider-quiet.png");
        click(onFx(() -> window(panel).lookup("#insider-wider")));
        assertEquals(List.of("Example Robert"), names(part(panel, "insider-deals")));
        assertEquals("In einem Jahr hat ein Insider für " + summary(panel).replaceAll(".* für (.*) gekauft.*", "$1") + " gekauft, niemand hat verkauft.", summary(panel));
    }

    @Test void everyColumnSortsAndTheKeyboardOpens() throws Exception {
        String panel = open("DEMO-ARVX");
        Node list = part(panel, "insider-deals");
        says(panel, "Example Robert");
        click(onFx(() -> window(panel).lookup("#sort-value")));
        assertEquals(List.of("Placeholder Partners LP / Pattern David", "Sample Alice M", "Henry T. Mockup", "Example Robert", "Tester Claire"), names(list));
        click(onFx(() -> window(panel).lookup("#sort-value")));
        assertEquals("Tester Claire", names(list).getFirst(), "the other way round");
        click(onFx(() -> window(panel).lookup("#sort-kind")));
        assertEquals(List.of("Example Robert", "Tester Claire", "Placeholder Partners LP / Pattern David"), names(list).subList(0, 3), "purchases say most");
        onFx(() -> {
            list.requestFocus();
            return null;
        });
        key(list, KeyCode.DOWN);
        key(list, KeyCode.ENTER);
        assertEquals("Example Robert", onFx(() -> texts(unfolded(list).getFirst().lookup(".list-name")).getFirst()));
        click(onFx(() -> window(panel).lookup("#sort-date")));
        assertEquals("Example Robert", onFx(() -> texts(unfolded(list).getFirst().lookup(".list-name")).getFirst()), "the open row goes along");
    }

    @Test void nothingIsCutInTheNarrowColumnAtTheSide() throws Exception {
        String panel = open("DEMO-ARVX");
        Node list = part(panel, "insider-deals");
        says(panel, "Example Robert");
        desk.run(new WorkspaceCommand.MaximizePanel(panel, false));
        desk.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(20, 20, 320, 700)));
        await("two lines instead of columns", () -> onFx(() -> !window(panel).lookup("#sort-date").getParent().isVisible() && row(list, "Tester Claire").lookup(".insider-line").getBoundsInParent().getHeight() > 36));
        Thread.sleep(300);
        assertEquals(List.of("Placeholder Partners LP / Pattern David"), cut(window(panel)), "only a very long name gives way, never a number");
        for (String name : List.of("Example Robert", "Henry T. Mockup", "Sample Alice M")) {
            click(list, name);
            Thread.sleep(200);
            assertEquals(List.of("Placeholder Partners LP / Pattern David"), cut(window(panel)), name);
        }
        desk.shot("insider-side.png");
        choose(panel, "insider-choice", InsiderChoice.ALL.label());
        choose(panel, "insider-sorting", InsiderColumn.SINCE.label());
        Thread.sleep(300);
        assertEquals(List.of("Placeholder Partners LP / Pattern David"), cut(window(panel)));
        assertTrue(onFx(() -> texts(row(list, "Tester Claire"))).contains("seitdem"), "the line shows what it is sorted by");
        desk.shot("insider-side-since.png");
    }

    @Test void anIndexAndAFundSayWhereInsidersAreAndAWarrantShowsThoseOfItsShare() throws Exception {
        says(open("DEMO-IX"), "Ein Index hat keine Insider. Die gibt es bei den Aktien darin.");
        says(open("DEMO-ETF1"), "Ein Fonds hat keine Insider. Die gibt es bei den Aktien darin.");
        String warrant = open("DEMO-TL1");
        says(warrant, "Beispiel, Bernd");
        assertTrue(summary(warrant).contains("€"), summary(warrant));
    }

    // ── Other answers of the source ───────────────────────────

    /** A company whose insiders buy every twenty days; two reports are handed out at a time. */
    private static final class Portions implements InsiderTradesPort {
        private final int reports;

        private Portions(int reports) {
            this.reports = reports;
        }

        @Override public String provider() {
            return "test";
        }

        @Override public String label() {
            return "Testquelle";
        }

        @Override public List<InsiderTransaction> load(String symbol, Set<String> known) {
            if (reports < 0) throw new IllegalStateException("Die Quelle antwortet nicht.");
            LocalDate today = LocalDate.of(2026, 3, 2);
            return IntStream.rangeClosed(1, reports).filter(number -> !known.contains("F" + number)).limit(2).mapToObj(number -> new InsiderTransaction("F" + number, 1, symbol, "Test Person " + number, "P" + number,
                    "Director", InsiderTransactionType.PURCHASE, "P", BigDecimal.TEN, new BigDecimal("20"), null, "USD", null, today.minusDays(number * 20L),
                    today.minusDays(number * 20L).atTime(20, 0).toInstant(ZoneOffset.UTC), "", false, null, false)).toList();
        }
    }

    private interface Look {
        void at(String panel) throws Exception;
    }

    /** Opens a security while the program has another source of reports, and gives it its own one back. */
    private void with(InsiderTradesPort source, SymbolMatch symbol, String isin, Look look) throws Exception {
        InsiderTrades own = desk.services().find(InsiderTrades.class).orElseThrow();
        desk.services().provide(InsiderTrades.class, new InsiderTrades(source, null, instrument -> symbol, Clock.fixed(NOW, ZoneOffset.UTC), null));
        try {
            look.at(open(new Instrument("DEMO-T" + isin, "Demo Unbekannt", "Demo Nasdaq", "USD", isin, "", BigDecimal.ONE, List.of("NASDAQ"), "DMOU", "Aktie")));
        } finally {
            desk.services().provide(InsiderTrades.class, own);
        }
    }

    @Test void olderReportsComeByThemselves() throws Exception {
        with(new Portions(12), new SymbolMatch("DMOU", true, ""), "US0DEMO00011", panel -> {
            says(panel, "Test Person 4");
            says(panel, "In 90 Tagen haben 4 Insider");
            assertEquals(4, names(part(panel, "insider-deals")).size());
            choose(panel, "insider-period", InsiderPeriod.YEAR.label());
            says(panel, "In einem Jahr haben 12 Insider");
            await("the last line is quiet again", () -> onFx(() -> texts(window(panel)).stream().noneMatch(text -> text.contains("werden geladen"))));
        });
    }

    @Test void whyThereIsNothingAndWhatHelps() throws Exception {
        with(new Portions(0), SymbolMatch.none("Für diese Aktie ist kein US-Kürzel bekannt."), "US0DEMO00029", panel -> {
            says(panel, "Unter welchem Kürzel wird diese Aktie in den USA gehandelt?");
            says(panel, "Eintragen");
        });
        with(new Portions(0), SymbolMatch.none(""), "DE0DEMO00037", panel -> {
            says(panel, "Deutsche Firmen melden Geschäfte ihrer Insider der BaFin.");
            says(panel, "BaFin öffnen");
        });
        with(new Portions(0), SymbolMatch.none(""), "FR0DEMO00045", panel -> says(panel, "Diese Firma meldet Geschäfte ihrer Insider in ihrem eigenen Land."));
        with(new Portions(0), new SymbolMatch("DMOU", true, ""), "US0DEMO00052", panel -> says(panel, "Im letzten Jahr hat kein Insider dieser Firma etwas gemeldet."));
        with(new Portions(-1), new SymbolMatch("DMOU", true, ""), "US0DEMO00060", panel -> {
            says(panel, "Die Meldungen sind gerade nicht zu bekommen.");
            says(panel, "Noch einmal");
        });
    }

    // ── Everywhere the same ───────────────────────────────────

    @Test void aRightClickOffersAnAlarmForTheNextPurchase() throws Exception {
        String panel = open("DEMO-ARVX");
        says(panel, "Example Robert");
        List<String> entries = offered(onFx(() -> row(window(panel).lookup("#insider-deals"), "Example Robert").lookup(".fold-line")));
        assertTrue(entries.contains("Alarm bei Insiderkauf"), entries.toString());
    }

    @Test void anAdvisorReadsTheDealsSetsThePeriodAndPointsAtARow() throws Exception {
        String panel = open("DEMO-ARVX");
        says(panel, "Example Robert");
        String read = plain(desk.call("view_read", Map.of("panel", panel)));
        assertTrue(read.contains("In 90 Tagen haben 3 Insider") && read.contains("Zeitraum = 90 Tage") && read.contains("Welche Meldungen = Käufe und Verkäufe"), read);
        assertTrue(read.contains("Example Robert, Finanzvorstand: Kauf am 25. Februar, gemeldet am 27. Februar"), read);
        String pointed = desk.call("view_point", Map.of("panel", panel, "target", "Example Robert, 25.02.26"));
        assertTrue(pointed.startsWith("Hervorgehoben: "), pointed);
        Thread.sleep(400);
        assertTrue(onFx(() -> Spotlight.get().bounds() != null), "the row is framed");
        desk.shot("insider-pointed.png");
        desk.call("view_point_end", Map.of());
        desk.call("view_set", Map.of("panel", panel, "setting", "Zeitraum", "value", "1 Jahr"));
        says(panel, "In einem Jahr haben");
        Files.writeString(Path.of("build", "ui-preview", "insider-read.txt").toAbsolutePath(), read);
    }
}
