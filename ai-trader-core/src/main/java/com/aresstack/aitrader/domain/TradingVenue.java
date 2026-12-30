package com.aresstack.aitrader.domain;

import java.util.List;
import java.util.Optional;

/**
 * The exchanges a private investor in Germany trades on, with the codes that stand for them. Every provider has its own
 * codes: a rule that prefers "ETR" means the exchange a broker calls "XTR".
 */
public enum TradingVenue {
    XETRA("Xetra", "XTR", "ETR", "XETR", "XETRA"),
    FRANKFURT("Frankfurt", "FRA", "XFRA"),
    TRADEGATE("Tradegate", "TDG", "TGT"),
    STUTTGART("Stuttgart", "STG", "STU"),
    DUESSELDORF("Düsseldorf", "DUS"),
    HAMBURG("Hamburg", "HAM"),
    HANNOVER("Hannover", "HAN"),
    MUNICH("München", "MUN"),
    BERLIN("Berlin", "BER");

    private final String label;
    private final List<String> codes;

    /** @param codes all codes in use, first the one that is stored for a choice */
    TradingVenue(String label, String... codes) {
        this.label = label;
        this.codes = List.of(codes);
    }

    public String label() {
        return label;
    }

    public String code() {
        return codes.getFirst();
    }

    public static Optional<TradingVenue> of(String code) {
        if (code == null) return Optional.empty();
        for (TradingVenue venue : values()) {
            if (venue.codes.stream().anyMatch(code.strip()::equalsIgnoreCase)) return Optional.of(venue);
        }
        return Optional.empty();
    }

    /** Whether two codes stand for the same exchange. */
    public static boolean same(String left, String right) {
        if (left == null || right == null) return false;
        return left.strip().equalsIgnoreCase(right.strip()) || of(left).isPresent() && of(left).equals(of(right));
    }

    /** The name of an exchange; the code itself where it is not one of these. */
    public static String nameOf(String code) {
        return of(code).map(TradingVenue::label).orElse(code);
    }
}
