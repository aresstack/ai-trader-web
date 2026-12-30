package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Interpret a provider's master data page or a finder row as contract terms. Read only what the
 * cells state; list every term that was inferred instead of read in {@code unverified}. Never
 * resolve the underlying here: that link comes from the data package.
 */
final class TermsReader {
    private static final List<String> TYPE = List.of("Typ", "Produkttyp", "Optionsscheintyp", "Zertifikattyp", "Zertifikatetyp",
            "Art", "Optionstyp", "Call/Put", "Gattung", "Wertpapiertyp");
    private static final List<String> STRIKE = List.of("Basispreis", "Strike", "Startwert", "Startkurs", "Referenzkurs", "Basispreis (Startwert)");
    private static final List<String> REVERSE_LEVEL = List.of("Reverselevel", "Reverse-Level", "Reverse Level");
    private static final List<String> CAP = List.of("Cap", "Cap-Niveau", "Cap (Kursobergrenze)", "Kursobergrenze");
    private static final List<String> BARRIER = List.of("Knock-Out", "Knock Out", "Knock-Out-Barriere", "Knock-Out-Schwelle", "Barriere", "K.O.-Barriere",
            "Sicherheitslevel", "Sicherheitsbarriere", "Sicherheitsschwelle", "Bonusbarriere", "Kursschwelle");
    private static final List<String> RATIO = List.of("Bezugsverhältnis", "Bez.Verh.", "Bezugsverh.", "Ratio");
    private static final List<String> VALUATION = List.of("Bewertungstag", "Bewertungstermin", "Letzter Bewertungstag");
    private static final List<String> MATURITY = List.of("Fälligkeit", "Fälligkeitstag", "Rückzahlungstag", "Zahltag", "Letzter Handelstag", "Laufzeit bis");
    private static final List<String> ISSUER = List.of("Emittent");
    private static final List<String> UNDERLYING_CURRENCY = List.of("Währung Basiswert", "Basiswertwährung", "Währung des Basiswerts");
    private static final List<String> SETTLEMENT_CURRENCY = List.of("Währung", "Handelswährung", "Auszahlungswährung", "Währung Produkt");
    private static final List<String> MINIMUM = List.of("Mindestbetrag", "Mindestrückzahlung", "Mindestauszahlung");
    private static final List<String> QUANTO = List.of("Quanto", "Währungsgesichert", "Währungssicherung");
    private static final List<String> ADJUSTED = List.of("Angepasst", "Anpassung", "Kapitalmaßnahme");

    private TermsReader() {
    }

    static DerivativeTerms read(ProductSheet sheet) {
        Map<String, String> cells = sheet.fields();
        String typeText = cell(cells, TYPE) + " " + sheet.product().name();
        return build(sheet.product(), typeOf(typeText, null), cells, sheet.source(), sheet.collectedAt(),
                cell(cells, TYPE).isBlank());
    }

    static Optional<DerivativeTerms> read(FinderKind kind, DerivativeHit hit, Instant collectedAt) {
        return read(kind, hit, null, collectedAt);
    }

    /**
     * Read a finder row.
     *
     * @param searched the kind the search was limited to, which the row itself often does not repeat; {@code null} when unknown
     */
    static Optional<DerivativeTerms> read(FinderKind kind, DerivativeHit hit, ProductType searched, Instant collectedAt) {
        if (hit.wkn().isBlank() && hit.isin().isBlank()) return Optional.empty();
        Map<String, String> cells = hit.cells();
        String typeCell = cell(cells, TYPE);
        ProductType type = typeOf(typeCell + " " + hit.name(), kind);
        boolean known = searched != null && searched != ProductType.UNKNOWN && searched != ProductType.OTHER_CERTIFICATE;
        if (known && (type == ProductType.UNKNOWN || type == ProductType.OTHER_CERTIFICATE)) {
            type = searched;
            typeCell = searched.label();
        }
        boolean capped = !cell(cells, CAP).isBlank();
        if (type == ProductType.CLASSIC_CALL && capped) type = ProductType.DISCOUNT_CALL;
        if (type == ProductType.CLASSIC_PUT && capped) type = ProductType.DISCOUNT_PUT;
        if (type == ProductType.BONUS_CERTIFICATE && againstTheRise(cells)) type = ProductType.REVERSE_BONUS_CERTIFICATE;
        if (type.hasBarrier() && cell(cells, BARRIER).isBlank() && cell(cells, STRIKE).isBlank() && !cell(cells, CertificateReader.FACTOR).isBlank()) {
            // The leverage search lists factor certificates among the knock-out products; they have a leverage but no level.
            type = type == ProductType.TURBO_LONG ? ProductType.FACTOR_LONG : ProductType.FACTOR_SHORT;
        }
        if (type == ProductType.UNKNOWN) return Optional.empty();
        InstrumentRef product = new InstrumentRef("", hit.wkn(), hit.isin(), hit.name());
        return Optional.of(build(product, type, cells, "Finder", collectedAt, typeCell.isBlank()));
    }

    /** A bonus certificate for falling prices names a reverse level, and its barrier lies above the bonus level. */
    private static boolean againstTheRise(Map<String, String> cells) {
        if (!cell(cells, REVERSE_LEVEL).isBlank()) return true;
        Optional<BigDecimal> bonus = GermanCells.number(cell(cells, CertificateReader.BONUS));
        Optional<BigDecimal> barrier = GermanCells.number(cell(cells, BARRIER));
        return bonus.isPresent() && barrier.isPresent() && barrier.get().compareTo(bonus.get()) > 0;
    }

    private static DerivativeTerms build(InstrumentRef product, ProductType type, Map<String, String> cells, String source,
                                         Instant collectedAt, boolean typeInferred) {
        Set<String> unverified = new LinkedHashSet<>();
        if (typeInferred && type != ProductType.UNKNOWN) unverified.add("type");

        String strikeCell = cell(cells, STRIKE);
        if (type == ProductType.REVERSE_BONUS_CERTIFICATE && !cell(cells, REVERSE_LEVEL).isBlank()) strikeCell = cell(cells, REVERSE_LEVEL);
        BigDecimal strike = GermanCells.number(strikeCell).orElse(null);
        BigDecimal cap = GermanCells.number(cell(cells, CAP)).orElse(null);
        String barrierCell = cell(cells, BARRIER);
        BigDecimal barrier = GermanCells.number(barrierCell).orElse(null);

        String ratioCell = cell(cells, RATIO);
        BigDecimal ratio = GermanCells.ratio(ratioCell).orElse(null);
        // Flag a ratio above one: providers write both "pieces : underlying" and the reverse.
        if (ratio != null && (ratio.compareTo(BigDecimal.ONE) > 0 || !GermanCells.colonRatio(ratioCell) && ratioCell.contains(":"))) {
            unverified.add("ratio");
        }

        LocalDate maturity = GermanCells.date(cell(cells, MATURITY)).orElse(null);
        LocalDate valuation = GermanCells.date(cell(cells, VALUATION)).orElse(null);
        if (valuation == null && maturity != null) {
            valuation = maturity;
            unverified.add("valuationDate");
        }

        String underlyingCurrency = GermanCells.currency(cell(cells, UNDERLYING_CURRENCY)).orElse(null);
        if (underlyingCurrency == null) {
            underlyingCurrency = GermanCells.currency(strikeCell).or(() -> GermanCells.currency(barrierCell)).orElse(null);
            if (underlyingCurrency != null) unverified.add("underlyingCurrency");
        }
        String settlementCurrency = GermanCells.currency(cell(cells, SETTLEMENT_CURRENCY)).orElse(null);
        if (settlementCurrency == null) {
            settlementCurrency = "EUR";
            unverified.add("settlementCurrency");
        }

        String minimumCell = cell(cells, MINIMUM);
        Money minimum = null;
        Optional<BigDecimal> minimumAmount = GermanCells.number(minimumCell);
        if (minimumAmount.isPresent()) {
            minimum = new Money(minimumAmount.get(), GermanCells.currency(minimumCell).orElse(settlementCurrency));
        }

        boolean quanto = yes(cell(cells, QUANTO)) || GermanCells.lower(product.name()).contains("quanto");
        boolean adjusted = yes(cell(cells, ADJUSTED));
        if (type.hasBarrier() && barrier == null && strike != null) {
            // A finder row of a knock-out product often states only one level; do not assume it is both.
            unverified.add("barrier");
        }
        LocalDate collected = LocalDate.ofInstant(collectedAt == null ? Instant.EPOCH : collectedAt, java.time.ZoneOffset.UTC);
        CertificateTerms certificate = CertificateReader.read(type, cells, valuation, collected, unverified);
        return new DerivativeTerms(product, type, Optional.empty(), underlyingCurrency, settlementCurrency, strike, cap, barrier,
                ratio, valuation, maturity, minimum, quanto, adjusted, cell(cells, ISSUER), unverified, source, collectedAt, certificate);
    }

    /** Tell the product kind from the provider's wording; anything unclear stays unknown. */
    static ProductType typeOf(String text, FinderKind kind) {
        String lower = GermanCells.lower(text);
        boolean call = lower.contains("call") || lower.contains("bull") || lower.contains("long");
        boolean put = lower.contains("put") || lower.contains("bear") || lower.contains("short");
        if (call && put) return ProductType.UNKNOWN;
        if (lower.contains("faktor")) return call ? ProductType.FACTOR_LONG : put ? ProductType.FACTOR_SHORT : ProductType.OTHER_CERTIFICATE;
        boolean knockOut = lower.contains("turbo") || lower.contains("knock") || lower.contains("mini future") || lower.contains("mini-future")
                || lower.contains("hebel");
        if (knockOut) return call ? ProductType.TURBO_LONG : put ? ProductType.TURBO_SHORT : ProductType.UNKNOWN;
        if (lower.contains("discount")) {
            return call ? ProductType.DISCOUNT_CALL : put ? ProductType.DISCOUNT_PUT : ProductType.DISCOUNT_CERTIFICATE;
        }
        if (call) return ProductType.CLASSIC_CALL;
        if (put) return ProductType.CLASSIC_PUT;
        if (lower.contains("bonus")) return lower.contains("reverse") ? ProductType.REVERSE_BONUS_CERTIFICATE : ProductType.BONUS_CERTIFICATE;
        if (lower.contains("express")) return ProductType.EXPRESS_CERTIFICATE;
        if (lower.contains("aktienanleihe") || lower.contains("reverse convertible")) return ProductType.REVERSE_CONVERTIBLE;
        if (lower.contains("kapitalschutz") || lower.contains("garantie")) return ProductType.CAPITAL_PROTECTION;
        if (lower.contains("outperformance")) return ProductType.OUTPERFORMANCE_CERTIFICATE;
        if (lower.contains("bandbreite") || lower.contains("sprint")) return ProductType.RANGE_CERTIFICATE;
        if (lower.contains("basket") || lower.contains("korb")) return ProductType.BASKET_CERTIFICATE;
        if (lower.contains("index-zertifikat") || lower.contains("indexzertifikat") || lower.contains("partizipation") || lower.contains("tracker")) {
            return ProductType.INDEX_CERTIFICATE;
        }
        if (lower.contains("zertifikat") || lower.contains("anleihe")) return ProductType.OTHER_CERTIFICATE;
        return kind == FinderKind.CERTIFICATES ? ProductType.OTHER_CERTIFICATE : ProductType.UNKNOWN;
    }

    private static boolean yes(String cell) {
        String lower = GermanCells.lower(cell).strip();
        return lower.equals("ja") || lower.equals("yes") || lower.equals("true") || lower.equals("x");
    }

    /** Find a cell by any of its known labels, ignoring case, a trailing colon and surrounding blanks. */
    static String cell(Map<String, String> cells, List<String> labels) {
        for (String label : labels) {
            for (Map.Entry<String, String> entry : cells.entrySet()) {
                String key = entry.getKey() == null ? "" : entry.getKey().strip();
                if (key.endsWith(":")) key = key.substring(0, key.length() - 1).strip();
                if (key.equalsIgnoreCase(label) && entry.getValue() != null && !entry.getValue().isBlank()) return entry.getValue();
            }
        }
        return "";
    }
}
