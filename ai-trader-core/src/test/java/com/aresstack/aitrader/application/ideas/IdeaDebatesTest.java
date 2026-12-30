package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaDebate;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.at;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.flat;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.source;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.support;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdeaDebatesTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final IdeaSecurity A = share("A", "Maschinenbau"), B = share("B", "Software");
    private static final String ANSWER = """
            DAFÜR
            Die Aktie ist im Aufwärtstrend zurückgefallen und dreht wieder.
            Vom Einstieg bei 100,00 € bis zum Ziel bei 112,00 € ist mehr als doppelt so viel Platz wie bis zum Stopp.
            Auch die Branche hilft.
            DAGEGEN
            Bei 108 € haben zuletzt viele verkauft.
            Am Stopp bei 95,00 € verlierst du 5,0 %, mit dem Schein viel mehr.
            Schließt die Aktie unter 95 €, war die Idee falsch.
            """;

    private final InMemoryIdeaStore store = new InMemoryIdeaStore();
    private final List<HeldPosition> held = new ArrayList<>();
    private final List<String> briefs = new ArrayList<>(), materials = new ArrayList<>();
    private String answer = ANSWER;
    private TradeIdeas ideas;
    private IdeaDebates debates;

    @BeforeEach void ideas() {
        held.add(new HeldPosition(B, "Demo-Call auf B", d(500), -12.0, null, null, TODAY, false, ""));
        Candidate lead = Candidate.lead("kurs", A, IdeaDirection.RISING, Horizon.WEEKS).levels(PriceLevels.of(100, 95, 112)).lapses("Schlusskurs unter 95 €")
                .because(new IdeaReason("kurs", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend", "Tageskurse bis 10.03.", 30, "https://example.org/chart/4711"))
                .but(new IdeaReason("kurs", ReasonOrigin.CHART, "Darüber liegt ein Widerstand bei 108 €.", "Tageskurse bis 10.03.", 4)).build();
        ideas = new TradeIdeas(new TradeIdeas.Parts(at(EVENING), store, new IdeaFixtures.Markets().with(A, flat(TODAY, 80, 100)).with(B, flat(TODAY, 80, 50)), IdeaFacts.none(),
                IdeaPlanner.none(), IdeaFixtures.PATIENT, List.of(source("kurs", IdeaSource.Stage.WIDE, List.of(lead)),
                source("branche", IdeaSource.Stage.NARROW, List.of(support("branche", A, ReasonOrigin.SECTOR, 12)))), IdeaProducts.none(),
                () -> IdeaPreferences.of(List.of("demo")), () -> held, id -> id.equals("regeln") ? "Regeln" : "Handel"));
        ideas.refresh();
        debates = new IdeaDebates(ideas, store, (brief, material) -> {
            briefs.add(brief);
            materials.add(material);
            return answer;
        }, at(EVENING), ZONE);
    }

    private IdeaEntry idea() {
        return ideas.board().buy().getFirst();
    }

    @Test void oneSpeaksForTheIdeaAndOneAgainstIt() {
        IdeaDebate debate = debates.hold(debates.about(idea()));

        assertEquals("forschung", debate.pro().advisor());
        assertEquals("handel", debate.contra().advisor());
        assertEquals(3, debate.pro().sentences().size());
        assertEquals("Bei 108 € haben zuletzt viele verkauft.", debate.contra().sentences().getFirst());
        assertEquals(debate, debates.known(IdeaDebates.key(idea())).orElseThrow(), "kept, so that nobody pays for it twice");
        assertTrue(new IdeaDebates(ideas, store, (brief, material) -> "", at(EVENING.plus(Duration.ofDays(30))), ZONE).known(IdeaDebates.key(idea())).isPresent());
    }

    @Test void theyKnowWhatTheProgramKnowsAndNothingAboutItsPoints() {
        debates.hold(debates.about(idea()));

        String material = materials.getFirst();
        for (String known : List.of("Einstieg 100,00 €, Stopp 95,00 €, Ziel 112,00 €", "Rücksetzer im Aufwärtstrend", "Widerstand bei 108 €", "Hinfällig: Schlusskurs unter 95 €",
                "Optionsschein, das handelt der Nutzer meist")) assertTrue(material.contains(known), known + " fehlt in\n" + material);
        assertFalse(material.contains("Punkte") || material.contains("example.org"), material);
        String brief = briefs.getFirst();
        assertTrue(brief.contains("Der Forschungsberater spricht dafür, der Handelsberater dagegen.") && brief.contains("Erfindet nichts"), brief);
    }

    @Test void theySpeakOfTheWarrantThatCanBeBought() {
        TradeIdea idea = idea().idea();
        IdeaProduct typical = idea.product(TraderProfile.Product.WARRANT).orElseThrow();
        DerivativeTerms sold = new DerivativeTerms(new InstrumentRef("", "DEMO01", "XX0000DEMO01", "Demo-Call"), ProductType.CLASSIC_CALL, Optional.empty(), "EUR", "EUR",
                d(104), null, null, new BigDecimal("0.1"), LocalDate.of(2026, 9, 18), LocalDate.of(2026, 9, 18), null, false, false, "Demobank", Set.of(), "Demo", null);
        IdeaProduct real = new IdeaProduct(typical.kind(), sold, null, 0.3, 0.02, TODAY, 100, 0.62, 0.01, typical.until(), 0, 0).aimedAt(idea.levels());

        String material = debates.about(IdeaEntry.open(idea.with(real))).material();

        assertTrue(material.contains("- Optionsschein, das handelt der Nutzer meist: Call 104 € bis 18. September 2026, WKN DEMO01"), material);
        assertEquals(1, material.lines().filter(line -> line.startsWith("- Optionsschein")).count(), "nobody issues the calculated one\n" + material);
        assertTrue(material.contains("- Knock-out: ") && material.contains("- Zertifikat: "), material);
    }

    @Test void whoeverProposedTheIdeaSpeaksForIt() {
        TradeIdea own = idea().idea().by("handel");
        IdeaDebates.Case mine = debates.about(IdeaEntry.open(own));
        assertEquals("handel", mine.pro().id());
        assertEquals("forschung", mine.contra().id());
        assertEquals("politik", debates.about(IdeaEntry.open(idea().idea().by("politik"))).pro().id());
        assertEquals("forschung", debates.about(IdeaEntry.open(idea().idea().by("Claude"))).pro().id(), "somebody from outside has no voice here");
    }

    @Test void anInventedFigureIsNotShown() {
        answer = """
                **DAFÜR:** Der Kurs dreht wieder. Analysten sehen ein Ziel von 140 €. Die Branche hilft auch.
                **DAGEGEN (Handel):**
                1. In 73 % der Fälle geht das schief.
                2. Unter 95 € war die Idee falsch.
                """;
        IdeaDebate debate = debates.hold(debates.about(idea()));

        assertEquals(List.of("Der Kurs dreht wieder.", "Die Branche hilft auch."), debate.pro().sentences());
        assertEquals(List.of("Unter 95 € war die Idee falsch."), debate.contra().sentences());
    }

    @Test void anAnswerWithoutASideIsNone() {
        answer = "Dagegen spricht einiges, aber ich möchte mich nicht festlegen.";
        IdeaDebates.Case about = debates.about(idea());

        assertEquals("Die Berater haben nichts gesagt, was zu den Zahlen passt. Versuch es noch einmal.", assertThrows(IllegalStateException.class, () -> debates.hold(about)).getMessage());
        assertTrue(debates.known(IdeaDebates.key(idea())).isEmpty());
    }

    @Test void aSentenceEndsWhereItEnds() {
        answer = "DAFÜR\nBis zum 24. März ist Zeit, z. B. Für eine Erholung. Das Risiko ist 5,0 %. Der Rest passt.\nDAGEGEN\nDas kann schiefgehen!";
        IdeaDebate debate = debates.hold(debates.about(idea()));

        assertEquals(List.of("Das Risiko ist 5,0 %.", "Der Rest passt."), debate.pro().sentences().subList(debate.pro().sentences().size() - 2, debate.pro().sentences().size()));
    }

    @Test void aPositionIsWeighedUpForOneDay() {
        answer = "DAFÜR\nDie Aktie hält sich.\nDAGEGEN\nDer Schein verliert jeden Tag Zeitwert.";
        PositionAdvice advice = ideas.board().positions().getFirst();
        IdeaDebates.Case about = debates.about(advice, "Steht die Aktie bei 45,00 €, ist das Papier etwa 0,80 € wert.");
        debates.hold(about);

        assertTrue(about.held());
        assertTrue(briefs.getFirst().contains("spricht fürs Halten, der Handelsberater fürs Verkaufen"), briefs.getFirst());
        assertTrue(materials.getFirst().contains("Position Demo-Call auf B") && materials.getFirst().contains("0,80 €"), materials.getFirst());
        assertTrue(debates.known(IdeaDebates.key(advice)).isPresent());
        assertTrue(new IdeaDebates(ideas, store, (brief, material) -> "", at(EVENING.plus(Duration.ofDays(1))), ZONE).known(IdeaDebates.key(advice)).isEmpty(),
                "tomorrow it is asked anew");
    }
}
