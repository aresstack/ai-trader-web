package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.MultiTimeframeView;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

/** Multi-timeframe analysis following its selection group. */
final class TimeframePanel implements WorkspacePanel {
    private final MultiTimeframeView view;

    TimeframePanel(DesktopContext context) {
        view = new MultiTimeframeView(context.overview(), context.connection());
        view.trend().setRecords(new demo.ui.fx.chart.TrendRecords(context.research()));
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return view.titleProperty();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        if (selection == null) view.show(null, null);
        else view.show(selection.instrument(), selection.listing());
    }

    @Override public demo.ui.fx.present.Presentable presentable() {
        return view.presentation();
    }

    @Override public void close() {
        view.close();
    }
}
