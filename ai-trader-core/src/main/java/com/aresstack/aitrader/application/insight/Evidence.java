package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Observation;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * The data an analysis method may read. Methods see nothing else of the application: no broker session, no
 * files, no keys. Every answer names its source, and a missing answer is a data gap the report states.
 *
 * <p>Blocking; analyses run on a worker thread.
 */
public interface Evidence {
    /** Under this name the closes of a security are kept in the data stock. */
    String CLOSE = "close";

    /** One trading day. */
    record Bar(LocalDate day, BigDecimal close, BigDecimal volume) {
    }

    /**
     * Daily prices of one security, oldest first.
     *
     * @param sourceId the data source they come from
     * @param venue    where they were traded, for the reader
     */
    record Prices(String sourceId, String venue, String currency, List<Bar> bars) {
        public Prices {
            bars = List.copyOf(bars);
        }

        /** The closes from a day on for the data stock, so that a later look at the past finds what was known when. */
        public List<Observation> closes(Hypothesis.Security security, LocalDate from, Instant read) {
            return bars.stream().filter(bar -> !bar.day().isBefore(from)).map(bar -> new Observation(sourceId, Observation.Layer.SOURCE, security.subject(), CLOSE, bar.close(), "", currency,
                    bar.day().atStartOfDay(ZoneOffset.UTC).toInstant(), null, read)).toList();
        }
    }

    /**
     * Headlines of a period.
     *
     * @param sourceId the data source they come from
     * @param note     what limits the list, e.g. a source that failed; empty when nothing does
     */
    record Headlines(String sourceId, List<NewsHeadline> items, String note) {
        public Headlines {
            items = List.copyOf(items);
            note = note == null ? "" : note;
        }
    }

    /** The closes of about {@code sessions} trading days that are over, when the source has them; empty when it does not know the security. */
    Optional<Prices> prices(Hypothesis.Security security, int sessions);

    /** The newest trading day that is over at the security's home market, whether or not anybody has its close; empty when that is not known. Answers at once. */
    default Optional<LocalDate> closed(Hypothesis.Security security) {
        return Optional.empty();
    }

    Headlines headlines(Instant since);

    /** The company's figures, read now when nobody has yet or they are too old; empty when there are none to be had. */
    Optional<SecurityFundamentals> fundamentals(String isin);

    /** A source of nothing: every report then consists of data gaps. */
    static Evidence none() {
        return new Evidence() {
            @Override public Optional<Prices> prices(Hypothesis.Security security, int sessions) {
                return Optional.empty();
            }

            @Override public Headlines headlines(Instant since) {
                return new Headlines("", List.of(), "Keine Nachrichtenquelle angebunden.");
            }

            @Override public Optional<SecurityFundamentals> fundamentals(String isin) {
                return Optional.empty();
            }
        };
    }
}
