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
        return placeholder(state.kind().label(), state.kind().label() + " wird gerade angebunden.");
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
