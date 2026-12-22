package com.aresstack.aitrader.domain.insider;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One line of a published insider report.
 *
 * @param filingId           id of the report at the source, e.g. the accession number; lines of one
 *                           report share it
 * @param line               position of the line inside its report, starting at 1
 * @param symbol             ticker symbol of the issuer
 * @param person             reporting person as the report names it
 * @param personId           stable id of the person at the source; empty when the source gives none
 * @param role               function at the issuer, e.g. "Director"; empty when not stated
 * @param code               transaction code or wording exactly as delivered
 * @param shares             number of securities; null when not stated
 * @param price              price per security; null when not stated
 * @param value              total value; null when the source states none and it cannot be computed
 * @param currency           currency of price and value; empty when unknown
 * @param sharesAfter        holding after the transaction; null when not stated
 * @param transactionDate    day of the transaction, for a planned sale the announced day; null when not stated
 * @param publishedAt        when the report became public
 * @param sourceUrl          link to the original report
 * @param correction         true when the report corrects an earlier one
 * @param correctsFiledOn    for a correction: filing day of the report it corrects; null when unknown
 * @param derivative         true when the line concerns options or other derivative securities
 */
public record InsiderTransaction(String filingId, int line, String symbol, String person, String personId, String role,
                                 InsiderTransactionType type, String code, BigDecimal shares, BigDecimal price,
                                 BigDecimal value, String currency, BigDecimal sharesAfter, LocalDate transactionDate,
                                 Instant publishedAt, String sourceUrl, boolean correction, LocalDate correctsFiledOn,
                                 boolean derivative) {
    public InsiderTransaction {
        if (filingId == null || filingId.isBlank()) throw new IllegalArgumentException("Meldung ohne Kennung.");
        if (person == null || person.isBlank()) throw new IllegalArgumentException("Meldung ohne Person.");
        if (publishedAt == null) throw new IllegalArgumentException("Meldung ohne Veröffentlichungszeit.");
        type = type == null ? InsiderTransactionType.UNKNOWN : type;
        symbol = symbol == null ? "" : symbol.strip().toUpperCase(java.util.Locale.ROOT);
        person = person.strip();
        personId = personId == null ? "" : personId.strip();
        role = role == null ? "" : role.strip();
        code = code == null ? "" : code.strip();
        currency = currency == null ? "" : currency.strip();
        sourceUrl = sourceUrl == null ? "" : sourceUrl.strip();
        if (value == null && shares != null && price != null && price.signum() > 0) value = shares.multiply(price);
    }

    /** Persons are counted by the source's id, or by their name written the same way. */
    public String personKey() {
        if (!personId.isEmpty()) return "id:" + personId;
        return "name:" + person.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]+", " ").strip();
    }
}
