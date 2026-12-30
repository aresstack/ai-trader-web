package demo.ui.fx.research.briefing;

import javafx.geometry.VPos;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;

import java.util.List;

/** Facts one below the other: the name in grey, the value next to it, the explanation on hover. */
final class FactRows extends GridPane {
    record Row(String name, String value, String explanation) {
    }

    FactRows() {
        setHgap(12);
        setVgap(5);
        ColumnConstraints value = new ColumnConstraints();
        value.setHgrow(Priority.ALWAYS);
        value.setMinWidth(40);
        getColumnConstraints().setAll(new ColumnConstraints(), value);
    }

    void show(List<Row> rows) {
        getChildren().clear();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            Label name = Bits.tip(Bits.whole(row.name(), "row-name"), row.explanation());
            Label value = Bits.tip(Bits.wrapped(row.value()), row.explanation());
            setValignment(name, VPos.TOP);
            addRow(i, name, value);
        }
    }
}
