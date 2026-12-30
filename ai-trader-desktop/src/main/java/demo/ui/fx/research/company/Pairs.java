package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.CompanyFacts;
import demo.ui.fx.research.briefing.Bits;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.Optional;

/** Names and beside each what stands for it, e.g. "Mitarbeiter" and their number. */
final class Pairs extends GridPane {
    private List<CompanyFacts.Fact> shown;

    Pairs() {
        getStyleClass().add("pairs");
        ColumnConstraints names = new ColumnConstraints(), values = new ColumnConstraints();
        names.setMinWidth(Region.USE_PREF_SIZE);
        values.setHgrow(Priority.ALWAYS);
        values.setMinWidth(40);
        getColumnConstraints().setAll(names, values);
    }

    /** Where the value of this name stands. */
    Optional<Node> value(String name) {
        for (int i = 0; shown != null && i < shown.size(); i++) if (shown.get(i).name().equals(name)) return Optional.of(getChildren().get(2 * i + 1));
        return Optional.empty();
    }

    /** @param last nodes below the values, e.g. a link */
    void show(List<CompanyFacts.Fact> facts, Node... last) {
        if (facts.equals(shown) && getChildren().size() == 2 * facts.size() + last.length) return;
        shown = List.copyOf(facts);
        getChildren().clear();
        int row = 0;
        for (CompanyFacts.Fact fact : shown) {
            Label name = Bits.whole(fact.name(), "row-name"), value = Bits.wrapped(fact.value());
            Bits.tip(name, fact.explanation());
            Bits.tip(value, fact.explanation());
            setValignment(name, VPos.TOP);
            addRow(row++, name, value);
        }
        for (Node node : last) add(node, 1, row++);
    }
}
