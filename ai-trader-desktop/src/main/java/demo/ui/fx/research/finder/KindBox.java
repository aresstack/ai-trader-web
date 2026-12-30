package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.ui.CompactComboBox;
import javafx.scene.control.Tooltip;

import java.util.function.Consumer;

/**
 * The choice of the kind of product. The open list says in one sentence what each kind is good for, so that nobody has
 * to know the names beforehand; what cannot gain with the present expectation is greyed out and says why.
 */
final class KindBox extends CompactComboBox<Kinds> {
    private static final int ROWS = 8;
    private View view = View.RISES;
    private boolean index, filling;

    KindBox(FinderKind window, Consumer<Kinds> chosen) {
        super(Kinds::label);
        setId("finder-kinds");
        setAccessibleText("Produktart");
        setVisibleRowCount(ROWS);
        getItems().setAll(Kinds.offered(window));
        setCellFactory(list -> new Entry());
        valueProperty().addListener((observable, before, now) -> {
            if (filling || now == null || now.equals(before)) return;
            // The keyboard reaches greyed-out entries as well.
            if (now.refusal(view, index).isPresent()) show(before, view, index);
            else chosen.accept(now);
        });
    }

    /** What is chosen, and for which expectation; without telling anybody. */
    void show(Kinds kinds, View expected, boolean onIndex) {
        filling = true;
        boolean other = expected != view || onIndex != index;
        view = expected;
        index = onIndex;
        if (other) {
            // The cells of the open list are made anew, greyed out for the new expectation.
            setCellFactory(list -> new Entry());
        }
        setValue(kinds);
        filling = false;
        setTooltip(new Tooltip(tip(kinds)));
    }

    private String tip(Kinds kinds) {
        return kinds == null ? "Produktart" : kinds.refusal(view, index).orElse(kinds.purpose() + (kinds.risk().isEmpty() ? "" : "\n" + kinds.risk()));
    }

    /** A greyed-out entry gets no mouse and so no tooltip: the reason stands in the entry itself. */
    private final class Entry extends ExplainedEntry<Kinds> {
        @Override Explained explain(Kinds kinds) {
            var refusal = kinds.refusal(view, index);
            return new Explained(kinds.label(), refusal.orElse(kinds.purpose()), kinds.risk(), refusal.isEmpty());
        }
    }
}
