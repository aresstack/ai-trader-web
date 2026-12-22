package demo.ui.fx.trading;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;

/**
 * Builds the panels of the trading system. The panel factory and the icon lookup of the shell
 * call in here with fixed signatures; the desktop package replaces the bodies with its panels.
 * The services come from {@code context.trading()}.
 */
public final class TradingPanels {
    private TradingPanels() {
    }

    /** The panel for one of the kinds TRADE_PLAN, PRODUCT_COMPARISON, POSITIONS, STRATEGIES, EVALUATION. */
    public static WorkspacePanel create(PanelState state, DesktopContext context, FxWorkspace workspace) {
        return switch (state.kind()) {
            case TRADE_PLAN -> {
                TradePlanView view = new TradePlanView(context, workspace);
                yield panel(state, view, view.titleProperty(), view, selection -> {
                    if (selection != null) view.showInstrument(selection.instrument(), selection.listing());
                });
            }
            case POSITIONS -> {
                PositionsView view = new PositionsView(context, workspace);
                yield panel(state, view, view.titleProperty(), view, selection -> { });
            }
            case STRATEGIES -> {
                StrategiesView view = new StrategiesView(context, workspace);
                yield panel(state, view, view.titleProperty(), view, selection -> {
                    if (selection != null) view.showInstrument(selection.instrument(), selection.listing());
                });
            }
            case PRODUCT_COMPARISON -> {
                ProductComparisonView view = new ProductComparisonView(context, workspace);
                yield panel(state, view, view.titleProperty(), view, selection -> { });
            }
            case EVALUATION -> {
                EvaluationView view = new EvaluationView(context, workspace);
                yield panel(state, view, view.titleProperty(), view, selection -> {
                    if (selection != null) view.showInstrument(selection.instrument(), selection.listing());
                });
            }
            default -> placeholder(state.kind().label(), state.kind().label() + " wird gerade angebunden.");
        };
    }

    public static String icon(PanelKind kind) {
        return switch (kind) {
            case TRADE_PLAN -> Icons.TICKET;
            case PRODUCT_COMPARISON -> Icons.LAYERS;
            case POSITIONS -> Icons.BRIEFCASE;
            case STRATEGIES -> Icons.INDICATORS;
            case EVALUATION -> Icons.CLOCK;
            default -> Icons.LIST;
        };
    }

    /**
     * A trading view as a workspace panel. The view starts with the instrument in focus on its own;
     * the group's selection reaches it only while the panel is explicitly linked to a group.
     */
    private static WorkspacePanel panel(PanelState initial, Node node, ObservableValue<String> title, AutoCloseable closeable,
                                        java.util.function.Consumer<Selection> onLinkedSelection) {
        return new WorkspacePanel() {
            private PanelState current = initial;

            @Override public Node node() { return node; }
            @Override public ObservableValue<String> title() { return title; }
            @Override public boolean needsInstrument() { return false; }
            @Override public void apply(PanelState state) { current = state; }
            @Override public void selectionChanged(Selection selection) {
                if (current != null && current.linked()) onLinkedSelection.accept(selection);
            }
            @Override public void close() {
                try {
                    closeable.close();
                } catch (Exception ignored) {
                    // Closing is best effort during shutdown.
                }
            }
        };
    }

    private static WorkspacePanel placeholder(String name, String message) {
        ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(name);
        Label label = new Label(message);
        label.getStyleClass().add("placeholder");
        label.setWrapText(true);
        label.setPadding(new Insets(12));
        return new WorkspacePanel() {
            @Override public Node node() { return label; }
            @Override public ObservableValue<String> title() { return title.getReadOnlyProperty(); }
            @Override public boolean needsInstrument() { return false; }
            @Override public void apply(PanelState state) { }
            @Override public void selectionChanged(Selection selection) { }
            @Override public void close() { }
        };
    }
}
