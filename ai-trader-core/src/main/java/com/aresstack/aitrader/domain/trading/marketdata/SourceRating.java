package com.aresstack.aitrader.domain.trading.marketdata;

import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One candidate judged against the others at one moment.
 *
 * @param normalized       the price in the target currency; empty when it could not be converted
 * @param fxRate           rate used for the conversion, target currency units per unit of the candidate's currency; {@code null} when none was needed
 * @param effectiveQuality worst of the price's and the exchange rate's freshness
 * @param age              age of the price or of the exchange rate used, whichever is older; empty when either states no time
 * @param delay            longest known delay of price and exchange rate; {@code null} when one of them states none
 * @param deviationPercent distance from the middle of the other comparable sources, signed; empty with fewer than two
 * @param score            order of preference among the candidates; higher is better
 * @param refusals         per use, why the candidate may not serve it; a use that is missing here is allowed
 * @param findings         remarks for the user
 */
public record SourceRating(PriceCandidate candidate, Optional<BigDecimal> normalized, BigDecimal fxRate,
                           DataQuality effectiveQuality, Optional<Duration> age, Duration delay,
                           Optional<BigDecimal> deviationPercent,
                           PriceGrade grade, int score, Map<PriceUse, String> refusals, List<Finding> findings) {
    public static final String IMPLAUSIBLE = "QUOTE_IMPLAUSIBLE";
    public static final String UNVERIFIED_RULE = "QUOTE_RULE_UNVERIFIED";
    public static final String NOT_TRADABLE = "QUOTE_NOT_TRADABLE";

    public SourceRating {
        Objects.requireNonNull(candidate, "candidate");
        normalized = normalized == null ? Optional.empty() : normalized;
        Objects.requireNonNull(effectiveQuality, "effectiveQuality");
        age = age == null ? Optional.empty() : age;
        deviationPercent = deviationPercent == null ? Optional.empty() : deviationPercent;
        Objects.requireNonNull(grade, "grade");
        EnumMap<PriceUse, String> refused = new EnumMap<>(PriceUse.class);
        if (refusals != null) refused.putAll(refusals);
        refusals = Collections.unmodifiableMap(refused);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public boolean usableFor(PriceUse use) {
        return normalized.isPresent() && !refusals.containsKey(use);
    }

    /** Why the candidate may not serve a use; empty when it may. */
    public String refusal(PriceUse use) {
        return refusals.getOrDefault(use, normalized.isPresent() ? "" : "Kein vergleichbarer Kurs.");
    }
}
