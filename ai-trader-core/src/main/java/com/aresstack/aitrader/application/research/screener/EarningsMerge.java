package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.EarningsDate.Phase;
import com.aresstack.aitrader.domain.research.screener.EarningsDate.Status;
import com.aresstack.aitrader.domain.research.screener.EarningsInfo;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Puts the broker's earnings date and the screener's value together. The broker's date always
 * stays; the screener fills what is missing and every filled field names its source. Nothing is
 * guessed: a past screener date is never presented as the next report, and two statements about
 * the same report that contradict each other are reported as a conflict.
 */
public final class EarningsMerge {
    /** Dates of the same report differ by days at most; a quarter lies between two reports. */
    static final long SAME_REPORT_DAYS = 14;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("dd.MM.yy");

    private EarningsMerge() {
    }

    public static EarningsInfo merge(Optional<EarningsDate> broker, String brokerName, EarningsDate screener,
                                     String screenerName, LocalDate today) {
        EarningsDate own = broker.filter(EarningsDate::known).orElse(null);
        EarningsDate other = screener == null ? EarningsDate.unknown() : screener;
        if (own == null) {
            if (!other.known()) {
                return new EarningsInfo(null, other.phase(), "", "", Status.UNKNOWN, false, "", other.raw());
            }
            Status status = other.status(today);
            return new EarningsInfo(other.date(), other.phase(), screenerName, other.phase() == Phase.UNKNOWN ? "" : screenerName,
                    status, status != Status.PAST, "", other.raw());
        }
        Phase phase = own.phase();
        String phaseSource = phase == Phase.UNKNOWN ? "" : brokerName;
        String conflict = "";
        if (other.known()) {
            if (other.date().isEqual(own.date())) {
                if (phase == Phase.UNKNOWN && other.phase() != Phase.UNKNOWN) {
                    phase = other.phase();
                    phaseSource = screenerName;
                } else if (other.phase() != Phase.UNKNOWN && other.phase() != phase) {
                    conflict = brokerName + ": " + own.phase().label() + ", " + screenerName + ": " + other.phase().label();
                }
            } else if (Math.abs(ChronoUnit.DAYS.between(own.date(), other.date())) <= SAME_REPORT_DAYS) {
                conflict = brokerName + " nennt " + DAY.format(own.date()) + ", " + screenerName + " " + DAY.format(other.date());
            }
        }
        Status status = own.status(today);
        return new EarningsInfo(own.date(), phase, brokerName, phaseSource, status, status != Status.PAST, conflict, other.raw());
    }

    /** The cell text: date, market phase, how far away, and the sources of supplemented fields. */
    public static String describe(EarningsInfo info, LocalDate today) {
        if (info.date() == null) {
            String raw = info.raw();
            if (raw.isEmpty() || raw.equals("-") || raw.equals("–")) return "–";
            return raw + " (Jahr unklar)";
        }
        StringBuilder text = new StringBuilder(info.conflicting() ? "⚠ " : "").append(SHORT_DAY.format(info.date()));
        if (info.phase() != Phase.UNKNOWN) text.append(" · ").append(info.phase().label());
        text.append(" · ").append(distance(info, today));
        text.append(" · ").append(sources(info));
        return text.toString();
    }

    /** Details for a tooltip: original text, sources and a conflict in full. */
    public static String explain(EarningsInfo info, LocalDate today) {
        StringBuilder text = new StringBuilder();
        if (info.date() == null) {
            text.append(info.raw().isEmpty() || info.raw().equals("-") ? "Kein Berichtstermin bekannt."
                    : "Originalangabe „" + info.raw() + "“: Das Jahr lässt sich nicht sicher bestimmen, daher kein Countdown.");
            return text.toString();
        }
        text.append("Berichtstermin ").append(DAY.format(info.date())).append(" (US-Handelstag, America/New_York)");
        if (info.phase() != Phase.UNKNOWN) text.append(", ").append(info.phase().label());
        text.append("\nDatum: ").append(info.dateSource());
        if (!info.phaseSource().isEmpty()) text.append(" · Marktphase: ").append(info.phaseSource());
        if (!info.raw().isEmpty()) text.append("\nOriginalangabe im Screener: ").append(info.raw());
        if (info.status() == Status.PAST) text.append("\nDieser Termin ist vergangen; der nächste Bericht ist nicht bekannt.");
        if (info.conflicting()) text.append("\nWiderspruch: ").append(info.conflict());
        return text.toString();
    }

    private static String distance(EarningsInfo info, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, info.date());
        if (days == 0) return "heute";
        if (days < 0) return "vergangen";
        return days == 1 ? "morgen" : "in " + days + " Tagen";
    }

    private static String sources(EarningsInfo info) {
        if (info.phaseSource().isEmpty() || info.phaseSource().equals(info.dateSource())) return info.dateSource();
        return info.dateSource() + ", Phase: " + info.phaseSource();
    }
}
