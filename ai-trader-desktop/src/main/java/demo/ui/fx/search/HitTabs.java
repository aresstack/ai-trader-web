package demo.ui.fx.search;

import com.aresstack.aitrader.application.search.HitKind;
import com.aresstack.aitrader.domain.Instrument;
import javafx.css.PseudoClass;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;

import java.util.List;
import java.util.stream.Stream;

/**
 * The kinds of the hits as tabs above them: how many there are, below it what they are. A kind without a hit keeps its
 * place but cannot be chosen. A chosen kind stays chosen while the text changes; as long as nothing of it is found, all
 * hits are shown.
 */
final class HitTabs extends HBox {
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
    private static final PseudoClass EMPTY = PseudoClass.getPseudoClass("empty");

    private final List<Tab> tabs = Stream.concat(Stream.of(new Tab(null)), Stream.of(HitKind.values()).map(Tab::new)).toList();
    private final Runnable changed;
    private List<Instrument> hits = List.of();
    /** Null for all kinds. */
    private HitKind chosen;

    /** @param changed called when the user opens another tab */
    HitTabs(Runnable changed) {
        this.changed = changed;
        getStyleClass().add("hit-tabs");
        getChildren().addAll(tabs);
    }

    /** Sorts new hits into the tabs. */
    void sort(List<Instrument> instruments) {
        hits = List.copyOf(instruments);
        tabs.forEach(Tab::update);
        setVisible(!hits.isEmpty());
        setManaged(!hits.isEmpty());
    }

    /** The hits of the open tab, in their order. */
    List<Instrument> shown() {
        return hits(open());
    }

    /** Opens the tab with all hits again. */
    void reset() {
        choose(null);
    }

    private void choose(HitKind kind) {
        chosen = kind;
        tabs.forEach(Tab::update);
    }

    private HitKind open() {
        return hits(chosen).isEmpty() ? null : chosen;
    }

    private List<Instrument> hits(HitKind kind) {
        return kind == null ? hits : hits.stream().filter(hit -> HitKind.of(hit) == kind).toList();
    }

    /** Labels only: a control would take the keyboard from the field as soon as it is pressed. */
    private final class Tab extends Label {
        private final HitKind kind;
        private final Label count = new Label();

        Tab(HitKind kind) {
            super(kind == null ? "Alle" : kind.label());
            this.kind = kind;
            getStyleClass().add("hit-tab");
            count.getStyleClass().add("hit-tab-count");
            setGraphic(count);
            setContentDisplay(ContentDisplay.TOP);
            setOnMouseClicked(event -> {
                if (event.getButton() != MouseButton.PRIMARY || kind == open() || hits(kind).isEmpty()) return;
                choose(kind);
                changed.run();
            });
        }

        void update() {
            int found = hits(kind).size();
            count.setText(Integer.toString(found));
            pseudoClassStateChanged(EMPTY, found == 0);
            pseudoClassStateChanged(SELECTED, kind == open());
            String meaning = kind == null ? "" : found > 0 ? kind.meaning()
                    : "Nicht unter den Treffern: " + (kind.meaning().isEmpty() ? kind.label() : kind.meaning());
            setTooltip(meaning.isEmpty() ? null : new Tooltip(meaning));
        }
    }
}
