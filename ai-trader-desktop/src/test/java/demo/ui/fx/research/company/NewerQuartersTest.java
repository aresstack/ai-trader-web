package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.CompanySettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.research.company.ListUser.click;
import static demo.ui.fx.research.company.ListUser.cut;
import static demo.ui.fx.research.company.ListUser.row;
import static demo.ui.fx.research.company.ListUser.texts;
import static demo.ui.fx.research.company.ListUser.unfolded;
import static org.junit.jupiter.api.Assertions.*;

/** In late November the American companies of the demo have reported three quarters since their last whole year. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class NewerQuartersTest {
    @TempDir static Path home;
    private static DemoDesk desk;

    @BeforeAll static void start() throws Exception {
        desk = DemoDesk.open(home, "2026-11-20T15:00:00Z");
    }

    @AfterAll static void stop() throws Exception {
        desk.close();
    }

    private static String balance(String security) throws Exception {
        String panel = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.COMPANY, desk.instrument(security), null));
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        desk.run(new WorkspaceCommand.ConfigureCompany(panel, CompanyTab.BALANCE));
        await("the figures", () -> onFx(() -> table(panel) != null && texts(table(panel)).contains("Umsatz")));
        return panel;
    }

    private static Parent window(String panel) {
        return (Parent) desk.stage().getScene().getRoot().lookup("#company-" + panel);
    }

    private static Node table(String panel) {
        return window(panel) == null ? null : window(panel).lookup("#company-balance-table");
    }

    /** The columns by their names, the newest first, as far as the window is wide enough for them. */
    private static List<String> columns(String panel) throws Exception {
        return onFx(() -> window(panel).lookup("#company-balance").lookupAll(".year").stream().filter(Node::isVisible).map(name -> ((Label) name).getText()).toList());
    }

    private static ChoiceMenu<?> span(String panel) {
        return (ChoiceMenu<?>) window(panel).lookup("#company-balance-span");
    }

    private static void choose(String panel, String span) throws Exception {
        onFx(() -> {
            span(panel).getItems().stream().filter(item -> span.equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    private static CompanySettings remembered(String panel) throws Exception {
        return onFx(() -> (CompanySettings) desk.workspace().state().panel(panel).orElseThrow().settings());
    }

    private static List<String> values(String panel, String row) throws Exception {
        return onFx(() -> texts(row(table(panel), row).lookup(".fold-line")));
    }

    @Test void theLastTwelveMonthsStandBeforeTheLastWholeYear() throws Exception {
        String panel = balance("DEMO-ARVX");
        assertEquals(List.of("12 Monate", "2025", "2024"), columns(panel).subList(0, 3));
        assertTrue(onFx(() -> texts(window(panel).lookup("#company-balance"))).stream().anyMatch(text -> text.startsWith("Letztes Quartal: Umsatz")), "how the last quarter was stands below the answer");
        assertFalse(values(panel, "KGV").get(1).equals("–"), "the price of today: " + values(panel, "KGV"));
        Node list = onFx(() -> table(panel));
        click(list, "Umsatz");
        List<String> open = onFx(() -> texts(unfolded(list).getFirst()));
        assertTrue(open.stream().anyMatch(text -> text.startsWith("2025 gegenüber 2024: ")), open.toString());
        assertTrue(onFx(() -> texts(row(list, "Marktkapitalisierung"))).stream().anyMatch(text -> text.endsWith("Mrd.") || text.endsWith("Bio.")));
        assertTrue(onFx(() -> row(list, "Marktkapitalisierung").lookupAll(".year-bars .bar").isEmpty()), "one value alone is no course of time");
        assertFalse(onFx(() -> row(list, "Umsatz").lookupAll(".year-bars .bar").isEmpty()));
        desk.run(new WorkspaceCommand.ClosePanel(panel));
    }

    @Test void theUserChoosesTheQuartersAndTheWindowRemembersIt() throws Exception {
        String panel = balance("DEMO-ARVX");
        choose(panel, "Quartale");
        await("quarters", () -> columns(panel).getFirst().startsWith("Q"));
        List<String> quarters = columns(panel);
        assertEquals(8, quarters.size(), quarters.toString());
        assertEquals(quarters.getFirst().substring(0, 2), quarters.get(4).substring(0, 2), "each one stands beside its own year before");
        assertTrue(remembered(panel).quarters());
        Node list = onFx(() -> table(panel));
        assertTrue(onFx(() -> texts(list)).contains("Gewinn nach Steuern"));
        click(list, "Umsatz");
        List<String> open = onFx(() -> texts(unfolded(list).getFirst()));
        assertTrue(open.stream().anyMatch(text -> text.startsWith(quarters.getFirst() + " gegenüber " + quarters.get(4) + ": ")), open.toString());

        // Another tab and back, then another share: the choice stays with the window.
        desk.run(new WorkspaceCommand.ConfigureCompany(panel, CompanyTab.PROFILE));
        desk.run(new WorkspaceCommand.ConfigureCompany(panel, CompanyTab.BALANCE));
        assertTrue(remembered(panel).quarters());
        assertTrue(columns(panel).getFirst().startsWith("Q"));
        choose(panel, "Jahre");
        await("years", () -> columns(panel).getFirst().equals("12 Monate"));
        assertFalse(remembered(panel).quarters());
        desk.run(new WorkspaceCommand.ClosePanel(panel));
    }

    @Test void aCompanyThatReportsOnceAYearOffersNoQuarters() throws Exception {
        String panel = balance("DEMO-A");
        assertFalse(onFx(() -> span(panel).isVisible()), "a choice without a second side is none");
        assertEquals("2025", columns(panel).getFirst());
        assertTrue(onFx(() -> texts(window(panel).lookup("#company-balance"))).stream().noneMatch(text -> text.startsWith("Letztes Quartal")));
        desk.run(new WorkspaceCommand.ClosePanel(panel));
    }

    @Test void nothingIsCutInTheNarrowColumnAtTheSide() throws Exception {
        String panel = balance("DEMO-ARVX");
        desk.run(new WorkspaceCommand.MaximizePanel(panel, false));
        desk.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(20, 20, 320, 620)));
        List<String> cut = new ArrayList<>();
        for (String span : List.of("Jahre", "Quartale")) {
            choose(panel, span);
            await(span, () -> columns(panel).getFirst().startsWith(span.equals("Jahre") ? "12" : "Q") && columns(panel).size() < 4);
            if (span.equals("Quartale")) {
                List<String> both = columns(panel);
                assertEquals(both.getFirst().substring(0, 2), both.getLast().substring(0, 2), "the same quarter a year before is the last one to leave: " + both);
            }
            Thread.sleep(300);
            desk.shot("company-side-" + span.toLowerCase(java.util.Locale.ROOT) + ".png");
            cut.addAll(cut(window(panel)));
        }
        assertEquals(List.of(), cut);
        desk.run(new WorkspaceCommand.ClosePanel(panel));
    }

    @Test void anAdvisorReadsAndChoosesTheQuarters() throws Exception {
        String panel = balance("DEMO-ARVX");
        String years = desk.call("view_read", Map.of("panel", panel));
        assertTrue(years.contains("letzte 12 Monate") && years.contains("Letztes Quartal: Umsatz"), years);
        String set = desk.call("view_set", Map.of("panel", panel, "setting", "Jahre oder Quartale", "value", "Quartale"));
        await(set, () -> columns(panel).getFirst().startsWith("Q"));
        String read = desk.call("view_read", Map.of("panel", panel));
        assertTrue(read.contains("Umsatz in $: " + columns(panel).getFirst() + " "), read);
        desk.run(new WorkspaceCommand.ClosePanel(panel));
    }

    @Test void thePageSaysHowTheLastQuarterWas() throws Exception {
        String panel = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.STOCK_BRIEFING, desk.instrument("DEMO-ARVX"), null));
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        await("the card about the business", () -> onFx(() -> {
            Node page = desk.stage().getScene().getRoot().lookup("#briefing-" + panel);
            Node card = page == null ? null : page.lookup("#briefing-card-business");
            return card != null && texts(card).stream().anyMatch(text -> text.startsWith("Letztes Quartal: Umsatz"));
        }));
        Labeled line = onFx(() -> (Labeled) desk.stage().getScene().getRoot().lookup("#briefing-card-business").lookupAll(".small").stream()
                .filter(node -> node instanceof Labeled label && label.getText().startsWith("Letztes Quartal")).findFirst().orElseThrow());
        assertTrue(onFx(() -> line.getTooltip().getText()).contains("Quartal des Geschäftsjahres 2026"), "which quarter it is stands in the tooltip");
        desk.run(new WorkspaceCommand.ClosePanel(panel));
    }
}
