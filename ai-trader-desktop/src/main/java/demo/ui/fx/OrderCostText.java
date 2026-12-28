package demo.ui.fx;

import com.aresstack.aitrader.application.EstimateOrderCosts.Preview;
import com.aresstack.aitrader.domain.CostEstimate;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Render broker cost previews in German; never fills gaps with assumed values. */
final class OrderCostText {
    static final String MISSING = "keine Angabe des Anbieters";

    private OrderCostText() {
    }

    static String describe(Preview preview) {
        return switch (preview) {
            case Preview.NotRequested ignored -> "";
            case Preview.Pending ignored -> "Kostenvorschau wird beim Anbieter abgefragt …";
            case Preview.Unavailable unavailable -> "Keine Kostenauskunft: " + unavailable.reason();
            case Preview.Failed failed -> "Kostenabruf fehlgeschlagen: " + failed.message()
                    + "\nKeine Kostenauskunft – mit „Kosten“ erneut abfragen.";
            case Preview.Stale ignored -> "Kostenvorschau verworfen: Eingaben wurden geändert."
                    + "\nMit „Kosten“ neu berechnen.";
            case Preview.Available available -> estimate(available.estimate());
        };
    }

    static String estimate(CostEstimate estimate) {
        List<String> lines = new ArrayList<>();
        lines.add("Kostenvorschau des Anbieters (unverbindlich, keine Order)");
        estimate.priceBasis().ifPresent(basis -> lines.add("Preisgrundlage: "
                + (basis.description().isBlank() ? "" : basis.description() + " ")
                + plain(basis.price()) + suffix(basis.currency())));
        lines.add("Kurswert: " + estimate.tradeValue().map(value -> money(value) + suffix(estimate.tradeCurrency()))
                .orElse(MISSING));
        List<CostEstimate.Item> transaction = estimate.items(CostEstimate.Phase.TRANSACTION);
        if (transaction.isEmpty()) {
            lines.add("Gebühren: " + MISSING);
        } else {
            lines.add("Gebühren: " + estimate.transactionCosts()
                    .map(sum -> money(sum.amount()) + suffix(sum.currency()))
                    .orElse(estimate.incomplete(CostEstimate.Phase.TRANSACTION)
                            ? "unvollständig, keine Summe" : "mehrere Währungen, keine Summe"));
            transaction.forEach(item -> lines.add("  · " + item(item)));
        }
        lines.add("Gesamtbetrag: " + estimate.totalAmount().map(sum -> money(sum.amount()) + suffix(sum.currency()))
                .orElse("nicht ermittelbar"));
        if (!estimate.settlementCurrency().isBlank()) lines.add("Abrechnungswährung: " + estimate.settlementCurrency());
        section(lines, "Laufende Kosten", estimate.items(CostEstimate.Phase.HOLDING));
        section(lines, "Kosten eines späteren Verkaufs", estimate.items(CostEstimate.Phase.EXIT));
        lines.add("Endgültige Kosten ergeben sich erst aus der Abrechnung; Steuern sind nicht enthalten.");
        return String.join("\n", lines);
    }

    private static void section(List<String> lines, String title, List<CostEstimate.Item> items) {
        if (items.isEmpty()) return;
        lines.add(title + ":");
        items.forEach(item -> lines.add("  · " + item(item)));
    }

    private static String item(CostEstimate.Item item) {
        String label = item.description().isBlank() ? "Kostenposition" : item.description();
        return label + ": " + money(item.amount()) + suffix(item.currency());
    }

    private static String suffix(String currency) {
        return currency == null || currency.isBlank() ? "" : " " + currency;
    }

    private static String money(BigDecimal value) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
