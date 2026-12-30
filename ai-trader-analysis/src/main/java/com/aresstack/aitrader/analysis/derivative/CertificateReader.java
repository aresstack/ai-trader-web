package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read the terms only certificates have from labelled cells: bonus level, participation, factor,
 * nominal, coupon, protection and the days of an express certificate. Read what the cells state;
 * list what had to be concluded in {@code unverified}.
 */
final class CertificateReader {
    static final List<String> BONUS = List.of("Bonuslevel", "Bonus-Level", "Bonus Level", "Bonuskurs", "Bonusniveau", "Bonusschwelle", "Bonus");
    static final List<String> PARTICIPATION = List.of("Partizipationsrate", "Partizipationsfaktor", "Partizipation", "Teilhabe", "Partizipationsrate Gewinn");
    static final List<String> FACTOR = List.of("Faktor", "Hebelfaktor", "Hebel", "Hebel konstant");
    static final List<String> NOMINAL = List.of("Nominal", "Nominalbetrag", "Nennwert", "Nennbetrag", "Stückelung");
    static final List<String> COUPON = List.of("Kupon", "Kupon p.a.", "Coupon", "Zinssatz", "Zinssatz p.a.", "Verzinsung", "Zins p.a.", "Zins", "Ertrag p.a.");
    static final List<String> PROTECTION = List.of("Kapitalschutz", "Kapitalschutzlevel", "Kapitalschutzhöhe", "Kapitalgarantie", "Mindestrückzahlung in %");
    static final List<String> REDEMPTION = List.of("Auszahlungslevel", "Rückzahlungslevel", "Tilgungslevel", "Expresslevel", "Express-Level", "Auszahlungsniveau");
    static final List<String> NEXT_DAY = List.of("Nächster Bewertungstermin", "Nächster Bewertungstag", "Nächster Beobachtungstag");
    static final List<String> START_DAY = List.of("Ausgabetag", "Emissionstag", "Emissionsdatum", "Laufzeitbeginn", "Valuta");
    static final List<String> TOUCHED = List.of("Barriere berührt", "Barriere verletzt", "Barriere gebrochen", "Bonus verfallen");
    static final List<String> INTACT = List.of("Barriere intakt", "Bonuschance intakt");
    static final List<String> OBSERVATION = List.of("Barrierebeobachtung", "Beobachtung der Barriere", "Beobachtung");

    private CertificateReader() {
    }

    static CertificateTerms read(ProductType type, Map<String, String> cells, LocalDate valuation, LocalDate collected, Set<String> unverified) {
        CertificateTerms terms = CertificateTerms.NONE;
        switch (type) {
            case BONUS_CERTIFICATE, REVERSE_BONUS_CERTIFICATE -> {
                terms = terms.withBonusLevel(GermanCells.number(TermsReader.cell(cells, BONUS)).orElse(null)).withBarrier(touched(cells), false);
            }
            case OUTPERFORMANCE_CERTIFICATE, RANGE_CERTIFICATE -> {
                BigDecimal participation = share(TermsReader.cell(cells, PARTICIPATION));
                if (participation == null && type == ProductType.RANGE_CERTIFICATE) {
                    participation = BigDecimal.valueOf(2);
                    unverified.add("participation");
                }
                terms = terms.withParticipation(participation);
            }
            case FACTOR_LONG, FACTOR_SHORT -> terms = terms.withFactor(GermanCells.number(TermsReader.cell(cells, FACTOR)).orElse(null));
            case REVERSE_CONVERTIBLE -> terms = terms.withNominal(GermanCells.number(TermsReader.cell(cells, NOMINAL)).orElse(null))
                    .withCoupon(percent(TermsReader.cell(cells, COUPON))).withBarrier(touched(cells), atEnd(cells, false));
            case CAPITAL_PROTECTION -> {
                BigDecimal protection = share(TermsReader.cell(cells, PROTECTION));
                BigDecimal participation = share(TermsReader.cell(cells, PARTICIPATION));
                if (protection == null) unverified.add("protection");
                if (participation == null) unverified.add("participation");
                terms = terms.withNominal(GermanCells.number(TermsReader.cell(cells, NOMINAL)).orElse(null))
                        .withProtection(protection == null ? BigDecimal.ONE : protection).withParticipation(participation == null ? BigDecimal.ONE : participation);
            }
            case EXPRESS_CERTIFICATE -> {
                LocalDate start = GermanCells.date(TermsReader.cell(cells, START_DAY)).orElse(null);
                terms = terms.withNominal(GermanCells.number(TermsReader.cell(cells, NOMINAL)).orElse(null))
                        .withCoupon(percent(TermsReader.cell(cells, COUPON)))
                        .withRedemption(GermanCells.number(TermsReader.cell(cells, REDEMPTION)).orElse(null), start,
                                observationDays(GermanCells.date(TermsReader.cell(cells, NEXT_DAY)).orElse(null), valuation, collected, unverified))
                        .withBarrier(touched(cells), atEnd(cells, true));
            }
            default -> {
                return CertificateTerms.NONE;
            }
        }
        return terms;
    }

    /**
     * The days an express certificate may pay back early. Pages state the next one at best; the
     * others are taken a year apart, counted back from the last valuation day.
     */
    private static List<LocalDate> observationDays(LocalDate next, LocalDate valuation, LocalDate collected, Set<String> unverified) {
        if (valuation == null) return next == null ? List.of() : List.of(next);
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = valuation.minusYears(1); day.isAfter(collected) && days.size() < 12; day = day.minusYears(1)) days.add(day);
        if (next != null && next.isBefore(valuation)) {
            days.removeIf(day -> Math.abs(java.time.temporal.ChronoUnit.DAYS.between(day, next)) < 45);
            days.add(next);
        }
        if (!days.isEmpty()) unverified.add("observationDays");
        return days;
    }

    private static Boolean touched(Map<String, String> cells) {
        String touched = GermanCells.lower(TermsReader.cell(cells, TOUCHED)).strip();
        if (!touched.isEmpty()) return touched.startsWith("ja") || touched.equals("x");
        String intact = GermanCells.lower(TermsReader.cell(cells, INTACT)).strip();
        return intact.isEmpty() ? null : intact.startsWith("nein");
    }

    private static boolean atEnd(Map<String, String> cells, boolean otherwise) {
        String text = GermanCells.lower(TermsReader.cell(cells, OBSERVATION));
        if (text.isBlank()) return otherwise;
        return text.contains("ende") || text.contains("bewertungstag") || text.contains("stichtag") || text.contains("europ");
    }

    /** "8,50 %" as 0.085. */
    private static BigDecimal percent(String cell) {
        return GermanCells.number(cell).map(value -> value.movePointLeft(2)).orElse(null);
    }

    /** "150 %" and "1,5" alike as 1.5; a plain number above ten can only be a percentage. */
    private static BigDecimal share(String cell) {
        return GermanCells.number(cell).filter(value -> value.signum() > 0)
                .map(value -> cell.contains("%") || value.compareTo(BigDecimal.TEN) > 0 ? value.movePointLeft(2) : value).orElse(null);
    }
}
