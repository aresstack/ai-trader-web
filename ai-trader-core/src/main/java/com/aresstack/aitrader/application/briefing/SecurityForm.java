package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.domain.Instrument;

import java.util.Locale;

/** What kind of security a page describes. It decides which questions make sense for it. */
public enum SecurityForm {
    STOCK("Aktie", "sie"),
    INDEX("Index", "er"),
    /** Exchange-traded and other funds. */
    FUND("Fonds", "er"),
    /** Warrants, certificates and other products that follow an underlying. */
    DERIVATIVE("Derivat", "es"),
    /** Bonds, currencies, commodities and whatever else has a price. */
    OTHER("Wertpapier", "es");

    private final String label;
    private final String pronoun;

    SecurityForm(String label, String pronoun) {
        this.label = label;
        this.pronoun = pronoun;
    }

    public String label() {
        return label;
    }

    /** The German pronoun, so a question reads naturally: "Warum bewegt sie sich?". */
    public String pronoun() {
        return pronoun;
    }

    /**
     * Read from the provider's category text. A security without one counts as a share, because the
     * provider leaves the category out for shares it knows only by name; the cards then simply show
     * what is there.
     */
    public static SecurityForm of(Instrument instrument) {
        if (instrument == null) return OTHER;
        if (instrument.isIndex()) return INDEX;
        String type = instrument.type().strip().toLowerCase(Locale.ROOT);
        if (type.contains("schein") || type.contains("zertifikat") || type.contains("warrant") || type.contains("certificate")
                || type.contains("knock") || type.contains("turbo") || type.contains("hebelprodukt")) return DERIVATIVE;
        if (type.contains("etf") || type.contains("fonds") || type.contains("fund") || type.contains("etc") || type.contains("etn")) return FUND;
        if (type.isEmpty() || type.contains("aktie") || type.contains("stock") || type.contains("share") || type.contains("equity")
                || type.contains("adr") || type.contains("gdr")) return STOCK;
        return OTHER;
    }
}
