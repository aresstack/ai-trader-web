package com.aresstack.aitrader.domain.research.sectors;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One stock of a universe with its classification.
 *
 * @param symbol      the source's ticker, the key within a board
 * @param isin        ISIN when the source gave one, otherwise null (never guessed)
 * @param sector      sector as classified by the source, null when unknown
 * @param industry    industry as classified by the source, null when unknown
 * @param companyKey  shared by all share classes of one company; null means the symbol stands alone
 * @param marketCap   capitalisation of the whole company, null when unknown
 * @param capCurrency ISO currency of {@code marketCap}
 * @param returns     returns per period; a missing period stays missing and is never read as zero
 */
public record SectorStock(String symbol, String name, String isin, String sector, String industry, String companyKey,
                          BigDecimal marketCap, String capCurrency, Map<ReturnPeriod, PeriodReturn> returns) {
    public SectorStock {
        Objects.requireNonNull(symbol, "symbol");
        name = name == null || name.isBlank() ? symbol : name;
        isin = blank(isin);
        sector = blank(sector);
        industry = blank(industry);
        companyKey = blank(companyKey);
        capCurrency = blank(capCurrency);
        returns = returns == null || returns.isEmpty() ? Map.of() : Map.copyOf(new EnumMap<>(returns));
    }

    public Optional<PeriodReturn> performance(ReturnPeriod period) {
        return Optional.ofNullable(returns.get(period));
    }

    /** Key that is equal for all share classes of the same company. */
    public String company() {
        return companyKey == null ? symbol : companyKey;
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
