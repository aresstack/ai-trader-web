package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertText;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The settings of an alarm as a language model writes them, turned into those its kind knows: "percent=5; direction=down",
 * the same as JSON, or only the value where there is no doubt which one it is. An entry of a list counts by its value as
 * well as by what the user reads there.
 */
final class AlertSettings {
    /** So many entries of a list are named; what a model has to choose from more it asks for by itself. */
    private static final int NAMED = 12;
    /** Something that looks like the beginning of a setting. */
    private static final Pattern OTHER = Pattern.compile("(?:^|[;\\n{])\\s*[\"']?([A-Za-z_]{2,20})[\"']?\\s*=");

    private final AlertKind kind;
    private final List<AlertField> fields;

    /** @param fields what the kind asks for this security, see {@link AlertKind#fields(com.aresstack.aitrader.domain.Instrument, com.aresstack.aitrader.domain.Listing)} */
    AlertSettings(AlertKind kind, List<AlertField> fields) {
        this.kind = kind;
        this.fields = fields;
    }

    /**
     * @throws IllegalArgumentException when something is written that this kind does not have; the message says what it has
     */
    Map<String, String> read(String written) {
        Map<String, String> settings = new LinkedHashMap<>();
        String text = written == null ? "" : written.strip();
        if (text.isEmpty() || fields.isEmpty()) return settings;
        String names = fields.stream().map(field -> Pattern.quote(field.name())).collect(Collectors.joining("|"));
        Matcher found = Pattern.compile("(?:^|[;,\\n{])\\s*[\"']?(" + names + ")[\"']?\\s*[=:]\\s*", Pattern.CASE_INSENSITIVE).matcher(text);
        String name = "";
        int from = 0;
        while (found.find()) {
            put(settings, name, text.substring(from, found.start()));
            name = found.group(1).toLowerCase(Locale.ROOT);
            from = found.end();
        }
        put(settings, name, text.substring(from));
        return settings;
    }

    /** @param name empty for what stands before the first name */
    private void put(Map<String, String> settings, String name, String written) {
        String value = written.strip().replaceAll("^[{\"']+|[}\"';,\\s]+$", "").strip();
        AlertField field = fields.stream().filter(one -> one.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (field == null && value.isEmpty()) return;
        Matcher other = OTHER.matcher(written);
        if ((field == null || field.type() != AlertField.Type.TEXT) && other.find()) {
            throw new IllegalArgumentException("„" + kind.label() + "“ hat keine Angabe „" + other.group(1) + "“. " + takes());
        }
        if (field == null) {
            // Without a name there is no doubt only where the user, too, has just one thing to enter.
            List<AlertField> typed = fields.stream().filter(one -> one.type() != AlertField.Type.CHOICE).toList();
            List<AlertField> meant = fields.size() == 1 ? fields : typed;
            if (meant.size() != 1) throw new IllegalArgumentException("Die Angaben stehen als name=wert, getrennt durch Semikolon. " + takes());
            field = meant.getFirst();
        }
        settings.put(field.name(), value(field, value));
    }

    /** One setting that came by itself, e.g. the price. */
    String value(String name, String given) {
        AlertField field = fields.stream().filter(one -> one.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("„" + kind.label() + "“ hat keine Angabe „" + name + "“. " + takes()));
        return value(field, given);
    }

    boolean has(String name) {
        return fields.stream().anyMatch(field -> field.name().equals(name));
    }

    private String value(AlertField field, String given) {
        return switch (field.type()) {
            case PRICE, NUMBER -> number(given);
            case CHOICE -> choice(field, given);
            case TEXT, TIME -> given;
        };
    }

    /** A model writes 1.234 for one and a bit, where a German reader sees more than a thousand. */
    private static String number(String given) {
        try {
            return ToolArguments.of(Map.of("number", given)).number("number").map(AlertText::plain).orElse(given);
        } catch (IllegalArgumentException words) {
            // The kind reads it by itself, or says what it expects there.
            return given;
        }
    }

    /** By its value, by its words, or by a part that fits only one of them: "unter" for "fällt unter". */
    private String choice(AlertField field, String given) {
        String wanted = plain(given);
        for (AlertField.Choice one : field.choices()) {
            if (one.value().equalsIgnoreCase(given) || plain(one.label()).equals(wanted)) return one.value();
        }
        List<AlertField.Choice> near = field.choices().stream().filter(one -> wanted.length() > 1 && plain(one.label()).contains(wanted)
                || (" " + wanted + " ").contains(" " + plain(one.value()) + " ")).toList();
        if (near.size() == 1) return near.getFirst().value();
        // The choice a kind is named after it reads itself, also what stands in no list: an average of 65 days, a pattern by its English name.
        if (field.name().equals(kind.id())) return given;
        throw new IllegalArgumentException("„" + given + "“ gibt es bei " + field.name() + " nicht. " + (field.choices().isEmpty() ? "Dort steht nichts zur Wahl."
                : "Es gibt " + choices(near.size() > 1 ? near : field.choices(), Integer.MAX_VALUE) + "."));
    }

    private static String plain(String text) {
        return text.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    // ---- telling what there is

    private String takes() {
        return "Es gibt: " + describe(NAMED) + ".";
    }

    /** "percent (Vorgabe 5); direction = down (im Minus), up (im Plus), any (Bewegung)". */
    String describe(int most) {
        return fields.stream().map(field -> describe(field, most)).collect(Collectors.joining("; "));
    }

    private static String describe(AlertField field, int most) {
        StringBuilder text = new StringBuilder(field.name());
        if (field.type() == AlertField.Type.CHOICE) return text.append(" = ").append(choices(field.choices(), most)).toString();
        List<String> about = new ArrayList<>();
        if (!field.label().isEmpty()) about.add(field.label());
        if (!field.unit().isEmpty()) about.add(field.unit().replaceFirst("^-", ""));
        if (!field.preset().isEmpty()) about.add("Vorgabe " + field.preset());
        return about.isEmpty() ? text.toString() : text.append(" (").append(String.join(", ", about)).append(")").toString();
    }

    private static String choices(List<AlertField.Choice> choices, int most) {
        String named = choices.stream().limit(most).map(one -> one.label().isEmpty() || one.label().equals(one.value()) ? one.value() : one.value() + " (" + one.label() + ")")
                .collect(Collectors.joining(", "));
        return choices.size() > most ? named + " und " + (choices.size() - most) + " weitere" : named;
    }
}
