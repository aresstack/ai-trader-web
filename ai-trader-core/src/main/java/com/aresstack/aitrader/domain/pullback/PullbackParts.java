package com.aresstack.aitrader.domain.pullback;

/**
 * What a fall is made of, in percentage points that add up to the whole: of −8 come −1 from the
 * market, −2 from the sector and −5 from the company itself.
 *
 * @param total      the whole change
 * @param market     what a stock that moves with the market as this one usually does would have done
 * @param marketName what stands for the market, e.g. "S&P 500"
 * @param sector     what comparable stocks did beyond the market, as far as this one usually follows
 *                   them; null when there are none
 * @param sectorName name of the sector, or the closest stocks when the sector is not known
 * @param company    the rest
 * @param beta       how strongly the stock usually follows the market; 1 means like the market
 */
public record PullbackParts(double total, double market, String marketName, Double sector, String sectorName, double company, double beta) {
    /** Share of a fall from which a part counts as its explanation. */
    private static final double MOST = 0.6;

    public PullbackParts {
        marketName = marketName == null || marketName.isBlank() ? "Markt" : marketName;
        sectorName = sectorName == null ? "" : sectorName;
    }

    /** Share of the whole fall that comes from a part, 0 to 1; a part that went the other way has none. */
    public double share(double part) {
        if (total == 0 || Math.signum(part) != Math.signum(total)) return 0;
        return Math.min(1, part / total);
    }

    public PullbackNature nature() {
        double own = share(company);
        double withMarket = share(market);
        double withSector = sector == null ? 0 : share(sector);
        if (own >= MOST) return PullbackNature.ALONE;
        if (withMarket >= MOST) return PullbackNature.WITH_MARKET;
        if (withMarket + withSector >= MOST) return withSector >= withMarket ? PullbackNature.WITH_SECTOR : PullbackNature.WITH_MARKET;
        return PullbackNature.MIXED;
    }
}
