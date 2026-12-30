package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.flat;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.lead;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.reason;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.support;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An idea of the last days, read again with what is known today. */
class StandingIdeaTest {
    private static final IdeaSecurity SHARE = share("A", "Maschinenbau");
    private static final PriceLevels GOOD = PriceLevels.of(100, 95, 112);
    private static final IdeaStock STOCK = IdeaStock.of(SHARE, flat(TODAY, 80, 100), true, EVENING);

    private IdeaFacts facts = IdeaFacts.none();
    private Function<String, SourceWeight> weights = id -> SourceWeight.FULL;
    private Set<Horizon> horizons = Set.of(Horizon.DAYS, Horizon.WEEKS);

    private IdeaSelection.Context context() {
        return new IdeaSelection.Context(EVENING, new IdeaPreferences(List.of("demo"), true, horizons, null, false), facts, IdeaPlanner.none(), id -> "Quelle " + id, weights,
                List.of(), Set.of(), key -> "neu");
    }

    /** As it was written down some days ago: found by the prices, carried along by the branch. */
    private final TradeIdea idea = IdeaSelection.decide(IdeaSelection.drafts(List.of(lead("kurs", SHARE, 30, GOOD), support("branche", SHARE, ReasonOrigin.SECTOR, 15))).getFirst(),
            STOCK, context()).idea();

    private static Candidate against(String source, ReasonOrigin origin, String text, int points) {
        return Candidate.support(source, SHARE, IdeaDirection.RISING).but(reason(source, origin, text, points)).build();
    }

    private IdeaSelection.Decision today(boolean early, Candidate... found) {
        return StandingIdea.today(idea, List.of(found), STOCK, context(), early);
    }

    private static List<String> texts(List<IdeaReason> reasons) {
        return reasons.stream().map(IdeaReason::text).toList();
    }

    @Test void whatNobodySpeaksOfTodayKeepsItsWords() {
        TradeIdea now = today(false).idea();

        assertEquals(idea, now, "nothing new, nothing changed");
    }

    @Test void newsThatCameInSinceIsAnObjectionAndCostsPoints() {
        TradeIdea now = today(false, against("nachrichten", ReasonOrigin.NEWS, "Gewinnwarnung", 7)).idea();

        assertEquals(List.of("Grund aus kurs", "Stütze aus branche"), texts(now.reasons()));
        assertEquals("Gewinnwarnung", now.objections().getFirst().text());
        assertEquals(idea.points() - 7, now.points());
        assertEquals(idea.id(), now.id());
        assertEquals(idea.levels(), now.levels());
        assertEquals(idea.createdAt(), now.createdAt());
    }

    @Test void whatWeighsTooMuchTakesItOffTheList() {
        IdeaSelection.Decision decision = today(false, against("nachrichten", ReasonOrigin.NEWS, "Bilanzskandal", 25));

        assertNull(decision.idea());
        assertEquals("Zu wenig spricht dafür", decision.refused().rule());
        assertEquals(idea.id(), decision.refused().idea());
    }

    @Test void figuresThatAreDueTakeItOffTheList() {
        facts = new IdeaFacts() {
            @Override public Dates dates(IdeaSecurity security, LocalDate from, LocalDate to) {
                return new Dates(List.of(), TODAY.plusDays(1));
            }
        };

        assertEquals("Zahlen stehen bevor", today(false).refused().rule());
    }

    /** After the close bid and ask lie far apart everywhere; whoever looks in the evening still finds the list. */
    @Test void theGapOfTheEveningEndsNoIdea() {
        facts = new IdeaFacts() {
            @Override public Optional<Quote> quote(IdeaSecurity security) {
                return Optional.of(new Quote(d(100), d(98), d(102), "Demo", EVENING));
            }
        };

        assertNotNull(today(false).idea());
        assertEquals("Spanne zu groß", IdeaSelection.decide(IdeaSelection.drafts(List.of(lead("kurs", SHARE, 30, GOOD), support("branche", SHARE, ReasonOrigin.SECTOR, 15))).getFirst(),
                STOCK, context()).refused().rule(), "a new one is for buying at this moment");
    }

    @Test void whatWasFoundOnLittleHasToBeFoundAgain() {
        IdeaSelection.Decision gone = today(true, support("branche", SHARE, ReasonOrigin.SECTOR, 15));

        assertEquals("Hat sich nicht bestätigt", gone.refused().rule());
        assertEquals("An mehr Kursen gemessen findet die Regel die Aktie nicht mehr", gone.refused().reason());
    }

    @Test void foundAgainOnlyTheWordsOfTodayCount() {
        TradeIdea now = today(true, lead("kurs", SHARE, 26, GOOD), support("weltlage", SHARE, ReasonOrigin.NEWS, 12)).idea();

        assertEquals(List.of("Grund aus kurs", "Stütze aus weltlage"), texts(now.reasons()));
        assertEquals(List.of("kurs", "weltlage"), now.sources());
        assertEquals("Nur ein Grund", today(true, lead("kurs", SHARE, 45, GOOD)).refused().rule(), "the branch said so on too little");
    }

    /** Another rule may have found the share as well by now; the idea stays that of the first one. */
    @Test void whoFindsItLaterOnlySupports() {
        TradeIdea now = today(false, Candidate.lead("ausbruch", SHARE, IdeaDirection.RISING, Horizon.WEEKS).levels(PriceLevels.of(100, 90, 130)).lapses("x")
                .because(reason("ausbruch", ReasonOrigin.CHART, "Ausbruch", 40)).build()).idea();

        assertEquals("kurs", now.leadSource());
        assertEquals("Grund aus kurs", now.summary());
        assertEquals(idea.levels(), now.levels());
        assertTrue(texts(now.reasons()).contains("Ausbruch"));
    }

    @Test void whatSpeaksForFallingPricesIsNoneOfItsReasons() {
        Candidate falling = Candidate.lead("kurs", SHARE, IdeaDirection.FALLING, Horizon.WEEKS).levels(PriceLevels.of(100, 105, 88)).lapses("x")
                .because(reason("kurs", ReasonOrigin.CHART, "Bruch nach unten", 40)).build();

        assertEquals(idea, today(false, falling).idea());
    }

    @Test void aSourceTheUserHasSwitchedOffProposesNothingAnyMore() {
        weights = id -> id.equals("kurs") ? new SourceWeight(0, "Von dir abgeschaltet", true) : SourceWeight.FULL;

        assertEquals("Quelle abgeschaltet: Quelle kurs: Von dir abgeschaltet", today(false).refused().rule() + ": " + today(false).refused().reason());
    }

    @Test void itsHoldingTimeIsItsOwn() {
        horizons = Set.of(Horizon.MONTHS);

        assertNotNull(today(false).idea());
    }
}
