package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.panel.InstrumentActions;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.stage.WindowEvent;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What a right click on a product of the search offers, the same wherever it stands: practise, buy, look at it, what
 * the window itself can do with it, and what the whole program offers for every security.
 */
final class ProductMenu extends ContextMenu {
    /**
     * An entry only one window has.
     *
     * @param update names the entry and says whether it can be used, whenever the menu opens; the line may be the share itself
     */
    record Own(MenuItem item, Consumer<ProductRow> update) {
    }

    /**
     * @param window the kind of window the product stands in
     * @param row    the line in question; null or without a product when there is none
     */
    ProductMenu(FinderDesk desk, HandOver hand, PanelKind window, Node owner, Supplier<ProductRow> row, Supplier<Instrument> share, List<Own> own) {
        MenuItem practise = item("Üben …", () -> hand.practise(row.get().product(), share.get())), buy = item("Kaufen …", () -> hand.order(row.get().product(), share.get())),
                chart = item("Chart öffnen", () -> hand.chart(row.get().product(), share.get())), page = item("Seite bei comdirect öffnen", () -> hand.page(row.get().product()));
        getItems().addAll(practise, buy, chart);
        own.forEach(each -> getItems().add(each.item()));
        getItems().addAll(InstrumentActions.place(), page);
        addEventHandler(WindowEvent.WINDOW_SHOWING, event -> {
            ProductRow about = there(row) ? row.get() : null;
            for (MenuItem item : List.of(practise, buy, chart)) item.setDisable(about == null || !hand.online());
            practise.setVisible(hand.practice());
            page.setDisable(about == null || about.product().page().isBlank());
            for (Own each : own) {
                each.item().setDisable(about == null);
                if (about != null) each.update().accept(about);
            }
        });
        InstrumentActions.attach(desk.context().research(), this, () -> !there(row) ? java.util.Optional.empty()
                : java.util.Optional.of(new InstrumentActions.Target(hand.instrument(row.get().product(), share.get()), null, null, window, owner)));
    }

    private static boolean there(Supplier<ProductRow> row) {
        return row.get() != null && row.get().product() != null;
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }
}
