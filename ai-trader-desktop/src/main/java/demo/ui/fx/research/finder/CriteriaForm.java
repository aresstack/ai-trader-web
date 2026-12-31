package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FormIssuers;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderOption;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.FieldGrid;
import demo.ui.fx.ui.Ui;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ListCell;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Every criterion of the provider's finder as a field, in columns. The form is the provider's own: what he adds appears
 * here by itself, and what the fields hold goes out exactly as he expects it. The criteria he keeps aside stay folded
 * away until {@link #moreButton} is pressed, which says what is set there.
 */
final class CriteriaForm extends VBox {
    private static final String FURTHER = "Mehr Kriterien", ASIDE = "aside";
    /** What is written where the entry "Eigener Zeitraum" is chosen; the date stands in the line below. */
    private static final String OWN_DATE = "Datum";

    /** What the window asks for itself, above the provider's fields. */
    private record Own(String name, Region field) {
    }

    private final Supplier<LocalDate> today;
    private final List<Own> own = new ArrayList<>();
    private final FieldGrid first = new FieldGrid(), further = new FieldGrid();
    private final Button more = new Button();
    private final Map<String, CompactComboBox<FinderOption>> choices = new HashMap<>();
    private final Map<String, CriteriaField> entries = new HashMap<>();
    private final Map<String, CheckBox> flags = new HashMap<>();
    private Runnable changed = () -> { };
    private Consumer<Boolean> unfolded = open -> { };
    private FinderForm form;
    private List<FormLine> lines = List.of();
    private boolean filling, open, aside;

    CriteriaForm(Supplier<LocalDate> today) {
        this.today = today;
        getStyleClass().add("criteria-form");
        first.alignWith(further);
        more.setId("criteria-more");
        more.getStyleClass().addAll("link-button", "criteria-more");
        more.setFocusTraversable(false);
        more.setMinWidth(0);
        more.setOnAction(event -> {
            unfold(!open);
            unfolded.accept(open);
        });
        AdvisorMay.press(more);
        getChildren().addAll(first, further);
        unfold(false);
    }

    /** A field of the window itself; it stands above those of the provider. Call it before the form is shown. */
    void begin(String name, Region field) {
        own.add(new Own(name, field));
        if (form == null) first.add(name, field);
    }

    /** Told whenever something else is to be looked for. */
    void setOnChanged(Runnable listener) {
        changed = listener;
    }

    void setOnUnfolded(Consumer<Boolean> listener) {
        unfolded = listener;
    }

    /**
     * Shows the provider's form.
     *
     * @param aboutShare whether the search is limited to the share of the window
     * @param values     what is set, by the provider's names; none for the form as the provider presets it
     */
    void show(FinderForm next, boolean aboutShare, Map<String, String> values) {
        List<FormLine> wanted = FormLine.of(next, aboutShare);
        if (form == null || !wanted.equals(lines)) build(wanted);
        form = next;
        set(values);
    }

    boolean isEmpty() {
        return form == null;
    }

    private void build(List<FormLine> wanted) {
        lines = wanted;
        choices.clear();
        entries.clear();
        flags.clear();
        first.clear();
        further.clear();
        own.forEach(each -> first.add(each.name(), each.field()));
        for (FormLine line : lines) {
            Region field = field(line);
            // The unit stands behind the name, so that all fields end below each other.
            String unit = line.fields().getFirst().unit();
            if (field != null) (line.more() ? further : first).add(unit.isEmpty() ? line.name() : line.name() + " in " + unit, line.name(), field);
        }
        unfold(open);
        aside(aside);
    }

    /** Shows the provider's criteria as not counting for the moment; whoever changes one makes them count again. */
    void aside(boolean wanted) {
        aside = wanted;
        for (var fields : List.of(choices.values(), entries.values(), flags.values())) for (Region field : fields) {
            field.getStyleClass().remove(ASIDE);
            if (aside) field.getStyleClass().add(ASIDE);
        }
    }

    /** Shows and hides the criteria the provider keeps aside; it stands wherever the window has room for it. */
    Button moreButton() {
        return more;
    }

    boolean hasMore() {
        return !further.isEmpty();
    }

    private Region field(FormLine line) {
        FinderField one = line.fields().getFirst(), two = line.fields().size() > 1 ? line.fields().get(1) : null;
        String name = line.name();
        return switch (one.type()) {
            case CHOICE, MULTI_CHOICE -> two == null ? choice(one, name) : FieldGrid.range(choice(one, name), choice(two, name + " bis"));
            case FLAG -> flag(one, name);
            case RANGE -> FieldGrid.range(entry(one.name() + FinderField.FROM, CriteriaField.number(name, "von")), entry(one.name() + FinderField.TO, CriteriaField.number(name + " bis", "bis")));
            case NUMBER -> {
                CriteriaField number = entry(one.name(), CriteriaField.number(name, ""));
                if (one.options().isEmpty()) yield number;
                CompactComboBox<FinderOption> how = choice(FormLine.comparator(one), one, name + ", größer oder kleiner");
                how.setPrefWidth(52);
                how.setMinWidth(52);
                how.setMaxWidth(52);
                var both = FieldGrid.beside(number);
                both.getChildren().addFirst(how);
                yield both;
            }
            case DATE -> two == null ? day(one, name, "tt.mm.jjjj") : FieldGrid.range(day(one, name, "von"), day(two, name + " bis", "bis"));
            case TEXT -> entry(one.name(), CriteriaField.word(name));
            default -> null;
        };
    }

    private CompactComboBox<FinderOption> choice(FinderField field, String name) {
        CompactComboBox<FinderOption> choice = choice(field.name(), field, name);
        choice.setMinWidth(0);
        choice.setMaxWidth(Double.MAX_VALUE);
        return choice;
    }

    private CompactComboBox<FinderOption> choice(String key, FinderField field, String name) {
        CompactComboBox<FinderOption> choice = new CompactComboBox<>(FormLine::said);
        choice.setAccessibleText(name);
        choice.setButtonCell(new ListCell<>() {
            @Override protected void updateItem(FinderOption option, boolean empty) {
                super.updateItem(option, empty);
                setText(empty || option == null ? "" : FormLine.own(option) ? OWN_DATE : FormLine.said(option));
            }
        });
        choice.getItems().setAll(field.options());
        choice.valueProperty().addListener((observable, before, option) -> {
            if (filling || option == null) return;
            CriteriaField day = entries.get(FormLine.dateBeside(field));
            if (day != null && !FormLine.own(option)) day.show("");
            // Until there is a date, nothing else is to be looked for.
            if (day != null && FormLine.own(option) && day.value().isEmpty()) day.requestFocus();
            else tell();
        });
        choices.put(key, choice);
        return choice;
    }

    private CheckBox flag(FinderField field, String name) {
        CheckBox box = new CheckBox();
        box.setAccessibleText(name);
        box.setMinHeight(Ui.CONTROL_HEIGHT);
        box.setFocusTraversable(false);
        box.selectedProperty().addListener((observable, before, now) -> {
            if (!filling) tell();
        });
        flags.put(field.name(), box);
        return box;
    }

    private CriteriaField entry(String key, CriteriaField field) {
        field.setOnChanged(this::tell);
        entries.put(key, field);
        return field;
    }

    /** A day of one's own counts only when the choice beside it says so. */
    private CriteriaField day(FinderField field, String name, String prompt) {
        CriteriaField day = CriteriaField.day(name, prompt, today);
        day.setOnChanged(() -> {
            CompactComboBox<FinderOption> choice = choices.get(FormLine.choiceBeside(field));
            if (choice != null) {
                FinderField beside = form.field(FormLine.choiceBeside(field)).orElseThrow();
                Optional<FinderOption> own = FormLine.own(beside);
                filling = true;
                if (!day.value().isEmpty()) own.ifPresent(choice::setValue);
                else if (choice.getValue() != null && FormLine.own(choice.getValue())) choice.setValue(FormLine.preset(beside));
                filling = false;
            }
            tell();
        });
        entries.put(field.name(), day);
        return day;
    }

    private void tell() {
        words();
        changed.run();
    }

    // ── What the fields hold ────────────────────────────────────

    /** By the provider's names; nothing for a field that is empty or cannot be read. */
    Map<String, String> values() {
        Map<String, String> values = new LinkedHashMap<>();
        for (FormLine line : lines) {
            for (FinderField field : line.fields()) {
                switch (field.type()) {
                    case CHOICE, MULTI_CHOICE -> put(values, field.name(), chosen(field.name()));
                    case FLAG -> put(values, field.name(), flags.get(field.name()).isSelected() ? "true" : "");
                    case RANGE -> {
                        put(values, field.name() + FinderField.FROM, entries.get(field.name() + FinderField.FROM).value());
                        put(values, field.name() + FinderField.TO, entries.get(field.name() + FinderField.TO).value());
                    }
                    case NUMBER -> {
                        String value = entries.get(field.name()).value();
                        if (!value.isEmpty() && !field.options().isEmpty()) put(values, FormLine.comparator(field), chosen(FormLine.comparator(field)));
                        put(values, field.name(), value);
                    }
                    default -> put(values, field.name(), entries.get(field.name()).value());
                }
            }
        }
        return values;
    }

    private String chosen(String key) {
        FinderOption option = choices.get(key).getValue();
        return option == null ? "" : option.value();
    }

    private static void put(Map<String, String> values, String name, String value) {
        if (!value.isBlank()) values.put(name, value);
    }

    /** Puts values into the fields without telling anybody; none at all means the form as the provider presets it. */
    void set(Map<String, String> values) {
        // Where something is set, what is not named was left empty on purpose, e.g. a choice that stands on "alle".
        Map<String, String> all = values.isEmpty() ? FormLine.presets(lines) : values;
        filling = true;
        for (FormLine line : lines) for (FinderField field : line.fields()) {
            CompactComboBox<FinderOption> choice = choices.get(field.type() == FinderField.Type.NUMBER ? FormLine.comparator(field) : field.name());
            if (choice != null) {
                String wanted = all.getOrDefault(field.type() == FinderField.Type.NUMBER ? FormLine.comparator(field) : field.name(), "");
                choice.setValue(field.options().stream().filter(option -> option.value().equals(wanted)).findFirst().orElse(FormLine.preset(field)));
            }
        }
        flags.forEach((name, box) -> box.setSelected("true".equalsIgnoreCase(all.getOrDefault(name, ""))));
        entries.forEach((name, entry) -> entry.show(all.getOrDefault(name, "")));
        filling = false;
        words();
    }

    /** Of values kept somewhere those this form has a field for. */
    Map<String, String> known(Map<String, String> values) {
        Set<String> names = new HashSet<>(choices.keySet());
        names.addAll(entries.keySet());
        names.addAll(flags.keySet());
        Map<String, String> known = new LinkedHashMap<>(values);
        known.keySet().retainAll(names);
        return known;
    }

    /** Whether nothing else is set than this; none at all means the form as the provider presets it. */
    boolean is(Map<String, String> values) {
        return values().equals(values.isEmpty() ? FormLine.presets(lines) : known(values));
    }

    /**
     * The same values for the products of one issuer.
     *
     * @param values none for the form as the provider presets it
     * @param issuer his name or the provider's key for him; empty for all, and whoever has nothing of this kind counts as all
     */
    Map<String, String> from(String issuer, Map<String, String> values) {
        Map<String, String> all = new LinkedHashMap<>(values.isEmpty() ? FormLine.presets(lines) : known(values));
        FormIssuers.field(form).ifPresent(field -> {
            all.remove(field.name());
            FormIssuers.option(form, issuer).ifPresent(option -> all.put(field.name(), option.value()));
        });
        return all;
    }

    /** The name of the issuer that is chosen, "" for all; nothing for a form that does not ask for one. */
    Optional<String> issuer() {
        return FormIssuers.field(form).map(field -> choices.get(field.name()).getValue()).map(option -> option.value().isEmpty() ? "" : FormIssuers.name(option));
    }

    // ── In words ────────────────────────────────────────────────

    /** What is set, e.g. "Basispreis 200–250 · 3 Monate bis 1 Jahr"; empty for the untouched form. */
    String says() {
        return says(lines);
    }

    /** The same without what only holds for the share of the window. */
    String saysForEveryShare() {
        return says(lines.stream().filter(line -> !line.isLevel()).toList());
    }

    private String says(List<FormLine> some) {
        Map<String, String> values = values();
        return String.join(" · ", some.stream().map(line -> line.says(values)).filter(text -> !text.isEmpty()).toList());
    }

    private void words() {
        String set = open ? "" : says(lines.stream().filter(FormLine::more).toList());
        more.setText(set.isEmpty() ? FURTHER : FURTHER + ": " + set);
    }

    void unfold(boolean wanted) {
        open = wanted;
        further.setVisible(open && hasMore());
        further.setManaged(further.isVisible());
        more.setGraphic(Icons.of(open ? Icons.CHEVRON_UP : Icons.CHEVRON_DOWN, 9));
        words();
    }
}
