package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.Effect;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.Certainty;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The events at one moment with everything the window needs to show, choose and filter them. It is worked out on a
 * worker in one go, so a click only picks from it and never waits.
 *
 * @param moment    what the timeline shows
 * @param entries   the events, the most reported first
 * @param ownShares how many shares the user holds or watches
 */
record WorldView(Instant moment, WorldCases.Board board, List<Entry> entries, int ownShares) {
    /**
     * @param impact the event's way to the shares, told for the direction the reports point to
     * @param dates  what it is heading for, the next first; empty also when the window looks back
     * @param places ISO codes of the countries it surely or probably touches; a click on one of them finds the event
     * @param words  everything the text filter looks into, in small letters
     */
    record Entry(WorldCase worldCase, CaseImpact impact, List<CaseDates.Ahead> dates, Set<String> places, String words) {
        List<CaseImpact.CompanyStep> own() {
            return impact.own();
        }

        /** @param codes ISO codes; empty for the whole world */
        boolean concerns(Set<String> codes) {
            return codes.isEmpty() || codes.stream().anyMatch(places::contains);
        }
    }

    static WorldView none() {
        return new WorldView(Instant.EPOCH, WorldCases.Board.none(), List.of(), 0);
    }

    /** Works everything out; reads the user's shares and follows every event, so call it from a worker. */
    static WorldView of(WorldImpact impact, WorldCases.Board board, Instant moment) {
        WorldCountries countries = impact.cases().countries();
        // What lay ahead on a day of the past nobody remembers.
        boolean today = moment.atZone(impact.zone()).toLocalDate().equals(impact.clock().instant().atZone(impact.zone()).toLocalDate());
        Map<String, List<CaseDates.Ahead>> dates = today ? impact.dates().of(board.cases()) : Map.of();
        List<Entry> entries = new ArrayList<>();
        for (WorldCase worldCase : board.cases()) {
            CaseImpact reached = impact.impact(worldCase, null);
            entries.add(new Entry(worldCase, reached, dates.getOrDefault(worldCase.id(), List.of()), places(reached), words(worldCase, reached, countries)));
        }
        return new WorldView(moment, board, List.copyOf(entries), impact.own().size());
    }

    private static Set<String> places(CaseImpact impact) {
        return Set.copyOf(HeadlinePlaces.spread(impact.countries().stream().filter(step -> step.certainty() != Certainty.GUESS)
                .map(CaseImpact.CountryStep::code).toList()));
    }

    private static String words(WorldCase worldCase, CaseImpact impact, WorldCountries countries) {
        StringBuilder words = new StringBuilder(worldCase.title()).append('\n').append(worldCase.theme()).append('\n')
                .append(worldCase.towards()).append('\n').append(worldCase.back()).append('\n');
        for (CaseImpact.CountryStep step : impact.countries()) {
            words.append(step.name()).append('\n').append(countries.name(step.code())).append('\n');
        }
        for (CaseReport report : worldCase.reports()) words.append(report.headline()).append('\n');
        // Whoever types a company's name wants to know what touches it.
        for (CaseImpact.CompanyStep step : impact.companies()) {
            if (step.effect() != Effect.OPEN || step.named() > 0) words.append(step.company().name()).append('\n');
        }
        return words.toString().toLowerCase(Locale.ROOT);
    }

    Optional<Entry> find(String id) {
        return entries.stream().filter(entry -> entry.worldCase().id().equals(id)).findFirst();
    }

    /** How many events touch each country, by ISO code; the euro area counts for its members. Quiet events are left out. */
    Map<String, Integer> byCountry() {
        return byCountry(entry -> true);
    }

    /** The same for the events that pass. */
    Map<String, Integer> byCountry(Predicate<Entry> wanted) {
        Map<String, Integer> counts = new HashMap<>();
        for (Entry entry : entries) {
            if (entry.worldCase().state(moment) == WorldCase.State.QUIET || !wanted.test(entry)) continue;
            for (String code : entry.places()) counts.merge(code, 1, Integer::sum);
        }
        return counts;
    }
}
