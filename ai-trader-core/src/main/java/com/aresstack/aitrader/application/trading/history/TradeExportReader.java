package com.aresstack.aitrader.application.trading.history;

import com.aresstack.aitrader.domain.trading.history.ImportPreview;
import com.aresstack.aitrader.domain.trading.history.ImportSource;

/**
 * Reads one export type of a broker: detects the character set, skips the variable preamble,
 * checks the columns, parses German numbers and dates and derives buy or sell from the signed
 * quantity of exactly this export type. One reader per export type; nothing is uploaded.
 */
public interface TradeExportReader {
    ImportSource.Kind kind();

    /** Whether the content looks like this reader's export type. */
    boolean recognises(byte[] content);

    /** Parse without storing anything. */
    ImportPreview read(String fileName, byte[] content);
}
