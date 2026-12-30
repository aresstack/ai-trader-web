package demo.ui.fx.world;

import com.aresstack.aitrader.domain.world.CaseReport;

import java.util.Locale;
import java.util.Set;

/**
 * What the list of events is narrowed to.
 *
 * @param themes the chosen themes; empty for all
 * @param place  name of the chosen region or country as the user reads it; empty for the whole world
 * @param codes  the ISO codes of its countries; empty for the whole world
 * @param text   every word of it has to occur
 */
record WorldFilter(Set<String> themes, String place, Set<String> codes, String text) {
    static final WorldFilter ALL = new WorldFilter(Set.of(), "", Set.of(), "");

    WorldFilter {
        themes = Set.copyOf(themes);
        codes = Set.copyOf(codes);
        text = text == null ? "" : text.strip();
    }

    boolean takes(WorldView.Entry entry) {
        return (themes.isEmpty() || themes.contains(entry.worldCase().theme())) && entry.concerns(codes) && contains(entry.words());
    }

    /** Reports that belong to no event have no theme; they are left out as soon as one is chosen. */
    boolean takes(CaseReport report) {
        return themes.isEmpty() && (codes.isEmpty() || report.countries().stream().anyMatch(codes::contains))
                && contains(report.headline().toLowerCase(Locale.ROOT));
    }

    private boolean contains(String words) {
        for (String word : text.toLowerCase(Locale.ROOT).split("\\s+")) if (!words.contains(word)) return false;
        return true;
    }

    WorldFilter withThemes(Set<String> value) {
        return new WorldFilter(value, place, codes, text);
    }

    WorldFilter withPlace(String name, Set<String> value) {
        return new WorldFilter(themes, name, value, text);
    }

    /** The same for the whole world: what a click on any country would find. */
    WorldFilter anywhere() {
        return withPlace("", Set.of());
    }

    WorldFilter withText(String value) {
        return new WorldFilter(themes, place, codes, value);
    }

    boolean everything() {
        return themes.isEmpty() && codes.isEmpty() && text.isEmpty();
    }
}
