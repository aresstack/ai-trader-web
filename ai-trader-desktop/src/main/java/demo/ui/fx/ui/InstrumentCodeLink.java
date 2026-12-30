package demo.ui.fx.ui;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentCode;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Font;

import java.util.List;

/**
 * An instrument by its code ({@link InstrumentCode}), as a link to choose another one. It is always as wide as
 * six characters, so that nothing behind it moves when the instrument changes. The mouse resting on it opens the
 * {@link InstrumentCard}; the right button and Ctrl+C copy.
 *
 * <p>Only a click opens the choice: where the code stands in a title bar, a drag still moves the window.
 */
public final class InstrumentCodeLink extends Label {
    private static final String WIDEST = "0".repeat(InstrumentCode.LENGTH);
    private static final KeyCombination COPY = new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);
    /** Fonts whose characters are all equally wide, the nicest first; the last one always exists. */
    private static final String FAMILY = List.of("Consolas", "Menlo", "DejaVu Sans Mono").stream()
            .filter(Font.getFamilies()::contains).findFirst().orElse("Monospaced");
    /** The style of a code, for one that stands beside this one. */
    public static final String FONT = "-fx-font-family: \"" + FAMILY + "\";";

    private final ContextMenu menu = new ContextMenu();
    private final InstrumentCard card;
    private Instrument instrument;

    /** @param links knows what a warrant or a certificate refers to, for the card */
    public InstrumentCodeLink(Runnable onChoose, ProductLinks links) {
        getStyleClass().add("instrument-code");
        setStyle(FONT);
        setAlignment(Pos.CENTER_RIGHT);
        setAccessibleRole(AccessibleRole.HYPERLINK);
        setFocusTraversable(true);
        card = InstrumentCard.install(this, () -> instrument, links);
        addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            // Also the second click of a double one: on the link it must not maximize the window.
            event.consume();
            if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress() && event.getClickCount() == 1) onChoose.run();
        });
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                onChoose.run();
                event.consume();
            } else if (COPY.match(event)) {
                copyNumber();
                event.consume();
            }
        });
        setOnContextMenuRequested(event -> {
            if (instrument != null) {
                card.hide();
                menu.getItems().setAll(copyItems());
                menu.show(this, event.getScreenX(), event.getScreenY());
            }
            event.consume();
        });
        show(null);
    }

    /** @param value the instrument to name, or null for none */
    public void show(Instrument value) {
        if (value == null || !value.equals(instrument)) card.hide();
        instrument = value;
        setText(InstrumentCode.of(value));
        setAccessibleText(value == null ? "Instrument wählen" : value.name() + ", anderes Instrument wählen");
    }

    public Instrument instrument() {
        return instrument;
    }

    /** The full ISIN; for a paper without one the WKN. */
    private void copyNumber() {
        if (instrument == null) return;
        String isin = InstrumentCode.isin(instrument);
        InstrumentCard.copyText(isin.isEmpty() ? InstrumentCode.wkn(instrument) : isin);
    }

    private List<MenuItem> copyItems() {
        return List.of(copyItem("ISIN", InstrumentCode.isin(instrument)), copyItem("WKN", InstrumentCode.wkn(instrument)),
                copyItem("Kürzel", instrument.symbol().strip()), copyItem("Name", instrument.name()));
    }

    private static MenuItem copyItem(String what, String value) {
        MenuItem item = new MenuItem(what + " kopieren");
        item.setDisable(value.isBlank());
        item.setOnAction(event -> InstrumentCard.copyText(value));
        return item;
    }

    @Override protected double computePrefWidth(double height) {
        return snappedLeftInset() + snappedRightInset() + TextWidths.of(WIDEST, getFont());
    }

    @Override protected double computeMinWidth(double height) {
        return computePrefWidth(height);
    }

    @Override protected double computeMaxWidth(double height) {
        return computePrefWidth(height);
    }
}
