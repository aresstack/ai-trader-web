package demo.ui.fx.world;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.world.MarketCentres;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

import java.time.Instant;

/** The globe as a workspace panel; it shows the world, not one instrument. */
public final class WorldPanel implements WorkspacePanel {
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.WORLD.label());
    private final GlobeView globe;

    public WorldPanel(DesktopContext context) {
        globe = new GlobeView(MarketCentres.major(), Instant::now, context.worker());
    }

    @Override public Node node() {
        return globe;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        globe.refresh();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        globe.close();
    }
}
