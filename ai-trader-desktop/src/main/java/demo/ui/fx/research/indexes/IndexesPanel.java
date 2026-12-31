package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.DayPrice;
import com.aresstack.aitrader.application.indexes.IndexGuide;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.indexes.IndexesView.Show;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableMap;
import javafx.geometry.BoundingBox;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The market overview as a window: the indexes and what is in them. No instrument changes it. */
public final class IndexesPanel implements WorkspacePanel {
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Marktübersicht");
    private final IndexesView view;
    private final Presentable selected = new Shown();

    public IndexesPanel(DesktopContext context, FxWorkspace workspace, String panelId) {
        view = new IndexesView(context, workspace, panelId);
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
        return selected;
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void scopeChanged(MarketScope scope) {
        view.show(scope);
    }

    @Override public ObservableMap<MarketScope.Part, String> outOfScope() {
        return view.gaps();
    }

    @Override public void close() {
        view.close();
    }

    /** The selected index: what it says about itself, how its companies stand and its course. */
    private final class Shown implements Presentable {
        private static final String INDEX = "index", BREADTH = "breadth", CHART = "chart";

        /** Region, country and line of business fold away in a narrow window; they are settings all the same. */
        @Override public List<Choice> choices() {
            if (!view.folded()) return List.of();
            List<Choice> choices = new ArrayList<>();
            for (CompactComboBox<String> box : view.filters()) {
                List<String> options = box.getItems().stream().map(box.getConverter()::toString).toList();
                choices.add(new Choice(box.getAccessibleText(), box.getConverter().toString(box.getValue()), options,
                        wish -> box.setValue(box.getItems().get(options.indexOf(wish))), "Filter"));
            }
            return choices;
        }

        @Override public String heading() {
            return "Ausgewählter Index";
        }

        @Override public List<Item> items() {
            IndexDetail detail = view.detailPart();
            IndexRow index = detail.index();
            if (index == null || view.shown() == Show.COMPANIES) return List.of();
            List<Item> items = new ArrayList<>();
            DayPrice price = index.price().get();
            String meaning = IndexGuide.bundled().meaning(index.isin());
            items.add(new Item(INDEX, index.name() + (price.known() ? ": " + QuoteColumns.amount(price.price(), true) + " Punkte" : "")
                    + (Double.isNaN(price.change()) ? "" : ", " + Change.percent(price.change(), 2) + " am letzten Handelstag") + (meaning.isEmpty() ? "" : ". " + meaning)));
            String said = detail.breadth().said();
            if (!said.isEmpty()) items.add(new Item(BREADTH, "Von den Werten des Index: " + said));
            if (detail.chart().isVisible()) items.add(new Item(CHART, "Chart von " + index.name() + ", " + detail.chart().range().label()));
            return items;
        }

        @Override public Optional<Spot> show(String id) {
            IndexDetail detail = view.detailPart();
            return switch (id) {
                case INDEX -> Optional.of(whole(detail.name()));
                case BREADTH -> detail.breadth().isVisible() ? Optional.of(whole(detail.breadth())) : Optional.of(whole(detail.name()));
                case CHART -> detail.chart().isVisible() ? Optional.of(whole(detail.chart())) : Optional.empty();
                default -> Optional.empty();
            };
        }

        private static Spot whole(Node node) {
            return new Spot(node, () -> new BoundingBox(0, 0, node.getLayoutBounds().getWidth(), node.getLayoutBounds().getHeight()));
        }

        @Override public void release() {
        }

        @Override public boolean loading() {
            return view.loading();
        }
    }
}
