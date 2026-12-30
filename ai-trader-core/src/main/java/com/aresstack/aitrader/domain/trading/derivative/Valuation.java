package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.Finding;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Model figures of one product at one moment, per piece in the settlement currency. Only what the
 * inputs allow is filled; a model value is never a broker price and is always shown next to the
 * observed bid and ask.
 *
 * @param modelValue    theoretical value
 * @param intrinsic     value if the product were settled at the current underlying price
 * @param delta         change of the value per unit of the underlying, ratio included
 * @param omega         leverage at this point; valid for small moves only, never extrapolated
 * @param breakEvenUnderlying underlying price at the valuation date at which a purchase at the ask pays back
 * @param maxPayout     highest possible payout per piece, e.g. at or above the cap
 * @param deviationFromMid model value minus observed mid price; the measure of model quality
 * @param greeks        sensitivities calculated by the model, for sources that do not list them
 */
public record Valuation(String modelId, String modelVersion, Calibration calibration, Optional<BigDecimal> modelValue,
                        Optional<BigDecimal> intrinsic, Optional<BigDecimal> timeValue, Optional<BigDecimal> delta,
                        Optional<BigDecimal> omega, Optional<BigDecimal> impliedVolatility,
                        Optional<BigDecimal> breakEvenUnderlying, Optional<BigDecimal> maxPayout,
                        Optional<BigDecimal> deviationFromMid, List<Finding> findings, Optional<Greeks> greeks) {
    /**
     * How the value of one piece reacts, in the settlement currency.
     *
     * @param delta change when the underlying rises by one unit
     * @param gamma change of the delta when the underlying rises by one unit
     * @param theta change when a day passes and nothing else happens; negative for a loss
     * @param vega  change when the volatility rises by one percentage point
     */
    public record Greeks(BigDecimal delta, BigDecimal gamma, BigDecimal theta, BigDecimal vega) {
    }

    /** How far the model could be fitted to the observed prices. */
    public enum Calibration {
        /** The model reproduces the observed prices within tolerance. */
        CALIBRATED("kalibriert"),
        /** Values were calculated from the given inputs without a comparison price. */
        UNCALIBRATED("nicht kalibriert"),
        /** The fit needs an implausible volatility or misses the observed prices. */
        IMPLAUSIBLE("unplausibel"),
        /** Inputs are missing; only the figures that need none are filled. */
        INPUTS_MISSING("Eingaben fehlen"),
        /** No verified model exists for this product or its terms. */
        NO_MODEL("kein Modell");

        private final String label;

        Calibration(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public Valuation {
        modelId = modelId == null ? "" : modelId;
        modelVersion = modelVersion == null ? "" : modelVersion;
        Objects.requireNonNull(calibration, "calibration");
        modelValue = or(modelValue);
        intrinsic = or(intrinsic);
        timeValue = or(timeValue);
        delta = or(delta);
        omega = or(omega);
        impliedVolatility = or(impliedVolatility);
        breakEvenUnderlying = or(breakEvenUnderlying);
        maxPayout = or(maxPayout);
        deviationFromMid = or(deviationFromMid);
        findings = findings == null ? List.of() : List.copyOf(findings);
        greeks = greeks == null ? Optional.empty() : greeks;
    }

    /** Without sensitivities, when nothing could be calculated. */
    public Valuation(String modelId, String modelVersion, Calibration calibration, Optional<BigDecimal> modelValue, Optional<BigDecimal> intrinsic,
                     Optional<BigDecimal> timeValue, Optional<BigDecimal> delta, Optional<BigDecimal> omega, Optional<BigDecimal> impliedVolatility,
                     Optional<BigDecimal> breakEvenUnderlying, Optional<BigDecimal> maxPayout, Optional<BigDecimal> deviationFromMid,
                     List<Finding> findings) {
        this(modelId, modelVersion, calibration, modelValue, intrinsic, timeValue, delta, omega, impliedVolatility, breakEvenUnderlying,
                maxPayout, deviationFromMid, findings, Optional.empty());
    }

    private static Optional<BigDecimal> or(Optional<BigDecimal> value) {
        return value == null ? Optional.empty() : value;
    }

    public static Valuation none(String reason) {
        return new Valuation("", "", Calibration.NO_MODEL, null, null, null, null, null, null, null, null, null,
                List.of(Finding.warning(Finding.Codes.NO_VERIFIED_MODEL, reason)));
    }
}
