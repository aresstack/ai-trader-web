package demo.ui.fx.account;

import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.PositionValuation.ValueSource;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Says how the position value of the status bar comes about: it is the broker's figure, when it
 * arrived, and per position which price of the quote gives that figure. Another app can value the
 * same depot with another price (bid, middle, ask); the totals for those are named next to it, so
 * a different figure elsewhere can be traced instead of guessed.
 */
public final class ValuationNote {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private ValuationNote() {
    }

    public static String text(AccountPortfolio portfolio, List<PositionValuation> positions, Instant received,
                              ZoneId zone) {
        if (portfolio == null || portfolio.netValue() == null) return "Positionswert";
        String currency = portfolio.currency();
        List<String> lines = new ArrayList<String>();
        lines.add("Positionswert laut Broker: " + AmountText.amount(portfolio.netValue(), currency) + ", ohne Guthaben");
        lines.add((received == null ? "" : "Stand " + TIME.format(received.atZone(zone)) + " · ")
                + "der Broker meldet jede Änderung");
        List<PositionValuation> held = new ArrayList<PositionValuation>();
        for (PositionValuation position : positions) {
            BigDecimal quantity = position.position().quantity();
            if (quantity == null || quantity.signum() != 0) held.add(position);
        }
        if (held.isEmpty()) return String.join("\n", lines);
        lines.add("");
        lines.add("Der Broker nennt nur den Wert. Welcher Kurs dahinter steht, ist aus den Zahlen gelesen:");
        for (PositionValuation position : held) lines.add(line(position));
        String others = others(held, currency);
        if (!others.isEmpty()) {
            lines.add("");
            lines.add(others);
        }
        return String.join("\n", lines);
    }

    private static String line(PositionValuation position) {
        String name = position.displayName();
        PositionValuation.Basis basis = position.basis();
        if (position.valueSource() == ValueSource.CALCULATED) return name + ": selbst berechnet, kein Brokerwert";
        if (basis == null) return name + ": Kurs je Stück nicht ableitbar";
        String quantity = new DecimalFormat("#,##0.######", DecimalFormatSymbols.getInstance(Locale.GERMANY))
                .format(position.position().quantity());
        String venue = position.listing() == null ? "" : " " + position.listing();
        String quote = "Geld " + AmountText.price(position.bid()) + " · Brief " + AmountText.price(position.ask())
                + " · Letzter " + AmountText.price(position.lastPrice());
        StringBuilder text = new StringBuilder(name).append(": ").append(quantity).append(" × ")
                .append(AmountText.price(basis.unitPrice()));
        if (position.listing() == null || (position.bid() == null && position.ask() == null && position.lastPrice() == null)) {
            return text.append(", kein Kurs zum Vergleich").toString();
        }
        if (basis.matches().isEmpty() && !position.priceCurrency().equalsIgnoreCase(position.currency())) {
            return text.append(", umgerechnet aus ").append(position.priceCurrency()).append(venue).append(" (").append(quote).append(")").toString();
        }
        if (basis.matches().isEmpty()) {
            return text.append(", passt zu keinem Kurs von").append(venue).append(" (").append(quote).append(")").toString();
        }
        List<String> names = new ArrayList<String>();
        for (PositionValuation.BasisPrice match : basis.matches()) names.add(AmountText.name(match));
        return text.append(" = ").append(String.join("/", names)).append(venue).append(" (").append(quote).append(")").toString();
    }

    /** Totals at bid, middle and ask, each only when every held position has that price. */
    private static String others(List<PositionValuation> held, String currency) {
        List<String> parts = new ArrayList<String>();
        add(parts, "zum Geldkurs", total(held, PositionValuation.Basis::atBid), currency);
        add(parts, "zur Mitte", total(held, PositionValuation.Basis::atMid), currency);
        add(parts, "zum Briefkurs", total(held, PositionValuation.Basis::atAsk), currency);
        return parts.isEmpty() ? "" : "Alle Positionen " + String.join(" · ", parts);
    }

    private static void add(List<String> parts, String label, BigDecimal total, String currency) {
        if (total != null) parts.add(label + " " + AmountText.amount(total, currency));
    }

    private static BigDecimal total(List<PositionValuation> held, Function<PositionValuation.Basis, BigDecimal> value) {
        BigDecimal sum = BigDecimal.ZERO;
        for (PositionValuation position : held) {
            BigDecimal part = position.basis() == null ? null : value.apply(position.basis());
            if (part == null) return null;
            sum = sum.add(part);
        }
        return sum;
    }
}
