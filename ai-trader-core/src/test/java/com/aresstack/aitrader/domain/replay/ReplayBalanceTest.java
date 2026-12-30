package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.finder.ProductRules.Rule;
import com.aresstack.aitrader.domain.replay.ReplayRecord.Answer;
import com.aresstack.aitrader.domain.replay.ReplayResult.Ending;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayBalanceTest {
    private static ReplayRecord bought(double percent, int days, Ending ending, double afterwards) {
        double exit = 100 + percent;
        return new ReplayRecord(ReplayExercise.FALLING_KNIFE, 1, Instant.EPOCH, "DEMO", "Demo", Courses.FIRST,
                new ReplayResult(ending, percent, percent / 8, 0, 100, days, exit, 3, 0.5, percent > 0, 0.5, Math.max(0, percent), afterwards, 2, false));
    }

    private static ReplayRecord left(double held) {
        return new ReplayRecord(ReplayExercise.BREAKOUT, 1, Instant.EPOCH, "DEMO", "Demo", Courses.FIRST,
                new ReplayResult(Ending.LEFT, 0, Double.NaN, 0, Double.NaN, 0, Double.NaN, held, 0.5, held <= 0, 0.5, 0, held, Double.NaN, false));
    }

    /** A case in which something was to be named. */
    private static ReplayRecord named(ReplayExercise exercise, String given, String right, String label) {
        return new ReplayRecord(exercise, 1, Instant.EPOCH, "DEMO", "Demo", Courses.FIRST, new ReplayResult(Ending.ANSWERED, 0, Double.NaN, 0, Double.NaN, 0,
                Double.NaN, 1, 0.5, given.equals(right), 1 / 3.0, 0, 1, Double.NaN, false), new Answer(given, right, label));
    }

    private static ReplayRecord trend(ReplayChoice given, ReplayChoice right) {
        return named(ReplayExercise.TREND, given.id(), right.id(), right.label());
    }

    /** A stop set so many usual daily ranges below the purchase. */
    private static ReplayRecord placed(double ranges, boolean right) {
        return new ReplayRecord(ReplayExercise.STOP, 1, Instant.EPOCH, "DEMO", "Demo", Courses.FIRST,
                new ReplayResult(Ending.LAST_DAY, 1, 0.2, 0, 100, 40, 101, 1, 1, right, 0.5, 3, 0, ranges, false));
    }

    private static List<ReplayRecord> times(int times, ReplayRecord record) {
        return new ArrayList<>(Collections.nCopies(times, record));
    }

    private static ReplayRecord chosen(Rule broken, double percent, double fitting) {
        return new ReplayRecord(ReplayExercise.WARRANT, 1, Instant.EPOCH, "DEMO", "Demo", Courses.FIRST,
                new ReplayResult(Ending.LAST_DAY, percent, Double.NaN, 0, 100, 20, 104, fitting, -10, broken == null, 1 / 3.0, 0, 0, Double.NaN, false, broken));
    }

    @Test void warrantsAreCountedByThemselves() {
        ReplayBalance balance = ReplayBalance.of(List.of(bought(4, 4, Ending.SOLD, 0.5), chosen(Rule.TERM, -80, -20), chosen(null, 60, 60)));
        assertEquals(3, balance.cases());
        assertEquals(1, balance.trades(), "a warrant that lost four fifths says nothing about how somebody trades shares");
        assertEquals(4, balance.mean(), 1e-9);
        ReplayBalance.Warrants warrants = balance.warrants().orElseThrow();
        assertEquals(2, warrants.cases());
        assertEquals(-10, warrants.mean(), 1e-9);
        assertEquals(20, warrants.fitting(), 1e-9);
        assertEquals(-10, warrants.chance(), 1e-9);
        assertEquals(0.5, warrants.halved(), 1e-9);
        assertEquals(0, warrants.fittingHalved(), 1e-9);
        assertTrue(ReplayBalance.of(List.of(bought(4, 4, Ending.SOLD, 0.5))).warrants().isEmpty());
    }

    @Test void theRuleOverlookedMostIsTheWeakness() {
        List<ReplayRecord> records = new ArrayList<>();
        for (int i = 0; i < 4; i++) records.add(chosen(Rule.TERM, -60, -20));
        records.add(chosen(Rule.SPREAD, 10, 20));
        for (int i = 0; i < 5; i++) records.add(chosen(null, 20, 20));
        assertEquals("Du nimmst zu kurze Scheine: 4 von 10 liefen nicht einmal dreimal so lang, wie du sie halten wolltest.",
                ReplayBalance.of(records).weakness().orElseThrow());
        for (int i = 0; i < 8; i++) records.add(chosen(null, 20, 20));
        assertEquals("Du suchst deine Scheine gut aus: 13 von 18 passten zum Plan.", ReplayBalance.of(records).strength().orElseThrow());
        ReplayBalance scattered = ReplayBalance.of(List.of(chosen(Rule.TERM, -60, -20), chosen(Rule.SPREAD, 10, 20), chosen(Rule.TERM, -60, -20),
                chosen(Rule.SPREAD, 10, 20), chosen(null, 20, 20), chosen(null, 20, 20), chosen(null, 20, 20)));
        assertEquals("Achte noch mehr auf „Restlaufzeit“ und „Spanne“: Daran lag es bei 4 von 7 Scheinen.", scattered.weakness().orElseThrow());
        assertEquals(ReplayExercise.WARRANT, scattered.practise().orElseThrow());
    }

    @Test void nothingPlayedSaysNothing() {
        ReplayBalance balance = ReplayBalance.of(List.of());
        assertEquals(0, balance.cases());
        assertTrue(balance.strength().isEmpty() && balance.weakness().isEmpty());
    }

    @Test void winnersSoldEarlyAndLosersKeptAreTheWeakness() {
        List<ReplayRecord> records = new ArrayList<>();
        for (int i = 0; i < 5; i++) records.add(bought(4, 4, Ending.SOLD, 0.5));
        for (int i = 0; i < 5; i++) records.add(bought(-6, 11, Ending.SOLD, -0.5));
        ReplayBalance balance = ReplayBalance.of(records);
        assertEquals("Du verkaufst Gewinner im Schnitt nach 4 Tagen, Verlierer erst nach 11.", balance.weakness().orElseThrow());
        assertEquals(0.5, balance.right(), 1e-9);
        assertEquals(-1, balance.mean(), 1e-9);
        assertEquals(0.5, balance.chance(), 1e-9);
        assertEquals(3, balance.always(), 1e-9);
    }

    @Test void sellingAtTheFirstGainIsNoStrengthWhenThePriceWentOn() {
        // Six percent ahead and sold there: as close to the high so far as can be, and yet too early.
        List<ReplayRecord> records = times(6, bought(6, 3, Ending.SOLD, 9));
        records.addAll(times(3, bought(6, 3, Ending.SOLD, -2)));
        ReplayBalance balance = ReplayBalance.of(records);
        assertEquals("Du verkaufst oft zu früh: Nach 6 von 9 Verkäufen stieg der Kurs weiter, im Schnitt aller Verkäufe um 5,3 %.", balance.weakness().orElseThrow());
        assertEquals(ReplayExercise.SELLING, balance.practise().orElseThrow());
        assertFalse(balance.strength().orElse("").contains("verkaufst"), "praise for the selling beside it: " + balance.strength());
        assertEquals("Du verkaufst zur rechten Zeit: Nach 5 von 5 Verkäufen ging es nicht mehr höher.",
                ReplayBalance.of(times(5, bought(6, 3, Ending.SOLD, -4))).strength().orElseThrow());
    }

    @Test void whatWasBoughtBeforeTheCaseBeganCountsFromTheDayTheUserDecides() {
        List<ReplayRecord> records = new ArrayList<>();
        for (boolean won : new boolean[] {true, false}) {
            int sold = won ? 4 : 11;
            double exit = won ? 104 : 94;
            for (int i = 0; i < 4; i++) records.add(new ReplayRecord(ReplayExercise.SELLING, 1, Instant.EPOCH, "DEMO", "Demo", Courses.FIRST,
                    new ReplayResult(Ending.SOLD, exit - 100, 1, -25, 100, sold, exit, 3, 0.5, won, 0.5, 4, 0, Double.NaN, false)));
        }
        assertEquals("Du verkaufst Gewinner im Schnitt nach 4 Tagen, Verlierer erst nach 11.", ReplayBalance.of(records).weakness().orElseThrow());
    }

    @Test void whatWasAnsweredTellsHowSomebodySeesTrends() {
        List<ReplayRecord> eager = times(3, trend(ReplayChoice.UP, ReplayChoice.SIDEWAYS));
        eager.addAll(times(5, trend(ReplayChoice.UP, ReplayChoice.UP)));
        ReplayBalance balance = ReplayBalance.of(eager);
        assertEquals("Du siehst oft einen Trend, wo keiner ist: in 3 von 3 Seitwärtsphasen.", balance.weakness().orElseThrow());
        assertEquals("Trends erkennst du sicher: 5 von 5.", balance.strength().orElseThrow());
        assertEquals(ReplayExercise.TREND, balance.practise().orElseThrow());

        List<ReplayRecord> careful = times(3, trend(ReplayChoice.SIDEWAYS, ReplayChoice.SIDEWAYS));
        careful.addAll(times(4, trend(ReplayChoice.SIDEWAYS, ReplayChoice.DOWN)));
        careful.addAll(times(2, trend(ReplayChoice.UP, ReplayChoice.UP)));
        balance = ReplayBalance.of(careful);
        assertEquals("Du übersiehst Trends: 4 von 6 hast du für seitwärts gehalten.", balance.weakness().orElseThrow());
        assertEquals("Du erkennst, wenn es keinen Trend gibt: 3 von 3.", balance.strength().orElseThrow());

        List<ReplayRecord> upsideDown = times(3, trend(ReplayChoice.UP, ReplayChoice.DOWN));
        upsideDown.addAll(times(3, trend(ReplayChoice.UP, ReplayChoice.UP)));
        assertEquals("Bei 3 von 6 Trends hast du die falsche Richtung genannt.", ReplayBalance.of(upsideDown).weakness().orElseThrow());
    }

    @Test void thePatternsSomebodyKnowsAndThoseToPractiseAreNamed() {
        List<ReplayRecord> records = times(2, named(ReplayExercise.PATTERN, "double-top", "double-top", "Doppeltop"));
        records.add(named(ReplayExercise.PATTERN, "bullish-flag", "bullish-flag", "Bullische Flagge"));
        records.add(named(ReplayExercise.PATTERN, "rectangle", "rectangle", "Rechteck"));
        records.addAll(times(2, named(ReplayExercise.PATTERN, "triangle", "rising-wedge", "Steigender Keil")));
        records.add(named(ReplayExercise.PATTERN, "rectangle", "triangle", "Dreieck"));
        ReplayBalance balance = ReplayBalance.of(records);
        assertEquals("Diese Muster sitzen schon: Doppeltop, Bullische Flagge und Rechteck.", balance.strength().orElseThrow());
        assertEquals("Noch nicht sicher erkennst du: Steigender Keil und Dreieck.", balance.weakness().orElseThrow());
        assertEquals(ReplayExercise.PATTERN, balance.practise().orElseThrow());

        records.addAll(times(5, named(ReplayExercise.PATTERN, ReplayChoice.NONE.id(), "double-bottom", "Doppelboden")));
        assertEquals("Du übersiehst Muster: Bei 5 von 12 hast du „Keines davon“ gesagt.", ReplayBalance.of(records).weakness().orElseThrow());
        List<ReplayRecord> imagined = times(3, named(ReplayExercise.PATTERN, "triangle", ReplayChoice.NONE.id(), ReplayChoice.NONE.label()));
        assertEquals("Du siehst Muster, wo keine sind: in 3 von 3 Abschnitten ohne eines.", ReplayBalance.of(imagined).weakness().orElseThrow());
    }

    @Test void resultsFromBeforeTheAnswerWasKeptSayNothingAboutIt() {
        ReplayRecord old = new ReplayRecord(ReplayExercise.TREND, 1, Instant.EPOCH, "DEMO", "Demo", Courses.FIRST,
                trend(ReplayChoice.UP, ReplayChoice.DOWN).result());
        assertTrue(ReplayBalance.of(times(10, old)).weakness().isEmpty());
    }

    @Test void stopsTooCloseOrTooFarAwayAreToldAndNotPraisedBesides() {
        ReplayBalance close = ReplayBalance.of(times(8, placed(0.6, true)));
        assertEquals("Deine Stopps liegen oft zu nah am Kurs: 8 von 8 näher, als die Aktie an einem gewöhnlichen Tag schwankt.", close.weakness().orElseThrow());
        assertEquals(ReplayExercise.STOP, close.practise().orElseThrow());
        assertTrue(close.strength().isEmpty(), "praise for the same stops: " + close.strength());
        assertEquals("Deine Stopps liegen oft zu weit weg: 5 von 8 mehr als drei übliche Tagesschwankungen unter dem Kauf.",
                ReplayBalance.of(Stream.concat(times(5, placed(4, false)).stream(), times(3, placed(2, true)).stream()).toList()).weakness().orElseThrow());
        assertEquals("Deine Stopps sitzen: 8 von 8 hielten oder sparten dir Geld.", ReplayBalance.of(times(8, placed(2, true))).strength().orElseThrow());
    }

    @Test void whereNothingStandsOutTheComparisonWithKeepingItIsLeft() {
        List<ReplayRecord> records = times(4, bought(3, 40, Ending.LAST_DAY, 0));
        records.addAll(times(4, bought(-7, 40, Ending.LAST_DAY, 0)));
        ReplayBalance balance = ReplayBalance.of(records);
        assertEquals("Einfach kaufen und halten hätte mehr gebracht: +3,0 % je Fall statt −2,0 %.", balance.weakness().orElseThrow());
        assertEquals(ReplayExercise.FALLING_KNIFE, balance.practise().orElseThrow());
        List<ReplayRecord> hasty = times(4, bought(3, 2, Ending.SOLD, 1));
        hasty.addAll(times(4, bought(-3, 2, Ending.SOLD, -1)));
        assertEquals("Einfach kaufen und halten hätte mehr gebracht: +3,0 % je Fall statt 0,0 %. Verkauft hast du im Schnitt schon nach 2 Tagen.",
                ReplayBalance.of(hasty).weakness().orElseThrow());
    }

    @Test void onlyTheLatestCasesTellWhatSomebodyIsLikeNow() {
        List<ReplayRecord> records = times(40, trend(ReplayChoice.UP, ReplayChoice.SIDEWAYS));
        records.addAll(times(ReplayBalance.LATELY, trend(ReplayChoice.SIDEWAYS, ReplayChoice.SIDEWAYS)));
        ReplayBalance balance = ReplayBalance.of(records);
        assertEquals(140, balance.cases());
        assertTrue(balance.weakness().isEmpty(), "that was long ago: " + balance.weakness());
        assertEquals("Du erkennst, wenn es keinen Trend gibt: 100 von 100.", balance.strength().orElseThrow());
    }

    @Test void stopsThatSaveMoneyAreAStrengthAndTightOnesAWeakness() {
        List<ReplayRecord> saved = new ArrayList<>(), tight = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            saved.add(bought(-6, 3, Ending.STOPPED, -8));
            tight.add(bought(-3, 1, Ending.STOPPED, 9));
        }
        assertEquals("Deine Stopps sparen dir Geld: Nach 6 von 6 fiel der Kurs weiter.", ReplayBalance.of(saved).strength().orElseThrow());
        assertTrue(ReplayBalance.of(tight).weakness().orElseThrow().startsWith("Deine Stopps sitzen oft zu eng: Nach 6 von 6"));
    }

    @Test void missedChancesAndGoodRestraintAreTold() {
        assertTrue(ReplayBalance.of(List.of(left(12), left(9), left(14), left(-3), left(8))).weakness().orElseThrow()
                .startsWith("Du lässt gute Gelegenheiten aus: 4 von 5"));
        assertEquals("Du lässt die richtigen Aktien liegen: 4 von 5 brachten danach nichts.",
                ReplayBalance.of(List.of(left(-12), left(-9), left(-14), left(3), left(-8))).strength().orElseThrow());
    }

    @Test void theFiguresOfOneExerciseLeaveTheOthersOut() {
        List<ReplayRecord> records = List.of(bought(10, 5, Ending.TARGET, 0), left(-5));
        assertEquals(1, ReplayBalance.of(records, ReplayExercise.BREAKOUT).cases());
        assertEquals(5, ReplayBalance.of(records).mean(), 1e-9);
    }
}
