package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.domain.FundamentalFigure;

import java.util.Locale;

/**
 * One name for the same row of every source, so the revenue a company filed with an authority and the revenue the
 * broker's page shows are one row and not two. A row without a common name keeps the provider's.
 */
public final class FigureNames {
    public static final String REVENUE = "Umsatz";
    public static final String NET_INCOME = "Jahresüberschuss";
    public static final String EARNINGS_PER_SHARE = "Ergebnis je Aktie";
    public static final String DIVIDEND_PER_SHARE = "Dividende je Aktie";
    public static final String EQUITY = "Eigenkapital";
    public static final String TOTAL_ASSETS = "Bilanzsumme";
    public static final String EQUITY_RATIO = "Eigenkapitalquote";
    public static final String EBITDA = "EBITDA";

    private FigureNames() {
    }

    /** The common name of a provider's row, e.g. "Ergebnis je Aktie" for "Ergebnisse je Aktie netto". */
    public static String common(String label) {
        if (label == null) return "";
        String text = label.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").replaceAll("[* ]+$", "").replaceAll(" \\(.*\\)$", "");
        if (text.equals("umsatz") || text.equals("umsatzerlöse")) return REVENUE;
        if (text.matches("(konzern-?)?jahresüberschuss(/.*)?")) return NET_INCOME;
        if (text.matches("(ergebnis|ergebnisse|gewinn|gewinne) je aktie( netto| unverwässert)?")) return EARNINGS_PER_SHARE;
        if (text.equals("dividende") || text.equals("dividende je aktie")) return DIVIDEND_PER_SHARE;
        if (text.equals("eigenkapital")) return EQUITY;
        if (text.equals("eigenkapitalquote")) return EQUITY_RATIO;
        if (text.equals("bilanzsumme")) return TOTAL_ASSETS;
        if (text.equals("ebitda")) return EBITDA;
        return label.strip();
    }

    /** The same figure under its common name. */
    public static FundamentalFigure common(FundamentalFigure figure) {
        String name = common(figure.label());
        return name.equals(figure.label()) ? figure
                : new FundamentalFigure(name, figure.period(), figure.value(), figure.unit(), figure.kind(), figure.rawText(), figure.origin());
    }
}
