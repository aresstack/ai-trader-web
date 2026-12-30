package demo.ui.fx.research.journal;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.workspace.PanelKind;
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

import java.util.List;
import java.util.function.Supplier;

/** The window "Handelstagebuch"; it is about all trades, so no chosen security changes it. */
final class JournalPanel implements WorkspacePanel {
    private final JournalView view;
    private final JournalDesk desk;
    private final Presentable presentation;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.JOURNAL.label());

    JournalPanel(DesktopContext context, FxWorkspace workspace, JournalDesk desk, Supplier<AdvisorVoice> voice) {
        this.desk = desk;
        view = new JournalView(context, workspace, desk, voice);
        presentation = view.detail().chart().presentation();
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public Presentable presentable() {
        return presentation;
    }

    @Override public List<MenuItem> options() {
        return view.options();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        desk.journal().refresh();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        view.close();
    }
}
