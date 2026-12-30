package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.Listing;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tells trading with the issuer or a partner of the broker from trading at an exchange, and names a venue for the
 * fee tariff. The broker lists such a partner as a venue of its own, so its name decides: it says so, it is the
 * issuer's, or a bank's.
 */
public final class DirectTrading {
    /** What tariffs call it, whichever bank stands behind the venue. */
    public static final String NAME = "LiveTrading";
    private static final Set<String> WORDS = Set.of("livetrading", "live trading", "direkthandel", "direkt", "außerbörslich",
            "ausserbörslich", "over the counter");
    private static final Set<String> IDS = Set.of("LT", "LTR", "OTC");
    /**
     * Names of banks that quote securities themselves. No exchange is called after a bank, so a venue with such a name is the
     * trade with it. "LS Exchange" is an exchange, "Lang &amp; Schwarz" the house behind it.
     */
    private static final Set<String> BANKS = Set.of("bank", "société générale", "societe generale", "bnp", "unicredit", "hypovereinsbank", "hvb",
            "hsbc", "vontobel", "ubs", "citi", "goldman", "morgan stanley", "j.p. morgan", "jp morgan", "jpmorgan", "lbbw", "barclays",
            "natixis", "lang & schwarz");
    /** Words of a company's name that do not tell it from another one. */
    private static final Set<String> COMMON_WORDS = Set.of("bank", "banque", "group", "gruppe", "holding", "international", "markets",
            "securities", "emittent", "issuer", "europe", "deutschland", "germany", "börse", "london", "frankfurt", "stuttgart", "düsseldorf",
            "münchen", "hamburg", "hannover", "berlin", "demo");

    private DirectTrading() {
    }

    /** @param issuer issuer of the security; empty or {@code null} when unknown */
    public static boolean at(Listing listing, String issuer) {
        if (IDS.contains(listing.exchangeId().strip().toUpperCase(Locale.ROOT))) return true;
        String venue = listing.venue().toLowerCase(Locale.ROOT);
        if (WORDS.stream().anyMatch(venue::contains)) return true;
        if (BANKS.stream().anyMatch(venue::contains)) return true;
        Set<String> words = words(venue);
        if (words.contains("lt") || words.contains("otc")) return true;
        if (issuer != null && !issuer.isBlank() && venue.contains(issuer.strip().toLowerCase(Locale.ROOT))) return true;
        return words(issuer == null ? "" : issuer).stream().filter(word -> word.length() >= 3 && !COMMON_WORDS.contains(word)).anyMatch(words::contains);
    }

    /** Every name a tariff may know the venue by: its code, its name, and {@link #NAME} for trading with a bank. Empty without a venue. */
    public static String names(Listing listing, String issuer) {
        if (listing == null) return "";
        String names = listing.venue().isBlank() || listing.venue().equals(listing.exchangeId()) ? listing.exchangeId()
                : listing.exchangeId() + "|" + listing.venue();
        return at(listing, issuer) ? names + "|" + NAME : names;
    }

    private static Set<String> words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{Nd}]+")).filter(word -> !word.isEmpty()).collect(Collectors.toSet());
    }
}
