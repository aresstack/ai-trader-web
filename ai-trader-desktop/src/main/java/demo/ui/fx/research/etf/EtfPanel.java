package demo.ui.fx.research.etf;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.etf.EtfDesk.Compared;
import demo.ui.fx.research.etf.FundCompare.Line;
import demo.ui.fx.research.screener.Change;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.BoundingBox;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The ETF screener as a window. */
final class EtfPanel implements WorkspacePanel {
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("ETF-Screener");
    private final EtfView view;
    private final Presentable compared = new Shown();

    EtfPanel(EtfView view) {
        this.view = view;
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
        return compared;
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

    /** The painted lines, and the figures below them line by line. */
    private final class Shown implements Presentable {
        private static final String CHART = "chart", LINE = "line-";

        @Override public String heading() {
            return "ETFs im Vergleich";
        }

        @Override public List<Item> items() {
            List<Compared> funds = view.comparison().shown().funds();
            if (funds.isEmpty() || !view.comparison().isVisible() || view.comparison().getParent() == null) return List.of();
            List<Item> items = new ArrayList<>();
            List<String> names = funds.stream().map(one -> one.fund().about().shortName()).toList();
            double[][] percent = view.chart().lines().percent();
            if (view.chart().isVisible() && !view.chart().lines().isEmpty()) {
                List<String> ends = new ArrayList<>();
                for (int i = 0; i < names.size() && i < percent.length; i++) {
                    double last = percent[i].length == 0 ? Double.NaN : percent[i][percent[i].length - 1];
                    if (!Double.isNaN(last)) ends.add(names.get(i) + " " + Change.percent(last, 1));
                }
                String note = view.chart().note();
                items.add(new Item(CHART, "Chart, Veränderung über " + view.chart().span().value().label() + (note.isEmpty() ? "" : " (" + note + ")") + ": " + String.join(", ", ends)));
            }
            List<Line> lines = view.comparison().lines();
            for (int at = 0; at < lines.size(); at++) {
                List<String> cells = lines.get(at).cells(), values = new ArrayList<>();
                for (int i = 1; i < cells.size() && i <= names.size(); i++) values.add(names.get(i - 1) + " " + cells.get(i));
                items.add(new Item(LINE + at, cells.getFirst() + ": " + String.join(", ", values)));
            }
            return items;
        }

        @Override public Optional<Spot> show(String id) {
            if (CHART.equals(id)) {
                Node plot = view.chart().plot();
                return Optional.of(new Spot(plot, () -> new BoundingBox(0, 0, plot.getLayoutBounds().getWidth(), plot.getLayoutBounds().getHeight())));
            }
            List<Line> lines = view.comparison().lines();
            return lines.stream().filter(line -> id.equals(LINE + lines.indexOf(line))).findFirst().map(line -> {
                view.comparison().reveal(line);
                return new Spot(line.grid(), line::area);
            });
        }

        @Override public void release() {
        }

        @Override public boolean loading() {
            return view.loading();
        }
    }
}
