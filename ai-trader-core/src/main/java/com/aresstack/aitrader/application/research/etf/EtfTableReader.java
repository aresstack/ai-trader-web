package com.aresstack.aitrader.application.research.etf;

import java.util.List;

/**
 * Reads an ETF table a user copied from a provider's page or export. The provider's column
 * names and number formats stay inside the reader.
 */
public interface EtfTableReader {
    /** Name of the provider, shown as the source of every imported value. */
    String provider();

    /** Address of the provider's ETF screener for the browser; empty when there is none. */
    String link();

    /**
     * @throws IllegalArgumentException with a message for the user when the text holds no readable table
     */
    List<EtfRawRow> read(String text);
}
