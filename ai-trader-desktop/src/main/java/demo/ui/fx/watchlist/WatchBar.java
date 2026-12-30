package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.Line;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.View;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.TextWidths;
import demo.ui.fx.ui.Toolbar;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The controls above a watchlist: which list, a search in it, its order, its look, its columns, and what can be done with
 * lists. A narrow window shows pictures and opens the search field below them, a wide one has room for words.
 */
final class WatchBar extends VBox {
    /** What the window does with the choices. */
    interface Handler {
        void list(ListChoice list);

        void search(String words);

        void order(WatchOrder order);

        /** Whether anything on the list in the window has what decides this order. */
        boolean known(WatchOrder order);

        void view(View view);

        void line(Line line);
    }

    /** From here on the search field stands in the row itself, and from there on the choices say in words what is chosen. */
    private static final double WIDE = 480, WORDED = 700;
    private static final double WIDEST_NAME = 230;
    /** The picture of a list with the space behind it. */
    private static final double PICTURE = 13, PICTURED = 18;
    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("active");
    private static final String ORDER = "M7 4 V20 M3.5 16.5 L7 20 L10.5 16.5 M14 6 H21 M14 12 H19 M14 18 H17";
    private static final String LINES = "M4 5 H15 M4 9 H11 M4 15 H15 M4 19 H11 M19 5 H20 M19 15 H20";
    private static final String TABLE = "M4 5 H20 V19 H4 Z M4 10 H20 M4 14.5 H20 M10 5 V19";
    private static final String TILES = "M4 4 H10.5 V10.5 H4 Z M13.5 4 H20 V10.5 H13.5 Z M4 13.5 H10.5 V20 H4 Z M13.5 13.5 H20 V20 H13.5 Z";

    private final ComboBox<ListChoice> lists = new CompactComboBox<>(ListChoice::name);
    private final SearchField search = new SearchField("In der Liste suchen");
    private final IconButton magnifier = new IconButton(Icons.SEARCH, "In der Liste suchen", "Strg+F");
    private final IconChoice<WatchOrder> order = new IconChoice<>("Reihenfolge", ORDER);
    private final IconChoice<View> view = new IconChoice<>("Ansicht", TABLE);
    private final Map<Line, RadioMenuItem> line;
    private final IconButton columns = new IconButton(Icons.LIST, "Spalten ein- und ausblenden");
    private final IconButton manage = new IconButton(Icons.MORE, "Watchlist anlegen, umbenennen, löschen");
    private final Toolbar row = new Toolbar();
    private final HBox below = new HBox(search);
    private final Region gap = new Region();
    private boolean wide;
    private boolean searching;
    private boolean table = true;
    /** The choices are set from here, not by the user. */
    private boolean following;

    WatchBar(Handler handler) {
        lists.setMaxWidth(Double.MAX_VALUE);
        lists.setMinWidth(0);
        lists.setId("watchlist-choice");
        lists.setAccessibleText("Watchlist");
        lists.setTooltip(new Tooltip("Watchlist wählen"));
        lists.setCellFactory(ignored -> new Entry(true));
        lists.setButtonCell(new Entry(false));
        lists.valueProperty().addListener((observable, before, value) -> {
            if (following) return;
            explain(value);
            handler.list(value);
        });
        for (WatchOrder each : WatchOrder.values()) order.add(each, each.label());
        order.setOnChosen(handler::order);
        order.explain(WatchOrder::about, each -> each.missing() == null || handler.known(each) ? null : each.missing());
        view.add(View.AUTOMATIC, View.AUTOMATIC.label()).add(View.LINES, View.LINES.label()).add(View.TABLE, View.TABLE.label());
        view.setOnChosen(handler::view);
        Map<Line, String> labels = new LinkedHashMap<>();
        labels.put(Line.DAY, "Kurslinie von heute");
        labels.put(Line.WEEKS, "Kurslinie der letzten vier Wochen");
        line = view.and(labels, handler::line);

        search.getStyleClass().add("watch-search");
        search.textField().setId("watchlist-search");
        search.textProperty().addListener((observable, before, words) -> {
            magnifier.pseudoClassStateChanged(ACTIVE, !search.getText().isBlank());
            handler.search(search.getText());
        });
        search.textField().setOnKeyPressed(event -> {
            if (event.getCode() != KeyCode.ESCAPE) return;
            stopSearching();
            event.consume();
        });
        magnifier.setOnAction(event -> {
            if (searching) stopSearching();
            else startSearching("");
        });
        AdvisorMay.press(magnifier);
        below.getStyleClass().add("watch-search-row");
        HBox.setHgrow(search, Priority.ALWAYS);
        HBox.setHgrow(gap, Priority.ALWAYS);
        search.setMaxWidth(Double.MAX_VALUE);
        widthProperty().addListener((observable, before, width) -> arrange(width.doubleValue()));
        rebuild();
    }

    ComboBox<ListChoice> lists() {
        return lists;
    }

    IconButton columns() {
        return columns;
    }

    IconButton manage() {
        return manage;
    }

    /** Take the lists over without telling the window that one was chosen. */
    void lists(List<ListChoice> all, ListChoice shown) {
        following = true;
        try {
            if (!lists.getItems().equals(all)) lists.getItems().setAll(all);
            lists.setValue(shown);
            explain(shown);
            Confidential.mark(shown != null && shown.automatic() == null && !shown.index(), lists);
            // By itself the control would be as wide as an empty list of entries, not as its names.
            double longest = all.stream().mapToDouble(list -> TextWidths.of(list.name(), Font.font(12))).max().orElse(0);
            lists.setPrefWidth(Math.max(96, Math.min(WIDEST_NAME, longest + 40 + PICTURED)));
        } finally {
            following = false;
        }
    }

    /** What is on a list that fills itself is told by its tooltip, also where only a short form of its name fits. */
    private void explain(ListChoice shown) {
        String about = shown == null ? null : about(shown);
        lists.getTooltip().setText(about == null ? "Watchlist wählen" : shown.name() + ": " + about);
    }

    /** What is special about a list; null for one of the user that is like the others. */
    private static String about(ListChoice list) {
        return list.automatic() != null ? list.automatic().about() : list.standard() ? "Standardliste, jeder Stern legt seinen Wert hierher" : null;
    }

    /**
     * @param settings  as the rows stand on screen
     * @param effective what the automatic view has chosen for this width
     */
    void show(WatchlistSettings settings, View effective) {
        view.show(settings.view());
        view.icon(switch (effective) {
            case LINES -> LINES;
            case TILES -> TILES;
            default -> TABLE;
        });
        line.get(settings.line()).setSelected(true);
        WatchOrder known = WatchOrder.of(settings);
        if (known != null) order.show(known);
        else order.showOther("nach " + QuoteColumn.parse(settings.sortColumn()).map(QuoteColumn::label).orElse("Spalte"));
        boolean columned = effective == View.TABLE;
        if (columned == table) return;
        table = columned;
        rebuild();
    }

    /**
     * A list with the picture of its kind. In the closed control only the standard list and those that fill themselves have one,
     * and only where it does not take the room of the name; where that does not fit either, a short form of it stands there.
     */
    private static final class Entry extends ListCell<ListChoice> {
        private final boolean open;
        private Node picture;

        private Entry(boolean open) {
            this.open = open;
        }

        @Override protected void updateItem(ListChoice list, boolean empty) {
            super.updateItem(list, empty);
            boolean known = !empty && list != null;
            boolean automatic = known && list.automatic() != null, standard = known && list.standard();
            getStyleClass().remove("first-automatic");
            if (open && automatic && getIndex() > 0 && getListView().getItems().get(getIndex() - 1).automatic() == null) getStyleClass().add("first-automatic");
            setText(known ? list.name() : null);
            picture = standard ? Stars.standardStar() : known && (open || automatic) ? Icons.of(list.icon(), PICTURE) : null;
            setGraphic(picture);
            setAccessibleText(standard ? list.name() + ", Standardliste" : null);
            setTooltip(open && known && about(list) != null ? new Tooltip(about(list)) : null);
        }

        @Override protected void layoutChildren() {
            if (!open && picture != null) {
                double room = getWidth() - snappedLeftInset() - snappedRightInset();
                String name = getItem().name();
                if (!fits(name, room) && getItem().automatic() != null) name = getItem().automatic().brief();
                Node fitting = fits(name, room - PICTURED) ? picture : null;
                if (!name.equals(getText())) setText(name);
                if (fitting != getGraphic()) setGraphic(fitting);
            }
            super.layoutChildren();
        }

        private boolean fits(String text, double room) {
            return TextWidths.of(text, getFont()) + 1 <= room;
        }
    }

    // ── Search ─────────────────────────────────────────────────

    /** Open the search with these letters, e.g. the first one typed while the list had the focus. */
    void startSearching(String letters) {
        searching = true;
        if (!wide) rebuild();
        search.textField().requestFocus();
        if (!letters.isEmpty()) {
            search.textField().appendText(letters);
            search.textField().end();
        } else {
            search.textField().selectAll();
        }
    }

    void stopSearching() {
        endSearch();
        onStopped.accept(null);
    }

    /** The whole list is shown again; whoever has the keyboard keeps it. */
    void endSearch() {
        searching = false;
        search.textField().clear();
        if (!wide) rebuild();
    }

    private Consumer<Void> onStopped = nothing -> { };

    /** Called when the search is closed: the list gets the focus back. */
    void setOnStopped(Runnable handler) {
        onStopped = nothing -> handler.run();
    }

    // ── Layout ─────────────────────────────────────────────────

    private void arrange(double width) {
        boolean words = width >= WORDED;
        if (order.worded() != words) {
            order.worded(words);
            view.worded(words);
        }
        if (width >= WIDE == wide) return;
        wide = !wide;
        // What is typed stays a search, wherever the field stands.
        searching = searching || !search.getText().isBlank();
        boolean focused = search.textField().isFocused();
        rebuild();
        if (focused) search.textField().requestFocus();
    }

    private void rebuild() {
        List<Node> controls = new ArrayList<>();
        controls.add(lists);
        if (wide) {
            HBox.setHgrow(lists, Priority.NEVER);
            lists.setMinWidth(Region.USE_PREF_SIZE);
            lists.setMaxWidth(WIDEST_NAME);
            search.setMinWidth(90);
            search.setMaxWidth(260);
            search.setPrefWidth(220);
            below.getChildren().clear();
            controls.add(search);
            controls.add(gap);
        } else {
            HBox.setHgrow(lists, Priority.ALWAYS);
            lists.setMinWidth(0);
            lists.setMaxWidth(Double.MAX_VALUE);
            search.setMaxWidth(Double.MAX_VALUE);
            controls.add(magnifier);
        }
        controls.add(order);
        controls.add(view);
        if (table) controls.add(columns);
        controls.add(manage);
        row.getStyleClass().remove("narrow");
        if (!wide) row.getStyleClass().add("narrow");
        row.getChildren().setAll(controls);
        if (!wide) below.getChildren().setAll(search);
        getChildren().setAll(wide || !searching ? List.of(row) : List.of(row, below));
    }
}
