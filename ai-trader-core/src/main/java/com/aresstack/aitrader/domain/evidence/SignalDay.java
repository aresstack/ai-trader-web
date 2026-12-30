package com.aresstack.aitrader.domain.evidence;

import java.time.LocalDate;
import java.util.Objects;

/**
 * A signal one share gave on one day.
 *
 * @param subject id of the {@link EvidenceSubject}
 * @param day     the trading day whose close gave the signal
 */
public record SignalDay(String isin, String name, Situation.Market market, String subject, LocalDate day) {
    public SignalDay {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(market, "market");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(day, "day");
        name = name == null || name.isBlank() ? isin : name.strip();
    }
}
