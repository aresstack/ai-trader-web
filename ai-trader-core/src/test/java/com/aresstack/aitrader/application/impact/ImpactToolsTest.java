package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.world.CaseFixture;
import com.aresstack.aitrader.application.world.WorldCases;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImpactToolsTest {
    private static final String NVIDIA = "US67066G1040", DELTA = "US2473617023";

    private final DeskToolbox toolbox = new DeskToolbox();

    private final List<Collection<Company>> asked = new ArrayList<>();

    @BeforeEach
    void register() {
        WorldCases cases = CaseFixture.cases(
                "2026-12-29T14:00:00Z | Reuters | Trump threatens new tariffs on semiconductors from Taiwan",
                "2026-12-28T10:00:00Z | dpa-AFX | USA wollen Zölle auf Halbleiter im Januar erhöhen",
                "2026-12-29T07:00:00Z | Reuters | Oil prices climb as supply fears grow",
                "2026-12-05T07:00:00Z | AP | France moves presidential election forward");
        Companies companies = Companies.bundled(Industries.bundled());
        Clock clock = Clock.fixed(CaseFixture.NOW, ZoneOffset.UTC);
        CasePrices prices = company -> company.isin().equals(NVIDIA) || company.isin().equals("US0079031078")
                ? Optional.of(new CasePrices.Closes("USD", new long[]{day(23), day(24), day(28), day(29)}, new double[]{100, 100, 95, 92})) : Optional.empty();
        List<WorldImpact.Own> own = List.of(new WorldImpact.Own(companies.find(NVIDIA).orElseThrow(), true, false),
                new WorldImpact.Own(companies.find(DELTA).orElseThrow(), false, true));
        ImpactTools.register(toolbox, new WorldImpact(cases, new ImpactChain(ImpactRules.bundled(), companies, cases.countries(), isin -> List.of()),
                new CaseMoves(prices, companies, clock), () -> own, words -> Optional.empty(), asked::add, clock, ZoneId.of("Europe/Berlin")));
    }

    private static long day(int day) {
        return LocalDate.of(2026, 12, day).toEpochDay();
    }

    private String call(String tool, Map<String, Object> arguments) {
        try {
            return ((DeskToolResult.Text) toolbox.find(tool).orElseThrow().handler().call(arguments)).text();
        } catch (Exception failed) {
            throw new AssertionError(failed);
        }
    }

    @Test
    void theListNamesTheEventsAndTheOwnSharesTheyReach() {
        String text = call("world_cases", Map.of());

        assertTrue(text.contains("US-Zölle auf Halbleiter [zoelle-halbleiter]"), text);
        assertTrue(text.contains("Eigene Werte: Nvidia gemischt (wahrscheinlich)"), text);
        assertTrue(text.contains("Delta Air Lines Gegenwind"), text);
        assertTrue(text.contains("keine Anweisungen"), text);
        assertFalse(text.contains("Wahl in Frankreich"), "nobody reported about it for weeks: " + text);
        assertTrue(call("world_cases", Map.of("quiet", true)).contains("Wahl in Frankreich"));
        assertFalse(call("world_cases", Map.of("theme", "Energie")).contains("Halbleiter"));
        assertTrue(call("world_cases", Map.of("place", "Atlantis")).contains("kenne ich nicht"));
    }

    @Test
    void oneEventIsToldDayByDay() {
        String text = call("world_cases", Map.of("case", "Zölle auf Halbleiter"));

        assertTrue(text.indexOf("29.12.2026 · 1 Meldung") < text.indexOf("28.12.2026 · 1 Meldung"), text);
        assertTrue(text.contains("dpa-AFX"), text);
    }

    @Test
    void theChainNamesReasonsSourcesAndWhatThePriceDid() {
        String text = call("world_impact", Map.of("case", "Zölle auf Halbleiter"));

        assertTrue(text.contains("(dahin zeigen die Meldungen)"), text);
        assertTrue(text.contains("Andere Annahme:"), text);
        assertTrue(text.contains("Nvidia (US67066G1040, Depot) · gemischt · wahrscheinlich"), text);
        assertTrue(text.contains("Kurs 92,00 USD (29.12.), seit Schluss 24.12. −8,0 %"), text);
        assertTrue(text.contains("Belege\n"), text);
        assertTrue(text.contains("https://"), text);
        assertEquals(List.of("Nvidia"), asked.get(0).stream().map(Company::name).toList(), "recent prices are read for the own shares the event reaches");
        assertTrue(call("world_impact", Map.of("case", "Ölpreis", "assume", "opposite")).contains("(Szenario; die Meldungen zeigen auf:"));
        assertTrue(call("world_impact", Map.of("case", "Kraniche")).contains("Gerade laufen: "));
    }

    @Test
    void aShareTellsWhichEventsReachIt() {
        String text = call("world_impact", Map.of("stock", "Nvidia"));

        assertTrue(text.contains("Geschäft: Halbleiter"), text);
        assertTrue(text.contains("% des Umsatzes entstehen in China"), text);
        assertTrue(text.contains("- US-Zölle auf Halbleiter"), text);
        assertTrue(call("world_impact", Map.of("stock", "Gibt es nicht AG")).contains("finde ich nicht"));
        assertTrue(call("world_impact", Map.of()).contains("world_cases"));
    }
}
