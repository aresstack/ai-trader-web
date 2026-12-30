package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.ui.ControlMenu;
import javafx.event.Event;
import javafx.geometry.Side;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static demo.ui.fx.panel.QuoteBench.LOCAL;
import static demo.ui.fx.panel.QuoteBench.MORNING;
import static demo.ui.fx.panel.QuoteBench.SHARE;
import static demo.ui.fx.panel.QuoteBench.XETRA;
import static demo.ui.fx.panel.QuoteBench.await;
import static demo.ui.fx.panel.QuoteBench.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The choice of the venue in a title bar: its open list says how much is traded where, and the venues are asked only for that long. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class VenueChoiceTest {
    private static final PanelState WINDOW = new PanelState("demo-1", PanelKind.QUOTE, null, null, 0, 0, false);
    private final List<Listing> chosen = new ArrayList<>();
    private QuoteBench bench;
    private VenueChoice venues;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        bench = QuoteBench.open(QuoteBench.fees(Map.of()));
        bench.connect();
        onFx(() -> {
            venues = new VenueChoice(bench.context, bench.workspace, () -> WINDOW, chosen::add);
            stage = new Stage();
            stage.setScene(new Scene(new HBox(new Label("Titel"), venues), 420, 60));
            Theme.METAL.apply(stage.getScene());
            stage.show();
            venues.show(new Selection(SHARE, XETRA));
            return null;
        });
        await("all three venues", () -> venues.getItems().size() == 3);
    }

    @AfterEach void close() throws Exception {
        onFx(() -> { venues.close(); stage.close(); return null; });
        bench.close();
    }

    @Test void theOpenListSaysWhereTheTradingIs() throws Exception {
        double closed = onFx(venues::getWidth);
        assertTrue(bench.feeds.isEmpty(), "nobody looks at the list, so nobody is asked");
        onFx(() -> { venues.show(); return null; });
        await("every venue is asked", () -> bench.feeds.keySet().containsAll(List.of("ETR", "STU", "NYSE")));
        assertEquals(List.of("Demo Xetra | lädt …", "Demo Stuttgart | lädt …", "Demo New York · USD | lädt …"), onFx(this::list));
        bench.quote(XETRA, "101.90", "101.95");
        bench.feeds.get("STU").accept(traded(LOCAL, "102.10", 120, MORNING.minusSeconds(3600)));
        await("what they say", () -> list().equals(List.of("Demo Xetra | 123.456 Stück", "Demo Stuttgart | lange kein Handel", "Demo New York · USD | lädt …")));
        assertEquals(List.of(false, true, false), onFx(() -> entries().stream().map(entry -> entry.getStyleClass().contains("noted-faded")).toList()), "an old price is nothing to go by");
        onFx(() -> { UiPreview.write(popup().getScene().getRoot(), "venue-choice-list.png"); return null; });
        assertTrue(onFx(() -> popup().getWidth()) > closed + 100, "there is room for what stands beside the names");
        assertEquals(closed, onFx(venues::getWidth), "the box in the title bar is no wider for it");

        onFx(() -> { venues.hide(); return null; });
        await("nobody is asked any more", () -> bench.feeds.isEmpty());
        onFx(() -> { venues.show(); return null; });
        assertEquals("Demo Xetra | 123.456 Stück", onFx(() -> list().getFirst()), "opened again it says at once what it knows");
        onFx(() -> { venues.getSelectionModel().select(LOCAL); venues.hide(); return null; });
        assertEquals(List.of(LOCAL), chosen);
        WorkspaceCommand.SelectListing switched = (WorkspaceCommand.SelectListing) bench.commands.getLast();
        assertEquals(LOCAL, switched.listing());
        onFx(() -> { stage.getScene().getRoot().applyCss(); stage.getScene().getRoot().layout(); return null; });
        assertEquals(closed, onFx(venues::getWidth), "whatever is chosen");
    }

    @Test void theMenuThatStandsInForItSaysTheSame() throws Exception {
        Menu menu = onFx(() -> (Menu) ControlMenu.items(venues).getFirst());
        assertEquals("Handelsplatz: Demo Xetra", menu.getText());
        assertEquals(List.of("Demo Xetra", "Demo Stuttgart", "Demo New York · USD"), menu.getItems().stream().map(MenuItem::getText).toList());
        ContextMenu more = onFx(() -> {
            ContextMenu created = new ContextMenu(menu);
            created.show(venues, Side.BOTTOM, 0, 0);
            press(created, KeyCode.DOWN);
            press(created, KeyCode.RIGHT);
            return created;
        });
        bench.quote(XETRA, "101.90", "101.95");
        await("the pieces", () -> menu.getItems().getFirst().getText().equals("Demo Xetra  ·  123.456 Stück"));
        onFx(() -> { more.hide(); return null; });
        await("nobody is asked any more", () -> bench.feeds.isEmpty());
    }

    // ---- on the FX thread ----

    private static void press(ContextMenu menu, KeyCode key) {
        Event.fireEvent(menu.getSkin().getNode(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
    }

    private ListView<?> popup() {
        return (ListView<?>) ((ComboBoxListViewSkin<?>) venues.getSkin()).getPopupContent();
    }

    private List<ListCell<?>> entries() {
        popup().applyCss();
        popup().layout();
        return popup().lookupAll(".noted-entry").stream().map(node -> (ListCell<?>) node).filter(cell -> !cell.isEmpty())
                .sorted((one, other) -> Integer.compare(one.getIndex(), other.getIndex())).collect(Collectors.toList());
    }

    /** "name | what stands beside it" */
    private List<String> list() {
        return entries().stream().map(entry -> ((HBox) entry.getGraphic()).getChildren().stream().map(part -> ((Label) part).getText()).collect(Collectors.joining(" | "))).toList();
    }

    private static MarketDataSnapshot traded(Listing venue, String price, int pieces, Instant at) {
        return new MarketDataSnapshot(venue, "realtime", Optional.of(new Quote(new BigDecimal(price), BigDecimal.TEN, at)), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(new BigDecimal(pieces)), at);
    }
}
