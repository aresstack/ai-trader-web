package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * What one share gives at the moment, measured or not.
 *
 * @param newestDay the last finished trading day looked at
 * @param signals   the signals of the asked number of days, newest first
 */
public record ShareReading(String isin, String name, Situation situation, LocalDate newestDay, List<SignalDay> signals) {
    /** Looks a share up; reads its prices when they are not there yet, so it must not run on the UI thread. */
    @FunctionalInterface
    public interface Reader {
        /**
         * @param security name, WKN or ISIN; empty for the security in focus
         * @throws IllegalArgumentException with a message for the reader when there is no such security or no prices of it
         */
        ShareReading read(String security, int tradingDays) throws Exception;

        /**
         * What became of a signal of this share, as {@link Evidence#past} tells it of the measured ones.
         *
         * @throws IllegalArgumentException as {@link #read} does
         */
        default PastCases past(String security, String subjectId, Situation situation, int days) throws Exception {
            return PastCases.none(days);
        }
    }

    public ShareReading {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(situation, "situation");
        Objects.requireNonNull(newestDay, "newestDay");
        name = name == null || name.isBlank() ? isin : name.strip();
        signals = List.copyOf(signals);
    }
}
