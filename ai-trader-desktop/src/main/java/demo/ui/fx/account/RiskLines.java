package demo.ui.fx.account;

import com.aresstack.aitrader.application.depot.DepotRisk;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;

import java.util.List;
import java.util.function.Consumer;

/** What can go wrong in the depot, a sentence each. How it was worked out is the tooltip, a click leads to the lesson. */
public final class RiskLines extends FlowPane {
    private final Consumer<String> lesson;
    private List<DepotRisk.Statement> shown = List.of();
    private boolean low;

    public RiskLines(Consumer<String> lesson) {
        super(18, 3);
        this.lesson = lesson;
        setId("depot-risk");
        getStyleClass().add("depot-risk");
        managedProperty().bind(visibleProperty());
        setVisible(false);
        setMinWidth(0);
    }

    public void show(List<DepotRisk.Statement> statements) {
        if (statements.equals(shown)) return;
        shown = statements;
        fill();
    }

    /** In a low window only the first one stays. */
    public void setLow(boolean low) {
        if (this.low == low) return;
        this.low = low;
        fill();
    }

    private void fill() {
        getChildren().setAll(shown.stream().limit(low ? 1 : shown.size()).map(this::line).toList());
        setVisible(!shown.isEmpty());
    }

    private Node line(DepotRisk.Statement statement) {
        Node symbol = Icons.of(statement.kind() == DepotRisk.Kind.ENDING ? Icons.CLOCK : Icons.ALERT, 12);
        symbol.getStyleClass().add("icon");
        Hyperlink line = new Hyperlink(statement.sentence(), symbol);
        line.getStyleClass().add("risk-line");
        line.setWrapText(true);
        line.maxWidthProperty().bind(widthProperty().subtract(12));
        line.setTooltip(new Tooltip(statement.how() + "\nEin Klick öffnet die Lektion dazu."));
        line.setOnAction(event -> {
            line.setVisited(false);
            lesson.accept(statement.lesson());
        });
        return line;
    }
}
