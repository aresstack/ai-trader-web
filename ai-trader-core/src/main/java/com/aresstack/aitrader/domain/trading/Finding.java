package com.aresstack.aitrader.domain.trading;

import java.util.List;
import java.util.Objects;

/**
 * One explained result of a check: a hint, a conflict or a refusal, with a stable code for tests
 * and assistants and a German text for the user.
 *
 * @param code    stable upper-case identifier, e.g. {@code FEE_UNKNOWN}; see {@link Codes}
 * @param message text for the user
 */
public record Finding(Severity severity, String code, String message) {
    public enum Severity {
        INFO,
        WARNING,
        /** The checked step must not go on; a risk-reducing sale is never blocked by a cost finding. */
        BLOCKING
    }

    /** Codes shared by several packages; a package adds its own under its prefix. */
    public static final class Codes {
        public static final String FEE_UNKNOWN = "FEE_UNKNOWN";
        public static final String FEE_ESTIMATED = "FEE_ESTIMATED";
        public static final String BELOW_VOLUME_TARGET = "BELOW_VOLUME_TARGET";
        public static final String SPLIT_IMPOSSIBLE = "SPLIT_IMPOSSIBLE";
        public static final String PRICE_GRID_UNKNOWN = "PRICE_GRID_UNKNOWN";
        public static final String HOLDINGS_UNRELIABLE = "HOLDINGS_UNRELIABLE";
        public static final String OVERSELL = "OVERSELL";
        public static final String CONCENTRATION_LIMIT = "CONCENTRATION_LIMIT";
        public static final String UNDERLYING_AMBIGUOUS = "UNDERLYING_AMBIGUOUS";
        public static final String DATA_STALE = "DATA_STALE";
        public static final String DATA_MISSING = "DATA_MISSING";
        public static final String HISTORY_TOO_SHORT = "HISTORY_TOO_SHORT";
        public static final String BAR_NOT_CLOSED = "BAR_NOT_CLOSED";
        public static final String THESIS_REFUTED = "THESIS_REFUTED";
        public static final String DEADLINE_PASSED = "DEADLINE_PASSED";
        public static final String NO_VERIFIED_MODEL = "NO_VERIFIED_MODEL";
        public static final String FX_MISSING = "FX_MISSING";
        public static final String VOLATILITY_MISSING = "VOLATILITY_MISSING";
        public static final String FILL_INDETERMINATE = "FILL_INDETERMINATE";
        public static final String INTRABAR_AMBIGUOUS = "INTRABAR_AMBIGUOUS";
        public static final String SMALL_SAMPLE = "SMALL_SAMPLE";
        public static final String NOT_AVAILABLE = "NOT_AVAILABLE";

        private Codes() {
        }
    }

    public Finding {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(code, "code");
        message = message == null ? "" : message;
    }

    public static Finding info(String code, String message) {
        return new Finding(Severity.INFO, code, message);
    }

    public static Finding warning(String code, String message) {
        return new Finding(Severity.WARNING, code, message);
    }

    public static Finding blocking(String code, String message) {
        return new Finding(Severity.BLOCKING, code, message);
    }

    public boolean blocks() {
        return severity == Severity.BLOCKING;
    }

    public static boolean anyBlocks(List<Finding> findings) {
        return findings.stream().anyMatch(Finding::blocks);
    }

    public static boolean contains(List<Finding> findings, String code) {
        return findings.stream().anyMatch(finding -> finding.code().equals(code));
    }
}
