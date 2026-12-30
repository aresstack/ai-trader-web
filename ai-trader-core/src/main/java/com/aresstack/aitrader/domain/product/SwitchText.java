package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.ProductSwitch.Range;

import java.math.BigDecimal;
import java.util.List;

/** Puts the change from one product to another into plain German. */
public final class SwitchText {
    /** From this part of the money on the costs are worth a sentence of their own. */
    private static final double MUCH = 0.05;

    private SwitchText() {
    }

    /** "Der Wechsel kostet etwa 12,00 €: 9,80 € Gebühren und 2,20 € Spanne."; and what that means for a small holding. */
    public static String cost(ProductSwitch change) {
        String fees = " Gebühren" + (change.fees().assumed() ? " (geschätzt)" : "");
        String parts = change.spread().signum() == 0 ? fees + "."
                : ": " + ProductText.about(change.fees().total()) + fees + " und " + ProductText.about(change.spread()) + " Spanne.";
        String cost = "Der Wechsel kostet etwa " + ProductText.about(change.cost()) + parts;
        return change.costShare() < MUCH ? cost : cost + " Das sind " + ProductText.percent(change.costShare()) + " von dem, was der Verkauf bringt.";
    }

    /** "Halten bringt nur mehr, wenn die Aktie am 20. März über 75,10 € steht (+7,7 %)."; empty when it cannot be told in one sentence. */
    public static String keepOrChange(ProductSwitch change) {
        if (!change.comparable()) return "";
        BigDecimal now = change.old().underlying().orElseThrow();
        String share = ProductText.underlying(change.old().link().subject());
        String day = ProductText.day(change.day(), change.old().today());
        List<Range> keeping = change.keepingBetter();
        if (keeping.isEmpty()) return "Bis " + day + " ist Wechseln besser, egal wohin " + share + " geht.";
        if (keeping.size() > 1) return "";
        Range range = keeping.getFirst();
        if (range.from() == null && range.to() == null) return "Bis " + day + " ist Halten besser, egal wohin " + share + " geht.";
        String unit = change.old().underlyingCurrency();
        String place = range.to() == null ? "über " + level(range.from(), now, unit) : range.from() == null ? "unter " + level(range.to(), now, unit)
                : "zwischen " + AlertText.price(range.from(), unit) + " und " + AlertText.price(range.to(), unit);
        return (range.contains(now) ? "Halten bringt mehr, solange " : "Halten bringt nur mehr, wenn ") + share + " am " + day + " " + place + " steht.";
    }

    /** "75,10 € (+7,7 %)". */
    private static String level(BigDecimal price, BigDecimal now, String unit) {
        double move = price.doubleValue() / now.doubleValue() - 1;
        return AlertText.price(price, unit) + " (" + (move < 0 ? "−" : "+") + ProductText.percent(move) + ")";
    }
}
