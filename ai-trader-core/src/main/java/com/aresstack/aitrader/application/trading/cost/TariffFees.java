package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Select the rule of one tariff for one order and price it. A fee is stated only when exactly one
 * answer is possible: an unverified tariff, no rule in force, contradicting rules or a missing
 * fact the answer depends on all yield an unknown fee, never a free one.
 */
public final class TariffFees {
    /** A volume threshold with the way the order volume compares with it. */
    public record Threshold(BigDecimal volume, VolumeOperator operator) {
    }

    private enum Match { YES, MAYBE, NO }

    private record Candidate(FeeRule rule, Match match) {
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final int ENDING_SOON_DAYS = 31;

    private final FeeTariff tariff;

    public TariffFees(FeeTariff tariff) {
        this.tariff = tariff == null ? FeeTariff.none() : tariff;
    }

    public FeeTariff tariff() {
        return tariff;
    }

    public FeeQuote quote(FeeRequest request) {
        if (tariff.isEmpty()) return FeeQuote.unknown(tariff.version(), "Kein Tarif hinterlegt; Gebühr unbekannt.");
        if (!tariff.verified()) {
            return FeeQuote.unknown(tariff.version(), "Tarif nicht geprüft; Gebühr unbekannt. Kosteninformation des Brokers abgleichen.");
        }
        LocalDate day = day(request);
        List<Candidate> inForce = inForce(request);
        if (inForce.isEmpty()) {
            boolean other = tariff.rules().stream().anyMatch(rule -> match(rule, request) != Match.NO);
            return FeeQuote.unknown(tariff.version(), other
                    ? "Am " + DAY.format(day) + " gilt keine Tarifregel (Aktion abgelaufen oder noch nicht begonnen); Gebühr unbekannt."
                    : "Keine Tarifregel passt zu dieser Order; Gebühr unbekannt.");
        }
        BigDecimal volume = request.volume().amount();
        List<Candidate> applicable = inForce.stream().filter(candidate -> candidate.rule().volumeMatches(volume)).toList();
        if (applicable.isEmpty()) {
            return FeeQuote.unknown(tariff.version(), "Keine Tarifregel deckt dieses Ordervolumen ab; Gebühr unbekannt.");
        }
        Comparator<Candidate> rank = Comparator.comparing((Candidate candidate) -> specificity(candidate.rule()))
                .thenComparing(candidate -> candidate.rule().minVolume() == null ? 0 : 1)
                .thenComparing(candidate -> candidate.rule().minVolume() == null ? BigDecimal.ZERO : candidate.rule().minVolume());
        Optional<Candidate> certain = applicable.stream().filter(candidate -> candidate.match() == Match.YES).max(rank);
        if (certain.isEmpty()) {
            return FeeQuote.unknown(tariff.version(), "Angaben zur Order fehlen (Handelsplatz, Emittent, Produktgruppe oder Orderart); Gebühr unbekannt.");
        }
        Candidate best = certain.get();
        List<Candidate> rivals = applicable.stream().filter(candidate -> candidate != best && rank.compare(candidate, best) >= 0).toList();
        for (Candidate rival : rivals) {
            if (!sameCharge(rival.rule(), best.rule(), volume)) {
                return FeeQuote.unknown(tariff.version(), rival.match() == Match.MAYBE
                        ? "Ob Regel " + rival.rule().id() + " gilt, ist ohne weitere Angaben zur Order offen; Gebühr unbekannt."
                        : "Regeln " + best.rule().id() + " und " + rival.rule().id() + " widersprechen sich; Gebühr unbekannt.");
            }
        }
        return price(best.rule(), request, day);
    }

    /** The volume threshold an order of this kind is measured against; empty when the tariff has none. */
    public Optional<Threshold> threshold(FeeRequest request) {
        return inForce(request).stream().map(Candidate::rule).filter(rule -> rule.minVolume() != null)
                .max(Comparator.comparing(TariffFees::specificity).thenComparing(FeeRule::minVolume, Comparator.reverseOrder()))
                .map(rule -> new Threshold(rule.minVolume(), rule.operator()));
    }

    /** Rules that are in force for an order of this kind, whatever its volume. */
    public List<FeeRule> rulesInForce(FeeRequest request) {
        return inForce(request).stream().map(Candidate::rule).toList();
    }

    private List<Candidate> inForce(FeeRequest request) {
        LocalDate day = day(request);
        List<Candidate> result = new ArrayList<>();
        for (FeeRule rule : tariff.rules()) {
            Match match = match(rule, request);
            if (match == Match.NO || !rule.validOn(day)) continue;
            if (!rule.currency().equalsIgnoreCase(request.volume().currency())) continue;
            result.add(new Candidate(rule, match));
        }
        return result;
    }

    private LocalDate day(FeeRequest request) {
        return request.at().atZone(tariff.zone()).toLocalDate();
    }

    private FeeQuote price(FeeRule rule, FeeRequest request, LocalDate day) {
        String currency = request.volume().currency();
        List<Finding> notes = new ArrayList<>();
        BigDecimal fee = rule.feeSchedule().feeFor(base(rule, request.volume().amount())).setScale(2, RoundingMode.HALF_UP);
        BigDecimal thirdParty = rule.thirdPartyCosts();
        if (request.execution() > 1) {
            switch (rule.partialFills()) {
                case ONCE_PER_ORDER -> {
                    fee = BigDecimal.ZERO.setScale(2);
                    if (thirdParty != null) thirdParty = BigDecimal.ZERO;
                    notes.add(Finding.info(CostCodes.PARTIAL_FILL, "Weitere Teilausführung derselben Order: laut Tarif einmal je Order berechnet."));
                }
                case ONCE_PER_DAY -> notes.add(Finding.warning(CostCodes.PARTIAL_FILL,
                        "Teilausführungen werden je Handelstag einmal berechnet; am selben Tag fällt keine weitere Gebühr an."));
                case PER_EXECUTION -> notes.add(Finding.info(CostCodes.PARTIAL_FILL, "Jede Teilausführung wird wie eine eigene Order berechnet."));
                case UNKNOWN -> {
                    return FeeQuote.unknown(tariff.version(), "Der Tarif nennt keine Regel für Teilausführungen; Kosteninformation des Brokers prüfen.");
                }
            }
        }
        if (rule.checkedAt() == null) {
            notes.add(Finding.warning(CostCodes.RULE_UNCHECKED, "Regel " + rule.id() + " wurde noch nie mit der Quelle abgeglichen."));
        }
        if (rule.validTo() != null && ChronoUnit.DAYS.between(day, rule.validTo()) <= ENDING_SOON_DAYS && !continues(rule, request)) {
            notes.add(Finding.info(CostCodes.TARIFF_ENDS, "Regel gilt bis einschließlich " + DAY.format(rule.validTo())
                    + "; eine darüber hinaus offene Order kann anders abgerechnet werden."));
        }
        notes.add(Finding.info(Finding.Codes.FEE_ESTIMATED, "Gebühr aus Tarifregel " + rule.id() + " geschätzt; verbindlich ist die Kosteninformation des Brokers."));
        return new FeeQuote(FeeStatus.ESTIMATED, Optional.of(new Money(fee, currency)),
                thirdParty == null ? Optional.empty() : Optional.of(new Money(thirdParty, currency)), tariff.version(), rule.id(), notes);
    }

    /** Whether a rule with the same criteria takes over on the day after this one ends. */
    private boolean continues(FeeRule rule, FeeRequest request) {
        LocalDate next = rule.validTo().plusDays(1);
        return tariff.rules().stream().anyMatch(other -> other != rule && other.validOn(next) && match(other, request) != Match.NO
                && specificity(other) == specificity(rule) && java.util.Objects.equals(other.minVolume(), rule.minVolume()));
    }

    private static boolean sameCharge(FeeRule left, FeeRule right, BigDecimal volume) {
        boolean fee = left.feeSchedule().feeFor(base(left, volume)).compareTo(right.feeSchedule().feeFor(base(right, volume))) == 0;
        boolean third = left.thirdPartyCosts() == null ? right.thirdPartyCosts() == null
                : right.thirdPartyCosts() != null && left.thirdPartyCosts().compareTo(right.thirdPartyCosts()) == 0;
        return fee && third && left.partialFills() == right.partialFills();
    }

    /** The amount a rule's percentage refers to. */
    private static BigDecimal base(FeeRule rule, BigDecimal volume) {
        return rule.basis() == FeeRule.Basis.NONE ? BigDecimal.ZERO : volume;
    }

    private static int specificity(FeeRule rule) {
        int count = 0;
        if (!rule.broker().isEmpty()) count++;
        if (!rule.depotModel().isEmpty()) count++;
        if (!rule.venue().isEmpty()) count++;
        if (!rule.issuer().isEmpty()) count++;
        if (!rule.productGroup().isEmpty()) count++;
        if (rule.side() != null) count++;
        if (rule.orderType() != null) count++;
        return count;
    }

    private static Match match(FeeRule rule, FeeRequest request) {
        if (rule.side() != null && rule.side() != request.side()) return Match.NO;
        Match result = Match.YES;
        // The tariff is the user's own: an order that names no broker or depot model is one of his.
        Match[] parts = {
                text(rule.broker(), request.broker(), true), text(rule.depotModel(), request.depotModel(), true),
                text(rule.venue(), request.venue(), false), text(rule.issuer(), request.issuer(), false),
                text(rule.productGroup(), request.productGroup(), false),
                rule.orderType() == null ? Match.YES : request.orderType() == null ? Match.MAYBE
                        : rule.orderType() == request.orderType() ? Match.YES : Match.NO};
        for (Match part : parts) {
            if (part == Match.NO) return Match.NO;
            if (part == Match.MAYBE) result = Match.MAYBE;
        }
        return result;
    }

    /** Compare one criterion; the rule and the order may each list alternative names separated by {@code |}. */
    private static Match text(String wanted, String actual, boolean implied) {
        if (wanted.isEmpty()) return Match.YES;
        List<String> given = new ArrayList<>();
        for (String name : (actual == null ? "" : actual).split("\\|")) {
            if (!normal(name).isEmpty()) given.add(normal(name));
        }
        if (given.isEmpty()) return implied ? Match.YES : Match.MAYBE;
        for (String alternative : wanted.split("\\|")) {
            String option = normal(alternative);
            if (option.isEmpty()) continue;
            for (String name : given) {
                if (name.equals(option) || option.length() >= 4 && name.contains(option)) return Match.YES;
            }
        }
        return Match.NO;
    }

    private static String normal(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]", "");
    }
}
