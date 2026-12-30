package demo.ui.fx.search;

import com.aresstack.aitrader.application.search.HitKind;
import javafx.css.PseudoClass;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The kinds of the hits as tabs above them: how many there are, below it what they are. A kind without a hit keeps its
 * place but cannot be chosen. A chosen kind stays chosen while the text changes; as long as nothing of it is found, all
 * hits are shown.
 */
final class HitTabs extends HBox {
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
    private static final PseudoClass EMPTY = PseudoClass.getPseudoClass("empty");

    private final Tab all = new Tab("Alle", "", row -> true);
    private final List<Tab> tabs = new ArrayList<>(List.of(all));
    private final Runnable changed;
    private List<HitRow> hits = List.of();
    private Tab chosen = all;

    /** @param changed called when the user opens another tab */
    HitTabs(Runnable changed) {
        this.changed = changed;
        getStyleClass().add("hit-tabs");
        for (HitKind kind : HitKind.values()) {
            tabs.add(new Tab(kind.label(), kind.meaning(),
                    row -> row instanceof HitRow.Security security && HitKind.of(security.instrument()) == kind));
        }
        getChildren().addAll(tabs);
    }

    /** Adds the tab for what the program itself has to offer. */
    void addProgram() {
        Tab program = new Tab("Programm", "Fenster, Befehle, Einstellungen, Anleitungen und Fachbegriffe", HitRow.Program.class::isInstance);
        tabs.add(program);
        getChildren().add(program);
    }

    /** Sorts new hits into the tabs. */
    void sort(List<HitRow> rows) {
        hits = List.copyOf(rows);
        tabs.forEach(Tab::update);
        setVisible(!hits.isEmpty());
        setManaged(!hits.isEmpty());
    }

    /** The hits of the open tab, in their order. */
    List<HitRow> shown() {
        return open().hits();
    }

    /** Opens the tab with all hits again. */
    void reset() {
        choose(all);
    }

    private void choose(Tab tab) {
        chosen = tab;
        tabs.forEach(Tab::update);
    }

    private Tab open() {
        return chosen.hits().isEmpty() ? all : chosen;
    }

    /** Labels only: a control would take the keyboard from the field as soon as it is pressed. */
    private final class Tab extends Label {
        private final String meaning;
        private final Predicate<HitRow> holds;
        private final Label count = new Label();

        /** @param meaning what belongs to it, where the title does not say it all; otherwise empty */
        Tab(String title, String meaning, Predicate<HitRow> holds) {
            super(title);
            this.meaning = meaning;
            this.holds = holds;
            getStyleClass().add("hit-tab");
            count.getStyleClass().add("hit-tab-count");
            setGraphic(count);
            setContentDisplay(ContentDisplay.TOP);
            setOnMouseClicked(event -> {
                if (event.getButton() != MouseButton.PRIMARY || this == open() || hits().isEmpty()) return;
                choose(this);
                changed.run();
            });
        }

        List<HitRow> hits() {
            return hits.stream().filter(holds).toList();
        }

        void update() {
            int found = hits().size();
            count.setText(Integer.toString(found));
            pseudoClassStateChanged(EMPTY, found == 0);
            pseudoClassStateChanged(SELECTED, this == open());
            String tip = found > 0 || this == all ? meaning : "Nicht unter den Treffern: " + (meaning.isEmpty() ? getText() : meaning);
            setTooltip(tip.isEmpty() ? null : new Tooltip(tip));
        }
    }
}
