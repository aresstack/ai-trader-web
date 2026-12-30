package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductKinds;

import java.util.Locale;

/** What search hits are sorted into, in the order of the tabs above them. Every hit belongs to exactly one. */
public enum HitKind {
    SHARE("Aktien", ""),
    INDEX("Indizes", ""),
    /** A well-known name has more of these than of anything else. */
    PRODUCT("Scheine", "Optionsscheine, Knock-outs und Zertifikate"),
    /** With the ETFs, which the instruments do not tell from other funds. */
    FUND("Fonds", "Fonds und ETFs"),
    BOND("Anleihen", ""),
    OTHER("Weitere", "Währungen, Rohstoffe, Futures und Werte, deren Art der Broker nicht nennt");

    private final String label;
    private final String meaning;

    HitKind(String label, String meaning) {
        this.label = label;
        this.meaning = meaning;
    }

    public String label() {
        return label;
    }

    /** What belongs to it, where the label does not say it all; otherwise empty. */
    public String meaning() {
        return meaning;
    }

    public static HitKind of(Instrument instrument) {
        if (instrument.isIndex()) return INDEX;
        if (ProductKinds.issued(instrument)) return PRODUCT;
        return switch (instrument.type().strip().toLowerCase(Locale.ROOT)) {
            case "aktie" -> SHARE;
            case "fonds", "etf", "etc", "etn" -> FUND;
            case "anleihe" -> BOND;
            default -> OTHER;
        };
    }
}
