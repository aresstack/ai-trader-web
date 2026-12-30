package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.briefing.NewsRanking.Topic;
import com.aresstack.aitrader.application.impact.Company;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * How much a story matters, by rules that can be read and explained: what it is about, how many publishers carry it,
 * whose shares it concerns and what the price made of it. Nothing here asks a language model.
 */
public final class StoryWeight {
    /** From this weight on a story stands under "Wichtiges". */
    public static final int IMPORTANT = 6;

    /** Why a company concerns the user. */
    public enum Stake {
        HELD("in deinem Depot", 3), WATCHED("auf deiner Watchlist", 2);

        private final String label;
        private final int points;

        Stake(String label, int points) {
            this.label = label;
            this.points = points;
        }

        public String label() {
            return label;
        }
    }

    /** A weight with its reasons in the user's words, the strongest first. */
    public record Verdict(int weight, List<String> reasons) {
    }

    private static final Map<String, Integer> THEMES = Map.of("Zinsen", 5, "Zölle", 5, "Konjunktur", 5, "Chips und KI", 4, "Krieg und Sicherheit", 4,
            "Energie und Rohstoffe", 3, "Politik", 3, "Gesetze und Aufsicht", 3, "Katastrophen und Ausfälle", 3);
    private static final Set<StoryRegion> LARGE_MARKETS = Set.of(StoryRegion.USA, StoryRegion.GERMANY, StoryRegion.CHINA);

    private StoryWeight() {
    }

    /** Whether a story with this label is about something that moves whole markets, e.g. "Zinsen", and not about a company. */
    public static boolean world(String label) {
        return THEMES.containsKey(label);
    }

    /** The weight of a theme of the world situation. */
    static int of(String theme) {
        return THEMES.getOrDefault(theme, 2);
    }

    /**
     * @param topic     what it says about a company; null when nothing
     * @param theme     the theme of the world situation that names the story when {@code topic} does not; may be empty
     * @param decided   true when a report says which way a running event goes
     * @param mandatory true when a report is a notice the company had to publish at once
     * @param routine   true when every report is an overview, an advertisement or a routine notice
     * @param picked    true when the broker's editors chose it as one of their top news
     * @param companies the companies it concerns as far as the program knows them
     * @param move      how far the price went on the first trading day after the report, in percent; empty while unknown
     */
    record Facts(Topic topic, String theme, boolean decided, boolean mandatory, boolean routine, boolean rumour, boolean picked, int publishers,
                 Collection<Company> companies, Set<StoryRegion> regions, Collection<Stake> stakes, Optional<Double> move) {
    }

    static Verdict of(Facts facts) {
        List<String> reasons = new ArrayList<>();
        int weight = 1;
        if (facts.topic() != null) {
            weight = facts.topic().weight();
            reasons.add(facts.topic().label());
            // A company nobody outside its home town knows moves no market with its figures.
            weight += facts.companies().stream().mapToInt(company -> company.size() == 1 ? 1 : company.size() == 3 ? -1 : 0).max().orElse(-2);
        } else if (!facts.theme().isEmpty()) {
            weight = of(facts.theme()) + (facts.decided() ? 1 : 0);
            reasons.add(facts.theme());
            if (!facts.regions().isEmpty() && facts.regions().stream().noneMatch(LARGE_MARKETS::contains) && !facts.regions().contains(StoryRegion.EUROPE)) weight--;
        }
        if (facts.mandatory()) {
            weight += 3;
            reasons.add("Pflichtmitteilung");
        }
        if (facts.rumour()) {
            weight--;
            reasons.add("nur ein Gerücht");
        }
        if (facts.picked()) {
            weight++;
            reasons.add("Top News bei comdirect");
        }
        if (facts.publishers() > 1) {
            weight += facts.publishers() >= 8 ? 4 : facts.publishers() >= 5 ? 3 : facts.publishers() >= 3 ? 2 : 1;
            reasons.add(facts.publishers() + " Quellen");
        }
        if (facts.routine()) weight -= 6;
        else {
            Stake stake = facts.stakes().stream().min(Enum::compareTo).orElse(null);
            if (stake != null) {
                weight += stake.points;
                reasons.add(stake.label());
            }
        }
        int points = points(facts.move().orElse(0.0));
        if (points > 0) {
            weight += points;
            reasons.add(String.format(java.util.Locale.GERMANY, "Kurs %+.1f %% danach", facts.move().get()).replace('-', '−'));
        }
        return new Verdict(weight, reasons);
    }

    /** What a move of the price in percent adds; the usual up and down of a day adds nothing. */
    public static int points(double move) {
        double far = Math.abs(move);
        return far >= 12 ? 4 : far >= 7 ? 3 : far >= 4 ? 2 : far >= 2 ? 1 : 0;
    }
}
