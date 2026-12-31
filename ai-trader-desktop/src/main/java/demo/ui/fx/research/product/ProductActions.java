package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.product.ProductLines;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.InstrumentActions.Target;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * What the right-click menu of every security offers because a product belongs to its underlying: from one to the
 * other and back, how the product stands, and in a chart whose marks are drawn.
 */
final class ProductActions {
    /** Before all others: whoever trades warrants goes back and forth all the time. */
    private static final int ORDER = 50;
    private static final String WINDOW = "instrument-panel-";

    private final ProductDesk desk;
    private final ProductLines lines;
    private final ResearchServices services;

    private ProductActions(ProductDesk desk, ProductLines lines, ResearchServices services) {
        this.desk = desk;
        this.lines = lines;
        this.services = services;
    }

    static void install(ProductDesk desk, ProductLines lines, ResearchServices services) {
        services.find(InstrumentActions.class).ifPresent(actions -> actions.register("product", ORDER, new ProductActions(desk, lines, services)::items));
    }

    private List<MenuItem> items(Target target) {
        ProductLink link = desk.links().find(target.instrument());
        return link.product() ? ofProduct(target, link) : ofUnderlying(target);
    }

    private List<MenuItem> ofProduct(Target target, ProductLink link) {
        List<MenuItem> items = new ArrayList<>();
        if (link.known()) items.add(item(to(link.subject()) + " " + link.subject().name(), item -> {
            lines.look(target.instrument());
            String chart = chart(target);
            // A chart shows either of the two and keeps the product as its instrument.
            if (chart != null) execute(WorkspaceCommand.ConfigureChart.productPrices(chart, false));
            else go(target, link.subject());
        }));
        items.add(item("Lage " + ProductText.possessive(ProductText.product(link)) + " …", item -> {
            ContextMenu menu = item.getParentPopup();
            ProductCard.open(services, target.instrument(), target.owner(), menu.getAnchorX(), menu.getAnchorY());
        }));
        return items;
    }

    private List<MenuItem> ofUnderlying(Target target) {
        Instrument window = owner(target);
        List<ProductLink> own = lines.own(target.instrument(), window);
        if (own.isEmpty()) return List.of();
        List<MenuItem> items = new ArrayList<>();
        Menu products = new Menu("Deine Scheine");
        for (ProductLink link : own) products.getItems().add(item(ProductText.brief(link), item -> {
            // Whoever asks for the product here has its share before his eyes already.
            String chart = chart(target);
            if (chart != null) execute(WorkspaceCommand.ConfigureChart.productPrices(chart, true));
            go(target, link.instrument());
        }));
        items.add(products);
        if (target.from() == PanelKind.CHART) {
            List<ProductLink> drawn = lines.shown(target.instrument(), window);
            Menu marks = new Menu("Marken im Chart");
            for (ProductLink link : own) {
                CheckMenuItem mark = new CheckMenuItem(ProductText.brief(link));
                mark.setSelected(drawn.contains(link));
                mark.setOnAction(event -> lines.show(link, mark.isSelected(), window));
                marks.getItems().add(mark);
            }
            items.add(marks);
        }
        return items;
    }

    private static MenuItem item(String text, Consumer<MenuItem> action) {
        // An underscore in a name is no shortcut.
        MenuItem item = new MenuItem(text);
        item.setMnemonicParsing(false);
        item.setOnAction(event -> action.accept(item));
        return item;
    }

    private static String to(Instrument underlying) {
        return switch (ProductText.underlying(underlying)) {
            case "die Aktie" -> "Zur Aktie";
            case "der Index" -> "Zum Index";
            case "der Fonds" -> "Zum Fonds";
            default -> "Zum Basiswert";
        };
    }

    /** A window with a security of its own changes to the other one; in a list it is picked like a row with a double click. */
    private void go(Target target, Instrument other) {
        String window = window(target.owner());
        if (window != null) execute(WorkspaceCommand.AssignInstrument.of(window, other, null));
        else workspace(target).ifPresent(seen -> seen.pick(other, null));
    }

    /** The security the chart window belongs to: that of a warrant shows its share. */
    private Instrument owner(Target target) {
        String chart = chart(target);
        return chart == null ? target.instrument() : workspace(target).flatMap(seen -> seen.state().selectionOf(chart)).map(Selection::instrument).orElse(target.instrument());
    }

    private Optional<FxWorkspace> workspace(Target target) {
        return FxWorkspace.around(target.owner()).or(() -> services.find(ActiveDesk.class).map(ActiveDesk::get));
    }

    private void execute(WorkspaceCommand command) {
        services.find(ActiveDesk.class).ifPresent(front -> front.get().execute(command));
    }

    /** The chart window the menu was opened in, or null. */
    private static String chart(Target target) {
        return target.from() == PanelKind.CHART ? window(target.owner()) : null;
    }

    private static String window(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at.getId() != null && at.getId().startsWith(WINDOW)) return at.getId().substring(WINDOW.length());
        }
        return null;
    }
}
