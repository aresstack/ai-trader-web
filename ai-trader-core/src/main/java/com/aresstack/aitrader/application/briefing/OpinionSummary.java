package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * What others think of a share: the analysts' price targets next to today's price, their advice, and what
 * the people who run the company do with their own money.
 *
 * @param targets  lowest, average and highest price target; null when nobody named one
 * @param advice   how many advise what; null without any advice
 * @param latest   the newest single call; null when the source lists none
 * @param insiders trades of the insiders; null when the source knows none for this company
 */
public record OpinionSummary(Targets targets, Advice advice, Call latest, Insiders insiders) {
    /** Older calls describe another company at another price. */
    private static final int CALL_MONTHS = 12;
    public static final int INSIDER_MONTHS = 6;

    /** @param currency currency of the targets */
    public record Targets(BigDecimal low, BigDecimal average, BigDecimal high, String currency) {
        /** How far the average target is from a price, in percent of the price; empty for another currency. */
        public OptionalDouble distance(BigDecimal price, String priceCurrency) {
            if (price == null || average == null || !sameCurrency(priceCurrency)) return OptionalDouble.empty();
            return SessionMove.percent(price, average);
        }

        public boolean sameCurrency(String other) {
            return currency.isBlank() || other == null || other.isBlank() || currency.equalsIgnoreCase(other);
        }
    }

    public record Advice(int buy, int hold, int sell) {
        public int total() {
            return buy + hold + sell;
        }

        /** The advice in one line, e.g. "12 von 18 raten zum Kauf". */
        public String text() {
            int most = Math.max(buy, Math.max(hold, sell));
            if (most == 0) return "";
            String verb = most == buy ? " zum Kauf" : most == hold ? " zum Halten" : " zum Verkauf";
            if (total() == 1) return "Ein Analyst rät" + verb;
            return most == total() ? "Alle " + total() + " raten" + verb : most + " von " + total() + (most == 1 ? " rät" : " raten") + verb;
        }
    }

    /** @param change direction of the change against the call before: 1 up, -1 down, 0 unchanged or unknown */
    public record Call(String house, LocalDate date, AnalystRating.Recommendation recommendation, String wording, int change,
                       BigDecimal target, String currency) {
        /** The call in a sentence, e.g. "Demo Bank stuft auf Halten herab, Kursziel 110,00 $". */
        public String text() {
            String advice = switch (recommendation) {
                case BUY -> "Kaufen";
                case HOLD -> "Halten";
                case SELL -> "Verkaufen";
                case OTHER -> wording;
            };
            String who = house.isBlank() ? "Ein Analyst" : house;
            String text = advice.isBlank() ? who + " äußert sich" : change > 0 ? who + " stuft auf " + advice + " hoch"
                    : change < 0 ? who + " stuft auf " + advice + " herab" : who + ": " + advice;
            return target == null ? text : text + ", Kursziel " + BriefingText.price(target, currency);
        }
    }

    /**
     * Executed trades of insiders on their own account.
     *
     * @param bought sum of the purchases; null when no purchase states a value
     * @param sold   sum of the sales; null when no sale states a value
     */
    public record Insiders(int buyers, int sellers, BigDecimal bought, BigDecimal sold, String currency, int months) {
        public String text() {
            if (buyers == 0 && sellers == 0) return "Keine Insidergeschäfte in " + months + " Monaten";
            if (sellers == 0) return (buyers == 1 ? "Ein Insider hat" : buyers + " Insider haben") + " gekauft" + sum(bought);
            if (buyers == 0) return (sellers == 1 ? "Ein Insider hat" : sellers + " Insider haben") + " verkauft" + sum(sold);
            return "Insider: " + buyers + " gekauft" + sum(bought) + ", " + sellers + " verkauft" + sum(sold);
        }

        private String sum(BigDecimal value) {
            return value == null || value.signum() == 0 ? "" : " (" + BriefingText.money(value, currency) + ")";
        }
    }

    public static OpinionSummary of(AnalystOpinions opinions, List<InsiderRecord> insiderRecords, LocalDate today) {
        return of(opinions, insiderRecords, today, CurrencyRates.none());
    }

    /** @param rates for single calls that name their price targets in several currencies */
    static OpinionSummary of(AnalystOpinions opinions, List<InsiderRecord> insiderRecords, LocalDate today, CurrencyRates rates) {
        AnalystConsensus consensus = null;
        Call latest = null;
        if (opinions != null) {
            List<AnalystRating> recent = opinions.ratings().stream()
                    .filter(rating -> rating.date() == null || !rating.date().isBefore(today.minusMonths(CALL_MONTHS))).toList();
            consensus = opinions.provider().orElseGet(() -> recent.isEmpty() ? null : AnalystConsensus.derive(recent, rates::convert));
            latest = recent.stream().filter(rating -> rating.date() != null).max(Comparator.comparing(AnalystRating::date)).map(OpinionSummary::call).orElse(null);
        }
        return new OpinionSummary(targets(consensus), advice(consensus), latest, insiders(insiderRecords, today));
    }

    public static Call call(AnalystRating rating) {
        // A headline often says which way the call went without naming the one before.
        int change = switch (rating.ratingTrend()) {
            case UP -> 1;
            case DOWN -> -1;
            case SAME, NEW, UNKNOWN -> 0;
        };
        return new Call(rating.house(), rating.date(), rating.recommendation(), rating.rawRecommendation(), change, rating.targetPrice(), rating.currency());
    }

    private static Targets targets(AnalystConsensus consensus) {
        if (consensus == null || consensus.averageTarget() == null && consensus.highTarget() == null && consensus.lowTarget() == null) return null;
        BigDecimal average = Optional.ofNullable(consensus.averageTarget()).orElseGet(() -> consensus.highTarget() == null ? consensus.lowTarget()
                : consensus.lowTarget() == null ? consensus.highTarget() : consensus.lowTarget().add(consensus.highTarget()).divide(BigDecimal.valueOf(2)));
        return new Targets(Optional.ofNullable(consensus.lowTarget()).orElse(average), average, Optional.ofNullable(consensus.highTarget()).orElse(average),
                consensus.currency());
    }

    private static Advice advice(AnalystConsensus consensus) {
        return consensus == null || consensus.total() == 0 ? null : new Advice(consensus.buy(), consensus.hold(), consensus.sell());
    }

    private static Insiders insiders(List<InsiderRecord> records, LocalDate today) {
        if (records == null) return null;
        Set<String> buyers = new HashSet<>();
        Set<String> sellers = new HashSet<>();
        BigDecimal bought = null;
        BigDecimal sold = null;
        String currency = "";
        LocalDate from = today.minusMonths(INSIDER_MONTHS);
        for (InsiderRecord entry : records) {
            InsiderTransaction trade = entry.current();
            if (!trade.type().executedTrade() || trade.derivative() || trade.transactionDate() == null || trade.transactionDate().isBefore(from)) continue;
            if (currency.isEmpty()) currency = trade.currency();
            boolean counted = trade.value() != null && trade.currency().equalsIgnoreCase(currency);
            switch (trade.type()) {
                case PURCHASE -> {
                    buyers.add(trade.personKey());
                    if (counted) bought = bought == null ? trade.value() : bought.add(trade.value());
                }
                case SALE -> {
                    sellers.add(trade.personKey());
                    if (counted) sold = sold == null ? trade.value() : sold.add(trade.value());
                }
                default -> { }
            }
        }
        return new Insiders(buyers.size(), sellers.size(), bought, sold, currency, INSIDER_MONTHS);
    }

    public boolean isEmpty() {
        return targets == null && advice == null && latest == null && (insiders == null || insiders.buyers() + insiders.sellers() == 0);
    }
}
