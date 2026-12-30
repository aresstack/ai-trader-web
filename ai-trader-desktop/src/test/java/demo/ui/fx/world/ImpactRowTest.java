package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.Effect;
import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.domain.world.Certainty;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;

import static demo.ui.fx.world.WorldSample.*;
import static org.junit.jupiter.api.Assertions.*;

/** The table of the shares an event reaches and the reasons beside it, as plain values. */
class ImpactRowTest {
    private static final Instant BEGUN = Instant.parse("2026-12-21T10:00:00Z");
    private static final String CHIPS = "Halbleiter aus den USA";

    private final WorldSample sample = new WorldSample().watches(NVIDIA).watches(DELTA);

    private static ImpactRow group(List<ImpactRow> rows, String key) {
        return rows.stream().filter(row -> row.key().equals(key)).findFirst().orElseThrow();
    }

    private CaseMoves.Reaction reaction() {
        sample.closes.put(NVIDIA, new double[] {100, 99, 92, 90});
        sample.closes.put(AMD, new double[] {200, 201, 202, 200});
        sample.closes.put(DELTA, new double[] {50, 50, 50, 51});
        sample.closes.put(EXXON, new double[] {100, 100, 101, 102});
        return sample.impact.reaction(BEGUN);
    }

    @Test void ownSharesComeFirstThenWhoIsNamedThenTheIndustries() {
        List<ImpactRow> rows = ImpactRow.of(sample.event("Halbleiter"), null, 2, null);

        assertEquals("Deine Werte", rows.get(0).name());
        assertEquals(List.of("Nvidia"), rows.get(0).children().stream().map(ImpactRow::name).toList());
        ImpactRow american = group(rows, ImpactRow.AMERICAN);
        assertEquals("US-Branchen", american.name());
        List<String> industries = american.children().stream().map(ImpactRow::name).toList();
        assertTrue(industries.contains("Autohersteller"), "the group says already that they are American: " + industries);
        assertTrue(industries.contains(CHIPS), "but two lines of one industry have to be told apart: " + industries);
        ImpactRow chips = american.children().stream().filter(row -> row.name().equals(CHIPS)).findFirst().orElseThrow();
        assertTrue(chips.children().stream().anyMatch(row -> row.name().contains("Micro Devices")), chips.children().toString());
        assertEquals("Nvidia", ImpactRow.first(rows).orElseThrow().name());
        // Without prices the columns are empty instead of showing zeros.
        assertEquals("", rows.get(0).children().get(0).price());
        assertNull(rows.get(0).children().get(0).since());
        assertEquals("", rows.get(0).children().get(0).priced());
    }

    @Test void whoeverIsNotReachedReadsWhy() {
        CaseImpact election = sample.event("Wahl");
        assertEquals("Keiner deiner 2 Werte ist betroffen", ImpactRow.of(election, null, 2, null).get(0).children().get(0).name());
        assertEquals("Dein Wert ist nicht betroffen", ImpactRow.of(election, null, 1, null).get(0).children().get(0).name());
        assertEquals("Watchlist und Depot sind noch leer", ImpactRow.of(election, null, 0, null).get(0).children().get(0).name());
    }

    @Test void aShareAskedForStandsAboveTheOwnOnes() {
        CaseImpact chips = sample.event("Halbleiter");
        CaseImpact.CompanyStep amd = chips.company(AMD).orElseThrow();
        List<ImpactRow> rows = ImpactRow.of(chips, null, 2, amd);
        assertEquals("Gewählter Wert", rows.get(0).name());
        assertEquals(ImpactRow.CHOSEN, ImpactRow.findCompany(rows, AMD).orElseThrow().key().split("/")[0], "the first line of the share is the one to show");
        // An own share is not listed twice.
        assertEquals("Deine Werte", ImpactRow.of(chips, null, 2, chips.company(NVIDIA).orElseThrow()).get(0).name());
    }

    @Test void pricesChangeTheContentOfALineButNotItsPlace() {
        CaseImpact chips = sample.event("Halbleiter");
        ImpactRow before = ImpactRow.findCompany(ImpactRow.of(chips, null, 2, null), NVIDIA).orElseThrow();
        List<ImpactRow> rows = ImpactRow.of(chips, reaction(), 2, null);
        ImpactRow after = ImpactRow.findCompany(rows, NVIDIA).orElseThrow();
        assertEquals(before.key(), after.key());
        assertEquals("90,00 $", after.price());
        assertEquals(-10.0, after.since(), 1e-6);
        assertEquals(90 / 92.0 * 100 - 100, after.today(), 1e-6);
        ImpactRow industry = group(rows, ImpactRow.AMERICAN).children().stream().filter(row -> row.name().equals(CHIPS)).findFirst().orElseThrow();
        assertEquals(-5.0, industry.since(), 1e-6, "an industry shows the average of its shares");
    }

    @Test void anotherOrderKeepsTheGroupsAndPutsUnknownValuesWhereTheyBelong() {
        List<ImpactRow> rows = ImpactRow.of(sample.event("Halbleiter"), reaction(), 2, null);
        List<ImpactRow> sorted = ImpactRow.sorted(rows, Comparator.comparing(ImpactRow::name).reversed());
        assertEquals(rows.stream().map(ImpactRow::key).toList(), sorted.stream().map(ImpactRow::key).toList());
        List<String> names = group(sorted, ImpactRow.AMERICAN).children().stream().map(ImpactRow::name).toList();
        assertEquals(names.stream().sorted(Comparator.reverseOrder()).toList(), names);
    }

    // ── Why ─────────────────────────────────────────────────────

    private List<CaseReasons.Step> why(CaseImpact impact, String isin, CaseMoves.Reaction reaction, UnaryOperator<String> words) {
        ImpactRow row = ImpactRow.findCompany(ImpactRow.of(impact, reaction, 2, null), isin).orElseThrow();
        return CaseReasons.of(impact, row, reaction, sample.companies, ZONE, words);
    }

    @Test void theWayFromTheEventToAShareIsToldStepByStep() {
        List<CaseReasons.Step> steps = why(sample.event("Ölpreis"), DELTA, reaction(), UnaryOperator.identity());

        assertEquals("Vorgang", steps.get(0).kind());
        assertEquals("Ölpreis", steps.get(0).title());
        assertEquals("Öl wird teurer: So steht es in einer Meldung.", steps.get(0).lines().get(0).text());
        CaseReasons.Step industry = steps.stream().filter(step -> step.kind().equals("Branche")).findFirst().orElseThrow();
        assertEquals(Certainty.PROVEN, industry.certainty());
        assertFalse(industry.lines().get(0).sources().isEmpty(), "a rule names where it was read");
        assertEquals("Delta Air Lines", steps.stream().filter(step -> step.kind().equals("Firma")).findFirst().orElseThrow().title());
        CaseReasons.Step price = steps.get(steps.size() - 1);
        assertEquals("Kurs seit 21.12.", price.title());
        assertTrue(price.lines().get(0).text().startsWith("Delta Air Lines +2"), price.lines().toString());
    }

    @Test void aShareNamedInTheReportsShowsTheHeadlineInTheUsersLanguage() {
        List<CaseReasons.Step> steps = why(sample.event("Halbleiter"), NVIDIA, null, headline -> headline.startsWith("Nvidia warns")
                ? "Nvidia warnt vor höheren Kosten durch US-Zölle auf Chips" : headline);
        CaseReasons.Step company = steps.stream().filter(step -> step.kind().equals("Firma")).findFirst().orElseThrow();
        assertEquals(Certainty.PROVEN, company.certainty());
        assertTrue(company.lines().stream().anyMatch(line -> line.text().equals("„Nvidia warnt vor höheren Kosten durch US-Zölle auf Chips“ (Reuters, 21.12.)")),
                company.lines().toString());
        assertTrue(steps.stream().noneMatch(step -> step.kind().equals("Kurs")), "no price step while no prices are read");
    }

    @Test void whatLiesAheadIsToldWithTheReasonAndThePageItStandsOn() {
        LocalDate today = LocalDate.of(2026, 12, 29), first = LocalDate.of(2027, 2, 1), last = LocalDate.of(2027, 3, 31);
        CaseReasons.Step step = CaseReasons.dates(List.of(new CaseDates.Ahead(first, last, null, "Demogrenze erreicht", false, "",
                "Dann geht das Geld aus.", "Demoamt", "https://demo.invalid/grenze")), today);
        assertEquals("Was ansteht", step.title());
        assertEquals("Voraussichtlich im Februar oder März: Demogrenze erreicht. Dann geht das Geld aus.", step.lines().get(0).text());
        assertEquals("Demoamt", step.lines().get(0).sources().get(0).describe());
        assertNull(CaseReasons.dates(List.of(), today), "nothing is known, so nothing is said");
    }

    @Test void everyWordForEffectAndCertaintyIsExplained() {
        for (Effect effect : Effect.values()) assertTrue(CaseReasons.meaning(effect).startsWith(effect.label() + ": "), effect.name());
        for (Certainty certainty : Certainty.values()) assertTrue(CaseReasons.meaning(certainty).startsWith(certainty.label() + ": "), certainty.name());
    }
}
