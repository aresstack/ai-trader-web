package com.aresstack.aitrader.application.trader;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the user trades, for the advisors: they read it before they suggest or explain something, and they
 * set it when the user asks for it.
 */
public final class TraderTools {
    private TraderTools() {
    }

    public static void register(DeskToolbox toolbox, TraderProfiles profiles) {
        toolbox.topic(ToolTopic.of("trader", "what the user trades, how long, and how much one trade may lose", ""));
        toolbox.register(DeskTool.of("trader_profile",
                "What the user trades: markets, usual holding time, the most one trade may lose and tie up, the "
                        + "products and the one they prefer, whether only on rising prices, and the experience. Read it before "
                        + "suggesting a trade, a product or a number of pieces, and to choose how much to explain. Suggest the "
                        + "preferred product first.",
                arguments -> DeskToolResult.text(text(profiles))));
        toolbox.register(new DeskTool("trader_profile_set",
                "Change what the user trades. Only when the user asks for it in their own words. Leave out what stays "
                        + "as it is. It applies in every window at once.",
                List.of(parameter("markets", "Comma separated: " + names(TraderProfile.Market.values()) + ".", DeskTool.Kind.TEXT),
                        parameter("horizon", "One of " + names(TraderProfile.Horizon.values()) + ".", DeskTool.Kind.TEXT),
                        parameter("loss_per_trade", "The most one trade may lose down to its stop, in euro.", DeskTool.Kind.NUMBER),
                        parameter("stake_per_trade", "The most one trade may tie up, in euro.", DeskTool.Kind.NUMBER),
                        parameter("products", "Comma separated: " + names(TraderProfile.Product.values()) + ".", DeskTool.Kind.TEXT),
                        parameter("preferred", "What the user buys most of the time, one of the products.", DeskTool.Kind.TEXT),
                        parameter("rising_only", "Only trades that gain when the price rises.", DeskTool.Kind.FLAG),
                        parameter("experience", "One of " + names(TraderProfile.Experience.values()) + ".", DeskTool.Kind.TEXT)),
                arguments -> {
                    profiles.change(profile -> changed(profile, arguments));
                    return DeskToolResult.text(text(profiles));
                }));
    }

    /** The profile in the words of the window, one line each. */
    static String text(TraderProfiles profiles) {
        TraderProfile profile = profiles.current();
        return "Märkte: " + labels(profile.markets(), TraderProfile.Market::label)
                + "\nHaltedauer: " + profile.horizon().label() + " (etwa " + profile.horizon().tradingDays() + " Handelstage)"
                + "\nHöchster Verlust je Handel: " + amount(profile.lossPerTrade())
                + "\nHöchster Einsatz je Handel: " + amount(profile.stakePerTrade())
                + "\nProdukte: " + labels(profile.products(), TraderProfile.Product::label)
                + "\nBevorzugtes Produkt: " + profile.preferred().label()
                + "\nNur auf steigende Kurse: " + (profile.risingOnly() ? "ja" : "nein")
                + "\nErfahrung: " + profile.experience().label()
                + (profiles.chosen() ? "" : "\nDer Nutzer hat noch nichts eingestellt, das sind die Vorgaben.");
    }

    private static TraderProfile changed(TraderProfile profile, Map<String, Object> arguments) {
        TraderProfile result = profile;
        String markets = given(arguments, "markets");
        if (markets != null) result = result.withMarkets(chosen(TraderProfile.Market.class, markets));
        String horizon = given(arguments, "horizon");
        if (horizon != null) result = result.withHorizon(one(TraderProfile.Horizon.class, horizon));
        String loss = given(arguments, "loss_per_trade");
        if (loss != null) result = result.withLossPerTrade(euro(loss));
        String stake = given(arguments, "stake_per_trade");
        if (stake != null) result = result.withStakePerTrade(euro(stake));
        String products = given(arguments, "products");
        if (products != null) result = result.withProducts(chosen(TraderProfile.Product.class, products));
        String preferred = given(arguments, "preferred");
        if (preferred != null) result = result.withPreferred(one(TraderProfile.Product.class, preferred));
        String rising = given(arguments, "rising_only");
        if (rising != null) result = result.withRisingOnly(Boolean.parseBoolean(rising));
        String experience = given(arguments, "experience");
        if (experience != null) result = result.withExperience(one(TraderProfile.Experience.class, experience));
        return result;
    }

    private static String given(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null || value.toString().isBlank() ? null : value.toString().strip();
    }

    private static Money euro(String amount) {
        try {
            return new Money(new BigDecimal(amount), TraderProfile.CURRENCY);
        } catch (NumberFormatException wrong) {
            throw new IllegalArgumentException("'" + amount + "' is not an amount in euro.");
        }
    }

    private static <E extends Enum<E>> List<E> chosen(Class<E> type, String names) {
        List<E> result = new ArrayList<>();
        for (String name : names.split("[,;]")) if (!name.isBlank()) result.add(one(type, name.strip()));
        return result;
    }

    private static <E extends Enum<E>> E one(Class<E> type, String name) {
        String wanted = name.strip().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        for (E value : type.getEnumConstants()) if (value.name().equals(wanted)) return value;
        throw new IllegalArgumentException("'" + name + "' is not one of " + names(type.getEnumConstants()) + ".");
    }

    private static String names(Enum<?>[] values) {
        return Arrays.stream(values).map(value -> value.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(", "));
    }

    private static <E> String labels(Set<E> values, Function<E, String> label) {
        return values.stream().map(label).collect(Collectors.joining(", "));
    }

    private static String amount(Money money) {
        return money.amount().stripTrailingZeros().toPlainString().replace('.', ',') + " €";
    }

    private static DeskTool.Parameter parameter(String name, String description, DeskTool.Kind kind) {
        return new DeskTool.Parameter(name, description, kind, false);
    }
}
