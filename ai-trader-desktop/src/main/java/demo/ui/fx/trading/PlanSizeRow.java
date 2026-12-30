package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.application.trading.plan.PlanOutlook;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.css.PseudoClass;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * How much may be lost at most, in euro or as a part of the depot, and how many pieces that makes. The number of
 * pieces can be typed over; one click lets it follow from the risk again.
 */
final class PlanSizeRow extends FlowPane {
    /** What the allowed loss is counted in. */
    enum Unit { EURO, PERCENT }

    private static final PseudoClass OWN = PseudoClass.getPseudoClass("own"), WRONG = PseudoClass.getPseudoClass("wrong");

    private final TextField risk = field("plan-risk", 6, "Höchstens so viel darf verloren gehen, wenn der Stopp greift, Gebühren eingerechnet");
    private final ChoiceMenu<Unit> unit = new ChoiceMenu<>("In Euro oder als Teil deines Depots");
    private final TextField pieces = field("plan-pieces", 7, "Folgt aus dem erlaubten Verlust und dem Abstand zum Stopp. Du kannst auch selbst eine Zahl eintragen.");
    private final Button again = new Button();
    private final Hyperlink bound = new Hyperlink();
    private final PauseTransition typing = new PauseTransition(Duration.millis(400));
    private final Supplier<Optional<Money>> depot;
    private Consumer<Money> onRisk = amount -> { };
    private Consumer<BigDecimal> onPieces = number -> { };
    private PlanEditor editor;
    private TextField typed;
    private String shownRisk = "", shownPieces = "";

    /**
     * @param depot       value of the user's depot; empty while it is not known
     * @param wanted      what the user counted in the last time
     * @param keep        remembers another choice
     * @param openProfile shows where the usual limits are set
     */
    PlanSizeRow(Supplier<Optional<Money>> depot, Unit wanted, Consumer<Unit> keep, Consumer<Node> openProfile) {
        super(8, 4);
        this.depot = depot;
        setAlignment(Pos.CENTER_LEFT);
        setRowValignment(javafx.geometry.VPos.CENTER);
        risk.setAccessibleText("Höchstens verlieren");
        pieces.setAccessibleText("Stückzahl");
        unit.setAccessibleText("Verlust in Euro oder Prozent");
        unit.setId("plan-risk-unit");
        unit.add(Unit.EURO, "€").add(Unit.PERCENT, "% vom Depot");
        unit.setWanted(wanted);
        unit.setOnChosen(chosen -> {
            keep.accept(chosen);
            show();
        });
        again.setId("plan-pieces-again");
        again.getStyleClass().add("plan-field-menu");
        again.setGraphic(Icons.of(Icons.REFRESH, 11));
        again.setTooltip(new Tooltip("Wieder aus dem erlaubten Verlust berechnen"));
        again.setFocusTraversable(false);
        again.setOnAction(event -> onPieces.accept(null));
        bound.setId("plan-bound");
        bound.getStyleClass().add("quiet-link");
        bound.setOnAction(event -> openProfile.accept(bound));
        bound.setTooltip(new Tooltip("Deinen Einsatz je Kauf ändern"));
        typing.setOnFinished(event -> take());
        for (TextField field : new TextField[] {risk, pieces}) {
            field.textProperty().addListener((observable, before, after) -> {
                if (!field.isFocused() || after.equals(field == risk ? shownRisk : shownPieces)) return;
                typed = field;
                typing.playFromStart();
            });
            field.setOnAction(event -> {
                typed = field;
                take();
            });
            field.focusedProperty().addListener((observable, before, focused) -> {
                if (focused) return;
                take();
                show();
            });
        }
        Label most = new Label("Höchstens verlieren"), makes = new Label("="), unitOfPieces = new Label("Stück");
        for (Label label : new Label[] {most, makes, unitOfPieces}) {
            label.getStyleClass().add("muted");
            label.setMinWidth(Region.USE_PREF_SIZE);
        }
        most.setLabelFor(risk);
        unitOfPieces.setLabelFor(pieces);
        getChildren().addAll(line(most, risk, unit), line(makes, pieces, unitOfPieces, again), bound);
    }

    private static HBox line(Node... nodes) {
        HBox box = new HBox(6, nodes);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private static TextField field(String id, int columns, String tip) {
        TextField field = new TextField();
        field.setId(id);
        field.getStyleClass().add("plan-price-field");
        field.setPrefColumnCount(columns);
        field.setMinWidth(56);
        field.setAlignment(Pos.CENTER_RIGHT);
        field.setTooltip(PlanPriceField.tip(tip));
        return field;
    }

    void setOnRisk(Consumer<Money> handler) {
        onRisk = handler;
    }

    /** @param handler hears a typed number, or {@code null} to calculate it again */
    void setOnPieces(Consumer<BigDecimal> handler) {
        onPieces = handler;
    }

    void show(PlanEditor shown) {
        editor = shown;
        show();
    }

    /** The value of the depot has arrived or changed. */
    void depotChanged() {
        if (editor != null) show();
    }

    private void show() {
        if (editor == null || editor.basis() == null) return;
        Optional<Money> value = depot.get().filter(worth -> worth.signum() > 0);
        unit.setAvailable(Unit.PERCENT, value.isPresent(), "% vom Depot", "Depotwert noch nicht bekannt");
        boolean usable = !editor.readOnly() && !editor.falling();
        for (javafx.scene.control.Control control : new javafx.scene.control.Control[] {risk, pieces, unit}) control.setDisable(!usable);
        BigDecimal amount = editor.risk().amount();
        shownRisk = unit.value() == Unit.PERCENT && value.isPresent() ? TradingText.input(amount.multiply(BigDecimal.valueOf(100)).divide(value.get().amount(), 2, RoundingMode.HALF_UP))
                : TradingText.input(amount);
        Optional<PlanOutlook> outlook = editor.outlook();
        shownPieces = outlook.map(result -> TradingText.input(result.quantity())).orElse("");
        write(risk, shownRisk);
        write(pieces, shownPieces);
        boolean own = editor.ownPieces();
        pieces.pseudoClassStateChanged(OWN, own);
        again.setVisible(own && usable);
        again.setManaged(own && usable);
        boolean limited = usable && !own && outlook.filter(result -> result.limit() == PositionSize.Limit.STAKE && !result.none()).isPresent();
        bound.setText(limited ? "begrenzt durch " + TradingText.wholeEuro(editor.limits().stakePerTrade()) + " Einsatz" : "");
        bound.setVisible(limited);
        bound.setManaged(limited);
    }

    private void write(TextField field, String text) {
        if (field.isFocused() && typing.getStatus() == javafx.animation.Animation.Status.RUNNING && typed == field) return;
        // Whoever is typing "1" on the way to "150" is not interrupted by "1,00".
        if (field.isFocused() && TradingText.parse(field.getText()).flatMap(now -> TradingText.parse(text).map(then -> now.compareTo(then) == 0)).orElse(false)) return;
        field.pseudoClassStateChanged(WRONG, false);
        if (!field.getText().equals(text)) field.setText(text);
        if (field.isFocused()) field.end();
    }

    private void take() {
        typing.stop();
        TextField field = typed;
        typed = null;
        if (field == null || editor == null) return;
        String text = field.getText() == null ? "" : field.getText().strip();
        if (text.isEmpty()) {
            if (field == pieces) onPieces.accept(null);
            else onRisk.accept(null);
            return;
        }
        Optional<BigDecimal> number = TradingText.parse(text).filter(value -> value.signum() > 0);
        field.pseudoClassStateChanged(WRONG, number.isEmpty());
        if (number.isEmpty()) return;
        if (field == pieces) {
            BigDecimal whole = number.get().setScale(0, RoundingMode.DOWN);
            if (whole.signum() > 0 && !text.equals(shownPieces)) onPieces.accept(whole);
            return;
        }
        if (text.equals(shownRisk)) return;
        if (unit.value() == Unit.PERCENT) {
            depot.get().ifPresent(value -> onRisk.accept(new Money(value.amount().multiply(number.get()).movePointLeft(2).setScale(2, RoundingMode.HALF_UP), "EUR")));
        } else {
            onRisk.accept(new Money(number.get().setScale(2, RoundingMode.HALF_UP).stripTrailingZeros(), "EUR"));
        }
    }
}
