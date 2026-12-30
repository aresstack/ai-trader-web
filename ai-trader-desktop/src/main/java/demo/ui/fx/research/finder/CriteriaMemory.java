package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.finder.FinderKind;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** What the user last looked for among all criteria of a finder: which type of certificate, what was set for it and how the list was sorted. */
final class CriteriaMemory {
    private final FinderChoices choices;
    private final String name;

    CriteriaMemory(FinderChoices choices, FinderKind kind) {
        this.choices = choices;
        name = "all." + kind.name().toLowerCase(java.util.Locale.ROOT) + ".";
    }

    /** The provider's name for the type of certificate; empty for his usual one. */
    String type() {
        return choices.get(name + "type", "");
    }

    void type(String type) {
        choices.put(name + "type", type);
    }

    /** What was set, by the provider's names; empty when nothing ever was. */
    Optional<Map<String, String>> values(String type) {
        String kept = choices.get(name + "values." + type, null);
        return Optional.ofNullable(kept).map(CriteriaMemory::read);
    }

    void values(String type, Map<String, String> values) {
        choices.put(name + "values." + type, write(values));
    }

    /** As the provider takes it, e.g. "ASK:ASCENDING"; empty for his own order. */
    String sort(String type) {
        return choices.get(name + "sort." + type, "");
    }

    void sort(String type, String sort) {
        choices.put(name + "sort." + type, sort);
    }

    /** Whether the user has folded the criteria away or opened them; empty as long as the window decides. */
    Optional<Boolean> folded() {
        return Optional.ofNullable(choices.get(name + "folded", null)).map(Boolean::parseBoolean);
    }

    void folded(boolean folded) {
        choices.put(name + "folded", String.valueOf(folded));
    }

    /** Whether the criteria the provider keeps aside are in sight. */
    boolean further() {
        return Boolean.parseBoolean(choices.get(name + "further", "false"));
    }

    void further(boolean shown) {
        choices.put(name + "further", String.valueOf(shown));
    }

    /** "A=1&B=2", so that it is one word on disk. */
    static String write(Map<String, String> values) {
        StringBuilder text = new StringBuilder();
        values.forEach((key, value) -> text.append(text.isEmpty() ? "" : "&").append(URLEncoder.encode(key, StandardCharsets.UTF_8)).append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8)));
        return text.toString();
    }

    static Map<String, String> read(String text) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String pair : text.split("&")) {
            int at = pair.indexOf('=');
            if (at > 0) values.put(URLDecoder.decode(pair.substring(0, at), StandardCharsets.UTF_8), URLDecoder.decode(pair.substring(at + 1), StandardCharsets.UTF_8));
        }
        return values;
    }
}
