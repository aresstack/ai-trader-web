package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.Effect;
import com.aresstack.aitrader.application.impact.ImpactChain;
import com.aresstack.aitrader.application.impact.ImpactRules;
import com.aresstack.aitrader.application.impact.IndustryChoice;
import com.aresstack.aitrader.domain.world.WorldCase;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static demo.ui.fx.world.WorldSample.*;
import static org.junit.jupiter.api.Assertions.*;

/** What the list, its filters and the globe say about the events of one moment; no toolkit needed. */
class WorldViewTest {
    private final WorldSample sample = new WorldSample().watches(NVIDIA).watches(DELTA);
    private final WorldView view = sample.view();

    private WorldView.Entry entry(String title) {
        return view.entries().stream().filter(entry -> entry.worldCase().title().contains(title)).findFirst().orElseThrow();
    }

    private List<String> taken(WorldFilter filter) {
        return view.entries().stream().filter(filter::takes).map(entry -> entry.worldCase().title()).toList();
    }

    private CaseRow.Event row(String title) {
        return new CaseRow.Event(entry(title), null, NOW, ZONE);
    }

    @Test void aLineSaysWhatHappensSinceWhenAndHowManyOwnSharesItReaches() {
        CaseRow.Event chips = row("Halbleiter");
        assertEquals("US-Zölle auf Halbleiter", chips.title());
        assertEquals(List.of("Zölle kommen oder steigen", "läuft seit 21.12. · 3 Meldungen"), chips.lines());
        assertEquals("1 deiner Werte", chips.chip());
        assertTrue(chips.chipTip().startsWith("Nvidia: "), chips.chipTip());
        assertFalse(chips.fresh());

        CaseRow.Event oil = row("Ölpreis");
        assertEquals(List.of("Öl wird teurer", "neu seit heute 08:00 · 1 Meldung"), oil.lines());
        assertTrue(oil.fresh());
        assertEquals("Delta Air Lines: Gegenwind, wahrscheinlich", oil.chipTip());

        CaseRow.Event election = row("Wahl");
        assertEquals("ruhig seit 5.12. · 1 Meldung", election.lines().get(election.lines().size() - 1));
        assertEquals("", election.chip());
    }

    @Test void forOneShareTheLineSaysWhatTheEventDoesToIt() {
        CaseImpact.CompanyStep step = entry("Ölpreis").impact().company(DELTA).orElseThrow();
        CaseRow.Event row = new CaseRow.Event(entry("Ölpreis"), step, NOW, ZONE);
        assertEquals("↘ Gegenwind, wahrscheinlich", row.chip());
        assertEquals("Ölpreis · Öl wird teurer · neu seit heute 08:00 · 1 Meldung · ↘ Gegenwind, wahrscheinlich", row.toString(),
                "what an advisor reads of the line");
    }

    @Test void eventsAreFoundByThemeCountryAndAnyWordOfTheirChain() {
        assertEquals(3, taken(WorldFilter.ALL).size());
        assertEquals(List.of("US-Zölle auf Halbleiter"), taken(WorldFilter.ALL.withThemes(Set.of("Zölle"))));
        assertEquals(List.of("US-Zölle auf Halbleiter"), taken(WorldFilter.ALL.withPlace("Taiwan", Set.of("TW"))));
        assertEquals(List.of("Wahl in Frankreich"), taken(WorldFilter.ALL.withPlace("Frankreich", Set.of("FR"))));
        assertEquals(List.of("US-Zölle auf Halbleiter"), taken(WorldFilter.ALL.withText("  zölle HALBLEITER ")));
        assertEquals(List.of("Ölpreis"), taken(WorldFilter.ALL.withText("delta air")), "whoever types a company sees what touches it");
        assertEquals(List.of(), taken(WorldFilter.ALL.withText("ölpreis taiwan")));
        assertTrue(WorldFilter.ALL.everything());
        assertFalse(WorldFilter.ALL.withText("x").everything());
    }

    @Test void anIndustryKeepsTheEventsThatReachItOrNameACompanyOfIt() {
        IndustryChoice airlines = IndustryChoice.ofIndustry("Fluggesellschaften");
        WorldFilter filter = WorldFilter.ALL.withIndustry(new WorldFilter.Trade(airlines, Set.of("airlines")));
        assertEquals(List.of("Ölpreis"), taken(filter));
        assertFalse(filter.everything());
        assertEquals(3, taken(WorldFilter.ALL.withIndustry(new WorldFilter.Trade(airlines, null))).size(), "nothing disappears while it is still being read");
        assertEquals(List.of(), taken(filter.withPlace("Taiwan", Set.of("TW"))));
        assertFalse(filter.takes(view.board().others().get(0)), "a single report has no industry");
        assertEquals(WorldFilter.ALL, filter.withIndustry(null));
    }

    @Test void whatBelongsToNoEventIsStillFoundButHasNoTheme() {
        assertEquals(1, view.board().others().size());
        var harvest = view.board().others().get(0);
        assertTrue(WorldFilter.ALL.withPlace("Brasilien", Set.of("BR")).takes(harvest));
        assertFalse(WorldFilter.ALL.withPlace("Taiwan", Set.of("TW")).takes(harvest));
        assertFalse(WorldFilter.ALL.withThemes(Set.of("Zölle")).takes(harvest));
        CaseRow.Loose row = new CaseRow.Loose(view.board().others(), "Brasilien");
        assertEquals("Einzelne Meldungen · 1 zu: Brasilien", row.toString());
    }

    @Test void aSubjectNarrowsToOwnSharesOrToOneShare() {
        assertEquals(List.of("US-Zölle auf Halbleiter", "Ölpreis"), view.entries().stream().filter(WorldSubject.MINE::takes)
                .map(entry -> entry.worldCase().title()).toList());
        Map<String, CaseImpact.CompanyStep> steps = new LinkedHashMap<>();
        for (ImpactChain.CompanyCase found : sample.impact.chain().cases(sample.company(DELTA), view.entries().stream().map(WorldView.Entry::worldCase).toList())) {
            steps.put(found.worldCase().id(), found.step());
        }
        assertEquals(List.of(Effect.HURTS), steps.values().stream().map(CaseImpact.CompanyStep::effect).toList());
    }

    @Test void theGlobeShowsTheChosenEventStronglyAndTheOthersFaintly() {
        GlobePane.Marks marks = CaseMarks.of(view.byCountry(), row("Halbleiter"), WorldSubject.EVERYBODY);
        assertEquals("Länder des Vorgangs „US-Zölle auf Halbleiter“", marks.about());
        assertEquals(1.0, marks.strength().get("US"), 1e-9, "it plays there");
        assertTrue(marks.strength().get("TW") > 0.5 && marks.strength().get("TW") < 1, "named: " + marks.strength());
        // The election is quiet and counts nowhere; the country keeps no number.
        assertNull(marks.counts().get("FR"));
        assertEquals(WorldCase.State.QUIET, entry("Wahl").worldCase().state(NOW));

        GlobePane.Marks nothing = CaseMarks.of(view.byCountry(), null, WorldSubject.EVERYBODY);
        assertEquals("", nothing.about());
        assertTrue(nothing.strength().values().stream().allMatch(value -> value <= 0.3), "without a choice all are faint: " + nothing.strength());
    }

    @Test void theGlobeShowsWhereAShareSells() {
        List<ImpactRules.Exposure> exposures = List.of(
                new ImpactRules.Exposure(NVIDIA, "US", 40.0, ImpactRules.Exposure.SALES, "2025", null),
                new ImpactRules.Exposure(NVIDIA, "TW", 10.0, ImpactRules.Exposure.SALES, "2025", null));
        WorldSubject subject = new WorldSubject(WorldSubject.Kind.SHARE, sample.company(NVIDIA), Map.of(), exposures);
        CaseRow.Share row = new CaseRow.Share(subject.company(), 2, 0);
        assertEquals(List.of("Umsatz- und Lieferländer (2)", "Kein laufender Vorgang trifft sie."), row.lines());

        GlobePane.Marks marks = CaseMarks.of(view.byCountry(), row, subject);
        assertEquals(1.0, marks.strength().get("US"), 1e-9);
        assertTrue(marks.strength().get("TW") < 0.8, marks.strength().toString());
        assertEquals("Umsatz- und Lieferländer von Nvidia", marks.about());
    }
}
