package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.Condition;
import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;
import com.aresstack.aitrader.analysis.research.screener.UsualConditions;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The user's own search in the making: its name and its conditions. The hits below follow every change. */
final class SearchEditor extends VBox {
    private final TextField name = new TextField();
    private final Button save = new Button("Speichern");
    private final IconButton delete = new IconButton(Icons.TRASH, "Suche löschen");
    private final IconButton cancel = new IconButton(Icons.CLOSE, "Schließen, ohne zu speichern");
    private final VBox rows = new VBox(4);
    private final Button add = new Button("Bedingung");
    private final Label found = new Label();
    private final Supplier<Map<Sector, Set<String>>> industries;
    private StockSearch start;
    private Runnable onChanged = () -> { };
    private Consumer<StockSearch> onSaved = search -> { };
    private Runnable onDeleted = () -> { };
    private Runnable onCancelled = () -> { };

    SearchEditor(Supplier<Map<Sector, Set<String>>> industries) {
        this.industries = industries;
        setId("search-editor");
        getStyleClass().add("search-editor");
        setSpacing(6);
        setPadding(new Insets(6, 8, 6, 8));
        name.setId("search-name");
        name.setTooltip(new Tooltip("Name der Suche"));
        name.setMinHeight(Ui.CONTROL_HEIGHT);
        name.setPrefHeight(Ui.CONTROL_HEIGHT);
        name.setMinWidth(80);
        HBox.setHgrow(name, Priority.ALWAYS);
        name.setOnAction(event -> save());
        save.setId("search-save");
        save.getStyleClass().add("primary");
        save.setMinWidth(Region.USE_PREF_SIZE);
        save.setOnAction(event -> save());
        delete.setId("search-delete");
        delete.setOnAction(event -> onDeleted.run());
        cancel.setId("search-cancel");
        cancel.setOnAction(event -> onCancelled.run());
        HBox head = new HBox(6, name, save, delete, cancel);
        head.setAlignment(Pos.CENTER_LEFT);

        add.setId("search-add");
        add.getStyleClass().add("condition-add");
        add.setGraphic(Icons.of(Icons.PLUS, 11));
        add.setMinHeight(Ui.CONTROL_HEIGHT);
        add.setMinWidth(Region.USE_PREF_SIZE);
        add.setTooltip(new Tooltip("Weitere Bedingung, die ebenfalls erfüllt sein muss"));
        ContextMenu menu = new ContextMenu();
        Supplier<List<MenuItem>> items = () -> ConditionMenu.conditions(this::add);
        add.setOnAction(event -> {
            menu.getItems().setAll(items.get());
            menu.show(add, Side.BOTTOM, 0, 2);
        });
        AdvisorMay.open(add, items);
        found.getStyleClass().add("caption");
        found.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox foot = new HBox(6, add, gap, found);
        foot.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(head, rows, foot);
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ESCAPE) return;
            onCancelled.run();
            event.consume();
        });
        setMinHeight(Region.USE_PREF_SIZE);
    }

    void onChanged(Runnable listener) {
        onChanged = listener;
    }

    void onSaved(Consumer<StockSearch> listener) {
        onSaved = listener;
    }

    void onDeleted(Runnable listener) {
        onDeleted = listener;
    }

    void onCancelled(Runnable listener) {
        onCancelled = listener;
    }

    /**
     * @param from the search to change; one of the ready ones is saved as an own search
     * @param kept whether it is an own search that can be deleted
     */
    void open(StockSearch from, boolean kept) {
        start = from;
        delete.setVisible(kept);
        delete.setManaged(kept);
        name.setText(from.name());
        rows.getChildren().clear();
        from.conditions().forEach(condition -> rows.getChildren().add(row(condition)));
        found.setText("");
        named();
    }

    private ConditionRow row(Condition condition) {
        ConditionRow[] own = new ConditionRow[1];
        own[0] = new ConditionRow(condition, industries, this::changed, () -> {
            rows.getChildren().remove(own[0]);
            changed();
        });
        return own[0];
    }

    void add(Condition condition) {
        rows.getChildren().add(row(condition));
        changed();
    }

    private void changed() {
        named();
        onChanged.run();
    }

    /** Without a name of its own a search is called by what it asks. */
    private void named() {
        List<Condition> all = conditions();
        save.setDisable(all.isEmpty());
        name.setPromptText(all.isEmpty() ? "Name der Suche" : ConditionText.describe(all.getFirst()) + (all.size() > 1 ? " und mehr" : ""));
    }

    List<Condition> conditions() {
        List<Condition> all = new ArrayList<>();
        rows.getChildren().forEach(row -> all.add(((ConditionRow) row).condition()));
        return all;
    }

    /** The search as it stands; hits come in the order of what it asks first. */
    StockSearch draft() {
        String wanted = name.getText().isBlank() ? name.getPromptText() : name.getText().strip();
        StockSearch now = new StockSearch(start.id(), wanted, start.purpose(), conditions(), start.order(), start.descending());
        return now.conditions().equals(start.conditions()) ? now : UsualConditions.ordered(now);
    }

    private void save() {
        if (!conditions().isEmpty()) onSaved.accept(draft());
    }

    /** How many shares meet every single condition, and all of them. */
    void counts(List<Integer> single, int hits, int of) {
        for (int i = 0; i < rows.getChildren().size(); i++) {
            ((ConditionRow) rows.getChildren().get(i)).count(i < single.size() ? single.get(i) : -1, of);
        }
        found.setText(conditions().isEmpty() ? "" : hits == 1 ? "1 Treffer" : hits + " Treffer");
    }

    TextField name() {
        return name;
    }
}
