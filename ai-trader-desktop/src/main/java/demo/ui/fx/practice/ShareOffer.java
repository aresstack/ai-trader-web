package demo.ui.fx.practice;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Beside the name of a share in the order ticket: the way to a warrant or certificate on it, for whoever looks at the
 * share and buys the product. While practising the best ones stand in the menu, for the target and the stop entered
 * for the share if there are any, and a click fills in the ticket. In every depot the two searches are there. It is
 * not shown beside a product, nor to a user who trades none.
 */
public final class ShareOffer extends StackPane implements AutoCloseable {
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final PracticeDesk desk;
    private final Subscription found;
    private Supplier<PracticeExit> wished = () -> new PracticeExit(null, null);
    private Instrument share;
    private Listing listing;
    private boolean practising;

    /** @param desk null where there is no practice account */
    public ShareOffer(DesktopContext context, FxWorkspace workspace, PracticeDesk desk) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        setMinWidth(Region.USE_PREF_SIZE);
        managedProperty().bind(visibleProperty());
        setVisible(false);
        // That a security is a product may be found out after it was picked.
        found = context.research().findOr(ProductLinks.class, ProductLinks.none()).onChange(link -> Platform.runLater(() -> {
            if (share != null && share.id().equals(link.instrument().id())) show(share, listing);
        }));
    }

    /** @param exit where the ticket sells the share again, as far as it is entered; asked when the menu opens */
    public void setWished(Supplier<PracticeExit> exit) {
        wished = exit;
    }

    /** @param shown null while no security is chosen */
    public void show(Instrument shown, Listing venue) {
        boolean another = share == null || shown == null || !share.id().equals(shown.id());
        boolean practice = desk != null && context.accountOverview().practising();
        boolean elsewhere = listing == null ? venue != null : venue == null || !listing.id().equals(venue.id());
        share = shown;
        listing = venue;
        setVisible(shown != null && !shown.isIndex() && ProductMenu.fits(shown, context.research()));
        // The menu may be open while prices change.
        if (!isVisible() || !another && !elsewhere && practising == practice && !getChildren().isEmpty()) return;
        practising = practice;
        getChildren().setAll(button());
    }

    private MenuButton button() {
        MenuButton button = new MenuButton("", Icons.of(Icons.WARRANT, 16));
        button.setId("order-products");
        button.setTooltip(new Tooltip("Statt der Aktie einen Schein darauf kaufen"));
        List<MenuItem> searches = new ArrayList<>(List.of(search(PanelKind.WARRANTS), search(PanelKind.CERTIFICATES)));
        Optional<ProductMenu> offers = practising ? ProductMenu.on(share, listing, wished, desk, context, workspace::reportFailure) : Optional.empty();
        if (offers.isEmpty()) {
            button.getItems().setAll(searches);
            return button;
        }
        searches.addFirst(new SeparatorMenuItem());
        offers.get().fill(button, searches);
        return button;
    }

    private MenuItem search(PanelKind kind) {
        MenuItem item = new MenuItem("Alle " + kind.label());
        item.setId("order-products-" + kind.id());
        item.setOnAction(event -> IndexOffer.search(workspace, kind, share, listing));
        return item;
    }

    @Override public void close() {
        found.close();
    }
}
