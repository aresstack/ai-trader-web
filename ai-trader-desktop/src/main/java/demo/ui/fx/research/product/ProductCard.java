package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.product.ProductLines;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import javafx.scene.Node;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

/** How a product stands, on a card beside the pointer. It stays until the user clicks elsewhere or presses Escape. */
final class ProductCard {
    /** The figures stand in two columns, so that the card fits on a small screen. */
    private static final double WIDTH = 530;
    /** Room for the status bar and the notices' own distance from the edge. */
    private static final double EDGE = 40;

    private ProductCard() {
    }

    /**
     * At the lower right of the program, where its notices come up. Called on the FX thread.
     *
     * @param successors whether the user came to see what could take its place
     */
    static void beside(ResearchServices services, Instrument product, boolean successors) {
        Window.getWindows().stream().filter(window -> window instanceof Stage stage && stage.getOwner() == null && stage.isShowing()).findFirst().ifPresent(program ->
                open(services, product, successors, program.getScene().getRoot(), program.getX() + program.getWidth() - EDGE, program.getY() + program.getHeight() - EDGE)
                        .setAnchorLocation(PopupWindow.AnchorLocation.CONTENT_BOTTOM_RIGHT));
    }

    static Popup open(ResearchServices services, Instrument product, Node owner, double screenX, double screenY) {
        return open(services, product, false, owner, screenX, screenY);
    }

    private static Popup open(ResearchServices services, Instrument product, boolean successors, Node owner, double screenX, double screenY) {
        ProductView view = ProductView.of(services, ProductView.Size.FULL);
        if (successors) view.openSuccessors();
        view.getStyleClass().add("search-popup");
        view.setPrefWidth(WIDTH);
        Popup card = new Popup();
        card.setAutoHide(true);
        card.setHideOnEscape(true);
        card.getContent().add(view);
        card.setOnHidden(event -> view.close());
        // It appears with its first words, not as an empty frame that grows.
        view.visibleProperty().addListener((observable, before, visible) -> {
            if (visible && !card.isShowing() && owner.getScene() != null) card.show(owner, screenX, screenY);
        });
        view.show(product);
        // Whoever looks at a product here finds its marks in the chart of its share.
        services.find(ProductLines.class).ifPresent(lines -> lines.look(product));
        return card;
    }
}
