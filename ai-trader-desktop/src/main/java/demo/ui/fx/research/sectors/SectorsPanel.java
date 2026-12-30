package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.research.screener.DetailPresentation;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.BoundingBox;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.Optional;

/** The sectors as a window of their own and as a tab of the market overview. */
final class SectorsPanel implements WorkspacePanel {
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Branchen");
    private final SectorsView view;
    private final Presentable stock, group;

    SectorsPanel(SectorsView view) {
        this.view = view;
        stock = new DetailPresentation(view.stock(), "Chart der ausgewählten Aktie", view::loading);
        group = new Course();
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
        return view.stock().isVisible() ? stock : group;
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        view.close();
    }

    /** The painted course of the selected sector beside the market. */
    private final class Course implements Presentable {
        private static final String ID = "course";

        @Override public String heading() {
            return "Verlauf der ausgewählten Branche";
        }

        @Override public List<Item> items() {
            GroupChart.Course course = view.group().chart().course();
            if (!course.drawn() || !view.group().isVisible()) return List.of();
            return List.of(new Item(ID, course.name() + " über " + view.group().range().value().label() + ": " + Change.percent(course.last(), 1)
                    + (course.compared() ? ", " + course.against() + " in derselben Zeit " + Change.percent(course.lastOfMarket(), 1) : "")));
        }

        @Override public Optional<Spot> show(String id) {
            Node plot = view.group().chart().plot();
            return ID.equals(id) ? Optional.of(new Spot(plot, () -> new BoundingBox(0, 0, plot.getLayoutBounds().getWidth(), plot.getLayoutBounds().getHeight())))
                    : Optional.empty();
        }

        @Override public void release() {
        }

        @Override public boolean loading() {
            return view.loading();
        }
    }
}
