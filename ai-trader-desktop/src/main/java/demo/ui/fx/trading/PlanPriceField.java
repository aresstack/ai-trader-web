package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.plan.PlanMarks;
import demo.ui.fx.ui.Terms;
import javafx.animation.PauseTransition;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Entry, stop or target of a plan: a price that is filled in already and can be typed over, also as a percentage of
 * the entry ("-5 %"), or picked from the prices the course suggests.
 */
final class PlanPriceField extends VBox {
    private static final PseudoClass OWN = PseudoClass.getPseudoClass("own"), WRONG = PseudoClass.getPseudoClass("wrong");

    private final String name;
    private final int direction;
    private final Label caption;
    private final TextField field = new TextField();
    private final MenuPart menu;
    private final Label distance = new Label();
    private final PauseTransition typing = new PauseTransition(Duration.millis(450));
    private Function<BigDecimal, Optional<String>> onEntered = price -> Optional.empty();
    private BigDecimal shown;
    private BigDecimal entry;
    private List<PlanMarks.Mark> marks = List.of();
    private String currency = "";
    private String tip = "";

    /** @param direction where it lies from the entry: -1 below, 1 above, 0 for the entry itself */
    PlanPriceField(String id, String name, int direction) {
        super(1);
        this.name = name;
        this.direction = direction;
        getStyleClass().add("plan-price");
        caption = Terms.explain(new Label(name), name);
        caption.getStyleClass().add("muted");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        caption.setLabelFor(field);
        field.setId(id);
        field.setAccessibleText(name);
        field.getStyleClass().add("plan-price-field");
        field.setPrefColumnCount(7);
        field.setMinWidth(70);
        field.setAlignment(Pos.CENTER_RIGHT);
        field.textProperty().addListener((observable, before, after) -> {
            if (field.isFocused() && !after.equals(TradingText.inputPrice(shown))) typing.playFromStart();
        });
        typing.setOnFinished(event -> take(false));
        field.setOnAction(event -> take(true));
        field.focusedProperty().addListener((observable, before, focused) -> {
            if (!focused) {
                if (!field.getText().equals(TradingText.inputPrice(shown))) take(true);
                write();
            }
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && !field.getText().equals(TradingText.inputPrice(shown))) {
                typing.stop();
                write();
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN) {
                showMarks();
                event.consume();
            }
        });
        menu = new MenuPart(id + "-menu", "Vorschläge für " + name, this::showMarks);
        distance.setId(id + "-distance");
        distance.getStyleClass().add("muted");
        distance.setMinWidth(Region.USE_PREF_SIZE);
        HBox box = new HBox(field, menu);
        box.setAlignment(Pos.CENTER_LEFT);
        HBox head = new HBox(6, caption, distance);
        head.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(head, box);
    }

    /** @param handler takes a price, or {@code null} for the proposal, and answers with a sentence when it cannot be */
    void setOnEntered(Function<BigDecimal, Optional<String>> handler) {
        onEntered = handler;
    }

    /**
     * @param own  whether the user chose it; a proposal is told apart by its paler writing
     * @param from the entry, for the distance and for percentages
     */
    void show(BigDecimal price, boolean own, BigDecimal from, List<PlanMarks.Mark> suggestions, String unit) {
        shown = price;
        entry = from;
        marks = suggestions;
        currency = unit;
        field.pseudoClassStateChanged(OWN, own);
        PlanMarks.Mark reason = price == null ? null : marks.stream().filter(mark -> mark.price().compareTo(price) == 0).findFirst().orElse(null);
        tip = reason == null ? "" : reason.name() + ". " + reason.why();
        String usage = direction == 0 ? "" : "Auch in Prozent vom Einstieg, z. B. " + (direction < 0 ? "−5 %" : "+10 %") + ".";
        field.setTooltip(tip(own || reason == null ? join(tip, usage) : "Vorschlag: " + join(tip, usage)));
        distance.setText(price == null || from == null || direction == 0 || from.signum() == 0 ? ""
                : TradingText.signedPercent((price.doubleValue() / from.doubleValue() - 1) * 100));
        if (!field.isFocused() || typing.getStatus() != javafx.animation.Animation.Status.RUNNING && read().map(now -> !same(now, price)).orElse(true)) write();
    }

    private static boolean same(BigDecimal one, BigDecimal other) {
        return other != null && one.compareTo(other) == 0;
    }

    private static String join(String one, String other) {
        return one.isEmpty() ? other : other.isEmpty() ? one : one + "\n" + other;
    }

    static Tooltip tip(String text) {
        if (text == null || text.isBlank()) return null;
        Tooltip tooltip = new Tooltip(text);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(360);
        return tooltip;
    }

    void usable(boolean usable) {
        field.setEditable(usable);
        field.setDisable(!usable);
        menu.setDisable(!usable);
    }

    private void write() {
        typing.stop();
        field.pseudoClassStateChanged(WRONG, false);
        field.setText(TradingText.inputPrice(shown));
        if (field.isFocused()) field.end();
    }

    /** What the text says, a percentage counted from the entry. */
    private Optional<BigDecimal> read() {
        String text = field.getText() == null ? "" : field.getText().strip();
        // Changing a digit of "10.349,10" leaves the dot where it was; next to a comma it can only part thousands.
        Optional<BigDecimal> number = TradingText.parse(text.contains(",") ? text.replace(".", "") : text);
        if (number.isEmpty() || !text.contains("%")) return number;
        if (direction == 0 || entry == null) return Optional.empty();
        BigDecimal part = number.get().abs().movePointLeft(2).multiply(BigDecimal.valueOf(direction));
        BigDecimal price = entry.multiply(BigDecimal.ONE.add(part));
        return Optional.of(price.setScale(price.abs().compareTo(BigDecimal.ONE) < 0 ? 4 : 2, java.math.RoundingMode.HALF_UP));
    }

    /** @param finished whether the user has left the field or pressed Enter; while still typing nothing is complained about */
    private void take(boolean finished) {
        typing.stop();
        String text = field.getText() == null ? "" : field.getText().strip();
        if (text.isEmpty()) {
            // An emptied field means: propose something again.
            if (finished) onEntered.apply(null);
            return;
        }
        Optional<BigDecimal> price = read();
        if (price.isEmpty()) {
            field.pseudoClassStateChanged(WRONG, finished);
            if (finished) field.setTooltip(tip("Das ist kein Kurs."));
            return;
        }
        if (same(price.get(), shown)) {
            if (finished) write();
            return;
        }
        Optional<String> refused = onEntered.apply(price.get());
        field.pseudoClassStateChanged(WRONG, refused.isPresent());
        refused.ifPresent(sentence -> field.setTooltip(tip(sentence)));
    }

    /** The prices the course suggests, nearest first, and the way back to the proposal. */
    List<MenuItem> items() {
        List<MenuItem> items = new java.util.ArrayList<>();
        for (PlanMarks.Mark mark : marks) {
            Label text = new Label(mark.name());
            text.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(text, Priority.ALWAYS);
            Label price = new Label(TradingText.price(mark.price()) + (currency.isEmpty() ? "" : " " + TradingText.symbol(currency)));
            price.getStyleClass().add("plan-mark-price");
            Label far = new Label(entry == null || direction == 0 ? "" : TradingText.signedPercent((mark.price().doubleValue() / entry.doubleValue() - 1) * 100));
            far.getStyleClass().add("muted");
            far.setMinWidth(52);
            far.setAlignment(Pos.CENTER_RIGHT);
            HBox row = new HBox(14, text, price);
            if (direction != 0) row.getChildren().add(far);
            row.setMinWidth(300);
            CustomMenuItem item = new CustomMenuItem(row, true);
            item.setText(mark.name());
            Tooltip.install(row, tip(mark.why()));
            item.setOnAction(event -> onEntered.apply(mark.price()));
            items.add(item);
        }
        if (direction != 0 && !items.isEmpty()) {
            MenuItem again = new MenuItem("Wieder vorschlagen lassen");
            again.setOnAction(event -> onEntered.apply(null));
            items.add(new SeparatorMenuItem());
            items.add(again);
        }
        return items;
    }

    private void showMarks() {
        if (field.isDisabled()) return;
        ContextMenu open = new ContextMenu();
        open.getItems().setAll(items());
        if (!open.getItems().isEmpty()) open.show(field, javafx.geometry.Side.BOTTOM, 0, 2);
    }

    TextField field() {
        return field;
    }

    String name() {
        return name;
    }

    /** The small arrow at the end of a field that opens its suggestions. */
    static final class MenuPart extends javafx.scene.control.Button {
        MenuPart(String id, String tooltip, Runnable open) {
            setId(id);
            getStyleClass().add("plan-field-menu");
            setGraphic(demo.ui.fx.toolwindow.Icons.of(demo.ui.fx.toolwindow.Icons.CHEVRON_DOWN, 10));
            setFocusTraversable(false);
            setTooltip(new Tooltip(tooltip));
            setMinWidth(20);
            setOnAction(event -> open.run());
        }
    }
}
