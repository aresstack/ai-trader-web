package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaFixtures;
import com.aresstack.aitrader.application.ideas.IdeaPreferences;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.CasePrices;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.ImpactChain;
import com.aresstack.aitrader.application.impact.ImpactRules;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.world.CaseArchive;
import com.aresstack.aitrader.application.world.CaseFixture;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From an event in the world to a reason for or against a share. */
class WorldSourceTest {
    private static final Instant NOW = CaseFixture.NOW;
    private static final LocalDate BEFORE = LocalDate.of(2026, 12, 18);
    private static final IdeaSecurity BUILDER = us("B", "Demo Homes Inc"), OTHER = us("C", "Demo Houses Corp"), CHIPS = us("D", "Demo Foundry AG");

    /** The Fed cuts, which helps those who build houses; the invented companies are known by their names. */
    private static final String[] CUTS = {
            "2026-12-21T15:00:00Z | Reuters | Fed cuts key interest rate by a quarter point",
            "2026-12-27T15:00:00Z | dpa-AFX | Fed senkt den Leitzins, weitere Zinssenkungen erwartet"};

    private final Map<String, CasePrices.Closes> closes = new HashMap<>();

    private static IdeaSecurity us(String letter, String name) {
        return new IdeaSecurity("XX000000000" + letter, "demo-" + letter, "DM" + letter, name, "USD", "us", "");
    }

    private WorldImpact world(String... headlines) {
        Industries industries = Industries.bundled();
        Companies companies = new Companies(List.of(
                new String[] {BUILDER.isin(), BUILDER.name(), "hausbau", "US", "US", "2", BUILDER.name()},
                new String[] {OTHER.isin(), OTHER.name(), "hausbau", "US", "US", "2", OTHER.name()},
                new String[] {"XX000000000E", "Demo Residences", "hausbau", "US", "US", "2", "Demo Residences"},
                new String[] {CHIPS.isin(), CHIPS.name(), "halbleiter", "DE", "DE", "2", CHIPS.name()}), industries);
        WorldCases cases = CaseFixture.cases(CaseArchive.none(), NOW, CaseFixture.headlines(headlines));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return new WorldImpact(cases, new ImpactChain(ImpactRules.bundled(), companies, cases.countries(), isin -> List.of()),
                new CaseMoves(company -> Optional.ofNullable(closes.get(company.isin())), companies, clock), List::of, words -> Optional.empty(), some -> { }, clock,
                ZoneId.of("Europe/Berlin"));
    }

    /** The close before the event and the one of today. */
    private void moved(IdeaSecurity security, double percent) {
        closes.put(security.isin(), new CasePrices.Closes("USD", new long[] {BEFORE.toEpochDay(), LocalDate.of(2026, 12, 28).toEpochDay()}, new double[] {100, 100 + percent}));
    }

    private static Map<String, Candidate> find(WorldImpact world, IdeaSecurity... securities) {
        IdeaSource.Search search = new WorldSource(() -> Optional.ofNullable(world)).begin(new IdeaRun(NOW, IdeaPreferences.of(List.of("demo")), note -> { }));
        for (IdeaSecurity security : securities) search.look(IdeaStock.of(security, IdeaFixtures.flat(LocalDate.of(2026, 12, 28), 80, 100), true, NOW));
        Map<String, Candidate> found = new HashMap<>();
        for (Candidate one : search.finish()) found.put(one.security().name(), one);
        return found;
    }

    @Test void whatHelpsTheBranchIsAReasonWithItsSource() {
        Candidate idea = find(world(CUTS), BUILDER, CHIPS).get(BUILDER.name());

        assertEquals(Candidate.Role.SUPPORT, idea.role(), "what usually holds for a branch carries nothing by itself");
        IdeaReason reason = idea.reasons().getFirst();
        assertEquals("Zinspolitik der Fed: Zinsen sinken. Günstigere Hypotheken bringen wieder mehr Käufer und mehr Umzüge.", reason.text());
        assertEquals(ReasonOrigin.NEWS, reason.origin());
        assertEquals(10, reason.points());
        assertTrue(reason.basis().startsWith("Weltlage, Zusammenhang wahrscheinlich, "), reason.basis());
        assertTrue(reason.basis().endsWith("). 2 Meldungen seit 21. Dezember."), reason.basis());
        assertTrue(reason.link().startsWith("https://"), reason.link());
        assertFalse(find(world(CUTS), CHIPS).containsKey(CHIPS.name()), "nobody claims that it matters to them");
    }

    @Test void onlyAnEventThatNamesTheCompanyCarriesAnIdea() {
        List<String> lines = new ArrayList<>(List.of(CUTS));
        lines.add("2026-12-28T17:00:00Z | Demo Wire | Fed cuts rates: Demo Homes Inc sees more buyers");
        WorldImpact world = world(lines.toArray(String[]::new));
        moved(BUILDER, 0.4);
        moved(OTHER, 0.6);

        Candidate named = find(world, BUILDER, OTHER).get(BUILDER.name());
        assertEquals(Candidate.Role.LEAD, named.role());
        assertEquals(15, named.points());
        assertTrue(named.reasons().getFirst().text().endsWith("Die Aktie lief seitdem etwa wie der Markt."), named.reasons().getFirst().text());
        assertTrue(named.reasons().getFirst().basis().endsWith("Die Aktie seit 18. Dezember +0,4 %, der Markt +0,5 %."), named.reasons().getFirst().basis());
        assertEquals(Candidate.Role.SUPPORT, find(world, OTHER).get(OTHER.name()).role());
    }

    @Test void whatThePriceHasAnsweredAlreadyCountsLess() {
        moved(BUILDER, 14);
        moved(OTHER, 0);
        moved(us("E", "Demo Residences"), 0);
        WorldImpact world = world(CUTS);

        Candidate risen = find(world, BUILDER).get(BUILDER.name());
        assertEquals(5, risen.points());
        assertTrue(risen.reasons().getFirst().text().endsWith("Die Aktie lief seitdem schon besser als der Markt."), risen.reasons().getFirst().text());
    }

    @Test void whatHurtsIsAnObjection() {
        Candidate idea = find(world("2026-12-27T15:00:00Z | Reuters | US to impose new tariffs on semiconductors",
                "2026-12-28T15:00:00Z | dpa-AFX | Neue US-Zölle auf Halbleiter treten in Kraft"), CHIPS).get(CHIPS.name());

        assertEquals(List.of(), idea.reasons());
        assertEquals("US-Zölle auf Halbleiter: Zölle kommen oder steigen. Halbleiter: Ihre Chips werden in den USA teurer oder bringen weniger ein.",
                idea.objections().getFirst().text());
        assertEquals(7, idea.objections().getFirst().points());
    }

    @Test void nobodyKnowsWhereItIsHeadingOrItIsLongOver() {
        assertEquals(Map.of(), find(world("2026-12-27T15:00:00Z | Reuters | Fed officials meet on interest rates"), BUILDER));
        assertEquals(Map.of(), find(world("2026-12-01T15:00:00Z | Reuters | Fed cuts key interest rate by a quarter point"), BUILDER));
        assertEquals(Map.of(), find(null, BUILDER), "a program without the window \"Weltlage\"");
    }
}
