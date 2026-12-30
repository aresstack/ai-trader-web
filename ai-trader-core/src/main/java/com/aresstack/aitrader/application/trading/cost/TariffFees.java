package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Select the rule of one tariff for one order and price it. A fee is stated only when exactly one
 * answer is possible: an unverified tariff, no rule in force, contradicting rules, a missing exchange
 * rate or a missing fact the answer depends on all yield an unknown fee, never a free one.
 *
 * <p>Every amount is given in the currency of the order. A rule written in that currency is meant for the
 * order; only without one do the rules of another currency apply, converted at the rate of the order's day.
 * For one calculation on one thread, so that it uses one rate throughout.
 */
public final class TariffFees {
    /** A volume threshold with the way the order volume compares with it. */
    public record Threshold(BigDecimal volume, VolumeOperator operator) {
    }

    private enum Match { YES, MAYBE, NO }

    /**
     * A rule that fits an order.
     *
     * @param rule    the rule with its amounts in the currency of the order
     * @param written the rule as the tariff states it
     * @param rate    from the currency of the tariff's rule to the one of the order
     */
    private record Candidate(FeeRule rule, FeeRule written, ExchangeRate rate, Match match) {
    }

    /** @param missing why a rule that fits cannot be applied for want of an exchange rate; empty when all can */
    private record InForce(List<Candidate> candidates, String missing) {
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final int ENDING_SOON_DAYS = 31;
    private static final Pattern NEITHER_LETTER_NOR_DIGIT = Pattern.compile("[^\\p{L}\\p{Nd}]");
    private static final Map<String, List<String>> NAMES = new ConcurrentHashMap<>();
    private static final int MOST_NAMES = 5000;

    private final FeeTariff tariff;
    private final Exchange exchange;

    public TariffFees(FeeTariff tariff) {
        this(tariff, CurrencyRates.none());
    }

    /** @param rates converts the rules of a tariff for an order in another currency */
    public TariffFees(FeeTariff tariff, CurrencyRates rates) {
        this(tariff, new Exchange(rates));
    }

    TariffFees(FeeTariff tariff, Exchange exchange) {
        this.tariff = tariff == null ? FeeTariff.none() : tariff;
        this.exchange = exchange;
    }

    public FeeTariff tariff() {
        return tariff;
    }

    public FeeQuote quote(FeeRequest request) {
        if (tariff.isEmpty()) return FeeQuote.unknown(tariff.version(), "Kein Tarif hinterlegt; Gebühr unbekannt.");
        if (!tariff.verified()) {
            return FeeQuote.unknown(tariff.version(), "Tarif nicht geprüft; Gebühr unbekannt. Kosteninformation des Brokers abgleichen.");
        }
        LocalDate day = day(request.at());
        InForce found = inForce(request);
        if (!found.missing().isEmpty()) {
            return new FeeQuote(FeeStatus.UNKNOWN, Optional.empty(), Optional.empty(), tariff.version(), "", List.of(
                    Finding.warning(Finding.Codes.FEE_UNKNOWN, "Der Tarif nennt keinen Betrag in " + request.volume().currency() + "; Gebühr unbekannt."),
                    CurrencyNotes.missing(found.missing())));
        }
        List<Candidate> inForce = found.candidates();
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
        return price(best, request, day);
    }

    /** The volume threshold an order of this kind is measured against, in the order's currency; empty when the tariff has none. */
    public Optional<Threshold> threshold(FeeRequest request) {
        return rulesInForce(request).stream().filter(rule -> rule.minVolume() != null)
                .max(Comparator.comparing(TariffFees::specificity).thenComparing(FeeRule::minVolume, Comparator.reverseOrder()))
                .map(rule -> new Threshold(rule.minVolume(), rule.operator()));
    }

    /** Rules that are in force for an order of this kind, whatever its volume, with their amounts in the order's currency. */
    public List<FeeRule> rulesInForce(FeeRequest request) {
        return inForce(request).candidates().stream().map(Candidate::rule).toList();
    }

    private InForce inForce(FeeRequest request) {
        LocalDate day = day(request.at());
        String currency = request.volume().currency();
        List<FeeRule> fitting = tariff.rules().stream().filter(rule -> match(rule, request) != Match.NO && rule.validOn(day)).toList();
        List<FeeRule> own = fitting.stream().filter(rule -> rule.currency().equalsIgnoreCase(currency)).toList();
        List<Candidate> result = new ArrayList<>();
        for (FeeRule rule : own.isEmpty() ? fitting : own) {
            Match match = match(rule, request);
            if (!own.isEmpty()) {
                result.add(new Candidate(rule, rule, null, match));
                continue;
            }
            Optional<ExchangeRate> rate = exchange.rate(rule.currency(), currency, day);
            if (rate.isEmpty()) return new InForce(List.of(), exchange.missing(rule.currency(), currency, day));
            result.add(new Candidate(converted(rule, currency, rate.get()), rule, rate.get(), match));
        }
        return new InForce(result, "");
    }

    /** The rule with every amount in the currency of the order. */
    private static FeeRule converted(FeeRule rule, String currency, ExchangeRate rate) {
        FeeSchedule schedule = rule.feeSchedule();
        // A volume that reaches the converted threshold reaches the written one too, hence up to the next cent.
        BigDecimal threshold = rule.minVolume() == null ? null
                : rate.convert(rule.minVolume()).setScale(6, RoundingMode.HALF_UP).setScale(2, RoundingMode.CEILING);
        return new FeeRule(rule.id(), rule.broker(), rule.depotModel(), rule.venue(), rule.issuer(), rule.productGroup(), rule.side(),
                rule.orderType(), rule.validFrom(), rule.validTo(), currency, threshold, rule.operator(), rule.basis(),
                new FeeSchedule(converted(schedule.fixed(), rate), schedule.percent(), converted(schedule.minimum(), rate),
                        converted(schedule.maximum(), rate)),
                rule.thirdPartyCosts() == null ? null : rate.convert(rule.thirdPartyCosts()).setScale(2, RoundingMode.HALF_UP),
                rule.partialFills(), rule.source(), rule.checkedAt());
    }

    private static BigDecimal converted(BigDecimal amount, ExchangeRate rate) {
        return amount == null ? null : rate.convert(amount);
    }

    /** The day of a moment as the tariff counts days. */
    LocalDate day(Instant at) {
        return at.atZone(tariff.zone()).toLocalDate();
    }

    /** The exchange rates of this calculation. */
    Exchange exchange() {
        return exchange;
    }

    private FeeQuote price(Candidate best, FeeRequest request, LocalDate day) {
        FeeRule rule = best.rule();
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
        if (rule.validTo() != null && ChronoUnit.DAYS.between(day, rule.validTo()) <= ENDING_SOON_DAYS && !continues(best.written(), request)) {
            notes.add(Finding.info(CostCodes.TARIFF_ENDS, "Regel gilt bis einschließlich " + DAY.format(rule.validTo())
                    + "; eine darüber hinaus offene Order kann anders abgerechnet werden."));
        }
        if (best.rate() != null && !best.rate().same()) {
            notes.add(Finding.info(CurrencyNotes.CONVERTED, "Der Tarif rechnet in " + best.written().currency().toUpperCase(Locale.ROOT)
                    + ": umgerechnet mit " + best.rate().describe() + ". Ein Aufschlag der Bank auf den Wechselkurs ist nicht enthalten."));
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
        List<String> given = names(actual == null ? "" : actual);
        if (given.isEmpty()) return implied ? Match.YES : Match.MAYBE;
        for (String option : names(wanted)) {
            for (String name : given) {
                if (name.equals(option) || option.length() >= 4 && name.contains(option)) return Match.YES;
            }
        }
        return Match.NO;
    }

    /** The alternatives in a text, as they are compared. A search asks for thousands of fees with the same few names. */
    private static List<String> names(String text) {
        List<String> known = NAMES.get(text);
        if (known != null) return known;
        List<String> names = new ArrayList<>();
        for (String name : text.split("\\|")) {
            String plain = NEITHER_LETTER_NOR_DIGIT.matcher(name.toLowerCase(Locale.ROOT)).replaceAll("");
            if (!plain.isEmpty()) names.add(plain);
        }
        if (NAMES.size() >= MOST_NAMES) NAMES.clear();
        NAMES.put(text, List.copyOf(names));
        return names;
    }
}
