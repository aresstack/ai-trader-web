package com.aresstack.aitrader.application.news.reaction;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.application.news.reaction.PriceCourseTest.BERLIN;
import static com.aresstack.aitrader.application.news.reaction.PriceCourseTest.XETRA;
import static com.aresstack.aitrader.application.news.reaction.PriceCourseTest.at;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The words and the colour of what a price made of a report. */
class ReactionTextTest {
    private static final PriceReaction.Line NO_LINE = new PriceReaction.Line(List.of(100.0), 0);
    private final Instant now = at("15 14:32");

    @Test void aMoveThatReadsAsZeroGoesNoWay() {
        assertEquals("+1,8 %", ReactionText.move(1.84));
        assertEquals(1, ReactionText.direction(1.84));
        assertEquals("−3,7 %", ReactionText.move(-3.66));
        assertEquals(-1, ReactionText.direction(-3.66));
        assertEquals("0 %", ReactionText.move(0.03));
        assertEquals(0, ReactionText.direction(0.03));
        assertEquals(0, ReactionText.direction(-0.03));
        assertEquals("", ReactionText.move(null));
        assertEquals(0, ReactionText.direction(null));
    }

    @Test void theMovesAreToldOneAfterTheOther() {
        assertEquals(List.of("1. Stunde: −2,1 %", "1. Tag: −4 %", "Seitdem: +0,5 %"), ReactionText.moves(moved(-2.1, -4.0, 0.5), now, BERLIN));
        // On the day of the report itself there is no first day yet.
        assertEquals(List.of("Seitdem: −3 %"), ReactionText.moves(moved(null, null, -3.0), now, BERLIN));
        assertEquals("Xetra, 14:30", ReactionText.place(moved(null, null, -3.0), now, BERLIN));
    }

    @Test void insideASentenceTheMoveOfTheFirstDayCounts() {
        assertEquals(Optional.of("Kurs am ersten Tag danach −4 %"), ReactionText.first(moved(-2.1, -4.0, 0.5)));
        assertEquals(Optional.of("Kurs seitdem +0,5 %"), ReactionText.first(moved(-2.1, null, 0.5)), "that day still runs");
        assertEquals(Optional.empty(), ReactionText.first(waiting(at("15 15:30"))));
    }

    @Test void beforeTheOpeningItSaysWhenTradingGoesOn() {
        assertEquals(List.of("Handel ab 15:30"), ReactionText.moves(waiting(at("15 15:30")), now, BERLIN));
        assertEquals("Handel ab morgen, 09:00", ReactionText.opens(waiting(at("16 09:00")), now, BERLIN));
        assertEquals("Handel ab Freitag, 09:00", ReactionText.opens(waiting(at("18 09:00")), now, BERLIN));
        assertEquals("Handel ab 28. Dezember, 09:00", ReactionText.opens(waiting(at("28 09:00")), now, BERLIN));
        // An opening that is over although nobody has traded, or one nobody knows.
        assertEquals("Noch kein Handel", ReactionText.opens(waiting(at("15 09:00")), now, BERLIN));
        assertEquals("Noch kein Handel", ReactionText.opens(waiting(null), now, BERLIN));
    }

    private static PriceReaction moved(Double hour, Double day, Double since) {
        return new PriceReaction(XETRA, 100, 100 + since, at("15 14:30"), hour, day, since, null, NO_LINE);
    }

    private static PriceReaction waiting(Instant opens) {
        return new PriceReaction(XETRA, 100, 100, at("14 17:35"), null, null, null, opens, NO_LINE);
    }
}
