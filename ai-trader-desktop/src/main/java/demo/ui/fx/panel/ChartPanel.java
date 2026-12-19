package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;

/** Chart following its group; venue and chart settings changes go back through commands. */
final class ChartPanel implements WorkspacePanel {
    private final HistoricalChartView view;
    private PanelState state;

    ChartPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        view = new HistoricalChartView(context.overview(), context.connection());
        view.setLinked(state.linked());
        if (context.trades() != null) view.setTradeActivity(context.trades().activityProperty());
        view.setIndicatorProfiles(context.indicatorProfiles());
        view.setOnSettingsChanged(settings -> workspace.execute(new WorkspaceCommand.ConfigureChart(
                state.panelId(), null, settings.range(), settings.period(), settings.style(), settings.showVolume(),
                settings.overlays())));
        view.setOnListingChosen(listing -> {
            if (this.state.linked()) {
                workspace.execute(new WorkspaceCommand.SelectListing(
                        this.state.group(), listing, null, this.state.panelId()));
            }
        });
        apply(state);
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return view.titleProperty();
    }

    @Override public List<MenuItem> options() {
        return view.optionsMenu();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        view.setLinked(updated.linked());
        if (updated.settings() instanceof PanelSettings.ChartSettings settings) view.applySettings(settings);
    }

    @Override public void selectionChanged(Selection selection) {
        if (selection == null) view.showSelection(null, null);
        else view.showSelection(selection.instrument(), selection.listing());
    }

    @Override public void close() {
        view.close();
    }
}
