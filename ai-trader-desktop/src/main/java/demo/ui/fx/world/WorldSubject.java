package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;

import java.util.List;
import java.util.Map;

/**
 * Whom the events are looked at for: everybody, the user's own shares, the share in focus in the other windows, or
 * one share that was chosen here.
 *
 * @param company   the share; null for everybody, for the own shares and while nothing is in focus
 * @param steps     how each event reaches the share, by the event's id; events that do not are missing
 * @param exposures the countries the share earns in or buys from, the largest first
 */
record WorldSubject(Kind kind, Company company, Map<String, CaseImpact.CompanyStep> steps, List<Exposure> exposures) {
    enum Kind { ALL, OWN, FOCUS, SHARE }

    static final WorldSubject EVERYBODY = new WorldSubject(Kind.ALL, null, Map.of(), List.of());
    static final WorldSubject MINE = new WorldSubject(Kind.OWN, null, Map.of(), List.of());

    /** True when the list is about one single share. */
    boolean single() {
        return company != null;
    }

    boolean takes(WorldView.Entry entry) {
        return switch (kind) {
            case ALL -> true;
            case OWN -> !entry.own().isEmpty();
            // Nothing in focus restricts nothing: an empty list would look like a world without events.
            case FOCUS, SHARE -> company == null || steps.containsKey(entry.worldCase().id());
        };
    }
}
