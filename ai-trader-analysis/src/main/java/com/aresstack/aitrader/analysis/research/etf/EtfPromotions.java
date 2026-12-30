package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.research.etf.PromotionCheck;
import com.aresstack.aitrader.domain.research.etf.PromotionCheck.Condition;
import com.aresstack.aitrader.domain.research.etf.PromotionCheck.Outcome;
import com.aresstack.aitrader.domain.trading.Money;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Checks a broker's ETF promotion against one order, each condition on its own: participation of
 * the share class, kind of execution, side, venue, order volume, depot model, period and whether
 * a person confirmed the terms. A purchase promotion never carries over to the sale, and a
 * savings-plan promotion never to a single order.
 */
public final class EtfPromotions {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private EtfPromotions() {
    }

    /**
     * @param depotModel the user's depot model; empty when not stated
     * @param at         moment of the execution; decides whether the promotion is still running
     * @param zone       time zone the promotion's days refer to
     */
    public static PromotionCheck check(List<EtfSpecial> specials, String isin, Listing listing, OrderDraft.Side side,
                                       EtfSpecial.Execution execution, Money volume, String depotModel, Instant at, ZoneId zone) {
        return check(specials, isin, listing, side, execution, volume, depotModel, at, zone, CurrencyRates.none());
    }

    /** @param rates compare an order volume with a threshold the terms state in another currency */
    static PromotionCheck check(List<EtfSpecial> specials, String isin, Listing listing, OrderDraft.Side side,
                                EtfSpecial.Execution execution, Money volume, String depotModel, Instant at, ZoneId zone, CurrencyRates rates) {
        List<EtfSpecial> listed = specials == null ? List.of() : specials.stream().filter(special -> special.includes(isin)).toList();
        if (listed.isEmpty()) return PromotionCheck.none("Keine Aktion für dieses Produkt hinterlegt");
        PromotionCheck first = null;
        for (EtfSpecial special : listed) {
            PromotionCheck check = check(special, listing, side, execution, volume, depotModel, at, zone, rates);
            if (check.applies()) return check;
            if (first == null) first = check;
        }
        return first;
    }

    private static PromotionCheck check(EtfSpecial special, Listing listing, OrderDraft.Side side, EtfSpecial.Execution execution,
                                        Money volume, String depotModel, Instant at, ZoneId zone, CurrencyRates rates) {
        List<Condition> conditions = new ArrayList<>();
        conditions.add(new Condition(PromotionCheck.PARTICIPATION, Outcome.MET, "Produkt nimmt teil"));
        conditions.add(special.execution() == execution
                ? new Condition(PromotionCheck.EXECUTION, Outcome.MET, execution.label())
                : new Condition(PromotionCheck.EXECUTION, Outcome.NOT_MET, "gilt nur für " + special.execution().label() + ", nicht für " + execution.label()));
        conditions.add(special.sides().contains(side)
                ? new Condition(PromotionCheck.SIDE, Outcome.MET, word(side))
                : new Condition(PromotionCheck.SIDE, Outcome.NOT_MET, "gilt nicht für den " + word(side)));
        conditions.add(venue(special, listing));
        conditions.add(volume(special, volume, rates));
        conditions.add(depot(special, depotModel));
        LocalDate day = at.atZone(zone).toLocalDate();
        conditions.add(special.validOn(day)
                ? new Condition(PromotionCheck.PERIOD, Outcome.MET, special.validTo() == null ? "unbefristet" : "läuft bis " + DAY.format(special.validTo()))
                : new Condition(PromotionCheck.PERIOD, Outcome.NOT_MET, special.validTo() != null && day.isAfter(special.validTo())
                        ? "Aktion am " + DAY.format(special.validTo()) + " abgelaufen" : "Aktion beginnt erst am " + DAY.format(special.validFrom())));
        conditions.add(special.checkedAt() != null
                ? new Condition(PromotionCheck.VERIFIED, Outcome.MET, "Bedingungen geprüft")
                : new Condition(PromotionCheck.VERIFIED, Outcome.UNKNOWN, "Teilnahme und Bedingungen noch nicht geprüft"));
        return new PromotionCheck(Optional.of(special), conditions);
    }

    private static Condition venue(EtfSpecial special, Listing listing) {
        if (special.venues().isEmpty()) return new Condition(PromotionCheck.VENUE, Outcome.MET, "alle Handelsplätze");
        String id = listing.exchangeId().toUpperCase(Locale.ROOT);
        String label = listing.venue().toUpperCase(Locale.ROOT);
        boolean match = special.venues().stream().anyMatch(venue -> venue.equals(id) || venue.equals(label));
        return match ? new Condition(PromotionCheck.VENUE, Outcome.MET, listing.venue())
                : new Condition(PromotionCheck.VENUE, Outcome.NOT_MET, "gilt nicht am Handelsplatz " + listing.venue());
    }

    private static Condition volume(EtfSpecial special, Money ordered, CurrencyRates rates) {
        if (special.minVolume() == null) return new Condition(PromotionCheck.VOLUME, Outcome.MET, "ohne Mindestvolumen");
        Optional<Money> converted = rates.convert(ordered, special.currency());
        if (converted.isEmpty()) {
            return new Condition(PromotionCheck.VOLUME, Outcome.UNKNOWN, "Ordervolumen in " + ordered.currency() + ", Schwelle in " + special.currency());
        }
        Money volume = converted.get();
        String threshold = special.operator().label() + " " + special.minVolume().toPlainString() + " " + special.currency();
        return special.operator().satisfied(volume.amount(), special.minVolume())
                ? new Condition(PromotionCheck.VOLUME, Outcome.MET, threshold)
                : new Condition(PromotionCheck.VOLUME, Outcome.NOT_MET, "Ordervolumen " + volume.amount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
                        + " " + volume.currency() + " erfüllt „" + threshold + "“ nicht");
    }

    private static Condition depot(EtfSpecial special, String depotModel) {
        boolean restricted = !special.eligibleDepotModels().isEmpty() || !special.excludedDepotModels().isEmpty();
        if (!restricted) return new Condition(PromotionCheck.DEPOT, Outcome.MET, "alle Depotmodelle");
        String model = depotModel == null ? "" : depotModel.strip().toUpperCase(Locale.ROOT);
        if (model.isEmpty()) return new Condition(PromotionCheck.DEPOT, Outcome.UNKNOWN, "Depotmodell nicht angegeben");
        if (special.excludedDepotModels().contains(model)) return new Condition(PromotionCheck.DEPOT, Outcome.NOT_MET, "Depotmodell " + depotModel.strip() + " ist ausgeschlossen");
        if (!special.eligibleDepotModels().isEmpty() && !special.eligibleDepotModels().contains(model)) {
            return new Condition(PromotionCheck.DEPOT, Outcome.NOT_MET, "Depotmodell " + depotModel.strip() + " nimmt nicht teil");
        }
        return new Condition(PromotionCheck.DEPOT, Outcome.MET, depotModel.strip());
    }

    private static String word(OrderDraft.Side side) {
        return side == OrderDraft.Side.BUY ? "Kauf" : "Verkauf";
    }
}
