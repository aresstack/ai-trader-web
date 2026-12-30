package com.aresstack.aitrader.application.world;

import java.util.List;
import java.util.Set;

/**
 * A kind of event the headlines of the world are gathered under, read from {@code topics.txt}.
 *
 * @param id         fixed name
 * @param theme      group in the filter
 * @param title      title with {@code {in Land}}, {@code {Land}} for topics that exist once per country
 * @param towards    first direction in words
 * @param back       opposite direction in words; empty when there is only one
 * @param rules      rule set of the impact chain
 * @param countries  countries that always belong to it
 * @param perCountry true when every country named gets an event of its own
 * @param without    countries that do not count for that
 * @param only       the only countries that count; empty for all
 * @param merged     true when the members of the euro area count as one
 * @param euroArea   true when "EU" means the countries with the euro, not the European Union
 * @param alone      true when it takes only headlines no other topic of its theme takes
 * @param figures    the regular dates of the event calendar that decide about it, e.g. the labour market report
 */
public record WorldTopic(String id, String theme, String title, String towards, String back, String rules,
                         List<String> countries, boolean perCountry, Set<String> without, Set<String> only,
                         boolean merged, boolean euroArea, boolean alone, List<Figures> figures) {
    /**
     * Dates of the event calendar.
     *
     * @param topic   what they are about, a name from {@code economic-topics.txt}
     * @param country of this country only; empty for those of the event, "*" for all
     */
    public record Figures(String topic, String country) {
    }

    public WorldTopic {
        figures = List.copyOf(figures);
    }
}
