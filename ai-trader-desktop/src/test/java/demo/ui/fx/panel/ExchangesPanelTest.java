package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.VenueOffer;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.ui.TableColumns;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.panel.QuoteBench.ABROAD;
import static demo.ui.fx.panel.QuoteBench.INDEX;
import static demo.ui.fx.panel.QuoteBench.LOCAL;
import static demo.ui.fx.panel.QuoteBench.MORNING;
import static demo.ui.fx.panel.QuoteBench.SHARE;
import static demo.ui.fx.panel.QuoteBench.XETRA;
import static demo.ui.fx.panel.QuoteBench.await;
import static demo.ui.fx.panel.QuoteBench.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Where the order costs the least, on an invented market: what the window says, what stays while it loads, what fits. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ExchangesPanelTest {
    private QuoteBench bench;

    @BeforeEach void open() throws Exception {
        bench = QuoteBench.open(QuoteBench.fees(Map.of("ETR", "9.90", "STU", "4.90", "NYSE", "24.90")));
        bench.show(PanelKind.EXCHANGES, state -> new ExchangesPanel(state, bench.context, bench.workspace), 820, 300);
    }

    @AfterEach void close() throws Exception {
        bench.close();
    }

    @Test void theCheapestVenueIsNamedWithWhatTheOrderComesToThere() throws Exception {
        assertEquals("Noch kein Wert gewählt.", onFx(() -> bench.empty().text()));
        onFx(() -> { bench.panel.selectionChanged(new Selection(SHARE, XETRA)); return null; });
        assertTrue(onFx(() -> bench.empty().text()).startsWith("Kurse aller Handelsplätze gibt es, sobald du"), () -> bench.empty().text());
        // The way out stands right there, and the question can be put already.
        onFx(() -> { bench.find(".empty-action", Button.class).fire(); return null; });
        prices();
        bench.choose("#venue-unit", "Stück");
        bench.type("#venue-amount", "100");
        await("the answer", () -> bench.text("#venue-answer-amount").equals("10.184,90 €"));
        assertEquals("Demo Stuttgart", onFx(() -> bench.text("#venue-answer-venue")));
        assertEquals("Am günstigsten bei", onFx(() -> bench.text("#venue-answer-lead")));
        String facts = onFx(() -> bench.text("#venue-answer-facts"));
        assertTrue(facts.startsWith("100 Stück zu 101,80 € inklusive 4,90 € Gebühr"), facts);
        assertTrue(facts.contains("35,00 € günstiger als bei Demo Xetra"), facts);
        assertEquals(List.of("Demo Stuttgart", "Demo Xetra", "Demo New York"), onFx(() -> cells("venue")));
        assertEquals(List.of("10.184,90 €", "10.219,90 €"), onFx(() -> cells("total").subList(0, 2)));
        assertEquals("+35,00 €", onFx(() -> cells("behind").get(1)));
        bench.shot("venues-820.png");

        // A sale goes where most arrives, with the bid and the fee of the venue.
        bench.choose("#venue-side", "Verkaufen");
        await("the sale", () -> bench.text("#venue-answer-lead").equals("Am meisten bringt"));
        assertEquals("Demo Xetra", onFx(() -> bench.text("#venue-answer-venue")), "its higher bid is worth more than its higher fee");
        assertEquals("10.180,10 €", onFx(() -> bench.text("#venue-answer-amount")));
        assertEquals("Erlös", onFx(() -> table().getColumns().get(1).getText()));
    }

    @Test void theVenuesStayReadableAndSurviveAReload() throws Exception {
        bench.connect();
        onFx(() -> { bench.panel.selectionChanged(new Selection(SHARE, XETRA)); return null; });
        prices();
        await("the answer", () -> bench.text("#venue-answer-venue").equals("Demo Stuttgart"));
        bench.width(400);
        await("unimportant columns leave", () -> table().getVisibleLeafColumns().size() < 6);
        assertTrue(onFx(() -> table().getVisibleLeafColumns().stream().map(column -> column.getId()).toList()).containsAll(List.of("venue", "total")));
        assertEquals(10, onFx(() -> TableColumns.on(table()).wanted().size()), "what has left is still wanted");
        assertTrue(onFx(() -> table().getVisibleLeafColumns().stream().mapToDouble(column -> column.getWidth()).sum() <= table().getWidth()));
        Thread.sleep(150);
        bench.shot("venues-400.png");
        bench.width(900);

        // Loading again keeps the venues with their last prices until each has sent a new one.
        onFx(() -> { bench.panel.refresh(); return null; });
        assertEquals(3, onFx(() -> table().getItems().size()));
        bench.quote(LOCAL, "101.40", "101.60");
        await("the new price beside the old ones", () -> cells("ask").contains("101,60") && cells("ask").contains("102,10"));
        assertFalse(onFx(bench::greyed));
        assertEquals("Demo Stuttgart", onFx(() -> bench.text("#venue-answer-venue")));
        assertEquals("alter Kurs", onFx(() -> cells("behind").get(cells("venue").indexOf("Demo Xetra"))));

        // Only what can be had now: the others are hidden, not gone, and the window says so.
        CheckMenuItem only = (CheckMenuItem) onFx(() -> bench.panel.options().getFirst());
        tick(only, true);
        await("only the current one", () -> cells("venue").equals(List.of("Demo Stuttgart")));
        assertTrue(onFx(() -> bench.text(".panel-status")).endsWith("2 Plätze ohne aktuellen Kurs ausgeblendet"), () -> bench.text(".panel-status"));
        tick(only, false);
        await("all again", () -> table().getItems().size() == 3);
    }

    @Test void aPriceGrowsOldWithoutAWordFromTheVenue() throws Exception {
        bench.connect();
        onFx(() -> { bench.panel.selectionChanged(new Selection(SHARE, XETRA)); return null; });
        prices();
        await("the answer", () -> bench.text("#venue-answer-venue").equals("Demo Stuttgart"));
        bench.time(MORNING.plus(Duration.ofMinutes(25)));
        bench.quote(XETRA, "101.90", "102.10");
        await("the venue that still sends prices", () -> bench.text("#venue-answer-venue").equals("Demo Xetra"));
        assertEquals("alter Kurs", onFx(() -> cells("behind").get(cells("venue").indexOf("Demo Stuttgart"))));
    }

    @Test void anIndexLeadsToTheProductsOnIt() throws Exception {
        bench.connect();
        bench.venues.put(INDEX.id(), List.of(new Listing(new ListingId("DEMO-X.IX"), INDEX.id(), "IX", "Demo Indizes", "", BigDecimal.ONE)));
        onFx(() -> { bench.panel.selectionChanged(new Selection(INDEX, null)); return null; });
        await("why there is no answer", () -> bench.text("#venue-answer-facts").equals("Einen Index kann man nicht kaufen, nur Produkte darauf."));
        assertTrue(onFx(() -> List.of("#venue-side", "#venue-amount", "#venue-unit").stream().allMatch(part -> bench.panel.node().lookup(part).isDisabled())), "there is nothing to ask");
        assertEquals("", onFx(() -> cells("behind").getFirst()), "no price is missing where nobody trades");
        assertEquals("Optionsscheine", onFx(() -> bench.text("#venue-answer-way")));
        bench.shot("venues-index.png");
        assertEquals(PanelKind.WARRANTS, products(".venue-answer-way"));

        // Whoever trades knock-outs finds them among the certificates.
        TraderProfiles trader = new TraderProfiles(new TraderProfiles.Store() {
            @Override public Optional<TraderProfile> load() { return Optional.of(TraderProfile.standard().withPreferred(TraderProfile.Product.KNOCK_OUT)); }
            @Override public void save(TraderProfile profile) { }
        }, Runnable::run);
        bench.services.provide(TraderProfiles.class, trader);
        onFx(() -> { bench.panel.refresh(); return null; });
        await("the other kind", () -> bench.text("#venue-answer-way").equals("Zertifikate"));
        assertEquals(PanelKind.CERTIFICATES, products(".venue-answer-way"));

        // A share can be bought again.
        onFx(() -> { bench.panel.selectionChanged(new Selection(SHARE, XETRA)); return null; });
        prices();
        await("the answer", () -> bench.text("#venue-answer-venue").equals("Demo Stuttgart"));
        assertFalse(onFx(() -> bench.panel.node().lookup("#venue-amount").isDisabled()));
        assertFalse(onFx(() -> QuoteBench.shown(bench.panel.node().lookup("#venue-answer-way"))));
    }

    /** Clicks on the way to the products and says which window it opens. */
    private PanelKind products(String way) throws Exception {
        onFx(() -> { bench.find(way, Hyperlink.class).fire(); return null; });
        WorkspaceCommand.OpenInstrumentPanel opened = (WorkspaceCommand.OpenInstrumentPanel) bench.commands.getLast();
        assertEquals(INDEX, opened.instrument());
        return opened.kind();
    }

    /** What a click on the entry does: the tick first, then the action. */
    private static void tick(CheckMenuItem item, boolean on) throws Exception {
        onFx(() -> {
            item.setSelected(on);
            item.fire();
            return null;
        });
    }

    private void prices() throws Exception {
        bench.quote(XETRA, "101.90", "102.10");
        bench.quote(LOCAL, "101.70", "101.80");
        bench.quote(ABROAD, "118.90", "119.10");
    }

    @SuppressWarnings("unchecked")
    private TableView<VenueOffer> table() {
        return bench.find("#exchange-comparison", TableView.class);
    }

    private List<String> cells(String column) {
        List<String> found = new ArrayList<>();
        for (int row = 0; row < table().getItems().size(); row++) {
            int at = row;
            table().getColumns().stream().filter(candidate -> column.equals(candidate.getId())).findFirst().ifPresent(cell -> found.add(String.valueOf(cell.getCellData(at))));
        }
        return found;
    }
}
