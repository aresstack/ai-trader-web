package com.aresstack.aitrader.domain.events;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Whom an event belongs to: a company, or a country for economic figures. Sources identify
 * companies differently (ticker symbol, ISIN); whatever a source knows is kept.
 *
 * @param symbol    exchange ticker as the source shows it, e.g. "PAYX"; empty when unknown
 * @param isin      ISIN when the source knows it; empty otherwise
 * @param sector    the source's sector label; empty when unknown
 * @param industry  the source's industry label; empty when unknown
 * @param marketCap market capitalisation in {@code marketCapCurrency}; null when unknown
 * @param country   country or region of an economic figure, e.g. "US"; empty for companies
 */
public record EventSubject(String symbol, String isin, String name, String sector, String industry,
                           BigDecimal marketCap, String marketCapCurrency, String country) {
    public EventSubject {
        symbol = symbol == null ? "" : symbol.strip().toUpperCase(Locale.ROOT);
        isin = isin == null ? "" : isin.strip().toUpperCase(Locale.ROOT);
        name = name == null ? "" : name.strip();
        sector = sector == null ? "" : sector.strip();
        industry = industry == null ? "" : industry.strip();
        marketCapCurrency = marketCapCurrency == null ? "" : marketCapCurrency.strip();
        country = country == null ? "" : country.strip();
    }

    public static EventSubject company(String symbol, String isin, String name) {
        return new EventSubject(symbol, isin, name, "", "", null, "", "");
    }

    public static EventSubject ofSymbol(String symbol) {
        return company(symbol, "", "");
    }

    public static EventSubject ofIsin(String isin) {
        return company("", isin, "");
    }

    /** Subject of an economic figure. */
    public static EventSubject country(String country) {
        return new EventSubject("", "", "", "", "", null, "", country);
    }

    public EventSubject withClassification(String newSector, String newIndustry) {
        return new EventSubject(symbol, isin, name, newSector, newIndustry, marketCap, marketCapCurrency, country);
    }

    public EventSubject withMarketCap(BigDecimal value, String currency) {
        return new EventSubject(symbol, isin, name, sector, industry, value, currency, country);
    }

    public boolean company() {
        return !symbol.isEmpty() || !isin.isEmpty();
    }

    /** A company known by its name only, because it has no share yet when its first day at an exchange is announced. */
    public boolean named() {
        return !company() && country.isEmpty() && !name.isEmpty();
    }

    /** Symbol, else ISIN, else name, else country: what a list shows first. */
    public String display() {
        return !symbol.isEmpty() ? symbol : !isin.isEmpty() ? isin : !name.isEmpty() ? name : country;
    }

    /** True when the text is this subject's symbol or ISIN, ignoring case. */
    public boolean identifiedBy(String text) {
        if (text == null || text.isBlank()) return false;
        String key = text.strip().toUpperCase(Locale.ROOT);
        return key.equals(symbol) || key.equals(isin);
    }

    /**
     * The same company or country as far as both sides can tell: equal ISIN when both know one,
     * otherwise equal symbol, for companies without either the equal name. A symbol alone can be
     * ambiguous across markets; callers that need certainty compare ISINs.
     */
    public boolean sameAs(EventSubject other) {
        if (other == null) return false;
        if (!isin.isEmpty() && !other.isin.isEmpty()) return isin.equals(other.isin);
        if (!symbol.isEmpty() && !other.symbol.isEmpty()) return symbol.equals(other.symbol);
        if (named() || other.named()) return named() && other.named() && name.equalsIgnoreCase(other.name);
        return !company() && !other.company() && country.equalsIgnoreCase(other.country);
    }

    /** Fills what this subject does not know from another observation of the same subject. */
    public EventSubject completedBy(EventSubject other) {
        if (other == null) return this;
        return new EventSubject(symbol.isEmpty() ? other.symbol : symbol, isin.isEmpty() ? other.isin : isin,
                name.isEmpty() ? other.name : name, sector.isEmpty() ? other.sector : sector,
                industry.isEmpty() ? other.industry : industry, marketCap == null ? other.marketCap : marketCap,
                marketCap == null ? other.marketCapCurrency : marketCapCurrency, country.isEmpty() ? other.country : country);
    }

    /**
     * The same subject after a newer observation: what identifies it stays as it was known first, what
     * changes over time (industry, market value) is taken from the newer one as far as it knows it.
     */
    public EventSubject updatedBy(EventSubject newer) {
        if (newer == null) return this;
        EventSubject known = completedBy(newer);
        return new EventSubject(known.symbol, known.isin, known.name, newer.sector.isEmpty() ? sector : newer.sector,
                newer.industry.isEmpty() ? industry : newer.industry, newer.marketCap == null ? marketCap : newer.marketCap,
                newer.marketCap == null ? marketCapCurrency : newer.marketCapCurrency, known.country);
    }
}
