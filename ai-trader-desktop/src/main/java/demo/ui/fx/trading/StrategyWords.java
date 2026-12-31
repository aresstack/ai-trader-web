package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import com.aresstack.aitrader.domain.trading.strategy.TryOut;
import com.aresstack.aitrader.domain.trading.strategy.TryOutFigures;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** What the check of the strategies says, in sentences a beginner understands. */
final class StrategyWords {
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY);
    private static final DateTimeFormatter LONG = DateTimeFormatter.ofPattern("dd.MM.yy", Locale.GERMANY);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMANY);

    private static final Map<String, String> MARKS = Map.ofEntries(
            Map.entry("atr", "Übliche Tagesschwankung"), Map.entry("breakoutClose", "Schluss über dem alten Hoch"),
            Map.entry("daysToValuation", "Tage bis zum Verfall"), Map.entry("entryPrice", "Kaufkurs"), Map.entry("entryReference", "Einstieg"),
            Map.entry("exitReference", "Ausstieg"), Map.entry("firstHigh", "Erstes Hoch"), Map.entry("secondHigh", "Zweites Hoch"),
            Map.entry("fractionPercent", "Verkaufter Anteil in %"), Map.entry("highestClose", "Höchster Schluss"), Map.entry("loss", "Verlust"),
            Map.entry("low", "Tief"), Map.entry("lowerBand", "Unterer Rand"), Map.entry("maxLoss", "Höchstverlust"), Map.entry("middleBand", "Mitte"),
            Map.entry("missedMovePercent", "Verpasster Anstieg in %"), Map.entry("moveBeforeEntryPercent", "Anstieg vor dem Kauf in %"),
            Map.entry("neckline", "Tief zwischen den Hochs"), Map.entry("referenceHigh", "Hoch, das überschritten werden muss"),
            Map.entry("requiredPrice", "Nötiger Kurs"), Map.entry("resistance", "Altes Hoch"), Map.entry("retestLow", "Tief beim Rücklauf"),
            Map.entry("rsi", "RSI"), Map.entry("sessionHigh", "Tageshoch"), Map.entry("stake", "Einsatz"), Map.entry("stopPrice", "Stopp"),
            Map.entry("swingLow", "Letztes Tief"), Map.entry("targetPrice", "Ziel"), Map.entry("trailLevel", "Mitwandernder Stopp"),
            Map.entry("trigger", "Auslöser"));

    private StrategyWords() {
    }

    /** The marks a rule goes by, under names a reader knows; marks without a name are the rule's own business. */
    static String marks(Map<String, BigDecimal> levels) {
        if (levels == null) return "";
        return levels.entrySet().stream().filter(entry -> MARKS.containsKey(entry.getKey()))
                .map(entry -> MARKS.get(entry.getKey()) + " " + TradingText.price(entry.getValue())).collect(Collectors.joining(", "));
    }

    /** What a buying strategy says at the moment, short enough for a table. */
    static String now(StrategyTrial trial) {
        return switch (trial.state()) {
            case BUY -> "Kaufsignal";
            case SELL -> "Ausstieg";
            case HOLD -> "hält";
            case WAIT -> "wartet";
            case NOT_CHECKED -> "";
        };
    }

    /** The same as a sentence, for a tooltip and for the detail. */
    static String nowSentence(StrategyTrial trial, LocalDate today, ZoneId zone) {
        return switch (trial.state()) {
            case BUY -> "Kaufsignal vom " + day(trial.since(), today, zone) + " bei " + TradingText.price(trial.price()) + "."
                    + (trial.reason().isBlank() ? "" : " " + trial.reason());
            case SELL -> "Seit dem " + day(trial.since(), today, zone) + " gilt der Ausstieg, gekauft war vorher.";
            case HOLD -> "Hätte am " + day(trial.since(), today, zone) + " gekauft und hält noch.";
            case WAIT -> "Im Moment kein Kaufsignal.";
            case NOT_CHECKED -> trial.note();
        };
    }

    /**
     * The answer the window opens with: what says to buy now, and whether that is worth anything here. A signal of a
     * strategy that did worse than holding is told, but not as one to follow.
     */
    static String verdict(StrategyReview review) {
        if (!review.complete()) return review.findings().isEmpty() ? "Noch nicht geprüft." : review.findings().get(0).message();
        List<StrategyTrial> convincing = review.convincing();
        if (!convincing.isEmpty()) {
            int more = convincing.size() - 1;
            return "Kaufsignal: " + convincing.get(0).strategy().name() + (more == 0 ? "" : " und " + (more == 1 ? "ein weiteres" : more + " weitere"));
        }
        int buying = review.buying().size();
        long proven = review.trials().stream().filter(review::proven).count();
        if (review.trials().stream().noneMatch(review::better)) {
            return buying == 0 ? "Halten war hier besser als jede Strategie"
                    : (buying == 1 ? "Eine meldet" : buying + " melden") + " Kauf, Halten war aber besser als jede Strategie";
        }
        if (buying > 0) return buying == 1 ? "Eine Strategie meldet Kauf, hat sich hier aber nicht bewährt" : buying + " Strategien melden Kauf, keine hat sich hier bewährt";
        return "Kein Kaufsignal, " + (proven == 0 ? "keine Strategie hat" : proven == 1 ? "eine Strategie hat" : proven + " Strategien haben") + " sich hier bewährt";
    }

    /** What it takes for a signal to be named first. */
    static String provenMeans(StrategyReview review) {
        return "Bewährt heißt: in " + period(review) + " nach Kosten besser als Halten, und zwar in beiden Hälften dieser Zeit, mit mindestens "
                + StrategyTrial.FEW + " abgeschlossenen Käufen. Sonst sieht unter so vielen Strategien immer eine nur durch Zufall gut aus.";
    }

    /** Why what a strategy says is not worth much here; empty when it has proven itself or was never checked. */
    static String doubt(StrategyTrial trial, StrategyReview review) {
        if (!review.complete() || !trial.checked() || review.proven(trial)) return "";
        String why;
        if (trial.closed() == 0) why = "Es gab noch keinen abgeschlossenen Kauf.";
        else if (trial.result() <= review.hold()) why = "Halten brachte mehr.";
        else if (!trial.enough()) why = "Es gab erst " + (trial.closed() == 1 ? "einen abgeschlossenen Kauf" : trial.closed() + " abgeschlossene Käufe") + ", das kann Zufall sein.";
        else why = "Besser als Halten war sie nur in einer Hälfte der Zeit.";
        return "Bewährt hat sie sich hier nicht: " + why;
    }

    /** The judgement about a strategy in a few words; empty when nothing was checked. */
    static String judgement(StrategyTrial trial, StrategyReview review) {
        if (!review.complete() || !trial.checked()) return "";
        if (trial.trades().isEmpty()) return "Hat hier nie gekauft";
        if (review.proven(trial)) return "Hat sich hier bewährt";
        if (trial.result() <= review.hold()) return "Halten brachte hier mehr";
        return trial.enough() ? "War hier nur zeitweise besser als Halten" : "Zu selten gekauft, um es zu beurteilen";
    }

    /**
     * The judgement about a strategy that was tried out with rules of the user. With warrants the share decides, so that
     * a rising price with a lever does not pass for a good strategy.
     *
     * @param index whether an index lies behind the warrants instead of a share
     */
    static String judgement(TryOut tryOut, boolean index) {
        StrategyTrial bought = tryOut.trial().orElseThrow();
        if (!tryOut.warrant() || bought.trades().isEmpty()) return judgement(bought, tryOut.review());
        String with = index ? "Mit dem Index" : "Mit der Aktie";
        if (tryOut.proven()) return bought.result() > 0 ? judgement(tryOut.share(), tryOut.review()) : with + " bewährt, mit Scheinen nicht";
        return tryOut.share().result() <= tryOut.review().hold() ? with + " selbst brachte Halten mehr" : judgement(tryOut.share(), tryOut.review());
    }

    /** The answer for the selling strategies. */
    static String sellVerdict(List<String> selling) {
        if (selling.isEmpty()) return "Gerade kein Verkaufssignal";
        int more = selling.size() - 1;
        return "Verkaufssignal: " + selling.get(0) + (more == 0 ? "" : " und " + (more == 1 ? "ein weiteres" : more + " weitere"));
    }

    /**
     * What the judgement rests on: how many purchases in which time, and how it went on the way.
     *
     * @param usual how a purchase usually went; empty with too few that went well
     */
    static String summary(StrategyTrial trial, StrategyReview review, Optional<TypicalTrade> usual) {
        if (!trial.checked() || !review.complete()) return trial.note();
        if (trial.trades().isEmpty()) return "In " + period(review) + " kein einziges Mal gekauft.";
        int bought = trial.trades().size();
        StringBuilder text = new StringBuilder(bought == 1 ? "Ein Kauf" : bought + " Käufe").append(" in ").append(period(review));
        if (trial.enough() && trial.result() > review.hold()) {
            boolean first = trial.halves().first() > 0, second = trial.halves().second() > 0;
            if (first && second) text.append(", in beiden Hälften dieser Zeit besser als Halten");
            else if (first || second) text.append(", besser als Halten aber ").append(first ? "nur bis " : "erst seit ").append(month(review.middle()));
        }
        text.append(". Gekauft war an ").append(TradingText.wholePercent(trial.invested())).append(" der Tage, größter Rückschlag unterwegs ")
                .append(TradingText.wholePercent(trial.setback())).append(", beim Halten ").append(TradingText.wholePercent(review.holdSetback())).append('.');
        usual.ifPresent(way -> text.append(" Käufe, die aufgingen, brachten meist ").append(share(way.rise())).append(" und lagen unterwegs selten mehr als ")
                .append(share(way.dip())).append(" zurück. Gehalten wurde meist ").append(way.days() == 1 ? "einen Börsentag." : way.days() + " Börsentage."));
        return text.toString();
    }

    /** What a purchase usually brought and cost, in euro. */
    static String inMoney(StrategyTrial trial, TryOutFigures figures) {
        if (trial.trades().isEmpty()) return "In dieser Zeit kein einziges Mal gekauft.";
        List<String> said = new ArrayList<>();
        String gain = TradingText.aboutEuro(rounded(figures.gain())), loss = TradingText.aboutEuro(rounded(figures.loss()));
        if (figures.gain() > 0 && figures.loss() < 0) said.add("Ein Gewinn brachte im Schnitt " + gain + ", ein Verlust kostete " + loss + ".");
        else if (figures.gain() > 0) said.add("Jeder abgeschlossene Kauf ging auf und brachte im Schnitt " + gain + ".");
        else if (figures.loss() < 0) said.add("Kein abgeschlossener Kauf ging auf, im Schnitt kostete einer " + loss + ".");
        if (figures.duration() > 0) {
            long days = Math.max(1, Math.round(figures.duration()));
            said.add("Gehalten wurde im Schnitt " + (days == 1 ? "einen Tag." : days + " Tage."));
        }
        if (figures.setback() >= 1) said.add("Unterwegs waren einmal " + TradingText.aboutEuro(rounded(figures.setback())) + " wieder weg.");
        if (trial.open().isPresent()) said.add(trial.closed() == 0 ? "Der erste Kauf läuft noch." : "Der letzte Kauf läuft noch.");
        return String.join(" ", said);
    }

    private static BigDecimal rounded(double euro) {
        return BigDecimal.valueOf(Math.rint(euro));
    }

    private static String share(double part) {
        double percent = part * 100;
        return percent < 9.95 ? TradingText.number(BigDecimal.valueOf(percent), 1) + " %" : TradingText.wholePercent(percent);
    }

    /** The reason of a signal for a narrow column: of a pattern its name is enough. */
    static String inShort(String reason) {
        String said = " erkannt.";
        return reason.endsWith(said) ? reason.substring(0, reason.length() - said.length()) : reason;
    }

    /** "5 Jahren", or since when there are prices if that is shorter. */
    static String period(StrategyReview review) {
        Period length = Period.between(review.from(), review.to().plusDays(12));
        int years = length.getYears();
        if (years == 1) return "einem Jahr";
        if (years > 1 && length.getMonths() < 2) return years + " Jahren";
        int months = (int) length.toTotalMonths();
        return years > 1 ? years + " Jahren und " + length.getMonths() + " Monaten" : months == 1 ? "einem Monat" : Math.max(1, months) + " Monaten";
    }

    /** "7 von 12"; empty without a finished purchase. */
    static String won(StrategyTrial trial) {
        return trial.closed() == 0 ? "" : trial.won() + " von " + trial.closed();
    }

    /** The last time a strategy said to sell. */
    static String lastSell(StrategySignal signal, LocalDate today, ZoneId zone) {
        return "zuletzt " + day(signal.confirmedAt(), today, zone);
    }

    /** Day and month, with the year when it is not this one. */
    static String day(Instant moment, LocalDate today, ZoneId zone) {
        if (moment == null) return TradingText.MISSING;
        LocalDate day = LocalDate.ofInstant(moment, zone);
        return (day.getYear() == today.getYear() ? SHORT : LONG).format(day);
    }

    static String longDay(Instant moment, ZoneId zone) {
        return moment == null ? TradingText.MISSING : LONG.format(LocalDate.ofInstant(moment, zone));
    }

    static String month(LocalDate day) {
        return MONTH.format(day);
    }
}
