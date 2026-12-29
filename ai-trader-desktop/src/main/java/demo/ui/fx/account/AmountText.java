package demo.ui.fx.account;

import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.PositionValuation.BasisPrice;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Money as it is shown everywhere in the account views: two decimals, German separators, rounded
 * half up from the exact decimal. The broker sends binary fractions (…,5999999999999), so an
 * amount is never shown as received.
 */
public final class AmountText {
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);

    private AmountText() {
    }

    /** {@code 1.234,50}; a dash for an unknown amount. */
    public static String amount(BigDecimal value) {
        if (value == null) return "–";
        return new DecimalFormat("#,##0.00", GERMAN).format(value.setScale(2, RoundingMode.HALF_UP));
    }

    /** Amount with its currency, e.g. {@code 1.234,50 EUR}. */
    public static String amount(BigDecimal value, String currency) {
        return amount(value) + (currency == null || currency.isBlank() ? "" : " " + currency);
    }

    /** A price per unit: at least two decimals, more only when the price has them. */
    public static String price(BigDecimal value) {
        return value == null ? "–" : new DecimalFormat("#,##0.00####", GERMAN).format(value);
    }

    /** German name of a price of the quote. */
    public static String name(BasisPrice price) {
        return switch (price) {
            case BID -> "Geld";
            case MID -> "Mitte";
            case ASK -> "Brief";
            case LAST -> "Letzter";
        };
    }

    /**
     * Which price the broker's value corresponds to, e.g. {@code 2,40 · Geld}. When no price of the
     * shown listing fits, only the price per unit is named; nothing is guessed.
     */
    public static String basis(PositionValuation value) {
        PositionValuation.Basis basis = value.basis();
        if (basis == null) return "–";
        if (basis.matches().isEmpty()) return price(basis.unitPrice());
        List<String> names = new ArrayList<String>();
        for (BasisPrice match : basis.matches()) names.add(name(match));
        return price(basis.unitPrice()) + " · " + String.join("/", names);
    }
}
