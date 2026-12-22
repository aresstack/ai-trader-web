package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceUse;
import com.aresstack.aitrader.domain.trading.marketdata.SourceRating;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** A consolidated picture as texts for a table, so every surface words it the same way. */
public final class PriceSourceTable {
    private PriceSourceTable() {
    }

    /**
     * @param tradable the word shown in the "handelbar" column: "ja" only for a current two-sided venue quote
     * @param detail   everything behind the row: derivation, per-use refusals and remarks, one per line
     */
    public record Row(String source, String kind, String price, String currency, String age, String deviation, String grade,
                      String gradeLabel, String tradable, String analysis, String alert, String order, String origin,
                      String detail, SourceRating rating) {
    }

    public static List<Row> rows(ConsolidatedPrice price) {
        List<Row> rows = new ArrayList<>();
        for (SourceRating rating : price.ratings()) {
            PriceCandidate candidate = rating.candidate();
            String shown = rating.normalized().map(PriceSourceTable::number).orElse("–");
            String currency = rating.normalized().isPresent() ? price.currency() : "";
            String origin = candidate.derivation();
            if (rating.fxRate() != null) {
                origin = (origin.isEmpty() ? "" : origin + "; ") + number(candidate.price()) + " " + candidate.currency()
                        + " umgerechnet mit " + rating.fxRate().setScale(4, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
            }
            List<String> detail = new ArrayList<>();
            if (!candidate.derivation().isEmpty()) detail.add("Herkunft: " + candidate.derivation());
            if (candidate.knownDelay() != null && !candidate.knownDelay().isZero()) {
                detail.add("Bekannte Verzögerung: " + PriceRater.duration(candidate.knownDelay()));
            }
            for (PriceUse use : PriceUse.values()) {
                detail.add(use.label() + ": " + (rating.usableFor(use) ? "geeignet" : "nicht geeignet – " + rating.refusal(use)));
            }
            rating.findings().stream().map(Finding::message).filter(message -> !message.isBlank()).forEach(detail::add);
            rows.add(new Row(candidate.sourceLabel(), candidate.kind().label(), shown, currency,
                    rating.age().map(PriceRater::duration).orElse(rating.normalized().isPresent() ? "unbekannt" : ""),
                    rating.deviationPercent().map(PriceRater::signedPercent).orElse(""), rating.grade().mark(), rating.grade().label(),
                    candidate.tradable() ? "ja" : "nein", mark(rating, PriceUse.ANALYSIS), mark(rating, PriceUse.ALERT),
                    mark(rating, PriceUse.ORDER), origin, String.join("\n", detail), rating));
        }
        return rows;
    }

    /** One line per use: which source was chosen, or that none qualifies. */
    public static List<String> selection(ConsolidatedPrice price) {
        List<String> lines = new ArrayList<>();
        for (PriceUse use : PriceUse.values()) {
            lines.add(use.label() + ": " + price.best(use).map(rating -> number(rating.normalized().orElseThrow()) + " " + price.currency()
                    + " – " + rating.candidate().sourceLabel() + " (" + rating.grade().label() + ")").orElse("keine geeignete Quelle"));
        }
        return lines;
    }

    public static String findings(ConsolidatedPrice price) {
        return price.findings().stream().map(Finding::message).collect(Collectors.joining("\n"));
    }

    private static String mark(SourceRating rating, PriceUse use) {
        return rating.usableFor(use) ? "✓" : "–";
    }

    /** German notation with at least two and at most four decimals. */
    public static String number(BigDecimal value) {
        BigDecimal rounded = value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        if (rounded.scale() < 2) rounded = rounded.setScale(2);
        String plain = rounded.toPlainString();
        int dot = plain.indexOf('.');
        String whole = plain.substring(0, dot);
        String fraction = plain.substring(dot + 1);
        boolean negative = whole.startsWith("-");
        if (negative) whole = whole.substring(1);
        StringBuilder grouped = new StringBuilder();
        for (int i = 0; i < whole.length(); i++) {
            if (i > 0 && (whole.length() - i) % 3 == 0) grouped.append('.');
            grouped.append(whole.charAt(i));
        }
        return (negative ? "−" : "") + grouped + "," + fraction;
    }
}
