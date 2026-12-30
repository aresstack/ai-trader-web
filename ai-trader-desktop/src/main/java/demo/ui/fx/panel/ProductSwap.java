package demo.ui.fx.panel;

import com.aresstack.aitrader.domain.InstrumentCode;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.InstrumentCodeLink;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

/**
 * Changes a chart between a warrant or a certificate and the share behind it, and names the share while that is what
 * the chart shows: {@code DEMO01 ⇄ DIN – Chart}. Stands behind the code of the product and only for a product.
 */
final class ProductSwap extends Button {
    ProductSwap(Runnable change) {
        getStyleClass().add("product-swap");
        setStyle(InstrumentCodeLink.FONT);
        setGraphic(Icons.of(Icons.SWAP, 13));
        setFocusTraversable(false);
        setMinWidth(Region.USE_PREF_SIZE);
        setTooltip(new Tooltip());
        AdvisorMay.press(this).setOnAction(event -> change.run());
        // A second quick click changes back; on the bar it would maximize the window.
        addEventHandler(MouseEvent.MOUSE_CLICKED, MouseEvent::consume);
        show(null, false);
    }

    /** @param product what is known about the chart's instrument, null when it stands for itself */
    void show(ProductLink product, boolean showsUnderlying) {
        setVisible(product != null);
        setManaged(product != null);
        if (product == null) return;
        setDisable(!product.known());
        setText(product.known() && showsUnderlying ? InstrumentCode.of(product.subject()) : "");
        String wanted = showsUnderlying ? ProductText.product(product) : ProductText.underlying(product.subject());
        String says = product.known() ? "Kurs " + ProductText.possessive(wanted) + " zeigen" : "Der Basiswert ist nicht bekannt.";
        getTooltip().setText(says);
        setAccessibleText(says);
    }
}
