package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.time.Clock;
import java.util.List;

/** The window "Handelsideen"; it is about the whole market, so no chosen security changes it. */
final class IdeasPanel implements WorkspacePanel {
    private final IdeasView view;
    private final IdeasDesk desk;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Handelsideen");

    IdeasPanel(DesktopContext context, FxWorkspace workspace, IdeasDesk desk, DebateDesk debates, Clock clock) {
        this.desk = desk;
        view = new IdeasView(context, workspace, desk, debates, clock);
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return view.options();
    }

    @Override public Presentable presentable() {
        return view.presentable();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        desk.refresh();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        view.close();
    }
}
