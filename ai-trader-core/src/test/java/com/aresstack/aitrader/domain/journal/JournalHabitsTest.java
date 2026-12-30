package com.aresstack.aitrader.domain.journal;

import com.aresstack.aitrader.domain.journal.JournalHabit.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JournalHabitsTest {
    private static List<Kind> kinds(List<JournalHabit> habits) {
        return habits.stream().map(JournalHabit::kind).toList();
    }

    @Test void figuresOfATypicalMonth() {
        JournalFigures figures = JournalFigures.of(new Ledger().round("2026-01-05", 1, 100).round("2026-01-06", 3, 50).round("2026-01-07", 6, -60).round("2026-01-08", 10, -20).trades());
        assertEquals(4, figures.count());
        assertEquals(50, figures.hitRate());
        assertEquals(75, figures.meanGain());
        assertEquals(40, figures.meanLoss());
        assertEquals(17.5, figures.mean());
        assertEquals(2, figures.gainDays());
        assertEquals(8, figures.lossDays());
        assertEquals("Erst 4 Geschäfte. Daraus lässt sich noch nichts ablesen.", figures.caution());
        assertEquals("Noch kein abgeschlossenes Geschäft.", JournalFigures.of(List.of()).caution());
    }

    @Test void losersAreHeldLongerThanWinners() {
        JournalHabit habit = JournalHabits.of(new Ledger().round("2026-01-05", 2, 60).round("2026-01-05", 2, 60).round("2026-01-05", 3, 60)
                .round("2026-01-05", 6, -50).round("2026-01-05", 6, -50).round("2026-01-05", 1, -50).plan("9", null).trades()).stream()
                .filter(found -> found.kind() == Kind.HOLDS_LOSERS).findFirst().orElseThrow();
        assertEquals("Verlierer hältst du 3-mal so lange wie Gewinner.", habit.sentence());
        assertEquals(100, habit.cost(), "only the losers held longer than a usual winner");
        assertEquals(2, habit.trades().size());
        assertEquals("risiko/kopf-und-bauch", habit.lesson());
    }

    @Test void stopsThatWereIgnoredCostWhatTheLossBecameLarger() {
        Ledger ledger = new Ledger().plan("9", null);
        ledger.round("2026-01-05", 2, -200).round("2026-01-06", 2, -250).round("2026-01-07", 2, 100);
        List<JournalHabit> habits = JournalHabits.of(ledger.trades());
        assertEquals(List.of(Kind.IGNORES_STOP), kinds(habits));
        assertEquals("Deinen Stopp hast du 2-mal nicht eingehalten.", habits.getFirst().sentence());
        assertEquals(250, habits.getFirst().cost());
    }

    @Test void theDearestHabitComesFirstAndAtMostThreeAreShown() {
        Ledger ledger = new Ledger().fee("10");
        for (int i = 1; i < 6; i++) ledger.round("2026-01-0" + i, 1, 40);
        for (int i = 1; i < 6; i++) ledger.round("2026-01-0" + i, 9, -300);
        List<JournalHabit> habits = JournalHabits.of(ledger.trades());
        assertEquals(3, habits.size());
        assertTrue(habits.get(0).cost() >= habits.get(1).cost() && habits.get(1).cost() >= habits.get(2).cost());
    }

    @Test void aReasonThatNeverWorksIsNamed() {
        Ledger ledger = new Ledger().plan("5", null).origin("Bauchgefühl");
        for (int i = 1; i < 6; i++) ledger.round("2026-01-0" + i, 2, i == 1 ? 10 : -30);
        ledger.origin("Idee: Rücksetzer");
        for (int i = 1; i < 6; i++) ledger.round("2026-01-0" + i, 2, i == 1 ? -30 : 40);
        List<JournalHabit> habits = JournalHabits.of(ledger.trades());
        assertEquals("Käufe mit dem Grund „Bauchgefühl“ kosten dich Geld.", habits.getFirst().sentence());
        assertEquals(110, habits.getFirst().cost());
        assertTrue(habits.stream().anyMatch(habit -> habit.sentence().equals("Am besten läuft es bei dir mit dem Grund „Rücksetzer“.")));
    }

    @Test void aHandfulOfTradesShowsNoHabit() {
        assertEquals(List.of(), JournalHabits.of(new Ledger().round("2026-01-05", 1, 10).round("2026-01-05", 9, -10).trades()));
    }

    @Test void buyingAndSellingOnTheSameDayIsNamedWhenItCostsMoney() {
        Ledger ledger = new Ledger().plan("9", null);
        for (int i = 1; i < 6; i++) ledger.buy("TAG" + i, "2026-01-0" + i + "T10:00", 100, "10").sell("TAG" + i, "2026-01-0" + i + "T15:00", 100, i == 1 ? "10.10" : "9.70");
        for (int i = 1; i < 6; i++) ledger.round("2026-01-0" + i, 5, i == 1 ? -30 : 40);
        JournalHabit habit = JournalHabits.of(ledger.trades()).getFirst();
        assertEquals(Kind.DAY_TRADES, habit.kind());
        assertEquals("Kaufen und am selben Tag verkaufen kostet dich Geld.", habit.sentence());
        assertEquals(110, habit.cost());
        assertEquals("1 von 5 Geschäften mit Gewinn, zusammen −110 €. Alles andere brachte im Schnitt +26,00 € je Geschäft.", habit.why());
    }

    @Test void tradesAreComparedByHowLongTheyWereHeld() {
        List<JournalReview.Group> groups = JournalReview.of(new Ledger().buy("TAG", "2026-01-05", 1, "10").sell("TAG", "2026-01-05", 1, "9")
                .round("2026-01-05", 7, 10).round("2026-01-05", 8, 20).round("2026-01-05", 31, 30).round("2026-01-05", 32, 100).trades())
                .groups().get(JournalReview.Aspect.HELD);
        assertEquals(List.of("am selben Tag", "bis eine Woche", "bis einen Monat", "länger als einen Monat"), groups.stream().map(JournalReview.Group::name).toList());
        assertEquals(List.of(1, 1, 2, 1), groups.stream().map(group -> group.trades().size()).toList());
    }

    @Test void groupsComeWithTheDearestFirst() {
        List<JournalReview.Group> groups = JournalReview.of(new Ledger().product(JournalProduct.WARRANT).round("2026-01-05", 1, -50).product(JournalProduct.SHARE)
                .round("2026-01-05", 1, 20).trades()).groups().get(JournalReview.Aspect.PRODUCT);
        assertEquals(List.of("Optionsscheine", "Aktien"), groups.stream().map(JournalReview.Group::name).toList());
    }
}
