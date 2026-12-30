package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayOverview;
import com.aresstack.aitrader.application.today.cards.MarketsCard;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The window "Heute". The page is kept up to date only while it can be seen: in a perspective that is not chosen
 * nothing is asked, and coming back shows the last state at once.
 */
final class TodayPanel implements WorkspacePanel {
    private final TodayOverview overview;
    private final ConnectionController connection;
    private final TodayPage page;
    private final TodayPresentation presentation;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Heute");
    private final AtomicBoolean asked = new AtomicBoolean();
    private final InvalidationListener connected = changed -> update();
    private final InvalidationListener seen = changed -> look();
    private Subscription watching;

    TodayPanel(TodayOverview overview, TodayPage page, ConnectionController connection) {
        this.overview = overview;
        this.connection = connection;
        this.page = page;
        presentation = new TodayPresentation(page, overview);
        page.show(overview.page());
        connection.stateProperty().addListener(connected);
        connection.messageProperty().addListener(connected);
        page.sceneProperty().addListener(seen);
        look();
    }

    private void look() {
        boolean visible = page.getScene() != null;
        if (visible && watching == null) {
            watching = overview.watch(this::ask);
            update();
        } else if (!visible && watching != null) {
            watching.close();
            watching = null;
        }
    }

    /** Many cards may change at once; the page is drawn once for all of them. */
    private void ask() {
        if (asked.compareAndSet(false, true)) Platform.runLater(this::update);
    }

    private void update() {
        asked.set(false);
        page.show(overview.page());
    }

    @Override public Node node() {
        return page;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        Menu cards = filled(new Menu("Karten"), this::cardItems);
        Menu markets = filled(new Menu("Märkte"), () -> page.selectable(MarketsCard.KEY).map(MarketChoice::items).orElse(List.of()));
        CheckMenuItem byTime = new CheckMenuItem("Reihenfolge nach Tageszeit");
        byTime.setSelected(!overview.page().ownOrder());
        byTime.setOnAction(event -> {
            // There is no other order to switch to; the user makes his own by moving a card.
            overview.byTimeOfDay();
            byTime.setSelected(true);
        });
        byTime.parentPopupProperty().addListener((observable, before, popup) -> {
            if (popup != null) popup.setOnShowing(event -> byTime.setSelected(!overview.page().ownOrder()));
        });
        return List.of(cards, markets, byTime);
    }

    /** The items are made each time the menu opens; the window reads its options only once. */
    private static Menu filled(Menu menu, java.util.function.Supplier<List<MenuItem>> items) {
        menu.getItems().setAll(items.get());
        menu.setOnShowing(event -> menu.getItems().setAll(items.get()));
        return menu;
    }

    private List<MenuItem> cardItems() {
        List<MenuItem> items = new ArrayList<>();
        TodayOverview.Page now = overview.page();
        for (TodayOverview.Shown card : now.cards()) items.add(card(card.key(), card.title(), true));
        for (TodayOverview.Hidden card : now.hidden()) items.add(card(card.key(), card.title(), false));
        return items;
    }

    private MenuItem card(String key, String name, boolean shown) {
        CheckMenuItem item = new CheckMenuItem(name);
        item.setSelected(shown);
        item.setOnAction(event -> {
            if (item.isSelected()) overview.show(key);
            else overview.hide(key);
        });
        return item;
    }

    @Override public Presentable presentable() {
        return presentation;
    }

    @Override public void refresh() {
        overview.refresh();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        page.sceneProperty().removeListener(seen);
        connection.stateProperty().removeListener(connected);
        connection.messageProperty().removeListener(connected);
        if (watching != null) watching.close();
        watching = null;
    }
}
