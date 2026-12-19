package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * A search form that folds away to one line once results are shown. The folded line names the
 * criteria (shortened when narrow, all of them in the tooltip); a chevron on its right edge and
 * the whole line open the form again. Folding only shows or hides the form: its fields keep
 * their values and nothing is searched. The state belongs to the instance, so every finder tab
 * keeps its own.
 */
public class CollapsibleSearchMask extends VBox {
    private final BooleanProperty expanded = new SimpleBooleanProperty(this, "expanded", true);
    private final BooleanProperty collapsible = new SimpleBooleanProperty(this, "collapsible", false);
    private final HBox header = new HBox(6);
    private final Label caption = new Label();
    private final Label summary = new Label();
    private final IconButton chevron = new IconButton(Icons.CHEVRON_DOWN, "Suchmaske aufklappen");
    private final Node content;
    private Tooltip headerTip;

    public CollapsibleSearchMask(Node content) {
        this.content = content;
        getStyleClass().add("search-mask");
        header.getStyleClass().add("search-mask-header");
        header.setId("search-mask-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setMinHeight(Ui.TOOLBAR_HEIGHT);
        header.setPrefHeight(Ui.TOOLBAR_HEIGHT);
        header.setMaxHeight(Ui.TOOLBAR_HEIGHT);
        caption.getStyleClass().add("search-mask-caption");
        caption.setMinWidth(Label.USE_PREF_SIZE);
        summary.getStyleClass().add("search-mask-summary");
        summary.setId("search-mask-summary");
        summary.setTextOverrun(OverrunStyle.ELLIPSIS);
        summary.setMinWidth(0);
        summary.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(summary, Priority.ALWAYS);
        chevron.setId("search-mask-toggle");
        chevron.getStyleClass().add("search-mask-toggle");
        chevron.setOnAction(event -> toggle());
        header.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && !inChevron(event.getTarget())) toggle();
        });
        header.getChildren().setAll(caption, summary, chevron);
        getChildren().setAll(header, content);
        expanded.addListener((observable, was, now) -> refresh());
        collapsible.addListener((observable, was, now) -> refresh());
        refresh();
    }

    /** Whether the form is open; a closed form leaves only the summary line. */
    public final BooleanProperty expandedProperty() {
        return expanded;
    }

    public final boolean isExpanded() {
        return expanded.get();
    }

    public final void setExpanded(boolean value) {
        expanded.set(value);
    }

    /** Folding is offered only once there is something to make room for, e.g. a result. */
    public final BooleanProperty collapsibleProperty() {
        return collapsible;
    }

    public final void setCollapsible(boolean value) {
        collapsible.set(value);
    }

    /**
     * The criteria for the folded line.
     *
     * @param title   leading word, e.g. the finder's name
     * @param compact the criteria in one line, shortened when the panel is narrow
     * @param full    every criterion for the tooltip, one per line
     */
    public final void setSummary(String title, String compact, String full) {
        caption.setText(title == null ? "" : title);
        summary.setText(compact == null ? "" : compact);
        String tip = full == null || full.isBlank() ? compact : full;
        Tooltip tooltip = tip == null || tip.isBlank() ? null : new Tooltip(tip);
        summary.setTooltip(tooltip);
        if (headerTip != null) Tooltip.uninstall(header, headerTip);
        headerTip = tooltip == null ? null : new Tooltip(tip);
        if (headerTip != null) Tooltip.install(header, headerTip);
    }

    public final String summaryText() {
        return summary.getText();
    }

    private boolean inChevron(Object target) {
        for (Node node = target instanceof Node n ? n : null; node != null; node = node.getParent()) {
            if (node == chevron) return true;
        }
        return false;
    }

    private void toggle() {
        if (collapsible.get()) expanded.set(!expanded.get());
    }

    private void refresh() {
        boolean canFold = collapsible.get();
        boolean open = expanded.get() || !canFold;
        header.setVisible(canFold);
        header.setManaged(canFold);
        content.setVisible(open);
        content.setManaged(open);
        header.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("expanded"), open);
        chevron.setRotate(open ? 180 : 0);
        chevron.setTooltipText(open ? "Suchmaske zuklappen" : "Suchmaske aufklappen");
    }
}
