package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Part;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.MapChangeListener;
import javafx.collections.ObservableMap;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the list of a window is narrowed to, in its title bar: "Japan ×", "Halbleiter ×". One click shows
 * everything again, here and in the windows linked with this one. What the window cannot be narrowed to as things
 * stand is grey and says why.
 */
final class ScopeChips extends HBox {
    private static final PseudoClass UNUSED = PseudoClass.getPseudoClass("unused");

    private final FxWorkspace workspace;
    private final Map<Part, Button> chips = new EnumMap<>(Part.class);
    private final ObservableMap<Part, String> gaps;
    private final MapChangeListener<Part, String> gapsChanged = change -> arrange();
    private final ReadOnlyBooleanWrapper naming = new ReadOnlyBooleanWrapper();
    private final ReadOnlyStringWrapper text = new ReadOnlyStringWrapper("");
    private PanelState state;
    private MarketScope scope = MarketScope.ALL;

    /** @param gaps see {@link WorkspacePanel#outOfScope()}; null for a window that can use everything */
    ScopeChips(PanelState state, FxWorkspace workspace, ObservableMap<Part, String> gaps) {
        super(4);
        this.state = state;
        this.workspace = workspace;
        this.gaps = gaps == null ? FXCollections.emptyObservableMap() : gaps;
        getStyleClass().add("scope-chips");
        setAlignment(Pos.CENTER_LEFT);
        for (Part part : Part.values()) chips.put(part, chip(part));
        this.gaps.addListener(gapsChanged);
        arrange();
    }

    private Button chip(Part part) {
        Button chip = new Button();
        chip.getStyleClass().add("scope-chip");
        chip.setId("scope-" + part.name().toLowerCase(Locale.ROOT) + "-" + state.panelId());
        chip.setGraphic(Icons.of(Icons.CLOSE, 9));
        chip.setContentDisplay(ContentDisplay.RIGHT);
        chip.setTooltip(new Tooltip());
        AdvisorMay.press(chip).setOnAction(event -> {
            if (part == Part.PLACE) workspace.showPlace(null);
            else workspace.showBranch(null);
        });
        return chip;
    }

    /** Whether something is shown: then it belongs before the window's name, with a dash. */
    ReadOnlyBooleanProperty naming() {
        return naming.getReadOnlyProperty();
    }

    void apply(PanelState updated) {
        state = updated;
        arrange();
    }

    void show(MarketScope value) {
        scope = value;
        arrange();
    }

    /** What stands there as one text, for the task bar; empty for nothing. */
    ReadOnlyStringProperty text() {
        return text.getReadOnlyProperty();
    }

    /** The scope without the parts the window leaves out because they mean nothing for what it shows. */
    private MarketScope shown() {
        return new MarketScope(hidden(Part.PLACE) ? null : scope.place(), hidden(Part.BRANCH) ? null : scope.branch());
    }

    private boolean hidden(Part part) {
        return gaps.containsKey(part) && gaps.get(part).isEmpty();
    }

    private void arrange() {
        MarketScope shown = shown();
        List<Button> present = new ArrayList<>();
        for (Part part : Part.values()) {
            if (!shown.has(part)) continue;
            Button chip = chips.get(part);
            String name = part == Part.PLACE ? shown.place().name() : shown.branch().name();
            String gap = gaps.getOrDefault(part, "");
            chip.setText(name);
            chip.setAccessibleText("Filter " + name + " entfernen");
            chip.getTooltip().setText((gap.isEmpty() ? "Zeigt nur " + name + "." : gap) + "\n" + undoing());
            chip.pseudoClassStateChanged(UNUSED, !gap.isEmpty());
            present.add(chip);
        }
        if (!getChildren().equals(present)) getChildren().setAll(present);
        setManaged(!present.isEmpty());
        setVisible(!present.isEmpty());
        naming.set(!present.isEmpty());
        text.set(shown.name());
    }

    private String undoing() {
        if (!state.linked()) return "Ein Klick entfernt den Filter.";
        return "Ein Klick entfernt den Filter, auch in den " + state.colour().map(ColourGroup::label)
                .map(colour -> "anderen Fenstern der Gruppe " + colour).orElse("verknüpften Fenstern") + ".";
    }

    void close() {
        gaps.removeListener(gapsChanged);
    }
}
