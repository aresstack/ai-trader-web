package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FormIssuers;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderField.Type;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderOption;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One line of the provider's form as the window shows it. What the provider asks for in two fields, such as the
 * shortest and the longest time, is one line here.
 *
 * @param name   what stands before it, e.g. "Restlaufzeit"
 * @param fields one field, or two that belong together as "from" and "to"
 * @param more   whether the provider keeps it among his further criteria
 */
record FormLine(String name, List<FinderField> fields, boolean more) {
    private static final String MORE = "Mehr Kriterien", OWN_DATE = "_CAL", OWN_CHOICE = "CHOOSE_DATE";
    /** A list of well-known underlyings; there is nothing to choose when the search is about the share of the window. */
    private static final String PREDEFINED = "PREDEFINED_UNDERLYING";
    /** What the provider writes at length, in two words. */
    private static final Map<String, String> SHORTER = Map.of("SEARCH_VALUE", "Text im Namen", "DATE_TIME_MATURITY_FROM_CAL", "Fällig");

    private static final Pattern NOTHING = Pattern.compile("[-–— ]*");

    FormLine {
        fields = List.copyOf(fields);
    }

    /** @param aboutShare whether the search is limited to the share of the window */
    static List<FormLine> of(FinderForm form, boolean aboutShare) {
        List<FormLine> lines = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (FinderField field : form.fields()) {
            if (!field.editable() || field.type() == Type.UNDERLYING || used.contains(field.name()) || aboutShare && field.name().equals(PREDEFINED)) continue;
            List<FinderField> fields = new ArrayList<>(List.of(field));
            partner(field, form).ifPresent(fields::add);
            fields.forEach(each -> used.add(each.name()));
            String shorter = SHORTER.get(field.name());
            String name = shorter != null ? shorter : fields.size() > 1 ? field.label().replaceAll("\\s+(von|ab)$", "") : field.label();
            lines.add(new FormLine(name, fields, field.group().equalsIgnoreCase(MORE)));
        }
        return lines;
    }

    /** "DATE_TIME_MATURITY_FROM" and "DATE_TIME_MATURITY_TO", or the two of them for dates of one's own. */
    private static Optional<FinderField> partner(FinderField field, FinderForm form) {
        String end = field.name().endsWith(OWN_DATE) ? OWN_DATE : "", from = FinderField.FROM + end;
        if (!field.name().endsWith(from)) return Optional.empty();
        String base = field.name().substring(0, field.name().length() - from.length());
        return form.field(base + FinderField.TO + end).filter(other -> other.type() == field.type());
    }

    /** Strikes, barriers and caps in the currency of the share; what is said in percent holds for every share. */
    private static final Pattern LEVEL = Pattern.compile(".*(_ABS|LEVEL)(" + FinderField.FROM + "|" + FinderField.TO + ")?");

    /** The values that hold for every share. */
    static Map<String, String> withoutLevels(Map<String, String> values) {
        Map<String, String> others = new LinkedHashMap<>(values);
        others.keySet().removeIf(name -> LEVEL.matcher(name).matches());
        return others;
    }

    boolean isLevel() {
        return LEVEL.matcher(fields.getFirst().name()).matches();
    }

    // ── What belongs together ───────────────────────────────────

    /** The choice a date stands beside: "3 Monate", "1 Jahr" or the date; empty when the date stands for itself. */
    static String choiceBeside(FinderField date) {
        return date.type() == Type.DATE && date.name().endsWith(OWN_DATE) ? date.name().substring(0, date.name().length() - OWN_DATE.length()) : "";
    }

    static String dateBeside(FinderField choice) {
        return choice.name() + OWN_DATE;
    }

    /** The entry of a choice that says that the date beside it counts. */
    static Optional<FinderOption> own(FinderField choice) {
        return choice.options().stream().filter(FormLine::own).findFirst();
    }

    static boolean own(FinderOption option) {
        return option.value().toUpperCase(Locale.ROOT).contains(OWN_CHOICE);
    }

    /** What an entry is called; the provider writes only dashes where nothing is limited. */
    static String said(FinderOption option) {
        return option.label().equalsIgnoreCase("alle") || option.value().isEmpty() && NOTHING.matcher(option.label()).matches() ? "Alle" : option.label();
    }

    static String comparator(FinderField number) {
        String name = number.name();
        return (name.endsWith(FinderField.VALUE) ? name.substring(0, name.length() - FinderField.VALUE.length()) : name) + FinderField.COMPARATOR;
    }

    /** What is chosen before the user chooses anything; null for a choice without entries. */
    static FinderOption preset(FinderField choice) {
        return choice.options().stream().filter(option -> option.value().equals(choice.preset())).findFirst().orElse(choice.options().isEmpty() ? null : choice.options().getFirst());
    }

    /** What the untouched form sends. */
    static Map<String, String> presets(List<FormLine> lines) {
        Map<String, String> values = new LinkedHashMap<>();
        for (FormLine line : lines) {
            for (FinderField field : line.fields()) {
                String value = switch (field.type()) {
                    case CHOICE, MULTI_CHOICE -> preset(field) == null ? "" : preset(field).value();
                    case FLAG -> field.preset().isBlank() ? "" : "true";
                    case TEXT -> field.preset();
                    default -> "";
                };
                if (!value.isBlank()) values.put(field.name(), value);
            }
        }
        return values;
    }

    // ── In words ────────────────────────────────────────────────

    /** What the values say about this line, e.g. "Basispreis 200–250"; empty for what the untouched form says as well. */
    String says(Map<String, String> values) {
        FinderField field = fields.getFirst();
        return switch (field.type()) {
            case CHOICE, MULTI_CHOICE -> fields.size() == 1 ? chosen(field, values) : between("", chosen(field, values), chosen(fields.get(1), values), "", " bis ");
            case FLAG -> values.containsKey(field.name()) && field.preset().isBlank() ? name : "";
            case RANGE -> between(name + " ", value(field.name() + FinderField.FROM, values), value(field.name() + FinderField.TO, values), unit(field), "–");
            case DATE -> fields.size() == 1 ? value(field.name(), values).isEmpty() ? "" : name + " " + value(field.name(), values)
                    : between(name + " ", value(field.name(), values), value(fields.get(1).name(), values), "", "–");
            case NUMBER -> number(field, values);
            case TEXT -> value(field.name(), values).isEmpty() || value(field.name(), values).equals(field.preset()) ? "" : "„" + value(field.name(), values) + "“";
            default -> "";
        };
    }

    private static String chosen(FinderField field, Map<String, String> values) {
        String value = value(field.name(), values);
        FinderOption preset = preset(field);
        if (value.isEmpty() || preset != null && value.equals(preset.value())) return "";
        return field.options().stream().filter(option -> option.value().equals(value) && !own(option)).findFirst().map(FormIssuers::name).orElse("");
    }

    private static String between(String name, String from, String to, String unit, String dash) {
        if (from.isEmpty() && to.isEmpty()) return "";
        return name + (from.isEmpty() ? "bis " + to : to.isEmpty() ? "ab " + from : from + dash + to) + unit;
    }

    private String number(FinderField field, Map<String, String> values) {
        String value = value(field.name(), values);
        if (value.isEmpty()) return "";
        String how = value(comparator(field), values);
        return name + " " + field.options().stream().filter(option -> option.value().equals(how)).findFirst().map(option -> option.label() + " ").orElse("") + value + unit(field);
    }

    private static String unit(FinderField field) {
        return field.unit().isEmpty() ? "" : " " + field.unit();
    }

    private static String value(String name, Map<String, String> values) {
        return values.getOrDefault(name, "").strip();
    }
}
