package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.cost.OrderOutlook;
import demo.ui.fx.account.OrderText;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** What comes of an order in the end, in the one line the order ticket has for it. */
public final class OutlookText {
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);

    private OutlookText() {
    }

    /**
     * E.g. "Am Ziel etwa +240 €, am Stopp etwa −130 €", for a purchase without either "Im Plus ab 5,22 € (+4,1 %)" and for a
     * sale "Ergebnis etwa +45 €"; empty while nothing is known.
     *
     * @param currency the one the venue quotes in
     */
    public static String of(OrderOutlook outlook, String currency) {
        if (outlook.sold() != null) return "Ergebnis etwa " + result(outlook.sold());
        String target = outlook.atTarget() == null ? "" : "am Ziel etwa " + result(outlook.atTarget());
        String stop = outlook.atStop() == null ? "" : "am Stopp etwa " + result(outlook.atStop());
        String ends = target + (target.isEmpty() || stop.isEmpty() ? "" : ", ") + stop;
        if (!ends.isEmpty()) return ends.substring(0, 1).toUpperCase(Locale.ROOT) + ends.substring(1);
        return outlook.even() == null ? "" : "Im Plus ab " + OrderText.price(outlook.even()) + " " + (currency == null || currency.isBlank() || currency.equalsIgnoreCase("EUR") ? "€" : currency)
                + " (+" + new DecimalFormat("0.0", GERMAN).format(outlook.evenPercent()) + " %)";
    }

    /** What that line counts in, for its tooltip. */
    public static String meaning(OrderOutlook outlook) {
        return meaning(outlook, "Nach den Gebühren für Kauf und Verkauf, vor Steuern.");
    }

    /** @param reckoned what the results include, a German sentence */
    public static String meaning(OrderOutlook outlook, String reckoned) {
        if (outlook.atStop() != null) return reckoned + " Der Kurs kann über einen Stopp hinwegspringen, dann ist der Verlust größer.";
        return outlook.even() == null || outlook.atTarget() != null ? reckoned : "Steigt der Geldkurs bis dahin, sind die Gebühren für Kauf und Verkauf bezahlt, vor Steuern.";
    }

    /** Euros with a sign, without cents from ten euros on: it is an estimate. */
    public static String result(BigDecimal amount) {
        return (amount.signum() < 0 ? "−" : "+") + about(amount);
    }

    /** The same without a sign. */
    public static String about(BigDecimal amount) {
        boolean small = amount.signum() != 0 && amount.abs().compareTo(BigDecimal.TEN) < 0;
        return new DecimalFormat(small ? "#,##0.00" : "#,##0", GERMAN).format(amount.abs().setScale(small ? 2 : 0, RoundingMode.HALF_UP)) + " €";
    }
}
