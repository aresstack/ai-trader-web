package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap.Cell;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout.Box;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.screener.Change;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** The market map as a window of its own and as a tab of the market overview. */
final class MapPanel implements WorkspacePanel {
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Marktkarte");
    private final MapView view;
    private final Presentable tiles = new Tiles();

    MapPanel(MapView view) {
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
        return tiles;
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

    /** The tiles and the frames around them, for an advisor to name and point at. */
    private final class Tiles implements Presentable {
        /** A map of a whole index has hundreds of tiles; the largest carry the picture. */
        private static final int MOST = 150;
        private static final String WHOLE = "Ganzer Markt";

        @Override public String heading() {
            return "Kacheln der Marktkarte, Veränderung über " + view.period().value().label() + ", Fläche nach " + view.size().value().label() + ", die größten zuerst";
        }

        @Override public List<Choice> choices() {
            if (view.map() == null) return List.of();
            List<String> places = new ArrayList<>(List.of(WHOLE));
            view.map().sectors().forEach(sector -> places.add(sector.name()));
            String now = view.zoom() == null ? WHOLE : view.map().tree().find(view.zoom()).map(row -> row.name()).orElse(WHOLE);
            return List.of(new Choice("Ausschnitt", now, places, name -> view.zoomTo(view.map().sectors().stream()
                    .filter(sector -> sector.name().equals(name)).findFirst().map(Cell::key).orElse(null))));
        }

        @Override public List<Item> items() {
            List<Item> all = all();
            long frames = boxes().stream().filter(Tiles::captioned).count();
            return all.subList(0, (int) Math.min(all.size(), frames + MOST));
        }

        @Override public List<Item> all() {
            List<Item> items = new ArrayList<>();
            boxes().stream().filter(Tiles::captioned).forEach(box -> items.add(item(box)));
            boxes().stream().filter(box -> !box.frame()).sorted(Comparator.comparingDouble((Box box) -> box.bounds().area()).reversed())
                    .forEach(box -> items.add(item(box)));
            return items;
        }

        private List<Box> boxes() {
            return view.map() == null || view.canvas().layoutOfTiles() == null ? List.of() : view.canvas().layoutOfTiles().boxes();
        }

        private static boolean captioned(Box box) {
            return box.frame() && box.caption().area() > 0;
        }

        private static Item item(Box box) {
            Cell cell = box.cell();
            String change = Double.isNaN(cell.change()) ? "Veränderung nicht bekannt" : Change.percent(cell.change(), 1);
            String what = switch (cell.level()) {
                case SECTOR -> "Branche ";
                case INDUSTRY -> "Teilbranche ";
                default -> "";
            };
            String symbol = cell.level() == Level.STOCK ? cell.stocks().getFirst().symbol() : "";
            return new Item(cell.key(), what + cell.name() + (symbol == null || symbol.isBlank() ? "" : " (" + symbol + ")") + ": " + change);
        }

        @Override public Optional<Spot> show(String id) {
            if (view.canvas().area(id) == null) return Optional.empty();
            // Looked up anew every time: the tiles move when the window changes its size.
            return Optional.of(new Spot(view.canvas(), () -> view.canvas().area(id)));
        }

        @Override public void release() {
        }

        @Override public boolean loading() {
            return view.loading();
        }
    }
}
