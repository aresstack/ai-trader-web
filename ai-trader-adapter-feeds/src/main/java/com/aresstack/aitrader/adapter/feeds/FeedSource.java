package com.aresstack.aitrader.adapter.feeds;

/**
 * One feed the application may read on its own.
 *
 * @param id          stable id; stored in the user's selection
 * @param label       name of the publisher as shown with every item
 * @param marketUrl   address of the general feed; empty when the source only has company feeds
 * @param companyUrl  address of the feed for one company with the placeholder {@code {symbol}};
 *                    empty when the source has none
 * @param language    ISO 639-1 code of the feed's language; empty when mixed or unknown
 * @param terms       what is known about the conditions of use, shown in the source dialog
 * @param onByDefault whether the feed is read without the user switching it on
 */
public record FeedSource(String id, String label, String marketUrl, String companyUrl, String language, String terms,
                         boolean onByDefault) {
    public static final String SYMBOL = "{symbol}";

    public FeedSource {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Feed ohne Kennung.");
        label = label == null || label.isBlank() ? id : label.strip();
        marketUrl = marketUrl == null ? "" : marketUrl.strip();
        companyUrl = companyUrl == null ? "" : companyUrl.strip();
        language = language == null ? "" : language.strip();
        terms = terms == null ? "" : terms.strip();
        if (marketUrl.isEmpty() && companyUrl.isEmpty()) throw new IllegalArgumentException("Feed ohne Adresse.");
        if (!companyUrl.isEmpty() && !companyUrl.contains(SYMBOL)) {
            throw new IllegalArgumentException("Der Unternehmens-Feed braucht den Platzhalter " + SYMBOL + ".");
        }
    }

    /**
     * A feed the user entered by address. An address with {@code {symbol}} is read per company,
     * any other one as a general feed. Only https addresses are accepted.
     */
    public static FeedSource own(String label, String address) {
        String url = address == null ? "" : address.strip();
        if (!url.toLowerCase(java.util.Locale.ROOT).startsWith("https://")) {
            throw new IllegalArgumentException("Feed-Adressen müssen mit https:// beginnen.");
        }
        boolean company = url.contains(SYMBOL);
        String name = label == null || label.isBlank() ? host(url) : label.strip();
        return new FeedSource("own:" + url, name, company ? "" : url, company ? url : "", "",
                "selbst eingetragen; die Bedingungen des Anbieters gelten", true);
    }

    static String host(String url) {
        try {
            String host = java.net.URI.create(url.replace(SYMBOL, "X")).getHost();
            return host == null ? url : host.startsWith("www.") ? host.substring(4) : host;
        } catch (IllegalArgumentException malformed) {
            return url;
        }
    }
}
