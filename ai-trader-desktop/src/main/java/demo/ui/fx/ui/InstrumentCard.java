package demo.ui.fx.ui;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentCode;
import com.aresstack.aitrader.domain.Isin;
import demo.ui.fx.toolwindow.Icons;
import javafx.animation.PauseTransition;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What an instrument's code stands for, shown while the mouse rests on it: the name, what kind of paper it is,
 * symbol, WKN and ISIN. Unlike a tooltip it stays while the mouse is on it, so that the ISIN can be copied.
 * It appears after the same wait as every tooltip of the application.
 */
public final class InstrumentCard {
    /** Long enough to cross from the code to the card. */
    private static final Duration GRACE = Duration.millis(250);
    private static final Duration COPIED = Duration.millis(1500);
    private static final double WIDEST = 320;

    private final Node anchor;
    private final Supplier<Instrument> shown;
    private final PauseTransition opening = new PauseTransition();
    private final PauseTransition closing = new PauseTransition(GRACE);
    private Popup popup;

    private InstrumentCard(Node anchor, Supplier<Instrument> shown) {
        this.anchor = anchor;
        this.shown = shown;
        opening.setOnFinished(event -> show());
        closing.setOnFinished(event -> hide());
        anchor.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> {
            closing.stop();
            if (showing()) return;
            opening.setDuration(Duration.millis(Math.max(1, TooltipDelay.get().millis())));
            opening.playFromStart();
        });
        anchor.addEventHandler(MouseEvent.MOUSE_EXITED, event -> {
            opening.stop();
            if (showing()) closing.playFromStart();
        });
        // A press starts the search, a menu or a drag of the window; the card would lie over it.
        anchor.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> hide());
        anchor.sceneProperty().addListener((observable, before, scene) -> {
            if (scene == null) hide();
        });
    }

    /** @param shown asked when the card opens; null while there is no instrument, and then no card appears */
    public static InstrumentCard install(Node anchor, Supplier<Instrument> shown) {
        return new InstrumentCard(anchor, shown);
    }

    public boolean showing() {
        return popup != null && popup.isShowing();
    }

    public void hide() {
        opening.stop();
        closing.stop();
        if (showing()) popup.hide();
    }

    /** Opens the card under its code at once. */
    void show() {
        Instrument instrument = shown.get();
        if (instrument == null || anchor.getScene() == null || anchor.getScene().getWindow() == null) return;
        Bounds place = anchor.localToScreen(anchor.getBoundsInLocal());
        if (place == null) return;
        if (popup == null) {
            popup = new Popup();
            popup.setAutoHide(true);
            // The press that closes the card still does what it was meant for.
            popup.setConsumeAutoHidingEvents(false);
        }
        Node content = content(instrument);
        content.setOnMouseEntered(event -> closing.stop());
        content.setOnMouseExited(event -> closing.playFromStart());
        popup.getContent().setAll(content);
        popup.show(anchor, place.getMinX(), place.getMaxY() + 3);
    }

    /** The card's content for an instrument. */
    static Node content(Instrument instrument) {
        String isin = InstrumentCode.isin(instrument);
        String wkn = InstrumentCode.wkn(instrument);
        String symbol = instrument.symbol().strip();
        Label name = new Label(instrument.name());
        name.getStyleClass().add("instrument-card-name");
        name.setWrapText(true);
        name.setMaxWidth(WIDEST);
        VBox card = new VBox(4, name);
        card.getStyleClass().add("instrument-card");
        String kind = Stream.of(instrument.type(), instrument.issuer()).map(String::strip).filter(text -> !text.isEmpty())
                .collect(Collectors.joining(" · "));
        if (!kind.isEmpty()) {
            Label line = new Label(kind);
            line.getStyleClass().add("caption");
            line.setMaxWidth(WIDEST);
            card.getChildren().add(line);
        }
        GridPane numbers = new GridPane();
        numbers.setHgap(12);
        numbers.setVgap(2);
        if (!symbol.isEmpty()) row(numbers, "Kürzel", new Label(symbol), null);
        if (!wkn.isEmpty()) row(numbers, "WKN", new Label(wkn), isin.isEmpty() ? copy("WKN", wkn) : null);
        if (!isin.isEmpty()) row(numbers, "ISIN", isin(isin), copy("ISIN", isin));
        if (!numbers.getChildren().isEmpty()) card.getChildren().add(numbers);
        return card;
    }

    private static void row(GridPane grid, String title, Node value, Node button) {
        Label caption = new Label(title);
        caption.getStyleClass().add("caption");
        HBox line = button == null ? new HBox(value) : new HBox(4, value, button);
        line.setAlignment(Pos.CENTER_LEFT);
        grid.addRow(grid.getRowCount(), caption, line);
    }

    /** The whole ISIN; what a title makes of it, without country, leading zeros and check digit, stands out. */
    private static Node isin(String isin) {
        String core = Isin.shortForm(isin);
        if (core.isEmpty()) return new Label(isin);
        int end = isin.length() - 1;
        Label before = new Label(isin.substring(0, end - core.length()));
        Label middle = new Label(isin.substring(end - core.length(), end));
        Label after = new Label(isin.substring(end));
        before.getStyleClass().add("instrument-card-faint");
        after.getStyleClass().add("instrument-card-faint");
        return new HBox(before, middle, after);
    }

    private static Node copy(String what, String value) {
        IconButton button = new IconButton(Icons.COPY, what + " kopieren");
        button.getStyleClass().add("instrument-card-copy");
        PauseTransition done = new PauseTransition(COPIED);
        done.setOnFinished(event -> button.setIcon(Icons.COPY));
        button.setOnAction(event -> {
            copyText(value);
            button.setIcon(Icons.CHECK);
            done.playFromStart();
        });
        return button;
    }

    static void copyText(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }
}
