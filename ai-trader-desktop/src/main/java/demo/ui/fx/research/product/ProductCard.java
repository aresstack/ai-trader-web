package demo.ui.fx.research.product;

import com.aresstack.aitrader.domain.Instrument;
import javafx.scene.Node;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

/** How a product stands, on a card beside the pointer. It stays until the user clicks elsewhere or presses Escape. */
final class ProductCard {
    private static final double WIDTH = 440;
    /** Room for the status bar and the notices' own distance from the edge. */
    private static final double EDGE = 40;

    private ProductCard() {
    }

    /** At the lower right of the program, where its notices come up. Called on the FX thread. */
    static void beside(ProductDesk desk, Instrument product) {
        Window.getWindows().stream().filter(window -> window instanceof Stage stage && stage.getOwner() == null && stage.isShowing()).findFirst().ifPresent(program ->
                open(desk, product, program.getScene().getRoot(), program.getX() + program.getWidth() - EDGE, program.getY() + program.getHeight() - EDGE)
                        .setAnchorLocation(PopupWindow.AnchorLocation.CONTENT_BOTTOM_RIGHT));
    }

    static Popup open(ProductDesk desk, Instrument product, Node owner, double screenX, double screenY) {
        ProductView view = new ProductView(desk, ProductView.Size.FULL);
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
        return card;
    }
}
