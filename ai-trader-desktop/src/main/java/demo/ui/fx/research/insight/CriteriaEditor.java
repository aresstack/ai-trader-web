package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.insight.HypothesisWords;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Threshold;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Ui;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What would refute a hypothesis: sentences the program checks at the prices, put together from a security, a movement and a
 * number, and others in the user's own words, which only the user can check.
 */
final class CriteriaEditor extends VBox {
    /** How the price of a security can speak against a hypothesis. */
    private enum Movement {
        RISES("steigt um mehr als", Threshold.Measure.CHANGE, true), FALLS("fällt um mehr als", Threshold.Measure.CHANGE, false),
        ABOVE("schließt über", Threshold.Measure.PRICE, true), BELOW("schließt unter", Threshold.Measure.PRICE, false);

        final String label;
        final Threshold.Measure measure;
        final boolean above;

        Movement(String label, Threshold.Measure measure, boolean above) {
            this.label = label;
            this.measure = measure;
            this.above = above;
        }
    }

    private final Chosen<String> chosen = Chosen.lines(this::sentence);
    private final ObservableList<Hypothesis.Security> securities = FXCollections.observableArrayList();
    private final ComboBox<Hypothesis.Security> security = new ComboBox<>(securities);
    private final ChoiceMenu<Movement> movement = new ChoiceMenu<>("Womit der Kurs dagegen spräche; Prozente zählen ab dem Tag, an dem du die Hypothese aufstellst");
    private final TextField value = new TextField();
    private final Label unit = new Label();
    private final TextField own = new TextField();
    private final Map<Hypothesis.Security, Evidence.Prices> closes = new HashMap<>();
    /** The user has chosen the movement, so the expectation no longer decides it. */
    private boolean moved;

    CriteriaEditor(List<String> criteria) {
        super(5);
        setMinWidth(0);
        security.setId("hypothesis-threshold-security");
        security.setPromptText("Wertpapier");
        security.setMinWidth(0);
        security.setMaxWidth(Double.MAX_VALUE);
        security.setTooltip(new Tooltip("Wertpapier, an dem es sich zeigt"));
        security.setConverter(new StringConverter<>() {
            @Override public String toString(Hypothesis.Security item) {
                return item == null ? "" : item.name();
            }

            @Override public Hypothesis.Security fromString(String text) {
                return null;
            }
        });
        security.disableProperty().bind(Bindings.isEmpty(securities));
        security.valueProperty().addListener((observable, before, chosen) -> hints());
        movement.setId("hypothesis-threshold-measure");
        for (Movement each : Movement.values()) movement.add(each, each.label);
        movement.setOnChosen(chosen -> {
            moved = true;
            hints();
        });
        movement.disableProperty().bind(Bindings.isEmpty(securities));
        value.setId("hypothesis-threshold-value");
        value.setPrefColumnCount(6);
        value.setMinWidth(70);
        value.disableProperty().bind(Bindings.isEmpty(securities));
        value.setOnAction(event -> measured().ifPresentOrElse(this::add, value::selectAll));
        unit.setMinWidth(14);
        IconButton add = new IconButton(Icons.PLUS, "Hinzufügen");
        add.setId("hypothesis-threshold-add");
        add.setAccessibleText("Kriterium hinzufügen, das an Kursen geprüft wird");
        add.disableProperty().bind(Bindings.createBooleanBinding(() -> measured().isEmpty(), value.textProperty(), security.valueProperty()));
        add.setOnAction(event -> measured().ifPresent(this::add));
        HBox prices = row(security, movement, value, unit, add);
        HBox.setHgrow(security, Priority.ALWAYS);
        own.setId("hypothesis-refutation");
        own.setPromptText("In eigenen Worten, z. B. Die Zölle werden ausgesetzt");
        own.setTooltip(new Tooltip("Was du selbst prüfst; das Programm erinnert dich nur daran"));
        own.setOnAction(event -> addOwn());
        IconButton addOwn = new IconButton(Icons.PLUS, "Hinzufügen");
        addOwn.setId("hypothesis-refutation-add");
        addOwn.setAccessibleText("Kriterium in eigenen Worten hinzufügen");
        addOwn.disableProperty().bind(Bindings.createBooleanBinding(() -> own.getText().isBlank(), own.textProperty()));
        addOwn.setOnAction(event -> addOwn());
        HBox words = row(own, addOwn);
        HBox.setHgrow(own, Priority.ALWAYS);
        getChildren().addAll(chosen.node(), prices, words);
        chosen.addAll(criteria);
        hints();
    }

    private static HBox row(Region... parts) {
        HBox row = new HBox(Ui.GAP, parts);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(0);
        return row;
    }

    /** The securities it can be measured at. */
    void securities(List<Hypothesis.Security> now) {
        Hypothesis.Security before = security.getValue();
        securities.setAll(now);
        security.setValue(before != null && now.contains(before) ? before : now.isEmpty() ? null : now.getFirst());
        chosen.fill();
        hints();
    }

    /** What the prices of a security are now, so that nobody has to look them up. */
    void prices(Hypothesis.Security about, Evidence.Prices prices) {
        closes.put(about, prices);
        chosen.fill();
        hints();
    }

    /** What would speak against it follows from what is expected, until the user decides it. */
    void expected(Hypothesis.Direction direction) {
        if (moved) return;
        movement.setWanted(direction == Hypothesis.Direction.RISING ? Movement.FALLS : Movement.RISES);
        hints();
    }

    void onChange(Runnable listener) {
        chosen.onChange(listener);
    }

    /** The criteria as they are kept; one that is typed in but not added yet counts as well. */
    List<String> values() {
        measured().ifPresent(this::add);
        addOwn();
        return chosen.values();
    }

    private void add(Threshold threshold) {
        chosen.add(threshold.wording());
        value.clear();
    }

    private void addOwn() {
        String text = own.getText().strip();
        if (text.isEmpty()) return;
        chosen.add(text);
        own.clear();
    }

    /** What stands in the row; empty while something of it is missing. */
    private Optional<Threshold> measured() {
        if (security.getValue() == null || value.getText().isBlank()) return Optional.empty();
        try {
            Movement how = movement.value();
            BigDecimal number = AlertText.readPositive(value.getText(), "Der Wert");
            return Optional.of(new Threshold(security.getValue(), how.measure, how.above, how == Movement.FALLS ? number.negate() : number));
        } catch (IllegalArgumentException notANumber) {
            return Optional.empty();
        }
    }

    private String sentence(String criterion) {
        return Threshold.parse(criterion, securities).map(threshold -> HypothesisWords.wording(threshold, Optional.ofNullable(closes.get(threshold.security())).map(Evidence.Prices::currency).orElse("")))
                .orElse(criterion);
    }

    private void hints() {
        Evidence.Prices prices = security.getValue() == null ? null : closes.get(security.getValue());
        boolean change = movement.value().measure == Threshold.Measure.CHANGE;
        unit.setText(change ? "%" : prices == null ? "" : AlertText.unit(prices.currency()));
        value.setPromptText(change ? "10" : prices == null ? "Kurs" : AlertText.price(prices.bars().getLast().close()));
        value.setTooltip(new Tooltip(change ? "Um wie viel Prozent" : prices == null ? "Schlusskurs" : "Schlusskurs; zuletzt " + AlertText.price(prices.bars().getLast().close(), prices.currency())));
    }
}
