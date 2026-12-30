package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trading.strategy.ReviewCosts;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The answer above the list: a signal is praised only where the strategy has proven itself at the security. */
class StrategyWordsTest {
    private static final Instant START = Instant.parse("2021-03-01T15:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    @Test void theAnswerNamesTheBestProvenSignal() {
        assertEquals("Kaufsignal: Strategie b", StrategyWords.verdict(review(50, trial("a", 40, 20), trial("b", 12, 70))));
        assertEquals("Kaufsignal: Strategie b und ein weiteres", StrategyWords.verdict(review(50, trial("a", 12, 60), trial("b", 12, 70))));
        assertEquals("Kaufsignal: Strategie c und 2 weitere", StrategyWords.verdict(review(50, trial("a", 12, 60), trial("b", 12, 70), trial("c", 12, 80))));
    }

    @Test void signalsThatWereWorthNothingHereAreNotRecommended() {
        assertEquals("Eine Strategie meldet Kauf, hat sich hier aber nicht bewährt", StrategyWords.verdict(review(50, trial("a", 4, 90))));
        assertEquals("3 Strategien melden Kauf, keine hat sich hier bewährt", StrategyWords.verdict(review(50, trial("a", 40, 20), trial("b", 40, 10), trial("c", 4, 90))));
        assertEquals("Bewährt heißt: in 5 Jahren nach Kosten besser als Halten, und zwar in beiden Hälften dieser Zeit, mit mindestens 10 abgeschlossenen Käufen."
                + " Sonst sieht unter so vielen Strategien immer eine nur durch Zufall gut aus.", StrategyWords.provenMeans(review(50)));
    }

    @Test void itSaysWhenHoldingWasBetterThanEveryStrategy() {
        assertEquals("2 melden Kauf, Halten war aber besser als jede Strategie", StrategyWords.verdict(review(50, trial("a", 40, 20), trial("b", 40, 10))));
        assertEquals("Eine meldet Kauf, Halten war aber besser als jede Strategie", StrategyWords.verdict(review(50, trial("a", 40, 20))));
        assertEquals("Halten war hier besser als jede Strategie", StrategyWords.verdict(review(50, waiting(40, 20))));
        assertEquals("Kein Kaufsignal, eine Strategie hat sich hier bewährt", StrategyWords.verdict(review(50, waiting(40, 90))));
        assertEquals("Kein Kaufsignal, 2 Strategien haben sich hier bewährt", StrategyWords.verdict(review(50, waiting(40, 90), waiting(12, 80))));
        assertEquals("Kein Kaufsignal, keine Strategie hat sich hier bewährt", StrategyWords.verdict(review(50, waiting(3, 90))));
    }

    @Test void theJudgementSaysWhatItRestsOn() {
        assertEquals("Hat sich hier bewährt", judgement(trial("a", 12, 60)));
        assertEquals("Halten brachte hier mehr", judgement(trial("a", 12, 20)));
        assertEquals("Zu selten gekauft, um es zu beurteilen", judgement(trial("a", 4, 60)));
        assertEquals("Hat hier nie gekauft", judgement(trial("a", 0, 0)));
        StrategyTrial early = trial("a", 12, 60, StrategyTrial.State.BUY, new StrategyTrial.Halves(20, -4));
        assertEquals("War hier nur zeitweise besser als Halten", judgement(early));

        assertEquals("12 Käufe in 5 Jahren, in beiden Hälften dieser Zeit besser als Halten. Gekauft war an 50 % der Tage, größter Rückschlag unterwegs 10 %, beim Halten 20 %."
                + " Käufe, die aufgingen, brachten meist 6,1 % und lagen unterwegs selten mehr als 3,8 % zurück. Gehalten wurde meist 12 Börsentage.",
                plain(StrategyWords.summary(trial("a", 12, 60), review(50), Optional.of(new TypicalTrade(7, 12, 0.061, 0.038)))));
        assertTrue(plain(StrategyWords.summary(early, review(50), Optional.empty())).startsWith("12 Käufe in 5 Jahren, besser als Halten aber nur bis August 2023. "));
    }

    @Test void theLineSaysWhyASignalIsNotWorthMuch() {
        assertEquals("", doubt(trial("a", 12, 60)));
        assertEquals("Bewährt hat sie sich hier nicht: Halten brachte mehr.", doubt(trial("a", 12, 20)));
        assertEquals("Bewährt hat sie sich hier nicht: Es gab erst 4 abgeschlossene Käufe, das kann Zufall sein.", doubt(trial("a", 4, 60)));
        assertEquals("Bewährt hat sie sich hier nicht: Es gab erst einen abgeschlossenen Kauf, das kann Zufall sein.", doubt(trial("a", 1, 60)));
        assertEquals("Bewährt hat sie sich hier nicht: Es gab noch keinen abgeschlossenen Kauf.", doubt(trial("a", 0, 60)));
        assertEquals("Bewährt hat sie sich hier nicht: Besser als Halten war sie nur in einer Hälfte der Zeit.",
                doubt(trial("a", 12, 60, StrategyTrial.State.BUY, new StrategyTrial.Halves(-1, 30))));

        StrategyTrial weak = trial("a", 12, 20), good = trial("b", 12, 60), rare = trial("c", 4, 90);
        StrategyRow row = StrategyRow.buy(weak.strategy(), review(50, weak), TODAY, ZoneOffset.UTC);
        assertTrue(row.signal());
        assertFalse(row.convincing() || row.rare());
        assertTrue(StrategyRow.buy(good.strategy(), review(50, good), TODAY, ZoneOffset.UTC).convincing());
        assertTrue(StrategyRow.buy(rare.strategy(), review(50, rare), TODAY, ZoneOffset.UTC).rare());
        assertFalse(StrategyRow.hold(review(50)).proven() || StrategyRow.hold(review(50)).rare());
    }

    private static String plain(String text) {
        return text.replace('\u00a0', ' ');
    }

    private static String judgement(StrategyTrial trial) {
        return StrategyWords.judgement(trial, review(50, trial));
    }

    private static StrategyTrial waiting(int finished, double result) {
        return trial("w" + finished, finished, result, StrategyTrial.State.WAIT, new StrategyTrial.Halves(5, 5));
    }

    private static String doubt(StrategyTrial trial) {
        return StrategyWords.doubt(trial, review(50, trial));
    }

    private static StrategyReview review(double hold, StrategyTrial... trials) {
        return new StrategyReview(LocalDate.of(2021, 3, 1), LocalDate.of(2026, 2, 27), hold, 20, ReviewCosts.NONE, List.of(trials), Map.of(), List.of());
    }

    /** A strategy that says to buy now, with so many finished purchases behind it. */
    private static StrategyTrial trial(String id, int finished, double result) {
        return trial(id, finished, result, StrategyTrial.State.BUY, new StrategyTrial.Halves(5, 5));
    }

    private static StrategyTrial trial(String id, int finished, double result, StrategyTrial.State state, StrategyTrial.Halves halves) {
        List<ReviewTrade> trades = IntStream.range(0, finished).mapToObj(at -> {
            Instant day = START.plus(Duration.ofDays(20L * at));
            return new ReviewTrade(day, day.plus(Duration.ofDays(1)), BigDecimal.TEN, day.plus(Duration.ofDays(9)), BigDecimal.valueOf(11), 1, "", "");
        }).toList();
        StrategyDefinition strategy = new StrategyDefinition(id, "Strategie " + id, StrategyDefinition.Kind.ENTRY, 1, "", "", "", List.of(), List.of(), List.of());
        return new StrategyTrial(strategy, new StrategySpec(id, 1, Map.of(), AggregationPeriod.ONE_DAY, null), state,
                Instant.parse("2026-02-27T21:00:00Z"), BigDecimal.TEN, "", "", "nach zehn Tagen", trades, result, 10, 50, halves);
    }
}
