package demo.ui.fx.search;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.function.Consumer;

/**
 * Polished rounded search bar with magnifying-glass icon, placeholder, and go button.
 * Blue focus highlight – modelled after MainframeMate's SearchBarPanel.
 * <p>
 * Apply the CSS class {@code search-bar} (blue) or {@code find-bar} (amber).
 */
public class FxSearchBar extends HBox {

    private final TextField textField;

    /**
     * @param placeholder prompt text
     * @param styleClass  CSS class: {@code "search-bar"} (blue) or {@code "find-bar"} (amber)
     */
    public FxSearchBar(String placeholder, String styleClass) {
        super(2);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add(styleClass);

        // Magnifying glass icon
        javafx.scene.Node icon = demo.ui.fx.toolwindow.Icons.of(demo.ui.fx.toolwindow.Icons.SEARCH, 13);
        icon.setMouseTransparent(true);
        HBox.setMargin(icon, new javafx.geometry.Insets(0, 0, 0, 4));

        // Text field
        textField = new TextField();
        textField.setPromptText(placeholder);
        textField.setStyle("-fx-background-color: transparent; -fx-border-width: 0; -fx-padding: 2 4 2 2;");
        HBox.setHgrow(textField, Priority.ALWAYS);

        // Go button (▶)
        Button go = new demo.ui.fx.ui.IconButton(demo.ui.fx.toolwindow.Icons.ARROW_RIGHT, "Suchen", "Enter");
        go.setOnAction(e -> textField.fireEvent(new javafx.event.ActionEvent(go, textField)));

        getChildren().addAll(icon, textField, go);

        // Forward focus highlight: when textField gets focus, add pseudo-class on parent
        textField.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (isFocused) {
                setStyle("-fx-background-color: -at-surface; -fx-border-color: " +
                        ("search-bar".equals(styleClass) ? "#2979FF" : "#F57C00") +
                        "; -fx-border-width: 1.5; -fx-effect: dropshadow(gaussian, " +
                        ("search-bar".equals(styleClass) ? "rgba(41,121,255,0.25)" : "rgba(245,124,0,0.25)") +
                        ", 4, 0, 0, 0);");
            } else {
                setStyle("");
            }
        });
    }

    public FxSearchBar(String placeholder) {
        this(placeholder, "search-bar");
    }

    public TextField getTextField() {
        return textField;
    }

    public String getText() {
        return textField.getText();
    }

    public void setText(String text) {
        textField.setText(text);
    }

    public void setOnSearch(Consumer<String> handler) {
        textField.setOnAction(e -> handler.accept(getText()));
    }

    public void focusAndSelectAll() {
        textField.requestFocus();
        textField.selectAll();
    }
}

