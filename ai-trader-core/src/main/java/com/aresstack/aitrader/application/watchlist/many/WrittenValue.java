package com.aresstack.aitrader.application.watchlist.many;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * One security as somebody has written it down, in a list of names or in a table.
 *
 * @param text   what stands there for it, as one would quote it
 * @param isin   the ISIN that was named with it; empty when there is none
 * @param wkn    the WKN, or what looks like one; empty when there is none
 * @param name   what it is called there; empty when only numbers stand there
 * @param symbol its ticker, where one is named beside the name; else empty
 * @param group  the group it was listed in; empty for none
 */
public record WrittenValue(String text, String isin, String wkn, String name, String symbol, String group) {
    public WrittenValue {
        isin = clean(isin).toUpperCase(Locale.ROOT);
        wkn = clean(wkn).toUpperCase(Locale.ROOT);
        name = clean(name);
        symbol = clean(symbol);
        group = clean(group);
        String said = clean(text);
        text = !said.isEmpty() ? said : Stream.of(name, symbol, wkn, isin).filter(part -> !part.isEmpty()).findFirst().orElse("");
    }

    /** What a person types for one security. */
    public static WrittenValue of(String text) {
        List<WrittenValue> read = ValueText.read(text).values();
        return read.size() == 1 ? read.getFirst() : new WrittenValue(text, "", "", text, "", "");
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    public WrittenValue in(String other) {
        return new WrittenValue(text, isin, wkn, name, symbol, other);
    }

    /** Whether there is anything to look for. */
    boolean known() {
        return !isin.isEmpty() || !wkn.isEmpty() || !name.isEmpty() || !symbol.isEmpty();
    }

    /** The same for the same security, as far as that can be told from what was written. */
    String key() {
        return !isin.isEmpty() ? isin : !wkn.isEmpty() ? wkn : (name + "\t" + symbol).toLowerCase(Locale.ROOT);
    }
}
