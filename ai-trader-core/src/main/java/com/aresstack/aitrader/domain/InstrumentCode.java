package com.aresstack.aitrader.domain;

import java.util.Locale;
import java.util.stream.Stream;

/**
 * The short sign an instrument is recognised by where there is only room for a few characters, e.g. in the
 * title of a window. It is for display only: instruments are identified, compared and copied by their ISIN.
 *
 * <p>The provider's symbol comes first ({@code SAP}, {@code AAPL}), because it is remembered best. Without one
 * the ISIN is shortened: a German ISIN is {@code DE}, {@code 000}, the WKN and a check digit, so what remains
 * is the WKN. Papers from abroad show the WKN they have here as well.
 */
public final class InstrumentCode {
    /** Characters a code has at most, the length of a WKN; places that show codes are made for it. */
    public static final int LENGTH = 6;

    private InstrumentCode() {
    }

    /** The code of the instrument, longer than {@link #LENGTH} only when nothing shorter is known; never null. */
    public static String of(Instrument instrument) {
        if (instrument == null) return "";
        String symbol = clean(instrument.symbol());
        String wkn = wkn(instrument);
        String isin = Isin.shortForm(isin(instrument));
        return Stream.of(symbol, wkn, isin).filter(code -> !code.isEmpty() && code.length() <= LENGTH).findFirst()
                .or(() -> Stream.of(symbol, isin, clean(instrument.name()), clean(instrument.id()))
                        .filter(code -> !code.isEmpty()).findFirst())
                .orElse("");
    }

    /** The WKN, also when only the ISIN of a German paper is known; empty when there is none. */
    public static String wkn(Instrument instrument) {
        String wkn = clean(instrument.wkn());
        return wkn.isEmpty() ? Isin.wkn(isin(instrument)) : wkn;
    }

    /** The ISIN: the one given, or the provider's id when that is one. */
    public static String isin(Instrument instrument) {
        String isin = clean(instrument.isin());
        if (!isin.isEmpty()) return isin;
        return Isin.valid(instrument.id()) ? clean(instrument.id()) : "";
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
    }
}
