package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import com.aresstack.aitrader.domain.pullback.PullbackPoint;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** What an advisor gets to read, from a radar that knows three invented falls. */
class PullbackToolsTest {
    private static final LocalDate MONDAY = LocalDate.of(2026, 3, 16), FRIDAY = LocalDate.of(2026, 3, 13);
    private static final Instant NOW = Instant.parse("2026-03-16T21:00:00Z");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private final DeskToolbox toolbox = new DeskToolbox();
    private final List<String> asked = new ArrayList<>();
    private Map<PullbackSpan, Double> changes = Map.of(PullbackSpan.TODAY, -8.0, PullbackSpan.WEEK, -9.5);
    private Optional<PullbackCase> known;
    private List<PullbackReview> reviews = List.of();

    PullbackToolsTest() {
        known = Optional.of(found(fall("Halden Micro", -8, downgraded(), cases(120), null)));
        PullbackTools.register(toolbox, new Radar(), text -> {
            if (text.equals("Unbekannt")) throw new IllegalArgumentException("Zu „Unbekannt“ finde ich keine Aktie.");
            return new PullbackTools.Found(share("Halden Micro"), text.equals("DEMOWS") ? "„Demo-Schein“ bezieht sich auf Halden Micro; betrachtet wird diese Aktie." : "");
        }, () -> PullbackUniverse.USA, () -> "Ein Optionsschein");
    }

    private final class Radar implements PullbackRadar {
        @Override public PullbackList list(PullbackUniverse universe, PullbackSpan span, int limit) {
            return await(universe, span, limit, Duration.ZERO);
        }

        @Override public PullbackList await(PullbackUniverse universe, PullbackSpan span, int limit, Duration patience) {
            asked.add(universe.id() + " " + span.id() + " " + limit);
            return new PullbackList(universe, span, List.of(fall("Halden Micro", -8, downgraded(), cases(120), null), fall("Cedar Foods", -4.2, nothing(), cases(7), null),
                    fall("Brook Utilities", -0.6, CauseFinding.OPEN, null, null)), 31, new PullbackList.Progress(PullbackList.State.READY, 60, 60, 2, 2, ""), "Demo-US-Index", -0.4, MONDAY, NOW);
        }

        @Override public Subscription follow(PullbackUniverse universe, PullbackSpan span, int limit, Consumer<PullbackList> listener) {
            return () -> { };
        }

        @Override public Optional<PullbackCase> explain(Instrument instrument, PullbackSpan span) {
            asked.add(instrument.name() + " " + span.id());
            return known;
        }

        @Override public Map<PullbackSpan, Double> changes(Instrument instrument) {
            return changes;
        }

        @Override public Subscription examine(Instrument instrument, PullbackSpan span, Consumer<PullbackCase> listener, Consumer<String> nothing) {
            return () -> { };
        }

        @Override public void mark(Pullback pullback, PullbackMark.Kind kind) {
        }

        @Override public List<PullbackReview> reviews() {
            return reviews;
        }
    }

    private static Instrument share(String name) {
        return new Instrument("ID-" + name, name, "Demo NYSE", "USD", isin(name), "", BigDecimal.ONE, List.of());
    }

    private static String isin(String name) {
        return "USDEMO" + "%06d".formatted(Math.floorMod(name.hashCode(), 1_000_000));
    }

    private static PullbackStock stock(String name) {
        return new PullbackStock(isin(name), name, share(name), listing(), "Halbleiter", "us");
    }

    private static Listing listing() {
        return new Listing(new ListingId("L"), "ID", "NYSE", "Demo NYSE", "USD", BigDecimal.ONE);
    }

    private static CauseFinding downgraded() {
        return CauseFinding.of(List.of(new PullbackCause(CauseKind.DOWNGRADE, "Musterbank rät nur noch zum Halten", List.of(CauseReport.at("r1", "Halden Micro downgraded by Musterbank", "Demo Wire",
                Instant.parse("2026-03-16T12:05:00Z"), BERLIN, "https://example.org/r1", "en", true)), 0.8)), List.of(), List.of("Demo Wire 2: kein Schlüssel hinterlegt"), NOW);
    }

    private static CauseFinding nothing() {
        return CauseFinding.of(List.of(), List.of(), List.of(), NOW);
    }

    private static SimilarCases cases(int count) {
        return new SimilarCases(count, 40, LocalDate.of(2016, 3, 1), LocalDate.of(2025, 12, 1), "Rückgang um 6 bis 12 % an einem Tag, allein", List.of(
                new SimilarCases.Outcome(5, count, 0.58, 1.1, 0.9, -12, 0.2, 0.55), new SimilarCases.Outcome(20, count, 0.64, 3.2, 2.8, -25, 0.8, 0.57),
                new SimilarCases.Outcome(60, 12, 0.6, 4, 3, -31, 2.4, 0.59)), new SimilarCases.Recovery(count, 0.7, 32));
    }

    private static Pullback fall(String name, double percent, CauseFinding finding, SimilarCases cases, PriceAdjustment adjustment) {
        PullbackDrop drop = new PullbackDrop(percent, 100 + percent, null, 100, FRIDAY, MONDAY, MONDAY, percent);
        PullbackVerdict verdict = percent > -1 ? null : new PullbackVerdict(percent < -5 ? PullbackVerdict.Stance.LOOK : PullbackVerdict.Stance.WAIT, percent < -5 ? "fängt sich, Aufwärtstrend hält" : "fällt noch");
        return new Pullback(stock(name), PullbackSpan.TODAY, drop, List.of(), new PullbackParts(percent, -0.5, "Demo-US-Index", -0.3, "Halbleiter", percent + 0.8, 1.2), adjustment, finding, cases, verdict,
                PullbackTrend.Turn.STEADYING, null);
    }

    private static PullbackCase found(Pullback row) {
        return new PullbackCase(row, List.of(), null, new PullbackPlan(90, 92, 87.4, 96.5, "Auf einen Schluss über 96,50 $ warten, dem Hoch vom Mo 16.03."),
                List.of(PullbackPoint.pro(3, "Über dem 200-Tage-Schnitt", "Tageskurse"), PullbackPoint.contra(2, "Fiel mit dem Dreifachen des üblichen Umsatzes", "Tageskurse")),
                List.of(), Map.of(PullbackSpan.TODAY, row.drop().percent(), PullbackSpan.WEEK, -9.5), NOW);
    }

    private String call(String tool, Map<String, Object> arguments) {
        try {
            return ((DeskToolResult.Text) toolbox.find(tool).orElseThrow().handler().call(arguments)).text();
        } catch (RuntimeException refused) {
            throw refused;
        } catch (Exception unexpected) {
            throw new IllegalStateException(unexpected);
        }
    }

    private String refused(String tool, Map<String, Object> arguments) {
        return assertThrows(IllegalArgumentException.class, () -> call(tool, arguments)).getMessage();
    }

    @Test void theListNamesReasonSourceAndTimeOfEachFall() {
        String text = call("pullback_list", Map.of());

        assertEquals(List.of("us today 15"), asked, "the market that is open, today");
        assertTrue(text.startsWith("Rücksetzer USA, heute (Kurse vom Mo 16.03.): Demo-US-Index −0,4 %.\n31 von 60 Werten gefallen."), text);
        assertTrue(text.contains("1. Halden Micro (" + isin("Halden Micro") + "): −8,0 % heute (von 100,00 $ auf 92,00 $), allein. Grund: Analysten herabgestuft: Musterbank rät nur noch zum Halten; "
                + "„Halden Micro downgraded by Musterbank“ (Demo Wire, 16.03., 13:05 Uhr, https://example.org/r1)."), text);
        assertTrue(text.contains("Ähnliche Fälle nach 20 Tagen: 64 % höher, im Mittel +3,2 %. Einschätzung: einen Blick wert (fängt sich, Aufwärtstrend hält)."), text);
        assertTrue(text.contains("Cedar Foods") && text.contains("Grund: kein Grund gefunden. Ähnliche Fälle nach 20 Tagen: zu wenige Fälle."), text);
        assertTrue(text.contains("Brook Utilities") && text.contains("Grund: übliche Schwankung"), text);
        assertTrue(text.contains("Zuerst ansehen: Halden Micro, einen Blick wert"), text);
    }

    @Test void marketSpanAndSmallestFallAreUnderstoodAsOneWouldSayThem() {
        String text = call("pullback_list", Map.of("market", "DAX", "span", "Woche", "min_drop", "-5 %", "limit", 3));
        assertEquals("dax 1w 3", asked.getFirst());
        assertTrue(text.contains("Halden Micro") && !text.contains("Cedar Foods"), text);
        assertTrue(call("pullback_list", Map.of("min_drop", 9)).endsWith("Kein Wert ist um mindestens 9,0 % gefallen."));

        assertTrue(refused("pullback_list", Map.of("market", "Mond")).startsWith("Den Markt „Mond“ gibt es nicht. Es gibt: mine, us, sp500"));
        assertTrue(refused("pullback_list", Map.of("span", "Jahrzehnt")).startsWith("Den Zeitraum „Jahrzehnt“ gibt es nicht. Es gibt: today, 3d, 1w, 1m, high"));
        assertEquals("min_drop muss eine Zahl sein, nicht „viel“.", refused("pullback_list", Map.of("min_drop", "viel")));
    }

    @Test void oneFallIsExplainedWithFiguresEvidenceAndEarlierCases() {
        String text = call("pullback_explain", Map.of("security", "Halden"));

        assertEquals(List.of("Halden Micro today"), asked, "the shortest span over which it fell noticeably");
        for (String line : List.of("−8,0 % heute (von 100,00 $ auf 92,00 $), Schlusskurs vom Mo 16.03.", "Andere Zeiträume: 1 Woche −9,5 %.",
                "Zerlegung in Prozentpunkten: −0,5 vom Markt (Demo-US-Index), −0,3 von der Branche (Halbleiter), −7,2 von der Firma. Also allein.",
                "  Analysten herabgestuft: Musterbank rät nur noch zum Halten; „Halden Micro downgraded by Musterbank“ (Demo Wire, 16.03., 13:05 Uhr, https://example.org/r1)",
                "Nicht gefragt werden konnten: Demo Wire 2: kein Schlüssel hinterlegt.",
                "120 ähnliche Fälle bei 40 Aktien von 03/2016 bis 12/2025 (Rückgang um 6 bis 12 % an einem Tag, allein), gekauft zur Eröffnung danach:",
                "  nach 20 Handelstagen: in 64 % höher (sonst 57 %), im Mittel +3,2 % (sonst +0,8 %), schlechtester Fall −25,0 %, 120 Fälle", "  nach 60 Handelstagen: zu wenige Fälle",
                "Ein Optionsschein sollte deshalb noch mindestens 5 Monate laufen.", "Dafür spricht:\n  Über dem 200-Tage-Schnitt [Tageskurse]", "Dagegen spricht:\n  Fiel mit dem Dreifachen",
                "Einstiegszone 90,00 $ bis 92,00 $, Stopp 87,40 $, das sind 5,0 % Risiko. Worauf man warten könnte: Auf einen Schluss über 96,50 $ warten, dem Hoch vom Mo 16.03.\n",
                "Einschätzung: einen Blick wert (fängt sich, Aufwärtstrend hält). Das ist eine Einordnung aus Daten, keine Empfehlung.")) {
            assertTrue(text.contains(line), line + "\n---\n" + text);
        }
        assertFalse(text.contains(".."), text);
    }

    @Test void whatWasNotFoundIsSaidAndNotGuessed() {
        known = Optional.of(found(fall("Halden Micro", -8, nothing(), cases(7), null)));
        String text = call("pullback_explain", Map.of("security", "Halden", "span", "1w"));
        assertEquals("Halden Micro 1w", asked.getFirst());
        assertTrue(text.contains("Grund: kein Grund gefunden. Nichts vermuten, sondern genau das sagen."), text);
        assertTrue(text.contains("zu wenige Fälle (7), daraus lässt sich nichts ablesen."), text);

        known = Optional.empty();
        assertEquals("Zu Halden Micro gibt es keine Tageskurse, deshalb lässt sich der Rückgang nicht erklären.", refused("pullback_explain", Map.of("security", "Halden")));
        assertEquals("Zu „Unbekannt“ finde ich keine Aktie.", refused("pullback_explain", Map.of("security", "Unbekannt")));
    }

    @Test void anInsolvencyIsNotComparedWithOrdinaryFalls() {
        CauseFinding lost = CauseFinding.of(List.of(new PullbackCause(CauseKind.INSOLVENCY, "", List.of(CauseReport.at("r2", "Halden Micro files for bankruptcy", "Demo Wire",
                Instant.parse("2026-03-16T12:05:00Z"), BERLIN, "", "en", true)), 0.9)), List.of(), List.of(), NOW);
        Pullback row = fall("Halden Micro", -8, lost, null, null);
        known = Optional.of(new PullbackCase(row, List.of(), null, null, List.of(), List.of(), Map.of(PullbackSpan.TODAY, -8.0), NOW));
        String text = call("pullback_explain", Map.of("security", "Halden"));
        assertTrue(text.contains("  Insolvenz oder Geldnot; „Halden Micro files for bankruptcy“"), text);
        assertTrue(text.contains("Ähnliche Fälle und ein Einstieg: keine Angabe, mit einem gewöhnlichen Rückgang ist das nicht zu vergleichen."), text);
        assertFalse(text.contains("Einstiegszone") || text.contains("noch nicht ausgewertet"), text);
        assertFalse(PullbackReport.line(row).contains("Ähnliche Fälle"), PullbackReport.line(row));
    }

    @Test void aWarrantIsAnsweredForTheShareBehindIt() {
        assertTrue(call("pullback_explain", Map.of("security", "DEMOWS")).startsWith("„Demo-Schein“ bezieht sich auf Halden Micro; betrachtet wird diese Aktie.\nHalden Micro ("));
    }

    @Test void aDividendIsNamedAsNoLoss() {
        PriceAdjustment dividend = new PriceAdjustment(PriceAdjustment.Kind.DIVIDEND, MONDAY, -3.9, "3,90 $ je Aktie", true);
        CauseFinding paid = CauseFinding.of(List.of(new PullbackCause(CauseKind.DIVIDEND, "Dividendenabschlag 3,90 $ je Aktie", List.of(new CauseReport("d", "Ex-Tag der Dividende: 3,90 $ je Aktie", "Demo-Termine",
                MONDAY, null, com.aresstack.aitrader.domain.events.MarketPhase.BEFORE_OPEN, "", "de", true)), 1)), List.of(), List.of(), NOW);
        String line = PullbackReport.line(fall("Cedar Foods", -4.2, paid, null, dividend));
        assertTrue(line.contains(", Dividendenabschlag. Grund: Dividendenabschlag 3,90 $ je Aktie; „Ex-Tag der Dividende"), line);
    }

    @Test void aStockThatRoseHasNothingToExplain() {
        known = Optional.of(found(fall("Halden Micro", 1.4, CauseFinding.OPEN, null, null)));
        String text = call("pullback_explain", Map.of("security", "Halden"));
        assertTrue(text.contains("In diesem Zeitraum ist der Kurs nicht gefallen, also gibt es keinen Rückgang zu erklären."), text);
        assertFalse(text.contains("Grund:") || text.contains("Einschätzung"), text);
    }

    @Test void whatBecameOfMarkedFallsIsToldNextToTheMarket() {
        assertTrue(call("pullback_review", Map.of()).startsWith("Der Nutzer hat noch keinen Rücksetzer"));
        PullbackMark mark = new PullbackMark(PullbackMark.Kind.DISMISSED, isin("Cedar Foods"), "Cedar Foods", "ID", listing(), "us", MONDAY, PullbackSpan.TODAY, -4.2, 95.8, MONDAY, NOW, "", "abwarten: fällt noch");
        reviews = List.of(new PullbackReview(mark, 24, LocalDate.of(2026, 4, 14), 6.3, 1.1));
        String text = call("pullback_review", Map.of());
        assertTrue(text.contains("Mo 16.03. Cedar Foods, verworfen bei −4,2 % heute: seitdem +6,3 % nach 20 Handelstagen, Markt +1,1 %. Damals eingeschätzt als „abwarten: fällt noch“."), text);
    }
}
