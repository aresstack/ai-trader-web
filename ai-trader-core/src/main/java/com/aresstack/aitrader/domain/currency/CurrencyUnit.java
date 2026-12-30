package com.aresstack.aitrader.domain.currency;

import java.util.Currency;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The unit a price is written in: a currency and how many of the units make one of it. London quotes
 * shares in pence, Johannesburg in cents, Tel Aviv in agorot; reading them as the currency itself is
 * wrong by a factor of 100.
 *
 * @param currency three-letter ISO code of the currency
 * @param perUnit  how many of the written units make one of the currency; 1 for the currency itself
 */
public record CurrencyUnit(String currency, int perUnit) {
    private static final Map<String, CurrencyUnit> WRITTEN = Map.ofEntries(
            // Only the spelling with a small letter means pence; "GBP" is the pound.
            Map.entry("GBp", new CurrencyUnit("GBP", 100)), Map.entry("GBX", new CurrencyUnit("GBP", 100)),
            Map.entry("GBx", new CurrencyUnit("GBP", 100)), Map.entry("ZAc", new CurrencyUnit("ZAR", 100)),
            Map.entry("ZAC", new CurrencyUnit("ZAR", 100)), Map.entry("ILA", new CurrencyUnit("ILS", 100)),
            Map.entry("ILa", new CurrencyUnit("ILS", 100)), Map.entry("€", new CurrencyUnit("EUR", 1)),
            Map.entry("$", new CurrencyUnit("USD", 1)), Map.entry("US$", new CurrencyUnit("USD", 1)),
            Map.entry("£", new CurrencyUnit("GBP", 1)));
    /** The codes that are currencies; in a longer text three capital letters may mean anything. */
    private static final Set<String> CODES = Currency.getAvailableCurrencies().stream().map(Currency::getCurrencyCode).collect(Collectors.toUnmodifiableSet());
    /** What sources write in the place of a currency for index points and for prices in percent. */
    private static final Set<String> NO_CURRENCY = Set.of("PKT", "PTS", "XXP", "XXX", "PCT", "PRZ");

    /** Reads a code or sign as sources write it; empty when it names no currency, e.g. index points. */
    public static Optional<CurrencyUnit> of(String written) {
        if (written == null) return Optional.empty();
        String text = written.strip();
        CurrencyUnit known = WRITTEN.get(text);
        if (known != null) return Optional.of(known);
        String code = text.toUpperCase(Locale.ROOT);
        return code.matches("[A-Z]{3}") && !NO_CURRENCY.contains(code) ? Optional.of(new CurrencyUnit(code, 1)) : Optional.empty();
    }

    /** Finds the unit a longer text names, such as "Mio. USD", "1,20 €" or "Pence"; empty when it names none. */
    public static Optional<CurrencyUnit> within(String text) {
        if (text == null) return Optional.empty();
        for (String word : text.split("[^\\p{L}\\p{Sc}]+")) {
            if (word.equalsIgnoreCase("pence")) return of("GBX");
            if (WRITTEN.containsKey(word) || CODES.contains(word) && !NO_CURRENCY.contains(word)) return of(word);
        }
        return Optional.empty();
    }

    /** The code amounts of this unit carry, e.g. "GBX" for pence. */
    public String code() {
        if (perUnit == 1) return currency;
        return switch (currency) {
            case "GBP" -> "GBX";
            case "ZAR" -> "ZAC";
            case "ILS" -> "ILA";
            default -> currency;
        };
    }

    /** Whether both texts name the same unit, so that amounts combine as they are. */
    public static boolean same(String first, String second) {
        Optional<CurrencyUnit> unit = of(first);
        return unit.isPresent() && unit.equals(of(second));
    }
}
