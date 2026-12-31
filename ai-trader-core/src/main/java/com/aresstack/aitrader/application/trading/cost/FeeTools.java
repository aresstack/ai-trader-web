package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** What orders cost at the user's bank, for the advisors: they name it before they suggest a trade or a number of pieces. */
public final class FeeTools {
    private static final List<String> GROUPS = List.of("SHARE", "ETF", "WARRANT", "KNOCK_OUT", "CERTIFICATE");

    private FeeTools() {
    }

    /**
     * @param costs the price list of the moment, read when an advisor asks
     * @param stake what the user puts into one trade, for a question that names no amount
     */
    public static void register(DeskToolbox toolbox, Supplier<CostPlanning> costs, Supplier<Money> stake, Clock clock) {
        toolbox.topic(ToolTopic.of("trader", "what an order costs at the user's bank", "", "gebühr", "orderkosten", "preisliste", "provision"));
        toolbox.register(new DeskTool("trader_fees",
                "What orders cost at the user's bank, by its price list and with the user's own discount. Without a product: the usual "
                        + "orders side by side, each with the fee of one order, of buying and selling together, and how far the price has to "
                        + "rise until that is back in. With a product: the fee of exactly that order. Warrants and certificates of some banks "
                        + "are free from an amount on, knock-outs never are. Never assume a fee, read it here.",
                List.of(new DeskTool.Parameter("amount", "What one order is worth, in euro. Left out: what the user puts into one trade.", DeskTool.Kind.NUMBER, false),
                        new DeskTool.Parameter("product", "One of " + names() + ".", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("issuer", "The bank that issues the product, e.g. BNP Paribas.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("venue", "Where it is traded, e.g. Xetra. Left out: directly with the bank.", DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(answer(costs.get(), arguments, stake.get(), clock))));
    }

    private static String answer(CostPlanning costs, Map<String, Object> arguments, Money usual, Clock clock) {
        Money amount = given(arguments, "amount").isEmpty() ? usual : euro(given(arguments, "amount"));
        String product = given(arguments, "product");
        String title = "Gebühren für " + Text.money(amount) + " je Order. Grundlage: " + costs.tariff().source() + ".\n";
        String more = "\nDie Spanne zwischen Geld- und Briefkurs kommt dazu. Rabatt und eigene Regeln stehen in den Einstellungen unter „Gebühren“.";
        if (product.isEmpty()) {
            return title + UsualOrder.costs(costs.tariff(), amount, clock.instant()).stream().map(FeeTools::line).collect(Collectors.joining("\n")) + more;
        }
        String venue = given(arguments, "venue");
        FeeQuote fee = costs.fee(new FeeRequest("", "", venue.isEmpty() ? DirectTrading.NAME : venue, given(arguments, "issuer"), group(product),
                OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, BigDecimal.ONE, amount, clock.instant(), 1));
        return title + "Diese Order: " + one(fee) + "." + fee.notes().stream().map(Finding::message).map(note -> " " + note).collect(Collectors.joining()) + more;
    }

    private static String line(UsualOrder.Cost cost) {
        return cost.order().what() + ": " + one(cost.one()) + cost.both().map(both -> ", Kauf und Verkauf " + Text.money(both)).orElse("")
                + cost.rise().map(rise -> ", dafür muss der Kurs um " + Text.amount(rise) + " % steigen").orElse("");
    }

    private static String one(FeeQuote fee) {
        return fee.total().map(total -> "eine Order " + Text.money(total) + (fee.complete() ? "" : " und dazu die Kosten der Börse dort")).orElse("unbekannt");
    }

    private static String group(String product) {
        String wanted = product.toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (!GROUPS.contains(wanted)) throw new IllegalArgumentException("'" + product + "' is not one of " + names() + ".");
        return wanted;
    }

    private static String names() {
        return GROUPS.stream().map(group -> group.toLowerCase(Locale.ROOT)).collect(Collectors.joining(", "));
    }

    private static String given(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString().strip();
    }

    private static Money euro(String amount) {
        try {
            BigDecimal value = new BigDecimal(amount);
            if (value.signum() > 0) return new Money(value, "EUR");
        } catch (NumberFormatException noNumber) {
            // Said below, the same as for zero.
        }
        throw new IllegalArgumentException("'" + amount + "' is not an amount in euro.");
    }
}
