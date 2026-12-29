package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.informer.FundamentalChartView;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

/** Fiscal-year figures of the group's selection as series over the years, under its price. */
final class FundamentalChartPanel implements WorkspacePanel {
    private final FundamentalChartView view;

    FundamentalChartPanel(DesktopContext context) {
        view = new FundamentalChartView(context);
    }

    @Override public demo.ui.fx.present.Presentable presentable() {
        return view.presentation();
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return view.titleProperty();
    }

    @Override public void refresh() {
        view.refresh();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        view.show(selection == null ? null : selection.instrument(), selection == null ? null : selection.listing());
    }

    @Override public void close() {
        view.close();
    }
}
