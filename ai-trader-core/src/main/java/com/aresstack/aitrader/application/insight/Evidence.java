package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Hypothesis;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The data an analysis method may read. Methods see nothing else of the application: no broker session, no
 * files, no keys. Every answer names its source, and a missing answer is a data gap the report states.
 *
 * <p>Blocking; analyses run on a worker thread.
 */
public interface Evidence {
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

    /** At least {@code sessions} trading days when the source has them; empty when it does not know the security. */
    Optional<Prices> prices(Hypothesis.Security security, int sessions);

    Headlines headlines(Instant since);

    /** The newest collected fundamentals; empty when none were ever collected for the security. */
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
