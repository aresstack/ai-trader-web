package demo.ui.fx;

import com.aresstack.aitrader.application.EstimateOrderCosts.Preview;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.ExchangeRate;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Render broker cost previews in German; never fills gaps with assumed values. */
final class OrderCostText {
    static final String MISSING = "keine Angabe des Anbieters";

    private OrderCostText() {
    }

    static String describe(Preview preview) {
        return describe(preview, CurrencyRates.none());
    }

    /** @param rates for sums over costs the provider states in several currencies */
    static String describe(Preview preview, CurrencyRates rates) {
        return switch (preview) {
            case Preview.NotRequested ignored -> "";
            case Preview.Pending ignored -> "Kostenvorschau wird beim Anbieter abgefragt …";
            case Preview.Unavailable unavailable -> "Keine Kostenauskunft: " + unavailable.reason();
            case Preview.Failed failed -> "Kostenabruf fehlgeschlagen: " + failed.message()
                    + "\nKeine Kostenauskunft – mit „Kosten“ erneut abfragen.";
            case Preview.Stale ignored -> "Kostenvorschau verworfen: Eingaben wurden geändert."
                    + "\nMit „Kosten“ neu berechnen.";
            case Preview.Available available -> estimate(available.estimate(), rates);
        };
    }

    private static String estimate(CostEstimate estimate, CurrencyRates rates) {
        Sums sums = Sums.of(estimate, rates);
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
            lines.add("Gebühren: " + sums.fees().map(sum -> sum(sum, estimate.transactionCosts().isEmpty()))
                    .orElse(estimate.incomplete(CostEstimate.Phase.TRANSACTION)
                            ? "unvollständig, keine Summe" : "mehrere Währungen, keine Summe"));
            transaction.forEach(item -> lines.add("  · " + item(item)));
        }
        lines.add("Gesamtbetrag: " + sums.total().map(sum -> sum(sum, estimate.totalAmount().isEmpty())).orElse("nicht ermittelbar"));
        sums.used().forEach(rate -> lines.add(CurrencyNotes.converted(rate).message()));
        if (!estimate.settlementCurrency().isBlank()) lines.add("Abrechnungswährung: " + estimate.settlementCurrency());
        section(lines, "Laufende Kosten", estimate.items(CostEstimate.Phase.HOLDING));
        section(lines, "Kosten eines späteren Verkaufs", estimate.items(CostEstimate.Phase.EXIT));
        lines.add("Endgültige Kosten ergeben sich erst aus der Abrechnung; Steuern sind nicht enthalten.");
        return String.join("\n", lines);
    }

    private static String sum(CostEstimate.Money sum, boolean converted) {
        return money(sum.amount()) + suffix(sum.currency()) + (converted ? " (umgerechnet)" : "");
    }

    /**
     * Fees and total of a preview: as the provider states them where all is in one currency, else converted into the
     * currency the order is settled in. Empty as long as an amount or a rate is missing.
     */
    private record Sums(Optional<CostEstimate.Money> fees, Optional<CostEstimate.Money> total, List<ExchangeRate> used) {
        static Sums of(CostEstimate estimate, CurrencyRates rates) {
            if (estimate.totalAmount().isPresent()) return new Sums(estimate.transactionCosts(), estimate.totalAmount(), List.of());
            List<ExchangeRate> used = new ArrayList<>();
            String target = estimate.settlementCurrency().isBlank() ? "EUR" : estimate.settlementCurrency();
            Optional<CostEstimate.Money> fees = estimate.transactionCosts().or(() -> fees(estimate, target, rates, used));
            Optional<CostEstimate.Money> total = fees.flatMap(sum -> total(estimate, sum, target, rates, used));
            return new Sums(fees, total, fees.isEmpty() ? List.of() : used.stream().distinct().toList());
        }

        private static Optional<CostEstimate.Money> fees(CostEstimate estimate, String target, CurrencyRates rates, List<ExchangeRate> used) {
            List<CostEstimate.Item> items = estimate.items(CostEstimate.Phase.TRANSACTION);
            if (items.isEmpty() || estimate.incomplete(CostEstimate.Phase.TRANSACTION)) return Optional.empty();
            BigDecimal sum = BigDecimal.ZERO;
            for (CostEstimate.Item item : items) {
                Optional<BigDecimal> amount = in(target, item.amount(), item.currency(), rates, used);
                if (amount.isEmpty()) return Optional.empty();
                sum = sum.add(amount.get());
            }
            return Optional.of(new CostEstimate.Money(sum, target));
        }

        private static Optional<CostEstimate.Money> total(CostEstimate estimate, CostEstimate.Money fees, String target, CurrencyRates rates, List<ExchangeRate> used) {
            Optional<BigDecimal> value = estimate.tradeValue().flatMap(amount -> in(target, amount, estimate.tradeCurrency(), rates, used));
            Optional<BigDecimal> costs = in(target, fees.amount(), fees.currency(), rates, used);
            if (value.isEmpty() || costs.isEmpty()) return Optional.empty();
            boolean buy = estimate.draft().side() == OrderDraft.Side.BUY;
            return Optional.of(new CostEstimate.Money(buy ? value.get().add(costs.get()) : value.get().subtract(costs.get()), target));
        }

        private static Optional<BigDecimal> in(String target, BigDecimal amount, String currency, CurrencyRates rates, List<ExchangeRate> used) {
            Optional<ExchangeRate> rate = rates.rate(currency, target);
            rate.filter(found -> !found.same()).ifPresent(used::add);
            return rate.map(found -> found.convert(amount));
        }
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
