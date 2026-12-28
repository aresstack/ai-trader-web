package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.CountryLink;

import java.util.List;

/**
 * Where the entered connections between companies and countries are kept. A newer statement about the same
 * company, country and kind replaces the older one for reading; the older one stays in the store.
 */
public interface CountryLinkStore {
    void save(CountryLink link);

    /** Withdraws the statement about this company, country and kind; nothing is erased. */
    void retire(String subject, String country, CountryLink.Kind kind, java.time.Instant at);

    /** When a statement about the company was last entered or withdrawn; null when never. */
    java.time.Instant changed(String subject);

    /** The current statements about one company. */
    List<CountryLink> of(String subject);

    /** The current statements that connect any company with the country. */
    List<CountryLink> to(String country);
}
