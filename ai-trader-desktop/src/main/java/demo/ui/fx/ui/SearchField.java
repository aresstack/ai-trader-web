package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.beans.property.StringProperty;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/** Rounded text field with a leading icon and a clear button, at control height. */
public class SearchField extends HBox {
    private static final PseudoClass FOCUSED = PseudoClass.getPseudoClass("contains-focus");
    private final TextField field = new TextField();

    public SearchField(String prompt) {
        this(prompt, Icons.SEARCH);
    }

    public SearchField(String prompt, String icon) {
        super(2);
        getStyleClass().add("search-field");
        setAlignment(Pos.CENTER_LEFT);
        setMinHeight(Ui.CONTROL_HEIGHT);
        setPrefHeight(Ui.CONTROL_HEIGHT);
        setMaxHeight(Ui.CONTROL_HEIGHT);
        Node glyph = Icons.of(icon, Ui.ICON_SIZE);
        glyph.setMouseTransparent(true);
        field.setPromptText(prompt);
        HBox.setHgrow(field, Priority.ALWAYS);
        IconButton clear = new IconButton(Icons.CLOSE, "Leeren");
        clear.getStyleClass().add("search-clear");
        clear.setTooltip(new Tooltip("Eingabe löschen"));
        clear.setOnAction(event -> {
            field.clear();
            field.requestFocus();
        });
        clear.visibleProperty().bind(field.textProperty().isNotEmpty());
        clear.managedProperty().bind(clear.visibleProperty());
        getChildren().addAll(glyph, field, clear);
        field.focusedProperty().addListener((observable, oldValue, value) -> pseudoClassStateChanged(FOCUSED, value));
    }

    public TextField textField() {
        return field;
    }

    public StringProperty textProperty() {
        return field.textProperty();
    }

    public String getText() {
        return field.getText() == null ? "" : field.getText();
    }

    public void setText(String text) {
        field.setText(text);
    }
}
