package com.aresstack.aitrader.domain.currency;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The currency a security depends on, read from the country in its ISIN: a share of a US company moves with the
 * dollar also when it was bought in euros at a German exchange. Countries that only serve as a seat (Ireland and
 * Luxembourg for funds, the Cayman Islands) say nothing and stay unanswered.
 */
public final class HomeCurrency {
    private static final Map<String, String> BY_COUNTRY = new HashMap<>();

    static {
        for (String euro : "DE FR IT ES NL BE AT FI PT GR SK SI EE LV LT HR BG".split(" ")) BY_COUNTRY.put(euro, "EUR");
        for (String pair : ("US:USD CA:CAD GB:GBP CH:CHF JP:JPY AU:AUD NZ:NZD SE:SEK NO:NOK DK:DKK IS:ISK PL:PLN CZ:CZK HU:HUF RO:RON "
                + "TR:TRY HK:HKD SG:SGD KR:KRW IN:INR CN:CNY TW:TWD BR:BRL MX:MXN ZA:ZAR IL:ILS TH:THB ID:IDR MY:MYR PH:PHP").split(" ")) {
            BY_COUNTRY.put(pair.substring(0, 2), pair.substring(3));
        }
    }

    private HomeCurrency() {
    }

    /** The currency of the country the ISIN names; empty without an ISIN and for countries that say nothing. */
    public static Optional<String> of(String isin) {
        if (isin == null || isin.strip().length() < 2) return Optional.empty();
        return Optional.ofNullable(BY_COUNTRY.get(isin.strip().substring(0, 2).toUpperCase(Locale.ROOT)));
    }

    /**
     * The foreign currency an investment depends on: that of the security's home country, else the one it is traded in.
     *
     * @param isin    ISIN of the share or fund; empty when unknown
     * @param traded  currency or price unit the listing is quoted in
     * @param account currency the investor counts in
     * @return empty when the investment depends on no other currency, as far as is known
     */
    public static Optional<String> foreign(String isin, String traded, String account) {
        Optional<String> home = of(isin).filter(currency -> !currency.equals(account));
        return home.isPresent() ? home : CurrencyUnit.of(traded).map(CurrencyUnit::currency).filter(currency -> !currency.equals(account));
    }
}
