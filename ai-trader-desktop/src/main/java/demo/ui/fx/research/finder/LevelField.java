package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.Opinion.Level;
import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.domain.alerts.AlertText;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.TextWidths;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.text.Font;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * A level of a share in three parts that are never mixed: the number the user types, what it is meant in, and what
 * comes of it, e.g. "225 | $ | = +10 %" or "+10 | % | = 225 $". Whoever says nothing sees "automatisch" and the level the
 * program takes; the number stays empty then, because it is only for what the user says.
 */
final class LevelField extends HBox {
    /** What the number is meant in, or why there is none. */
    enum Mode {
        AUTOMATIC, PRICE, PERCENT, NONE
    }

    private static final Set<String> WITHOUT = Set.of("ohne", "ohne stopp", "kein", "keiner", "keinen", "-", "–", "0");
    private static final Pattern BARE = Pattern.compile("\\d[\\d.,]*");
    private static final Font FONT = Font.font("Segoe UI", 12);
    private static final double WIDTH = 60, AROUND = 34;

    private final SayField number;
    private final CompactComboBox<Mode> unit = new CompactComboBox<>(this::label);
    private final Label caption = new Label();
    private final Consumer<Level> wishes;
    private final String what;
    private final boolean dispensable;
    /** The unit of the last number, in which the next one is meant that names none. */
    private Mode usual = Mode.PRICE;
    private Level own, used;
    private BigDecimal now;
    private String currency = "";
    /** 1 when a distance without a sign means a higher price, -1 for a lower one. */
    private int ahead = 1;
    private boolean filling;

    /**
     * @param what        the level in a sentence, e.g. "Das Kursziel"
     * @param dispensable whether there may be none at all
     * @param wishes      takes what the user says: null for the automatic one, {@link Level#NONE} for none; throws an
     *                    {@link IllegalArgumentException} with a sentence for the user
     */
    LevelField(String id, String name, String what, String tip, boolean dispensable, Consumer<Level> wishes) {
        super(4);
        this.what = what;
        this.dispensable = dispensable;
        this.wishes = wishes;
        number = new SayField(id, name, tip, WIDTH, this::take);
        number.reads(this::whole);
        unit.setId(id + "-unit");
        unit.setAccessibleText(name + " in");
        unit.getItems().setAll(dispensable ? List.of(Mode.AUTOMATIC, Mode.PRICE, Mode.PERCENT, Mode.NONE) : List.of(Mode.AUTOMATIC, Mode.PRICE, Mode.PERCENT));
        unit.setValue(Mode.AUTOMATIC);
        unit.setTooltip(new Tooltip("Ob die Zahl ein Kurs oder ein Abstand in Prozent ist. „automatisch“: das Programm schlägt einen Wert vor."));
        unit.valueProperty().addListener((observable, before, chosen) -> {
            if (!filling && chosen != null) turnTo(chosen);
        });
        caption.setId(id + "-is");
        caption.getStyleClass().add("muted");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(number, unit, caption);
        fit();
    }

    // ── What the user says ──────────────────────────────────────

    private void take(String typed) {
        // Who reads the whole of it and gives it back has changed nothing.
        if (typed.equals(whole())) return;
        if (typed.isEmpty() || typed.equalsIgnoreCase(label(Mode.AUTOMATIC))) wishes.accept(null);
        else if (dispensable && WITHOUT.contains(typed.toLowerCase(Locale.GERMANY))) wishes.accept(Level.NONE);
        else wishes.accept(OpinionText.level(usual == Mode.PERCENT && BARE.matcher(typed).matches() ? typed + " %" : typed, ahead, what));
    }

    /** Another way to say the same level, or none of one's own. */
    private void turnTo(Mode wanted) {
        BigDecimal level = level();
        switch (wanted) {
            case AUTOMATIC -> wishes.accept(null);
            case NONE -> wishes.accept(Level.NONE);
            case PRICE, PERCENT -> {
                usual = wanted;
                if (level != null && now != null && now.signum() > 0) wishes.accept(wanted == Mode.PRICE ? Level.at(level) : Level.away(percent(level)));
                number.requestFocus();
            }
        }
        fit();
    }

    private BigDecimal percent(BigDecimal level) {
        BigDecimal percent = level.movePointRight(2).divide(now, 1, RoundingMode.HALF_UP).subtract(BigDecimal.valueOf(100));
        return percent.signum() == 0 ? BigDecimal.valueOf(ahead) : percent;
    }

    // ── What it shows ───────────────────────────────────────────

    /**
     * @param said  what the user said; null for nothing, {@link Level#NONE} for none
     * @param taken the level that is worked with; null while it is not known, {@link Level#NONE} for none
     * @param price of the share; null while unknown
     * @param side  1 when the level belongs above the price, -1 below
     */
    void show(Level said, Level taken, BigDecimal price, String money, int side) {
        // Until the next answer is there the automatic level stays; it would only come and go otherwise.
        used = taken == null && said == null && own == null && price != null && now != null && side == ahead ? used : taken;
        own = said;
        now = price;
        currency = money;
        ahead = side;
        Mode mode = mode();
        if (mode == Mode.PRICE || mode == Mode.PERCENT) usual = mode;
        filling = true;
        unit.setValue(null);
        unit.setValue(mode);
        filling = false;
        number.show(switch (mode) {
            case PRICE -> OpinionText.price(own.price(), "");
            case PERCENT -> (own.percent().signum() < 0 ? "−" : "+") + AlertText.number(own.percent().abs());
            default -> "";
        }, true);
        caption.setText(says(mode));
        fit();
    }

    Mode mode() {
        return own == null ? Mode.AUTOMATIC : Level.NONE.equals(own) ? Mode.NONE : own.percent() == null ? Mode.PRICE : Mode.PERCENT;
    }

    /** The price it comes to; null while that is not known. */
    private BigDecimal level() {
        BigDecimal said = own == null || now == null ? null : own.from(now);
        return said != null && !passed(said) || used == null ? said : now == null ? used.price() : used.from(now);
    }

    /** Whether the price has gone beyond what the user said, so that the program takes another level. */
    private boolean passed(BigDecimal said) {
        return used != null && Integer.signum(said.compareTo(now)) != ahead;
    }

    private String says(Mode mode) {
        BigDecimal level = level();
        if (mode == Mode.NONE || level == null || now == null) return "";
        if (mode != Mode.AUTOMATIC && level.compareTo(own.from(now)) != 0) return "schon erreicht, jetzt " + OpinionText.level(level, now, currency);
        return switch (mode) {
            case PRICE -> OpinionText.distance(level, now).isEmpty() ? "" : "= " + OpinionText.distance(level, now);
            case PERCENT -> "= " + OpinionText.price(level, currency);
            default -> OpinionText.level(level, now, currency);
        };
    }

    /** Number, unit and what comes of it in one, for whoever only reads it: "225 $ (+10 %)". */
    private String whole() {
        BigDecimal level = level();
        if (mode() == Mode.NONE || used != null && Level.NONE.equals(used)) return label(Mode.NONE);
        if (level != null && now != null) return OpinionText.level(level, now, currency);
        return own == null ? "" : number.getText() + " " + label(mode());
    }

    private String label(Mode mode) {
        return switch (mode) {
            case AUTOMATIC -> "automatisch";
            case PRICE -> now == null ? "Kurs" : AlertText.unit(currency).isEmpty() ? "Punkte" : AlertText.unit(currency);
            case PERCENT -> "%";
            case NONE -> "ohne";
        };
    }

    /** As wide as what is chosen, so that the sentence stays short. */
    private void fit() {
        if (unit.getValue() != null) unit.setPrefWidth(Math.ceil(TextWidths.of(label(unit.getValue()), FONT)) + AROUND);
        caption.setVisible(!caption.getText().isEmpty());
        caption.setManaged(caption.isVisible());
    }
}
