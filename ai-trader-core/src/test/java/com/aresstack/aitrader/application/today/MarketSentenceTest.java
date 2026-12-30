package com.aresstack.aitrader.application.today;

import com.aresstack.aitrader.application.today.MarketSentence.Group;
import com.aresstack.aitrader.application.today.MarketSentence.Move;
import com.aresstack.aitrader.application.today.MarketSentence.State;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarketSentenceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);

    private static Move live(Group group, double change) {
        return new Move(group, change, false, State.LIVE, TODAY);
    }

    @Test
    void bothRegionsAndWhatStandsOutAreNamed() {
        assertEquals("Europa etwas fester, US-Börsen vorbörslich etwas schwächer, Öl steigt deutlich.", MarketSentence.of(List.of(
                live(Group.EUROPE, 0.3), live(Group.EUROPE, 0.25), new Move(Group.USA, -0.2, false, State.EARLY, TODAY), live(Group.OIL, 3.4),
                live(Group.GOLD, 0.4), live(Group.EURO, 0.1)), TODAY, false));
    }

    @Test
    void whatHasClosedIsToldWithItsDay() {
        LocalDate yesterday = TODAY.minusDays(1);
        assertEquals("Europa schloss gestern fester, US-Börsen schlossen gestern kaum verändert.", MarketSentence.of(List.of(
                new Move(Group.EUROPE, 0.8, false, State.CLOSED, yesterday), new Move(Group.USA, 0.02, false, State.CLOSED, yesterday)), TODAY, false));
        assertEquals("Europa schloss schwächer, US-Börsen fester.", MarketSentence.of(List.of(
                new Move(Group.EUROPE, -0.8, false, State.CLOSED, TODAY), live(Group.USA, 0.9)), TODAY, false));
    }

    @Test
    void technologyIsToldApartWhenItGoesItsOwnWay() {
        assertEquals("US-Börsen kaum verändert, Technologiewerte schwächer.", MarketSentence.of(List.of(
                live(Group.USA, 0.05), live(Group.USA, -0.02), new Move(Group.USA, -1.2, true, State.LIVE, TODAY)), TODAY, false));
    }

    @Test
    void indexesThatDisagreeAreNotAveraged() {
        assertEquals("Europa uneinheitlich.", MarketSentence.of(List.of(live(Group.EUROPE, 0.6), live(Group.EUROPE, -0.5)), TODAY, false));
    }

    @Test
    void aWeekHasItsOwnMeasure() {
        assertEquals("Die Woche: Europa fester, US-Börsen etwas schwächer.", MarketSentence.of(List.of(
                new Move(Group.EUROPE, 1.6, false, State.CLOSED, TODAY), new Move(Group.USA, -0.6, false, State.CLOSED, TODAY)), TODAY, true));
    }

    @Test
    void interestRatesCountInPoints() {
        assertEquals("Europa fester, die Zinsen steigen deutlich.", MarketSentence.of(List.of(
                live(Group.EUROPE, 0.7), new Move(Group.RATES, 0.12, false, State.CLOSED, TODAY)), TODAY, false));
    }

    @Test
    void withoutAnIndexNothingIsSaid() {
        assertEquals("", MarketSentence.of(List.of(live(Group.OIL, 4)), TODAY, false));
        assertEquals("", MarketSentence.of(List.of(), TODAY, false));
    }
}
