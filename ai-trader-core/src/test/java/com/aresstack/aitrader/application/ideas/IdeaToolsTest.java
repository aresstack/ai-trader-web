package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.at;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.flat;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.idea;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.source;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.support;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an advisor gets to read about the ideas, and what becomes of one it puts forward. */
class IdeaToolsTest {
    private static final IdeaSecurity A = share("A", "Maschinenbau"), B = share("B", "Software"), C = share("C", "Handel"), D = share("D", "Chemie");

    private final InMemoryIdeaStore store = new InMemoryIdeaStore();
    private final IdeaFixtures.Markets markets = new IdeaFixtures.Markets().with(A, flat(TODAY, 80, 100)).with(B, flat(TODAY, 80, 100)).with(C, flat(TODAY, 80, 100));
    private final List<HeldPosition> held = new ArrayList<>();
    private final List<String> opened = new ArrayList<>();
    private String viewed = "", pending = "";
    private IdeaFacts facts = IdeaFacts.none();
    private IdeaPreferences preferences = IdeaPreferences.of(List.of("demo"));
    private IdeaProducts products = IdeaProducts.none();
    private IdeaDebates debates;
    private TradeIdeas ideas;

    private final class Desk implements IdeaTools.Desk {
        @Override public IdeaSecurity share(String words) {
            if (words.equals("DEMO01")) return D;
            for (IdeaSecurity one : List.of(A, B, C, D)) if (one.named(words)) return one;
            for (IdeaSecurity one : markets.securities(preferences)) if (one.named(words)) return one;
            throw new IllegalArgumentException("„" + words + "“: Dazu finde ich kein Wertpapier.");
        }

        @Override public String viewed() {
            return viewed;
        }

        @Override public void show(String idOrIsin) {
            opened.add(idOrIsin);
        }

        @Override public String pending() {
            return pending;
        }

        @Override public boolean isPaper(PositionAdvice advice, String number) {
            return advice.position().derivative() && number.equals("DEMO01");
        }

        @Override public String atStop(PositionAdvice advice) {
            return advice.position().derivative() ? "Dann ist das Papier etwa 1,20 € wert." : "";
        }
    }

    private static Candidate lead(IdeaSecurity security, double target, int points) {
        return Candidate.lead("kurs", security, IdeaDirection.RISING, Horizon.WEEKS).levels(PriceLevels.of(100, 95, target)).lapses("Schlusskurs unter 95 €")
                .because(new IdeaReason("kurs", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend auf den 50-Tage-Durchschnitt", "Tageskurse bis 10.03.", points))
                .but(new IdeaReason("kurs", ReasonOrigin.CHART, "Darüber liegt ein Widerstand bei 108 €.", "Tageskurse bis 10.03.", 4)).build();
    }

    /** A is proposed, B risks too much for its chance, C catches nobody's eye. */
    private DeskToolbox toolbox(List<Candidate> found) {
        ideas = new TradeIdeas(new TradeIdeas.Parts(at(EVENING), store, markets, facts, IdeaPlanner.none(), IdeaFixtures.PATIENT,
                List.of(source("kurs", IdeaSource.Stage.WIDE, found), source("branche", IdeaSource.Stage.NARROW, List.of(support("branche", A, ReasonOrigin.SECTOR, 12)))),
                products, () -> preferences, () -> held, id -> id.substring(0, 1).toUpperCase(Locale.GERMAN) + id.substring(1)));
        DeskToolbox toolbox = new DeskToolbox();
        debates = new IdeaDebates(ideas, store, (brief, material) -> "DAFÜR\nDer Trend hält.\nDAGEGEN\nUnter 95 € war die Idee falsch.", at(EVENING), ZoneId.of("Europe/Berlin"));
        IdeaTools.register(toolbox, ideas, debates, new Desk(), at(EVENING), ZoneId.of("Europe/Berlin"));
        return toolbox;
    }

    private DeskToolbox toolbox() {
        DeskToolbox toolbox = toolbox(List.of(lead(A, 112, 30), lead(B, 104, 30)));
        ideas.refresh();
        return toolbox;
    }

    private static String call(DeskToolbox toolbox, String tool, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) toolbox.find(tool).orElseThrow().call(arguments)).text();
    }

    private static void says(String text, String... wanted) {
        for (String one : wanted) assertTrue(text.contains(one), "„" + one + "“ is missing in:\n" + text);
    }

    @Test void theAnswerOfTheDayBringsStopTargetWarrantAndTheObjection() throws Exception {
        held.add(new HeldPosition(D, "Demo-Call auf D", d(500), 12.0, null, null, TODAY, true, "Übungskonto"));
        pending = "alte Kurse werden noch ausgewertet";

        String text = call(toolbox(), "ideas_today", Map.of());

        says(text, "Stand 10. März, 19:00 Uhr, Tageskurse bis 10. März. 3 Aktien angesehen, 2 davon", "Das kann sich noch ändern: alte Kurse werden noch ausgewertet.",
                "1. Demo A AG (ISIN XX000000000A, DEMA, Maschinenbau): Rücksetzer im Aufwärtstrend", "Einstieg 100,00 €, Stopp 95,00 €, Ziel 112,00 €, Risiko 5,0 %, Chance 12,0 %",
                "Als Optionsschein: Call", "Dagegen: Darüber liegt ein Widerstand bei 108 €.", "Demo-Call auf D", "Demo B AG (ISIN XX000000000B, DEMB, Software): interessant, wenn sie auf 98,00 €");
        assertFalse(text.contains("AUSGESCHLOSSEN"), "what is watched is not told a second time");
        assertTrue(text.indexOf("KAUFEN") < text.indexOf("HALTEN ODER VERKAUFEN") && text.indexOf("HALTEN ODER VERKAUFEN") < text.indexOf("BEOBACHTEN"), text);
    }

    @Test void nothingSuggestsItselfIsAFullAnswer() throws Exception {
        DeskToolbox toolbox = toolbox(List.of());
        ideas.refresh();

        says(call(toolbox, "ideas_today", Map.of()), "Heute drängt sich nichts auf.", "keine Position bekannt", "BEOBACHTEN: nichts.");
    }

    @Test void whoeverAsksBeforeTheFirstIdeasWaitsForThem() throws Exception {
        DeskToolbox toolbox = toolbox(List.of(lead(A, 112, 30)));
        Thread later = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(150);
            } catch (InterruptedException impossible) {
                return;
            }
            ideas.refresh();
        });

        says(call(toolbox, "ideas_today", Map.of()), "1. Demo A AG");
        later.join();
    }

    @Test void theIdeaInFrontOfTheUserIsMeantWhenNoneIsNamed() throws Exception {
        DeskToolbox toolbox = toolbox();
        viewed = ideas.board().buy().get(0).idea().id();

        String text = call(toolbox, "ideas_explain", Map.of());

        says(text, "Im Fenster gewählt: Demo A AG", "Idee der Regeln vom 10. März, 19:00 Uhr", "Dafür:\n- Chart: Rücksetzer im Aufwärtstrend auf den 50-Tage-Durchschnitt. [Tageskurse bis 10.03.]",
                "- Branche: Stütze aus branche.", "Dagegen:\n- Chart: Darüber liegt ein Widerstand bei 108 €. [Tageskurse bis 10.03.]", "Gemessen: ", "Hinfällig: Schlusskurs unter 95 €.",
                "- Optionsschein, das handelt der Nutzer meist: Call", "am Ziel etwa", "Rang: Chart: Quelle kurs +30", "nötig sind 40.");
        assertEquals(List.of(), opened, "nobody asked to see it");

        call(toolbox, "ideas_explain", Map.of("idea", "DEMA", "show", true));
        assertEquals(List.of(viewed), opened);

        viewed = "";
        assertTrue(assertThrows(IllegalArgumentException.class, () -> call(toolbox, "ideas_explain", Map.of())).getMessage().contains("Im Fenster ist keine gewählt"));
    }

    @Test void aDearWarrantIsCalledDearWithWhatIsLeftOfIt() throws Exception {
        PriceLevels levels = PriceLevels.of(100, 95, 112);
        TypicalProducts.Need need = new TypicalProducts.Need(levels, "EUR", TODAY, TODAY.plusDays(42), 0.5, 1.0, 0.02);
        IdeaProduct dear = IdeaFixtures.issued(TraderProfile.Product.WARRANT, need, "DEMO07");
        products = (kind, wanted) -> wanted.stream().map(one -> Optional.of(dear)).toList();
        facts = new IdeaFacts() {
            @Override public Optional<VolatilityProfile> fluctuation(IdeaSecurity security) {
                return Optional.of(IdeaFixtures.usually(0.3));
            }
        };
        DeskToolbox toolbox = toolbox();
        String left = " Teuer bewertet: Wird die Aktie ruhiger, sind es am Ziel statt ";

        says(call(toolbox, "ideas_today", Map.of()), "Als Optionsschein: Call", left);
        says(call(toolbox, "ideas_explain", Map.of("idea", "DEMA")), "WKN DEMO07, Demobank", left, "Im Preis stecken 50 % Schwankung im Jahr.");
    }

    @Test void aShareWithoutAnIdeaIsExplainedToo() throws Exception {
        held.add(new HeldPosition(D, "Demo-Call auf D", d(500), 12.0, null, null, TODAY, true, "Übungskonto"));
        DeskToolbox toolbox = toolbox();

        says(call(toolbox, "ideas_explain", Map.of("idea", "Demo B AG")), "fiel auf, wird aber nicht vorgeschlagen. Chance zu klein: Risiko 5,0 %, Chance 4,0 %",
                "noch keine Idee, interessant, wenn sie auf 98,00 € zurückkommt");
        says(call(toolbox, "ideas_explain", Map.of("idea", "DEMC")), "gerade keine Idee", "zuletzt fiel aber keiner Regel etwas auf");
        says(call(toolbox, "ideas_explain", Map.of("idea", "call auf d")), "Position Demo-Call auf D auf Demo D AG, Übungskonto, +12,0 % seit dem Kauf",
                "Dann ist das Papier etwa 1,20 € wert.");
        held.clear();
        ideas.refreshPositions();
        says(call(toolbox, "ideas_explain", Map.of("idea", "DEMD")), "gehört nicht zu den Aktien, die angesehen werden");

        assertTrue(assertThrows(IllegalArgumentException.class, () -> call(toolbox, "ideas_explain", Map.of("idea", "demo"))).getMessage().startsWith("Das können mehrere sein"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> call(toolbox, "ideas_explain", Map.of("idea", "Unbekannt"))).getMessage().contains("finde ich kein Wertpapier"));
    }

    /** More good shares than places, and more shares that caught an eye than are looked at closely. */
    @Test void whatFoundNoPlaceIsExplainedAsWell() throws Exception {
        List<Candidate> found = new ArrayList<>();
        for (int i = 10; i < 45; i++) {
            IdeaSecurity one = share(String.valueOf(i), "");
            markets.with(one, flat(TODAY, 80, 100));
            found.add(Candidate.lead("kurs", one, IdeaDirection.RISING, Horizon.WEEKS).levels(PriceLevels.of(100, 95, 110))
                    .because(new IdeaReason("kurs", ReasonOrigin.CHART, "Rücksetzer Nummer " + i, "Tageskurse bis 10.03.", 100 - i))
                    .because(new IdeaReason("kurs", ReasonOrigin.COMPANY, "Der Gewinn wächst", "Geschäftszahlen", 5)).build());
        }
        DeskToolbox toolbox = toolbox(found);
        ideas.refresh();

        says(call(toolbox, "ideas_today", Map.of()), "38 Aktien angesehen, 35 davon fielen einer Regel auf", "5. Demo 14 AG",
                "GUT GENUG, ABER FÜR ANDERE SPRICHT MEHR: Demo 15 AG (95 Punkte, die fünf unter „Kaufen“ haben mindestens 96); Demo 16 AG", "; dazu 17 weitere.");
        says(call(toolbox, "ideas_explain", Map.of("idea", "Demo 15 AG")), "Kern: Rücksetzer Nummer 15.", "Einstieg 100,00 €, Stopp 95,00 €, Ziel 110,00 €",
                "Stand: Wird nicht vorgeschlagen und steht nicht im Ideenbuch. Für andere spricht mehr: 95 Punkte, die fünf unter „Kaufen“ haben mindestens 96.");
        says(call(toolbox, "ideas_explain", Map.of("idea", "DEM40")), "Dazu gibt es gerade keine Idee. Aufgefallen ist: Rücksetzer Nummer 40. Auf den ersten Blick sprach aber für andere Aktien mehr");
        assertEquals(5, ideas.book().entries().size(), "only what is shown is written down");
    }

    @Test void whatCarriesOnlyALongerIdeaSaysSo() throws Exception {
        preferences = new IdeaPreferences(List.of("demo"), true, Set.of(Horizon.DAYS), null, false);
        DeskToolbox toolbox = toolbox();

        says(call(toolbox, "ideas_explain", Map.of("idea", "DEMA")), "Aufgefallen ist: Rücksetzer im Aufwärtstrend auf den 50-Tage-Durchschnitt. Das trägt aber nur eine Idee für einige Wochen, "
                + "und in „Mein Handel“ ist eine andere Haltedauer gewählt.");
    }

    @Test void whoeverNamesOnePaperHearsOfThatOne() throws Exception {
        held.add(new HeldPosition(D, "Demo-Call auf D", d(500), 12.0, null, null, TODAY, true, "Übungskonto"));
        held.add(new HeldPosition(D, "", d(10), 3.0, null, null, TODAY, false, ""));
        DeskToolbox toolbox = toolbox();

        for (String words : List.of("DEMO01", "Demo-Call auf D", "call")) {
            String paper = call(toolbox, "ideas_explain", Map.of("idea", words));
            says(paper, "Position Demo-Call auf D auf Demo D AG, Übungskonto", "Auch auf diese Aktie: Demo D AG, +3,0 % seit dem Kauf: ");
            assertFalse(paper.contains("Position Demo D AG"), paper);
        }
        says(call(toolbox, "ideas_explain", Map.of("idea", "DEMD")), "Position Demo-Call auf D", "Position Demo D AG, +3,0 % seit dem Kauf");

        viewed = "Demo-Call auf D";
        says(call(toolbox, "ideas_explain", Map.of("show", true)), "Im Fenster gewählt: Position Demo-Call auf D");
        assertEquals(List.of("Demo-Call auf D"), opened);
    }

    private static Map<String, Object> reason(String origin, String text) {
        return Map.of("origin", origin, "text", text, "source", "Demo-Nachrichten 09.03.");
    }

    @Test void anAdvisorsIdeaPassesTheSameChecksAndCarriesItsName() throws Exception {
        DeskToolbox toolbox = toolbox();
        List<Object> sound = List.of(reason("company", "Der Auftragsbestand stieg um 18 %."), reason("chart", "Der Kurs hält die Marke von 98 € seit drei Wochen."));

        String thin = call(toolbox, "ideas_record", Map.of("advisor", "Handelsberater", "security", "DEMC", "reasons", sound.subList(0, 1), "against", "Der Markt ist teuer.",
                "stop", "95", "target", "112"));
        assertTrue(thin.startsWith("Nicht eingetragen. Zu wenig spricht dafür"), thin);

        String text = call(toolbox, "ideas_record", Map.of("advisor", "Handelsberater", "security", "DEMC", "reasons", sound,
                "against", "Der Markt ist teuer; die Zahlen kommen bald", "stop", "95,00 €", "target", 112, "horizon", "Wochen", "void_if", "Der Auftrag platzt"));

        says(text, "Eingetragen, sie steht jetzt in „Handelsideen“ unter Kaufen. Gekauft ist damit nichts.", "Idee vom Berater Handel", "[Demo-Nachrichten 09.03.]",
                "die Zahlen kommen bald.", "Hinfällig: Der Auftrag platzt.");
        IdeaEntry entry = ideas.book().open(C).orElseThrow();
        assertEquals("handel", entry.idea().author());
        assertEquals(List.of(IdeaTools.REASON, IdeaTools.REASON), entry.idea().reasons().stream().map(IdeaReason::points).toList(), "the advisor does not choose the weight");
        says(call(toolbox, "ideas_today", Map.of()), "Demo C AG (ISIN XX000000000C, DEMC, Handel), vorgeschlagen vom Berater Handel: Der Auftragsbestand");
        assertTrue(call(toolbox, "ideas_record", Map.of("advisor", "handel", "security", "DEMC", "reasons", sound, "against", "Zu teuer")).contains("läuft schon eine Idee"));
    }

    @Test void anIdeaWithoutObjectionSourceOrNameIsNoIdea() throws Exception {
        DeskToolbox toolbox = toolbox();
        List<Object> reasons = List.of(reason("company", "Der Auftragsbestand stieg."));

        assertTrue(refused(toolbox, Map.of("advisor", "handel", "security", "DEMC", "reasons", reasons, "against", " ; ")).startsWith("Was spricht dagegen?"));
        assertTrue(refused(toolbox, Map.of("advisor", "handel", "security", "DEMC", "reasons", List.of(Map.of("origin", "chart", "text", "Steigt.")), "against", "Teuer"))
                .startsWith("Woher stammt „Steigt.“?"));
        assertTrue(refused(toolbox, Map.of("advisor", "Regeln", "security", "DEMC", "reasons", reasons, "against", "Teuer")).startsWith("Wer schlägt das vor?"),
                "nobody signs in the name of the rules");
        assertTrue(refused(toolbox, Map.of("advisor", "handel", "security", "DEMC", "reasons", "Steigt.", "against", "Teuer")).contains("ist eine Liste"));
        assertTrue(call(toolbox, "ideas_record", Map.of("advisor", "handel", "security", "DEMC", "reasons", reasons, "against", "Teuer", "direction", "fallend"))
                .contains("nur steigende Kurse"));
        assertTrue(ideas.book().open(C).isEmpty());
    }

    private static String refused(DeskToolbox toolbox, Map<String, Object> arguments) {
        return assertThrows(IllegalArgumentException.class, () -> call(toolbox, "ideas_record", arguments)).getMessage();
    }

    @Test void theBalanceIsToldAsAWholeAndByAdvisorOrSource() throws Exception {
        for (int i = 0; i < 4; i++) {
            IdeaEntry entry = IdeaEntry.open(idea("old" + i, A, EVENING.minus(Duration.ofDays(60 + i)), TODAY.minusDays(60 + i), Horizon.WEEKS).by(i == 0 ? "handel" : "regeln"));
            store.add(entry.with(i % 2 == 0 ? new IdeaOutcome(IdeaOutcome.State.TARGET, TODAY.minusDays(40 + i), d(112), 12, 11.5, 1.0, 12)
                    : new IdeaOutcome(IdeaOutcome.State.STOP, TODAY.minusDays(40 + i), d(95), -5, -5.5, 1.0, 7)));
        }
        DeskToolbox toolbox = toolbox();

        String all = call(toolbox, "ideas_results", Map.of());
        says(all, "Ideenbuch, alle Ideen: 4 beendet (2 am Ziel, 2 am Stopp), 1 läuft noch. 50 % mit Gewinn, im Mittel +3,0 % je Idee nach Kosten, der Index brachte in derselben Zeit +1,0 %.",
                "- Handel: 1 beendet (1 am Ziel). 100 % mit Gewinn", "Zuletzt beendet:\n- Demo A AG", "Ziel erreicht nach 12 Handelstagen", "Unter 15 beendeten Ideen sagt eine Quote noch nichts");
        assertTrue(call(toolbox, "ideas_results", Map.of("of", "Handelsberater")).startsWith("Ideenbuch, nur Berater Handel: 1 beendet"));
        assertTrue(call(toolbox, "ideas_results", Map.of("of", "Regeln")).startsWith("Ideenbuch, nur die Regeln: 3 beendet"));
        assertTrue(call(toolbox, "ideas_results", Map.of("of", "ruecksetzer")).startsWith("Ideenbuch, nur mit der Quelle „ruecksetzer“: 4 beendet"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> call(toolbox, "ideas_results", Map.of("of", "Horoskop"))).getMessage().contains("Es gibt Ideen von: "));

        says(call(toolbox, "ideas_explain", Map.of("idea", "DEMA")), "Frühere Ideen dazu:\n- Demo A AG");
    }

    @Test void whatTwoAdvisorsSaidAboutItIsToldAsWell() throws Exception {
        DeskToolbox toolbox = toolbox();
        assertFalse(call(toolbox, "ideas_explain", Map.of("idea", "Demo A AG")).contains("abgewogen"));

        debates.hold(debates.about(ideas.board().buy().getFirst()));

        says(call(toolbox, "ideas_explain", Map.of("idea", "Demo A AG")), "zwei Berater abgewogen (10. März). Forschung dafür: Der Trend hält. Handel dagegen: Unter 95 € war die Idee falsch.");
    }

    @Test void whatWasPutAsideIsSaid() throws Exception {
        DeskToolbox toolbox = toolbox();
        ideas.putAside(ideas.board().buy().get(0).idea().id(), Dislike.TOO_RISKY);

        says(call(toolbox, "ideas_explain", Map.of("idea", "DEMA")), "Der Nutzer hat sie ausgeblendet: ");
        assertFalse(call(toolbox, "ideas_today", Map.of()).contains("1. Demo A AG"));
    }

    /** An idea of yesterday that is not among the proposals of today has a reason, and the advisor knows it. */
    @Test void whyARunningIdeaIsNotProposedIsSaid() throws Exception {
        DeskToolbox toolbox = toolbox();
        assertFalse(call(toolbox, "ideas_explain", Map.of("idea", "DEMA")).contains("Steht gerade nicht"));

        held.add(new HeldPosition(A, "", d(10), 3.0, null, null, TODAY, true, "Übungskonto"));
        ideas.refreshPositions();

        says(call(toolbox, "ideas_explain", Map.of("idea", "DEMA")), "Demo A AG (ISIN XX000000000A, DEMA, Maschinenbau): Idee der Regeln",
                "Steht gerade nicht unter „Kaufen“: Du hältst die Aktie, siehe „Halten oder Verkaufen“.", "Position Demo A AG");
    }

    @Test void theAdvisorsKnowWhoLeadsAndWhatEachOfThemBought() throws Exception {
        IdeaEntry won = IdeaEntry.open(idea("old", A, EVENING.minus(Duration.ofDays(60)), TODAY.minusDays(60), Horizon.WEEKS));
        store.add(won.with(new IdeaOutcome(IdeaOutcome.State.TARGET, TODAY.minusDays(40), d(112), 12, 11.5, 1.0, 12)));
        DeskToolbox toolbox = toolbox(List.of());

        String all = call(toolbox, "ideas_depots", Map.of());
        says(all, "Übungsdepots der Berater seit dem 9. Januar. Jeder Berater legt 10.000 € Spielgeld an.", "Eine Order gibt es dafür nie.",
                "Handel: 10.220 €, +2,2 %. Keine Position, 1 Verkauf, 1 mit Gewinn.", "Politik: 10.000 €, 0,0 %. Noch kein Kauf.", "Unter 15 Verkäufen sagt ein Vorsprung noch wenig");
        assertTrue(all.indexOf("Handel: ") < all.indexOf("Politik: "), "the best first: " + all);
        assertEquals(List.of(), opened, "nobody asked to see it");

        String one = call(toolbox, "ideas_depots", Map.of("advisor", "Handelsberater", "show", true));
        says(one, "So kauft dieser Berater: Ich kaufe, was im Chart überzeugt.", "Zuletzt verkauft:\n- Demo A AG (Aktie), Ziel erreicht nach 12 Handelstagen, +220 € (+11 %). Grund: ",
                "Am meisten brachte Demo A AG, +220 €.");
        assertFalse(one.contains("Politik: "), one);
        call(toolbox, "ideas_depots", Map.of("show", true));
        assertEquals(List.of("depot:handel", "depot:"), opened, "the depot in question, else the one in the lead");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> call(toolbox, "ideas_depots", Map.of("advisor", "Regeln"))).getMessage()
                .endsWith("Es gibt die Depots von: forschung, handel, politik."));
    }

    @Test void theUsersWordsOpenTheTools() {
        ToolTopic topic = toolbox(List.of()).topics().get(0);

        assertEquals("ideas", topic.id());
        for (String question : List.of("Was könnte ich heute kaufen?", "Soll ich meine Position halten?", "Was spricht gegen diese Idee?", "Schlag mir etwas vor",
                "Wie waren deine letzten Vorschläge?", "Wer von euch liegt vorn?", "Was hast du in deinem Depot?", "Welchem Berater kann ich trauen?")) {
            assertTrue(topic.meant(question) > 0, question);
        }
        for (String question : List.of("Welche Aktien sind im DAX enthalten?", "Was sagt das Verbrauchervertrauen aus?", "Wie viel ist mein Depot wert?")) {
            assertEquals(0, topic.meant(question), question);
        }
    }
}
