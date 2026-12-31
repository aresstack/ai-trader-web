package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.TryOut;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.StyleSwitch;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * The ways to sell again, each with the result it would have had: one row for the stop, the target, the holding time and
 * the selling signal of the strategy. A click takes a value over; the other rows then say what they bring together with
 * it. A value of one's own is typed at the end of a row.
 */
final class SellRuleGrid extends GridPane {
    private static final double BAR = 3, NARROW = 62, WIDE = 110;
    private final BiConsumer<SellRules.Limit, Double> choose;
    private final List<Row> rows = new ArrayList<>();

    SellRuleGrid(BiConsumer<SellRules.Limit, Double> choose) {
        this.choose = choose;
        setId("sell-rules");
        getStyleClass().add("sell-rules");
        setHgap(4);
        setVgap(4);
        rows.add(new Row(SellRules.Limit.STOP, "Stopp", "So weit unter dem Kaufkurs der Aktie wird verkauft, damit ein Verlust klein bleibt.", "%"));
        rows.add(new Row(SellRules.Limit.TARGET, "Ziel", "So weit über dem Kaufkurs der Aktie wird verkauft und der Gewinn mitgenommen.", "%"));
        rows.add(new Row(SellRules.Limit.DAYS, "Höchstens", "Nach so langer Zeit wird verkauft, auch wenn sich nichts getan hat.", "Tage"));
        rows.add(new Row(SellRules.Limit.OWN_WAY, "Signal", "Ob auch verkauft wird, wenn die Strategie selbst zum Verkauf rät.", null));
    }

    /**
     * @param rules  what is chosen
     * @param tryOut its result; {@code null} shows the bare choices while it is on its way
     * @param stake  money of a purchase, to tell results in euro
     */
    void show(SellRules rules, TryOut tryOut, double stake) {
        boolean changed = getChildren().isEmpty();
        for (Row row : rows) changed |= row.show(rules, tryOut, stake);
        if (changed) lay();
    }

    /** All rows share their columns, so that the values stand one below the other; the own ones follow the longest row. */
    private void lay() {
        int cells = rows.stream().mapToInt(row -> row.shown.size()).max().orElse(0);
        getChildren().clear();
        getColumnConstraints().setAll(new ColumnConstraints());
        for (int i = 0; i < cells; i++) getColumnConstraints().add(new ColumnConstraints(0, NARROW, WIDE, Priority.ALWAYS, HPos.LEFT, true));
        getColumnConstraints().add(new ColumnConstraints());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            add(row.label, 0, i);
            for (int k = 0; k < row.shown.size(); k++) add(row.shown.get(k), k + 1, i);
            if (row.own != null) add(row.own, cells + 1, i);
        }
    }

    /** "8 %", "4 Wochen", "ohne". */
    static String words(SellRules.Limit limit, double value) {
        if (limit == SellRules.Limit.OWN_WAY) return value > 0 ? "beachten" : "ignorieren";
        if (value == 0) return limit == SellRules.Limit.DAYS ? "beliebig" : "ohne";
        if (limit != SellRules.Limit.DAYS) return TradingText.input(BigDecimal.valueOf(value)) + " %";
        int days = (int) Math.round(value);
        return switch (days) {
            case 1 -> "1 Tag";
            case 5 -> "1 Woche";
            case 10 -> "2 Wochen";
            case 20 -> "4 Wochen";
            case 60 -> "3 Monate";
            case 120 -> "6 Monate";
            default -> days + " Tage";
        };
    }

    private final class Row {
        private final SellRules.Limit limit;
        private final String name;
        private final Label label;
        private final ToggleGroup group;
        private final TextField own;
        private final List<Cell> shown = new ArrayList<>();

        /** @param unit of a value typed in; {@code null} where there is nothing to type */
        private Row(SellRules.Limit limit, String name, String meaning, String unit) {
            this.limit = limit;
            this.name = name;
            group = AdvisorMay.name(new ToggleGroup(), name);
            label = new Label(name);
            label.setMinWidth(Region.USE_PREF_SIZE);
            label.setTooltip(PlanPriceField.tip(meaning));
            own = unit == null ? null : field(unit);
        }

        private TextField field(String unit) {
            boolean days = limit == SellRules.Limit.DAYS;
            TextField field = new TextField();
            field.setId("sell-own-" + limit.name().toLowerCase(Locale.ROOT));
            field.setPromptText(days ? "Tage" : "eigener");
            field.setAccessibleText(name + ", eigener Wert in " + unit);
            field.setTooltip(PlanPriceField.tip("Eigener Wert in " + (days ? "Börsentagen" : "Prozent") + ", Enter übernimmt ihn."));
            field.setPrefWidth(66);
            field.setMinWidth(60);
            field.setMaxHeight(24);
            field.textProperty().addListener((observable, before, after) -> field.getStyleClass().remove("invalid"));
            AdvisorMay.refuses(field, () -> !field.getStyleClass().contains("invalid") ? "" : days ? "Bitte eine Zahl von 1 bis 1000 eintragen."
                    : limit == SellRules.Limit.STOP ? "Bitte eine Zahl zwischen 0 und 99 eintragen." : "Bitte eine Zahl zwischen 0 und 1000 eintragen.");
            field.setOnAction(event -> take(field));
            field.focusedProperty().addListener((observable, before, inside) -> {
                if (inside || field.getText().isBlank()) return;
                take(field);
                // What was refused does not stay behind when the user goes on with something else.
                field.clear();
            });
            return field;
        }

        private void take(TextField field) {
            double most = limit == SellRules.Limit.STOP ? 99 : 1000;
            double typed = TradingText.parse(field.getText()).map(BigDecimal::doubleValue).orElse(0.0);
            double value = limit == SellRules.Limit.DAYS ? Math.round(typed) : Math.round(typed * 10) / 10.0;
            if (!(value > 0) || value > most) {
                if (!field.getStyleClass().contains("invalid")) field.getStyleClass().add("invalid");
                return;
            }
            field.clear();
            choose.accept(limit, value);
        }

        /** @return whether there are more or fewer cells than before */
        private boolean show(SellRules rules, TryOut tryOut, double stake) {
            List<Double> choices = rules.choices(limit);
            int before = shown.size();
            while (shown.size() < choices.size()) shown.add(new Cell(this));
            while (shown.size() > choices.size()) shown.removeLast().setToggleGroup(null);
            List<TryOut.Variation> results = tryOut == null ? List.of() : tryOut.variations(limit);
            double most = results.stream().mapToDouble(variation -> Math.abs(variation.result())).max().orElse(0);
            for (int i = 0; i < choices.size(); i++) {
                double value = choices.get(i);
                shown.get(i).show(value, value == rules.value(limit), results.stream().filter(variation -> variation.value() == value).findFirst().orElse(null), stake, most);
            }
            return before != shown.size();
        }

        /** The same as {@link #words}, but clear without the row it stands in. */
        private String whole(double value) {
            return value > 0 || limit == SellRules.Limit.OWN_WAY ? words(limit, value) : limit == SellRules.Limit.DAYS ? "beliebig lange" : "ohne " + name;
        }
    }

    /** One choice with its result and, as a bar, how that compares to the others in its row. */
    private final class Cell extends ToggleButton {
        private final Label choice = new Label(), result = new Label();
        private final Region bar = new Region();
        private final StackPane track = new StackPane(bar);
        private final Tooltip tip = new Tooltip();
        private final Row row;
        private double value;

        private Cell(Row row) {
            this.row = row;
            getStyleClass().add("sell-cell");
            choice.getStyleClass().add("caption");
            result.getStyleClass().add("sell-result");
            bar.getStyleClass().add("sell-bar");
            bar.setMinHeight(BAR);
            bar.setMaxHeight(BAR);
            StackPane.setAlignment(bar, Pos.CENTER_LEFT);
            track.setMinSize(0, BAR);
            track.setMaxHeight(BAR);
            VBox lines = new VBox(choice, result, track);
            lines.setFillWidth(true);
            setGraphic(lines);
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            lines.prefWidthProperty().bind(widthProperty().subtract(10));
            setToggleGroup(row.group);
            setFocusTraversable(false);
            setMinWidth(0);
            setMaxWidth(Double.MAX_VALUE);
            tip.setWrapText(true);
            tip.setMaxWidth(320);
            setTooltip(tip);
            setOnAction(event -> {
                // The chosen one stays chosen when it is clicked again.
                setSelected(true);
                choose.accept(row.limit, value);
            });
        }

        private void show(double value, boolean chosen, TryOut.Variation variation, double stake, double most) {
            this.value = value;
            String amount = variation == null ? "" : TradingText.roundEuro(BigDecimal.valueOf(Math.rint(variation.result() * stake / 100)));
            choice.setText(words(row.limit, value));
            result.setText(amount);
            // Its name for whoever reads the window instead of seeing it; the picture above says the same.
            setText(row.whole(value) + (amount.isEmpty() ? "" : ": " + amount));
            setAccessibleText(getText());
            setSelected(chosen);
            double part = variation == null || most <= 0 ? 0 : Math.abs(variation.result()) / most;
            bar.maxWidthProperty().unbind();
            bar.maxWidthProperty().bind(track.widthProperty().multiply(part));
            StyleSwitch.choose(bar, variation == null ? null : variation.result() < 0 ? "loss" : "gain", "gain", "loss");
            tip.setText(variation == null ? choice.getText() : tip(variation));
        }

        private static String tip(TryOut.Variation variation) {
            String text = variation.closed() == 0 ? "Kein abgeschlossener Kauf." : (variation.closed() == 1 ? "Ein abgeschlossener Kauf" : variation.closed() + " abgeschlossene Käufe")
                    + ", " + variation.won() + " mit Gewinn.";
            if (variation.value() == 0) return text;
            String ended = variation.ended() == 1 ? "Einer endete" : variation.ended() + " endeten";
            return text + " " + switch (variation.limit()) {
                case STOP -> ended + " am Stopp.";
                case TARGET -> ended + " am Ziel.";
                case DAYS -> ended + ", weil die Zeit um war.";
                case OWN_WAY -> ended + " mit einem Signal der Strategie.";
            };
        }
    }
}
