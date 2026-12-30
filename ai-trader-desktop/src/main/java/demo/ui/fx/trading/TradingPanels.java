package demo.ui.fx.trading;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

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
                yield panel(view, view.titleProperty(), view, selection -> {
                    if (selection != null) view.showInstrument(selection.instrument(), selection.listing());
                }, view::options, view.presentable());
            }
            case POSITIONS -> {
                PositionsView view = new PositionsView(context, workspace);
                yield panel(view, view.titleProperty(), view, selection -> { }, view::options, view.presentable());
            }
            case STRATEGIES -> {
                // The frame around it names the security, and with a warrant chosen it hands over the share behind it.
                StrategiesView view = new StrategiesView(context, workspace, () -> workspace.state().panel(state.panelId())
                        .flatMap(panel -> workspace.instrument(panel.selectionGroup())).orElse(null));
                yield panel(view, new ReadOnlyStringWrapper(state.kind().label()), view, selection -> view.showInstrument(
                        selection == null ? null : selection.instrument(), selection == null ? null : selection.listing()), view::options, view.presentable());
            }
            case PRODUCT_COMPARISON -> {
                ProductComparisonView view = new ProductComparisonView(context, workspace);
                yield panel(view, view.titleProperty(), view, selection -> { });
            }
            case EVALUATION -> {
                EvaluationView view = new EvaluationView(context, workspace);
                yield panel(view, view.titleProperty(), view, selection -> {
                    if (selection != null) view.showInstrument(selection.instrument(), selection.listing());
                });
            }
            default -> placeholder(state.kind().label(), state.kind().label() + " wird gerade angebunden.");
        };
    }

    public static String icon(PanelKind kind) {
        return switch (kind) {
            case TRADE_PLAN -> Icons.TARGET;
            case PRODUCT_COMPARISON -> Icons.LAYERS;
            case POSITIONS -> Icons.EYE;
            case STRATEGIES -> Icons.INDICATORS;
            case EVALUATION -> Icons.CLOCK;
            default -> Icons.LIST;
        };
    }

    /**
     * A trading view as a workspace panel. The view starts with the instrument in focus on its own; the one of
     * its group, or the one that was put into this window, reaches it from the workspace.
     */
    private static WorkspacePanel panel(Node node, ObservableValue<String> title, AutoCloseable closeable,
                                        Consumer<Selection> onSelection) {
        return panel(node, title, closeable, onSelection, List::of, null);
    }

    /** @param painted what the view paints rather than writes, for an advisor; {@code null} when it paints nothing */
    private static WorkspacePanel panel(Node node, ObservableValue<String> title, AutoCloseable closeable,
                                        Consumer<Selection> onSelection, Supplier<List<MenuItem>> options, Presentable painted) {
        return new WorkspacePanel() {
            @Override public Presentable presentable() { return painted; }
            @Override public Node node() { return node; }
            @Override public ObservableValue<String> title() { return title; }
            @Override public List<MenuItem> options() { return options.get(); }
            @Override public boolean needsInstrument() { return false; }
            @Override public void apply(PanelState state) { }
            @Override public void selectionChanged(Selection selection) { onSelection.accept(selection); }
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
