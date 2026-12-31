package demo.ui.fx.research.finder;

import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One part of the sentence the user says about a share, typed the way one says it: "212", "+10 %", "3 Monate". It holds
 * only what the user says; what the program assumes and works out stands beside it. Enter or leaving
 * the field takes the entry, Escape goes back; whatever cannot be read stays, with the reason below the field.
 */
final class SayField extends TextField {
    private static final String USUAL = "usual", REFUSED = "refused";
    /** The width follows the entry in steps, so that the row does not move with every digit while the target is dragged. */
    private static final double STEP = 8, ROOM = 14, SPARE = 24;
    private final Consumer<String> taker;
    private final double least;
    private final Text measure = new Text();
    private final Tooltip reason = new Tooltip();
    private String shown = "";
    private boolean own;
    private Supplier<String> meaning;

    /**
     * @param width the least width; a longer entry gets the room it needs
     * @param taker takes what was typed; throws an {@link IllegalArgumentException} with a sentence for the user
     */
    SayField(String id, String name, String tip, double width, Consumer<String> taker) {
        this.taker = taker;
        least = width;
        setId(id);
        setAccessibleText(name);
        setTooltip(new Tooltip(tip));
        getStyleClass().add("said");
        wide(width);
        fontProperty().addListener((observable, before, font) -> {
            wide(least);
            fit();
        });
        setMinHeight(Ui.CONTROL_HEIGHT);
        setPrefHeight(Ui.CONTROL_HEIGHT);
        setMaxHeight(Ui.CONTROL_HEIGHT);
        reason.setAutoHide(true);
        AdvisorMay.refuses(this, this::refusal);
        setOnAction(event -> take());
        focusedProperty().addListener((observable, before, focused) -> {
            // The click that gives the focus sets the caret afterwards.
            if (focused) Platform.runLater(this::selectAll);
            else take();
        });
        textProperty().addListener((observable, before, text) -> accepted());
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ESCAPE || getText().equals(shown)) return;
            setText(shown);
            selectAll();
            event.consume();
        });
    }

    /** What the entry means together with what stands beside it, for whoever only reads it. */
    void reads(Supplier<String> whole) {
        meaning = whole;
        AdvisorMay.means(this, whole);
    }

    /** The same as one reads it in the window, e.g. "225 $ (+10 %)". */
    String says() {
        return meaning == null ? getText() : meaning.get();
    }

    /**
     * What the part is now. An entry the user has not finished yet stays.
     *
     * @param chosen whether the user said it; false when the program filled it in
     */
    void show(String text, boolean chosen) {
        boolean typing = isFocused() && !getText().equals(shown);
        shown = text;
        own = chosen;
        getStyleClass().remove(USUAL);
        if (!own) getStyleClass().add(USUAL);
        if (!typing && !text.equals(getText())) {
            setText(text);
            if (isFocused()) selectAll();
        }
        fit();
    }

    /** What is shown is never cut. */
    private void fit() {
        measure.setFont(getFont());
        measure.setText(shown);
        double needed = Math.max(least, Math.ceil((measure.getLayoutBounds().getWidth() + ROOM) / STEP) * STEP);
        if (needed > getPrefWidth() || needed < getPrefWidth() - SPARE) wide(needed);
    }

    private void wide(double width) {
        setPrefWidth(width);
        setMinWidth(width);
        setMaxWidth(width);
    }

    private void take() {
        String typed = getText() == null ? "" : getText().strip();
        if (typed.equals(shown)) {
            accepted();
            return;
        }
        try {
            taker.accept(typed);
            // The taker has shown what came of it, unless it is what was there before.
            if (!getText().equals(shown)) setText(shown);
            accepted();
            if (isFocused()) selectAll();
        } catch (IllegalArgumentException unreadable) {
            refuse(unreadable.getMessage());
        }
    }

    private void refuse(String message) {
        if (!getStyleClass().contains(REFUSED)) getStyleClass().add(REFUSED);
        reason.setText(message);
        var at = getScene() == null || getScene().getWindow() == null ? null : localToScreen(0, getHeight() + 3);
        if (at != null) reason.show(this, at.getX(), at.getY());
    }

    private void accepted() {
        getStyleClass().remove(REFUSED);
        reason.hide();
    }

    /** Why the last entry was not taken; empty when it was. */
    String refusal() {
        return getStyleClass().contains(REFUSED) ? reason.getText() : "";
    }
}
