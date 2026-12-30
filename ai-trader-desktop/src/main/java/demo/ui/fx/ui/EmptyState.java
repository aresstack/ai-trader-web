package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * What a window or a table shows while it has nothing to show: a symbol, one sentence, and at most one thing to do
 * about it. The sentence says it in the user's words; the reason, where there is a longer one, is its tooltip.
 *
 * <pre>{@code
 * table.setPlaceholder(new EmptyState(Icons.STAR, "Diese Watchlist ist noch leer.").action("Wert suchen", this::search));
 * }</pre>
 *
 * The same node can go on to another state: {@link #loading}, {@link #show}. In a low window the symbol leaves first,
 * so that the sentence and the action always stay readable.
 */
public final class EmptyState extends VBox {
    private static final double ICON = 26;
    private final StackPane symbol = new StackPane();
    private final Label sentence = new Label();
    private final Button action = new Button();
    private String icon;

    public EmptyState(String icon, String text) {
        getStyleClass().add("empty-state");
        setAlignment(Pos.CENTER);
        setSpacing(8);
        setMinSize(0, 0);
        symbol.getStyleClass().add("empty-symbol");
        sentence.getStyleClass().add("empty-sentence");
        sentence.setWrapText(true);
        sentence.setMaxWidth(340);
        sentence.setMinHeight(Region.USE_PREF_SIZE);
        sentence.setAlignment(Pos.CENTER);
        action.getStyleClass().add("empty-action");
        action.setMinWidth(Region.USE_PREF_SIZE);
        getChildren().addAll(symbol, sentence, action);
        action(null, null);
        show(icon, text);
    }

    /** Another symbol and another sentence; the action stays. */
    public EmptyState show(String icon, String text) {
        // A window may say the same thing with every price; the picture then stays as it is.
        boolean same = icon != null && icon.equals(this.icon) && !symbol.getChildren().isEmpty();
        this.icon = icon;
        if (!same) symbol(icon == null ? null : Icons.of(icon, ICON));
        sentence.setText(text == null ? "" : text);
        sentence.setTooltip(null);
        return this;
    }

    /** Something is on its way: the symbol turns until {@link #show} says what came of it. */
    public EmptyState loading(String text) {
        ProgressIndicator turning = new ProgressIndicator();
        turning.setPrefSize(ICON, ICON);
        turning.setMaxSize(ICON, ICON);
        symbol(turning);
        sentence.setText(text);
        sentence.setTooltip(null);
        return this;
    }

    /** Why there is nothing, for whoever wants to know more. */
    public EmptyState reason(String text) {
        Tooltip tip = text == null || text.isBlank() ? null : new Tooltip(text);
        if (tip != null) {
            tip.setWrapText(true);
            tip.setMaxWidth(420);
        }
        sentence.setTooltip(tip);
        return this;
    }

    /** The one thing that helps here, in one or two words; null takes it away. */
    public EmptyState action(String text, Runnable run) {
        boolean offered = text != null && run != null;
        action.setText(offered ? text : "");
        action.setOnAction(offered ? event -> run.run() : null);
        action.setVisible(offered);
        action.setManaged(offered);
        return this;
    }

    public String text() {
        return sentence.getText();
    }

    /** The symbol's path, or null while something is loading or without one; for tests. */
    public String icon() {
        return icon;
    }

    private void symbol(Node node) {
        if (node instanceof ProgressIndicator) icon = null;
        if (node == null) symbol.getChildren().clear();
        else symbol.getChildren().setAll(node);
        symbol.setManaged(node != null);
        symbol.setVisible(node != null);
    }

    @Override protected void layoutChildren() {
        // Without room for everything the symbol goes, never the sentence.
        boolean wanted = !symbol.getChildren().isEmpty();
        double rest = snappedTopInset() + snappedBottomInset() + sentence.prefHeight(Math.min(340, Math.max(1, getWidth() - 24)));
        // Below the sentence stand the action and whatever a window adds to it, such as a link to where there is something.
        for (Node below : getChildren()) {
            if (below != symbol && below != sentence && below.isManaged()) rest += below.prefHeight(-1) + getSpacing();
        }
        boolean fits = wanted && getHeight() >= rest + ICON + getSpacing();
        if (symbol.isManaged() != fits) {
            symbol.setManaged(fits);
            symbol.setVisible(fits);
        }
        super.layoutChildren();
    }

    @Override protected double computeMinHeight(double width) {
        return 0;
    }
}
