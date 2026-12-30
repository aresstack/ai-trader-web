package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.IndustryChoice;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.world.CaseReport;

import java.util.Locale;
import java.util.Set;

/**
 * What the list of events is narrowed to.
 *
 * @param themes   the chosen themes; empty for all
 * @param place    name of the chosen region or country as the user reads it; empty for the whole world
 * @param codes    the ISO codes of its countries; empty for the whole world
 * @param industry the chosen industry; null for all
 * @param text     every word of it has to occur
 */
record WorldFilter(Set<String> themes, String place, Set<String> codes, Trade industry, String text) {
    static final WorldFilter ALL = new WorldFilter(Set.of(), "", Set.of(), null, "");

    /**
     * An industry as the user names it and as the events know it.
     *
     * @param chain codes of the industries of the impact chain it is made of; null while they are not known yet, and until
     *              then no event is left out because of it
     */
    record Trade(IndustryChoice choice, Set<String> chain) {
        /** An event is about an industry when it reaches it, or when its reports name a company of it. */
        private boolean takes(CaseImpact impact) {
            return chain == null || impact.industries().stream().anyMatch(step -> step.industry() != null && chain.contains(step.industry().code()))
                    || impact.companies().stream().anyMatch(step -> step.named() > 0 && chain.contains(step.company().main()));
        }
    }

    WorldFilter {
        themes = Set.copyOf(themes);
        codes = Set.copyOf(codes);
        text = text == null ? "" : text.strip();
    }

    boolean takes(WorldView.Entry entry) {
        return (themes.isEmpty() || themes.contains(entry.worldCase().theme())) && entry.concerns(codes)
                && (industry == null || industry.takes(entry.impact())) && contains(entry.words());
    }

    /** Reports that belong to no event have no theme and no industry; they are left out as soon as one is chosen. */
    boolean takes(CaseReport report) {
        return themes.isEmpty() && industry == null && (codes.isEmpty() || report.countries().stream().anyMatch(codes::contains))
                && contains(report.headline().toLowerCase(Locale.ROOT));
    }

    private boolean contains(String words) {
        for (String word : text.toLowerCase(Locale.ROOT).split("\\s+")) if (!words.contains(word)) return false;
        return true;
    }

    boolean samePlace(WorldFilter other) {
        return place.equals(other.place) && codes.equals(other.codes);
    }

    /** The chosen region or country; everywhere for the whole world. */
    WorldCountries.Place where() {
        return new WorldCountries.Place(place, codes, true);
    }

    /** The chosen industry; null for all. */
    IndustryChoice choice() {
        return industry == null ? null : industry.choice();
    }

    WorldFilter withThemes(Set<String> value) {
        return new WorldFilter(value, place, codes, industry, text);
    }

    WorldFilter withPlace(String name, Set<String> value) {
        return new WorldFilter(themes, name, value, industry, text);
    }

    /** @param value null for every industry */
    WorldFilter withIndustry(Trade value) {
        return new WorldFilter(themes, place, codes, value, text);
    }

    /** The same for the whole world: what a click on any country would find. */
    WorldFilter anywhere() {
        return withPlace("", Set.of());
    }

    WorldFilter withText(String value) {
        return new WorldFilter(themes, place, codes, industry, value);
    }

    boolean everything() {
        return themes.isEmpty() && codes.isEmpty() && industry == null && text.isEmpty();
    }
}
