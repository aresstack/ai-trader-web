package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorParameter;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.research.screener.Condition;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.Condition.InSector;
import com.aresstack.aitrader.analysis.research.screener.Condition.PatternSeen;
import com.aresstack.aitrader.analysis.research.screener.Condition.Relation;
import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.Operand;
import com.aresstack.aitrader.analysis.research.screener.UsualConditions;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.ui.ValueChip;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Supplier;

/**
 * One condition as a sentence whose words can be changed: "RSI [14] höchstens [30]". Behind it stands how many shares meet
 * this condition alone, so that the one that is too strict is found at a glance.
 */
final class ConditionRow extends HBox {
    private static final int LONGEST = 252;

    private final FlowPane sentence = new FlowPane(4, 4);
    private final Label count = new Label();
    private final IconButton remove = new IconButton(Icons.CLOSE, "Bedingung entfernen");
    private final Supplier<Map<Sector, Set<String>>> industries;
    private final Runnable changed;
    private Condition condition;

    /**
     * @param industries the sectors of the market with the names of their industries
     * @param changed    the condition says something else now
     */
    ConditionRow(Condition start, Supplier<Map<Sector, Set<String>>> industries, Runnable changed, Runnable removed) {
        this.condition = start;
        this.industries = industries;
        this.changed = changed;
        getStyleClass().add("condition-row");
        setAlignment(Pos.TOP_LEFT);
        setSpacing(6);
        sentence.setAlignment(Pos.CENTER_LEFT);
        sentence.setMinWidth(0);
        sentence.setPrefWrapLength(280);
        HBox.setHgrow(sentence, Priority.ALWAYS);
        count.getStyleClass().add("condition-count");
        count.setMinWidth(Region.USE_PREF_SIZE);
        count.setMinHeight(Ui.CONTROL_HEIGHT);
        remove.setOnAction(event -> removed.run());
        getChildren().addAll(sentence, count, remove);
        build();
    }

    Condition condition() {
        return condition;
    }

    /** @param met how many shares meet this condition alone; negative while nobody knows */
    void count(int met, int of) {
        count.setText(met < 0 ? "" : String.valueOf(met));
        count.setTooltip(met < 0 ? null : new Tooltip(met + " von " + of + " Aktien erfüllen diese Bedingung."));
    }

    private void set(Condition next, boolean rebuild) {
        if (next.equals(condition)) return;
        condition = next;
        if (rebuild) build();
        changed.run();
    }

    private void build() {
        sentence.getChildren().clear();
        switch (condition) {
            case Comparison one -> compare(one);
            case PatternSeen seen -> pattern(seen);
            case InSector wanted -> sector(wanted);
        }
    }

    // ── Comparisons ─────────────────────────────────────────────

    private Comparison one() {
        return (Comparison) condition;
    }

    private void compare(Comparison one) {
        ValueChip left = chip(subject(one.left()), "Was verglichen wird", () -> ConditionMenu.comparisons(next -> set(next, true)));
        if (one.left() instanceof Operand.OfMeasure measure) left.setTooltip(tip(measure.measure().help()));
        sentence.getChildren().add(left);
        if (one.left() instanceof Operand.OfIndicator indicator) {
            settings(indicator.spec(), (key, value) -> {
                Comparison now = one();
                IndicatorSpec before = ((Operand.OfIndicator) now.left()).spec(), next = before.with(key, value);
                // A line of the same indicator on the other side goes with it.
                Operand right = now.right() instanceof Operand.OfIndicator other && other.spec().equals(before) ? new Operand.OfIndicator(next, other.line()) : now.right();
                set(new Comparison(new Operand.OfIndicator(next, ((Operand.OfIndicator) now.left()).line()), now.relation(), right, now.upper(), now.days()), false);
            });
        }
        sentence.getChildren().add(relation(one));
        switch (one.relation()) {
            case RISING, FALLING -> {
                word("über");
                number(one.days(), "Verglichen mit dem Stand vor so vielen Handelstagen", ConditionRow::wholeDays,
                        days -> set(new Comparison(one().left(), one().relation(), null, null, (int) days), false));
                word("Tage");
            }
            case BETWEEN -> {
                fixed(one.right(), "Untere Grenze", value -> set(new Comparison(one().left(), Relation.BETWEEN, Operand.of(value), one().upper(), 1), false));
                word("und");
                fixed(one.upper(), "Obere Grenze", value -> set(new Comparison(one().left(), Relation.BETWEEN, one().right(), Operand.of(value), 1), false));
                word(unit(one.left()));
            }
            default -> right(one);
        }
        if (one.relation() == Relation.CROSSED_ABOVE || one.relation() == Relation.CROSSED_BELOW) {
            word("in den letzten");
            number(one.days(), "Innerhalb so vieler Handelstage", ConditionRow::wholeDays,
                    days -> set(new Comparison(one().left(), one().relation(), one().right(), null, (int) days), false));
            word("Tagen");
        }
    }

    private void right(Comparison one) {
        if (one.right() instanceof Operand.OfIndicator indicator) {
            sentence.getChildren().add(chip(subject(indicator, one.left()), "Womit verglichen wird", () -> rights(one)));
            boolean same = one.left() instanceof Operand.OfIndicator left && left.spec().equals(indicator.spec());
            if (!same) {
                settings(indicator.spec(), (key, value) -> {
                    Operand.OfIndicator now = (Operand.OfIndicator) one().right();
                    set(new Comparison(one().left(), one().relation(), new Operand.OfIndicator(now.spec().with(key, value), now.line()), null, one().days()), false);
                });
            }
            return;
        }
        fixed(one.right(), "Der Wert, mit dem verglichen wird",
                value -> set(new Comparison(one().left(), one().relation(), Operand.of(value), null, one().days()), false));
        String unit = unit(one.left());
        if (ConditionMenu.comparable(one.left())) {
            sentence.getChildren().add(chip(unit.isEmpty() ? "Wert" : unit, "Womit verglichen wird", () -> rights(one)));
        } else if (!unit.isEmpty()) {
            word(unit);
        }
    }

    private List<MenuItem> rights(Comparison one) {
        return ConditionMenu.others(one, "Fester Wert", next -> {
            Comparison now = one();
            Operand right = next != null ? next : now.right() instanceof Operand.Fixed ? now.right() : Operand.of(0);
            set(new Comparison(now.left(), now.relation(), right, null, now.days()), true);
        });
    }

    private Node relation(Comparison one) {
        ChoiceMenu<Relation> choice = new ChoiceMenu<>("Wie verglichen wird");
        boolean line = one.right() instanceof Operand.OfIndicator;
        choice.add(Relation.ABOVE, line ? "über" : "mindestens").add(Relation.BELOW, line ? "unter" : "höchstens");
        if (!line) choice.add(Relation.BETWEEN, "zwischen");
        // Only what has a past of its own can cross or rise.
        if (one.left() instanceof Operand.OfIndicator || ConditionMenu.onPriceScale(one.left())) {
            choice.add(Relation.CROSSED_ABOVE, "kreuzt nach oben").add(Relation.CROSSED_BELOW, "kreuzt nach unten")
                    .add(Relation.RISING, "steigt").add(Relation.FALLING, "fällt");
        }
        choice.setWanted(one.relation());
        choice.setOnChosen(next -> {
            Comparison now = one();
            Operand right = now.right() == null ? UsualConditions.of(measureOf(now.left())) instanceof Comparison usual && usual.right() != null ? usual.right() : Operand.of(0) : now.right();
            Operand upper = null;
            int days = now.days();
            if (next == Relation.BETWEEN) {
                double lower = right instanceof Operand.Fixed fixed ? fixed.value() : 0;
                right = Operand.of(lower);
                upper = Operand.of(lower + Math.max(1, Math.abs(lower) / 2));
            } else if (next == Relation.RISING || next == Relation.FALLING) {
                days = now.days() > 1 ? now.days() : 10;
            } else if (next == Relation.CROSSED_ABOVE || next == Relation.CROSSED_BELOW) {
                days = now.relation() == Relation.CROSSED_ABOVE || now.relation() == Relation.CROSSED_BELOW ? now.days() : 3;
            } else {
                days = 1;
            }
            set(new Comparison(now.left(), next, next.compares() ? right : null, upper, days), true);
        });
        return choice;
    }

    /** For a comparison that had no right side so far: what the price is usually compared with. */
    private static Measure measureOf(Operand left) {
        return left instanceof Operand.OfMeasure one ? one.measure() : Measure.PRICE;
    }

    private static String subject(Operand operand) {
        return switch (operand) {
            case Operand.OfMeasure one -> one.measure().label();
            case Operand.OfIndicator indicator -> subject(indicator, null);
            case Operand.Fixed fixed -> plain(fixed.value());
        };
    }

    /** An indicator without its settings, which stand behind it as fields. */
    private static String subject(Operand.OfIndicator indicator, Operand beside) {
        IndicatorType type = indicator.spec().type();
        List<UsualConditions.Line> lines = UsualConditions.lines(type);
        String key = ConditionMenu.lineOf(indicator);
        boolean main = indicator.line().isEmpty() ? !key.equals("upper") : key.equals(lines.getFirst().key()) && !key.equals("upper");
        String line = main ? "" : lines.stream().filter(one -> one.key().equals(key)).map(ConditionMenu::name).findFirst().orElse(key);
        String name = type == IndicatorType.SMA ? "Tage-Linie" : ConditionText.name(type);
        if (line.isEmpty()) return name;
        return beside instanceof Operand.OfIndicator other && other.spec().equals(indicator.spec()) ? line : line + " " + name;
    }

    private interface Setting {
        void set(String key, double value);
    }

    private void settings(IndicatorSpec spec, Setting setting) {
        for (IndicatorParameter parameter : spec.type().parameters()) {
            if (parameter.level()) continue;
            number(spec.value(parameter.key()), parameter.label(), parameter::normalise, value -> setting.set(parameter.key(), value));
        }
    }

    private static String unit(Operand left) {
        if (!(left instanceof Operand.OfMeasure one)) return "";
        return switch (one.measure().unit()) {
            case PERCENT -> "%";
            case POINTS -> "Punkte";
            case TIMES -> "-mal";
            case DAYS -> "Tage";
            case COUNT -> "Stück";
            case MILLIONS -> "Mio.";
            case BILLIONS -> "Mrd.";
            case PRICE, NUMBER -> "";
        };
    }

    // ── Patterns ────────────────────────────────────────────────

    private PatternSeen seen() {
        return (PatternSeen) condition;
    }

    private void pattern(PatternSeen seen) {
        ValueChip kinds = chip(kinds(seen.kinds()), "Welches Muster", this::kindItems);
        sentence.getChildren().add(kinds);
        ChoiceMenu<String> direction = new ChoiceMenu<String>("Wofür das Muster üblicherweise steht").add("BULLISH", "für steigende Kurse")
                .add("BEARISH", "für fallende Kurse").add("", "jeder Richtung");
        direction.setWanted(seen.direction() == null || seen.direction() == PatternDirection.NEUTRAL ? "" : seen.direction().name());
        direction.setOnChosen(next -> set(new PatternSeen(seen().kinds(), next.isEmpty() ? null : PatternDirection.valueOf(next), seen().days()), false));
        sentence.getChildren().add(direction);
        word("in den letzten");
        number(seen.days(), "Innerhalb so vieler Handelstage", value -> Math.max(1, Math.min(63, Math.rint(value))),
                days -> set(new PatternSeen(seen().kinds(), seen().direction(), (int) days), false));
        word("Tagen");
    }

    private static String kinds(Set<PatternKind> kinds) {
        if (kinds.isEmpty()) return "Muster";
        for (PatternCategory category : PatternCategory.values()) {
            if (kinds.equals(EnumSet.copyOf(PatternKind.of(category)))) return category.label();
        }
        return kinds.size() <= 2 ? String.join(" oder ", kinds.stream().map(PatternKind::label).toList()) : kinds.size() + " Muster";
    }

    private List<MenuItem> kindItems() {
        List<MenuItem> items = new ArrayList<>();
        items.add(ConditionMenu.item("Alle Muster", "", () -> set(new PatternSeen(Set.of(), seen().direction(), seen().days()), true)));
        for (PatternCategory category : PatternCategory.values()) {
            Set<PatternKind> all = EnumSet.copyOf(PatternKind.of(category));
            Menu menu = new Menu(category.label());
            menu.getItems().add(ConditionMenu.item("Alle", "", () -> set(new PatternSeen(all, seen().direction(), seen().days()), true)));
            menu.getItems().add(new SeparatorMenuItem());
            for (PatternKind kind : all) {
                CheckMenuItem item = new CheckMenuItem(kind.label());
                item.setSelected(seen().kinds().contains(kind) && !seen().kinds().equals(all));
                item.setOnAction(event -> {
                    Set<PatternKind> chosen = seen().kinds().isEmpty() || Arrays.stream(PatternCategory.values())
                            .anyMatch(one -> seen().kinds().equals(EnumSet.copyOf(PatternKind.of(one)))) ? new HashSet<>() : new HashSet<>(seen().kinds());
                    if (item.isSelected()) chosen.add(kind);
                    else chosen.remove(kind);
                    // A pattern that reads the other way would never be found.
                    PatternDirection direction = seen().direction() != null && chosen.stream().noneMatch(one -> one.direction() == seen().direction() || one.direction() == PatternDirection.NEUTRAL)
                            ? null : seen().direction();
                    set(new PatternSeen(chosen, direction, seen().days()), true);
                });
                menu.getItems().add(item);
            }
            items.add(menu);
        }
        return items;
    }

    // ── Sectors ─────────────────────────────────────────────────

    private InSector wanted() {
        return (InSector) condition;
    }

    private void sector(InSector wanted) {
        word("Branche");
        List<String> names = new ArrayList<>(wanted.sectors().stream().map(Sector::label).toList());
        wanted.industries().stream().sorted().forEach(names::add);
        sentence.getChildren().add(chip(names.size() <= 3 ? String.join(" oder ", names) : names.size() + " Branchen", "Welche Branchen", this::sectorItems));
    }

    private List<MenuItem> sectorItems() {
        List<MenuItem> items = new ArrayList<>();
        Map<Sector, Set<String>> known = industries.get();
        List<Sector> sectors = new ArrayList<>(known.isEmpty() ? List.of(Sector.values()) : known.keySet());
        wanted().sectors().stream().filter(sector -> !sectors.contains(sector)).forEach(sectors::add);
        sectors.sort(Comparator.comparing(Sector::label));
        for (Sector sector : sectors) {
            Menu menu = new Menu(sector.label());
            CheckMenuItem whole = new CheckMenuItem("Ganze Branche");
            whole.setSelected(wanted().sectors().contains(sector));
            whole.setOnAction(event -> toggle(whole.isSelected(), sector, null));
            menu.getItems().add(whole);
            Set<String> parts = known.getOrDefault(sector, Set.of());
            if (!parts.isEmpty()) menu.getItems().add(new SeparatorMenuItem());
            for (String part : parts) {
                CheckMenuItem item = new CheckMenuItem(part);
                item.setSelected(wanted().industries().contains(part));
                item.setOnAction(event -> toggle(item.isSelected(), null, part));
                menu.getItems().add(item);
            }
            items.add(menu);
        }
        return items;
    }

    private void toggle(boolean on, Sector sector, String industry) {
        Set<Sector> sectors = new LinkedHashSet<>(wanted().sectors());
        Set<String> parts = new LinkedHashSet<>(wanted().industries());
        if (sector != null && on) sectors.add(sector);
        if (sector != null && !on) sectors.remove(sector);
        if (industry != null && on) parts.add(industry);
        if (industry != null && !on) parts.remove(industry);
        // One must stay: a condition without any sector is none.
        if (sectors.isEmpty() && parts.isEmpty()) return;
        set(new InSector(sectors, parts), true);
    }

    // ── Words and fields ────────────────────────────────────────

    private void word(String text) {
        if (text.isEmpty()) return;
        Label label = new Label(text);
        label.getStyleClass().add("condition-word");
        label.setMinHeight(Ui.CONTROL_HEIGHT);
        sentence.getChildren().add(label);
    }

    private static ValueChip chip(String text, String tip, Supplier<List<MenuItem>> items) {
        ValueChip chip = new ValueChip(tip);
        chip.getStyleClass().add("condition-chip");
        chip.setValue(text);
        chip.setMenuSide(Side.BOTTOM);
        chip.setItems(items);
        chip.setMinWidth(Region.USE_PREF_SIZE);
        return AdvisorMay.open(chip, items);
    }

    private void fixed(Operand operand, String tip, DoubleConsumer changed) {
        number(operand instanceof Operand.Fixed fixed ? fixed.value() : 0, tip, value -> value, changed);
    }

    private static double wholeDays(double value) {
        return Math.max(1, Math.min(LONGEST, Math.rint(value)));
    }

    /** A field for a number; what cannot be read is marked and changes nothing. */
    private void number(double value, String tip, DoubleUnaryOperator allowed, DoubleConsumer changed) {
        TextField field = new TextField(plain(value));
        field.getStyleClass().add("condition-number");
        field.setMinHeight(Ui.CONTROL_HEIGHT);
        field.setPrefHeight(Ui.CONTROL_HEIGHT);
        field.setMaxHeight(Ui.CONTROL_HEIGHT);
        field.setTooltip(new Tooltip(tip));
        width(field);
        field.textProperty().addListener((observable, before, text) -> {
            width(field);
            OptionalDouble typed = read(text);
            field.getStyleClass().remove("invalid");
            if (typed.isEmpty()) field.getStyleClass().add("invalid");
            else changed.accept(allowed.applyAsDouble(typed.getAsDouble()));
        });
        sentence.getChildren().add(field);
        FlowPane.setMargin(field, Insets.EMPTY);
    }

    private static void width(TextField field) {
        field.setPrefWidth(Math.max(34, 18 + 7.2 * field.getText().length()));
    }

    /** "−4,5", "-4.5" and "1.000.000" all mean what a German reader takes them for. */
    static OptionalDouble read(String text) {
        String plain = text == null ? "" : text.strip().replace("−", "-").replace(" ", "").replace("%", "");
        if (plain.contains(",")) plain = plain.replace(".", "").replace(',', '.');
        else if (plain.matches("[-+]?\\d{1,3}(\\.\\d{3})+")) plain = plain.replace(".", "");
        try {
            double value = Double.parseDouble(plain);
            return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
        } catch (NumberFormatException none) {
            return OptionalDouble.empty();
        }
    }

    static String plain(double value) {
        String text = BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',');
        return text.replace("-", "−");
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(340);
        return tip;
    }
}
