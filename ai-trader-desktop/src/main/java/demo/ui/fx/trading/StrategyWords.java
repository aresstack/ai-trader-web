package demo.ui.fx.trading;

import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** What the check of the strategies says, in sentences a beginner understands. */
final class StrategyWords {
    /** Fewer finished purchases than this prove nothing. */
    static final int FEW = 10;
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
            case BUY -> "Kaufsignal vom " + day(trial.since(), today, zone) + " bei " + TradingText.price(trial.price()) + ".";
            case SELL -> "Seit dem " + day(trial.since(), today, zone) + " gilt der Ausstieg, gekauft war vorher.";
            case HOLD -> "Hätte am " + day(trial.since(), today, zone) + " gekauft und hält noch.";
            case WAIT -> "Im Moment kein Kaufsignal.";
            case NOT_CHECKED -> trial.note();
        };
    }

    /** The answer the window opens with. */
    static String verdict(StrategyReview review) {
        if (!review.complete()) return review.findings().isEmpty() ? "Noch nicht geprüft." : review.findings().get(0).message();
        List<StrategyTrial> buying = review.buying();
        if (buying.isEmpty()) return "Gerade kein Kaufsignal";
        String first = "Kaufsignal: " + buying.get(0).strategy().name();
        int more = buying.size() - 1;
        return more == 0 ? first : first + " und " + (more == 1 ? "ein weiteres" : more + " weitere");
    }

    /** The answer for the selling strategies. */
    static String sellVerdict(List<String> selling) {
        if (selling.isEmpty()) return "Gerade kein Verkaufssignal";
        int more = selling.size() - 1;
        return "Verkaufssignal: " + selling.get(0) + (more == 0 ? "" : " und " + (more == 1 ? "ein weiteres" : more + " weitere"));
    }

    /** How the strategy did against simply holding, in two to four short sentences. */
    static String summary(StrategyTrial trial, StrategyReview review) {
        if (!trial.checked() || !review.complete()) return trial.note();
        if (trial.trades().isEmpty()) return "In " + period(review) + " kein einziges Mal gekauft.";
        StringBuilder text = new StringBuilder(trial.result() > review.hold() ? "Besser als Halten. " : "Halten brachte mehr. ");
        int bought = trial.trades().size();
        text.append(bought == 1 ? "Ein Kauf" : bought + " Käufe").append(" in ").append(period(review)).append(", gekauft war an ")
                .append(TradingText.wholePercent(trial.invested())).append(" der Tage. Größter Rückschlag unterwegs ")
                .append(TradingText.wholePercent(trial.setback())).append(", beim Halten ").append(TradingText.wholePercent(review.holdSetback())).append('.');
        if (trial.closed() < FEW) text.append(" Das sind zu wenige Käufe für ein sicheres Urteil.");
        return text.toString();
    }

    /** How the signal did at all measured shares, not only at this one: "Bei allen Aktien: Nach 10 Tagen in 54 % höher …". */
    static String everywhere(EvidenceReport report) {
        Outcome outcome = report.headline();
        return "Bei allen Aktien: " + EvidenceText.brief(report, outcome) + "." + (outcome.enough() ? " " + EvidenceText.verdict(report, outcome) : "");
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
