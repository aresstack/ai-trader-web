package demo.ui.fx.research.product;

import com.aresstack.aitrader.domain.Instrument;
import javafx.scene.Node;
import javafx.stage.Popup;

/** How a product stands, on a card beside the pointer. It stays until the user clicks elsewhere or presses Escape. */
final class ProductCard {
    private static final double WIDTH = 440;

    private ProductCard() {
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
