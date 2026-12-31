package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.briefing.WorldAround;
import com.aresstack.aitrader.application.impact.CaseImpact.CompanyStep;
import com.aresstack.aitrader.application.world.CaseArchive;
import com.aresstack.aitrader.application.world.CaseFixture;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.world.Certainty;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the page about a share says about the world: one sentence, the events behind it, and where the company does business. */
class AroundCompanyTest {
    private static final Industries INDUSTRIES = Industries.bundled();
    private static final Companies COMPANIES = Companies.bundled(INDUSTRIES);

    private static Instrument share(String isin, String name) {
        return new Instrument(isin, name, "", "", isin, "", BigDecimal.ONE, List.of(), "", "Aktie");
    }

    private static AroundCompany around(String... lines) {
        WorldCases cases = CaseFixture.cases(CaseArchive.none(), CaseFixture.NOW, CaseFixture.headlines(lines));
        Clock clock = Clock.fixed(CaseFixture.NOW, ZoneOffset.UTC);
        WorldImpact impact = new WorldImpact(cases, new ImpactChain(ImpactRules.bundled(), COMPANIES, cases.countries(), isin -> List.of()),
                new CaseMoves(company -> Optional.empty(), COMPANIES, clock), List::of, words -> Optional.empty(), some -> { }, clock, ZoneId.of("Europe/Berlin"));
        return new AroundCompany(impact, instrument -> COMPANIES.find(instrument.isin()));
    }

    private static final String[] NEWS = {
            "2026-12-28T07:00:00Z | Reuters | US to impose new tariffs on semiconductor imports",
            "2026-12-29T07:00:00Z | AP | White House confirms semiconductor tariffs",
            "2026-12-28T09:00:00Z | Reuters | Oil prices climb as supply fears grow"};

    @Test void aShareLearnsWhichEventsReachItAndWhereItSells() {
        AroundCompany around = around(NEWS);
        Instrument nvidia = share("US67066G1040", "Nvidia");
        assertEquals(Optional.empty(), around.known(nvidia), "nobody has read the events yet");

        WorldAround world = around.read(nvidia).orElseThrow();
        assertEquals(world, around.known(nvidia).orElseThrow(), "from now on without asking anybody");
        WorldAround.Event tariffs = world.events().getFirst();
        assertTrue(tariffs.title().contains("Halbleiter"), tariffs.toString());
        assertEquals("Zölle kommen oder steigen", tariffs.heading());
        assertTrue(List.of("↘ Gegenwind", "↔ gemischt", "↗ Rückenwind").contains(tariffs.effect()), tariffs.effect());
        assertTrue(List.of("belegt", "wahrscheinlich", "Vermutung").contains(tariffs.certainty()));
        assertTrue(tariffs.reason().endsWith("."), tariffs.reason());
        assertTrue(world.basis().contains("keine Vorhersage"), world.basis());
        assertEquals("Umsatz: China 9,5 %", world.business().getFirst().text().replace('\u00a0', ' '));
        assertTrue(world.business().getFirst().reason().contains("Quelle: "), "where the figure stands: " + world.business());
    }

    @Test void whatIsCountedInCarsIsNoTurnover() {
        WorldAround world = around(NEWS).read(share("DE0007664039", "Volkswagen")).orElseThrow();
        assertEquals("Absatz: China 30 %, USA 10,5 %", world.business().getFirst().text().replace('\u00a0', ' '));
    }

    @Test void whatIsNoCompanyHasNoAnswerAndSilenceOfTheSourcesIsNoAnswerEither() {
        assertEquals(Optional.empty(), around(NEWS).read(share("DE0008469008", "DAX")));
        assertEquals("Meldungen aus aller Welt sind gerade nicht erreichbar.",
                assertThrows(IllegalStateException.class, () -> around().read(share("US67066G1040", "Nvidia"))).getMessage());
    }

    private static List<CompanyStep> steps(Object... effects) {
        List<CompanyStep> steps = new ArrayList<>();
        for (int at = 0; at < effects.length; at += 2) {
            steps.add(new CompanyStep(COMPANIES.all().iterator().next(), false, (Effect) effects[at], (Certainty) effects[at + 1], List.of(), 0));
        }
        return steps;
    }

    @Test void oneSentenceSaysWhatTheEventsMeanTogether() {
        assertEquals("Kein laufender Vorgang trifft sie", AroundCompany.verdict(List.of()));
        assertEquals("Gegenwind durch einen Vorgang", AroundCompany.verdict(steps(Effect.HURTS, Certainty.LIKELY)));
        assertEquals("Rückenwind: Beide Vorgänge helfen ihr", AroundCompany.verdict(steps(Effect.HELPS, Certainty.LIKELY, Effect.HELPS, Certainty.GUESS)));
        // What is proven weighs three times as much as a guess.
        assertEquals("Eher Gegenwind: 1 von 2 Vorgängen schadet ihr", AroundCompany.verdict(steps(Effect.HURTS, Certainty.PROVEN, Effect.HELPS, Certainty.GUESS)));
        assertEquals("Eher Rückenwind: 2 von 4 Vorgängen helfen ihr", AroundCompany.verdict(steps(Effect.HELPS, Certainty.PROVEN, Effect.HELPS, Certainty.PROVEN,
                Effect.HURTS, Certainty.LIKELY, Effect.OPEN, Certainty.PROVEN)));
        assertEquals("Gemischt: 1 Vorgang hilft ihr, 2 schaden", AroundCompany.verdict(steps(Effect.HELPS, Certainty.PROVEN, Effect.HURTS, Certainty.LIKELY, Effect.HURTS, Certainty.LIKELY)));
        assertEquals("Ein Vorgang trifft sie, mit gemischter Wirkung", AroundCompany.verdict(steps(Effect.MIXED, Certainty.LIKELY)));
        assertEquals("2 Vorgänge nennen sie, die Wirkung ist offen", AroundCompany.verdict(steps(Effect.OPEN, Certainty.PROVEN, Effect.OPEN, Certainty.PROVEN)));
    }
}
