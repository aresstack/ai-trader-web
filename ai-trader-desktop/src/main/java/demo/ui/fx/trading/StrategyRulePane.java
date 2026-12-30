package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.CompactComboBox;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * How one strategy works, exactly, and what can be tried out in it: numbers, and a list where only
 * a few named values make sense. A changed number is an assumption to check, no recommendation; the
 * check follows by itself.
 */
final class StrategyRulePane extends VBox {
    private final Function<StrategySpec, List<Finding>> validate;
    private final Consumer<StrategySpec> onChanged;
    private final GridPane rules = TradingUi.form();
    private final GridPane parameters = TradingUi.form();
    private final VBox validation = TradingUi.findings("strategy-validation");
    private final Button reset = new Button("Zurücksetzen");
    private StrategySpec spec;
    private StrategySpec defaults;
    private boolean loading;

    StrategyRulePane(Function<StrategySpec, List<Finding>> validate, Consumer<StrategySpec> onChanged) {
        super(10);
        this.validate = validate;
        this.onChanged = onChanged;
        setPadding(new Insets(8));
        rules.setId("strategy-rules");
        reset.setId("strategy-parameters-reset");
        reset.getStyleClass().add("link-button");
        reset.setTooltip(new Tooltip("Wieder mit den üblichen Zahlen rechnen"));
        AdvisorMay.press(reset);
        reset.setOnAction(action -> {
            if (defaults == null) return;
            onChanged.accept(defaults);
        });
        // What can be tried out comes first, the words about it below: a low window shows the fields without scrolling.
        getChildren().addAll(parameters, validation, reset, rules);
    }

    /**
     * @param current  the settings in use; {@code null} when the strategy has none
     * @param standard the settings it came with
     * @param sellRule how the check of the past sells again; empty when it does not matter
     */
    void show(StrategyDefinition definition, StrategySpec current, StrategySpec standard, String sellRule) {
        loading = true;
        try {
            spec = current;
            defaults = standard;
            rules.getChildren().clear();
            parameters.getChildren().clear();
            TradingUi.show(validation, List.of());
            text("Genau", definition.description());
            text(definition.kind() == StrategyDefinition.Kind.EXIT ? "Beginnt" : "Kauf", definition.entryRule());
            text("Verkauf", definition.exitRule().isBlank() ? sellRule : definition.exitRule());
            text("Braucht", String.join(", ", definition.requiredData()));
            text("Auch bekannt als", definition.code());
            if (spec != null) definition.parameters().forEach(parameter -> {
                if (parameter.choices().isEmpty()) field(parameter);
                else choice(parameter);
            });
            reset.setVisible(spec != null && !spec.parameters().equals(defaults == null ? spec.parameters() : defaults.parameters()));
            reset.setManaged(reset.isVisible());
        } finally {
            loading = false;
        }
    }

    StrategySpec spec() {
        return spec;
    }

    private void text(String label, String text) {
        if (text == null || text.isBlank()) return;
        Label value = new Label(text);
        value.setWrapText(true);
        TradingUi.row(rules, label, value);
    }

    private void field(StrategyParameter parameter) {
        TextField field = TradingUi.field("strategy-parameter-" + parameter.key(), "", 80);
        BigDecimal current = spec.parameters().get(parameter.key());
        field.setText(TradingText.input(current == null ? parameter.defaultValue() : current));
        field.textProperty().addListener((observable, before, after) -> changed(parameter, field));
        String range = (parameter.minimum() == null ? "" : "von " + TradingText.input(parameter.minimum()) + " ")
                + (parameter.maximum() == null ? "" : "bis " + TradingText.input(parameter.maximum()) + " ") + parameter.unit();
        Label unit = TradingUi.muted(range.strip());
        HBox line = new HBox(6, field, unit);
        line.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        TradingUi.row(parameters, parameter.label(), line);
    }

    private void choice(StrategyParameter parameter) {
        CompactComboBox<StrategyParameter.Choice> box = new CompactComboBox<>(StrategyParameter.Choice::label);
        box.setId("strategy-parameter-" + parameter.key());
        box.getItems().setAll(parameter.choices());
        box.setVisibleRowCount(16);
        box.setValue(parameter.choice(spec.parameters().getOrDefault(parameter.key(), parameter.defaultValue())).orElse(null));
        box.valueProperty().addListener((observable, before, chosen) -> {
            if (!loading && spec != null && chosen != null) use(spec.with(parameter.key(), chosen.value()));
        });
        TradingUi.row(parameters, parameter.label(), box);
    }

    private void changed(StrategyParameter parameter, TextField field) {
        if (loading || spec == null) return;
        Optional<BigDecimal> value = TradingText.parse(field.getText());
        if (value.isEmpty()) {
            TradingUi.show(validation, List.of(Finding.blocking("PARAMETER", parameter.label() + ": bitte eine Zahl eingeben.")));
            return;
        }
        use(spec.with(parameter.key(), value.get()));
    }

    private void use(StrategySpec next) {
        List<Finding> invalid = validate.apply(next);
        TradingUi.show(validation, invalid);
        if (Finding.anyBlocks(invalid)) return;
        spec = next;
        reset.setVisible(defaults != null && !spec.parameters().equals(defaults.parameters()));
        reset.setManaged(reset.isVisible());
        onChanged.accept(spec);
    }
}
