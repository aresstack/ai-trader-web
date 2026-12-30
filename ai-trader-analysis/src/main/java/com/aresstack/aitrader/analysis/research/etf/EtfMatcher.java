package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.research.etf.EtfFilter;
import com.aresstack.aitrader.domain.research.etf.EtfMatch;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.trading.Money;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Decides how a share class relates to a profile. Only the wanted index with every demanded
 * criterion stated and fitting is a direct hit. A different index, a leveraged or inverse fund or
 * a share class the profile does not ask for is an alternative; a demanded criterion no source
 * states makes the product unverified. Nothing is swapped for something similar.
 */
public final class EtfMatcher {
    private EtfMatcher() {
    }

    /** Without exchange rates: a fund volume in another currency than the demanded one stays open. */
    public static EtfMatch match(EtfProduct product, EtfProfile profile) {
        return match(product, profile, CurrencyRates.none());
    }

    /** @param rates compare a fund volume with a minimum in another currency */
    public static EtfMatch match(EtfProduct product, EtfProfile profile, CurrencyRates rates) {
        List<String> deviations = new ArrayList<>();
        List<String> open = new ArrayList<>();

        if (!product.leverage().plain() && product.leverage() != EtfProduct.Leverage.UNKNOWN) {
            deviations.add(product.leverage().label() + "e Variante");
        }
        if (!profile.indexFamily().isEmpty()) {
            if (!product.index().known()) {
                open.add("Index nicht erkannt");
            } else if (!product.index().family().equals(profile.indexFamily())) {
                deviations.add("anderer Index: " + product.index().display());
            } else if (!product.index().sameIndex(profile.indexFamily(), profile.indexModifiers())) {
                deviations.add("abweichender Index: " + product.index().display());
            }
        }
        EtfFilter filter = profile.filter();
        if (filter.ucits() != null) {
            if (product.ucits() == EtfProduct.Ucits.UNKNOWN) open.add("UCITS-Status offen");
            else if (product.ucits() != filter.ucits()) deviations.add(product.ucits().label());
        }
        if (filter.distribution() != null) {
            if (product.distribution() == EtfProduct.Distribution.UNKNOWN) open.add("Ausschüttung offen");
            else if (product.distribution() != filter.distribution()) deviations.add(product.distribution().label());
        }
        if (filter.hedging() != null) {
            if (product.hedging() == EtfProduct.Hedging.UNKNOWN) open.add("Währungsabsicherung offen");
            else if (product.hedging() != filter.hedging()) deviations.add(product.hedging().label());
            else if (filter.hedging() == EtfProduct.Hedging.HEDGED && !filter.hedgeCurrency().isEmpty()) {
                if (product.hedgeCurrency().isEmpty()) open.add("Absicherungswährung offen");
                else if (!product.hedgeCurrency().equals(filter.hedgeCurrency())) deviations.add(product.hedgeCurrency() + "-gesichert");
            }
        }
        if (filter.replication() != null) {
            if (product.replication() == EtfProduct.Replication.UNKNOWN) open.add("Replikation offen");
            else if (product.replication() != filter.replication()
                    && !(filter.replication() == EtfProduct.Replication.PHYSICAL && product.replication() == EtfProduct.Replication.SAMPLING)) {
                deviations.add("Replikation " + product.replication().label());
            }
        }
        if (filter.maxOngoingCharges() != null) {
            if (product.ongoingCharges() == null) open.add("laufende Kosten offen");
            else if (product.ongoingCharges().compareTo(filter.maxOngoingCharges()) > 0) {
                deviations.add("laufende Kosten " + product.ongoingCharges().toPlainString() + " % über " + filter.maxOngoingCharges().toPlainString() + " %");
            }
        }
        if (filter.minFundVolume() != null) {
            Optional<Money> volume = rates.convert(product.fundVolume(), filter.minFundVolume().currency());
            if (product.fundVolume() == null) open.add("Fondsvolumen offen");
            else if (volume.isEmpty()) open.add("Fondsvolumen in " + product.fundVolume().currency());
            else if (volume.get().compareTo(filter.minFundVolume()) < 0) deviations.add("Fondsvolumen unter der Vorgabe");
        }
        if (filter.minAverageVolume() != null) {
            if (product.averageVolume() == null) open.add("Liquidität offen");
            else if (product.averageVolume().compareTo(filter.minAverageVolume()) < 0) deviations.add("Umsatz unter der Vorgabe");
        }

        if (!deviations.isEmpty()) {
            List<String> reasons = new ArrayList<>(deviations);
            reasons.addAll(open);
            return new EtfMatch(EtfMatch.Grade.ALTERNATIVE, reasons);
        }
        if (!open.isEmpty()) return new EtfMatch(EtfMatch.Grade.UNVERIFIED, open);
        return new EtfMatch(EtfMatch.Grade.DIRECT, List.of());
    }
}
