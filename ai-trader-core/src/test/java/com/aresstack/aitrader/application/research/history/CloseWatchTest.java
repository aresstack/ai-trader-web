package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A line in the log where the stored days and the running quote contradict each other, and only there. */
class CloseWatchTest {
    private static final Listing NEW_YORK = listing("NYSE", "USD"), FRANKFURT = listing("ETR", "EUR");
    /** A Tuesday, half an hour before the opening in New York. */
    private static final Instant TUESDAY = Instant.parse("2031-03-11T13:00:00Z");

    private final List<String> lines = new ArrayList<>();
    private final Logger log = Logger.getLogger(CloseWatch.class.getName());
    private final Handler ear = new Handler() {
        @Override public void publish(LogRecord line) {
            if (line.getLevel() == Level.WARNING) lines.add(line.getMessage());
        }

        @Override public void flush() {
        }

        @Override public void close() {
        }
    };
    private final CloseWatch watch;

    /** Closes at 90 on Wednesday, 95 on Thursday, 100 on Friday and 110 on Monday. */
    CloseWatchTest() {
        CachedDailyHistory history = new CachedDailyHistory(new CachedDailyHistory.Source() {
            @Override public Optional<CachedDailyHistory.Target> resolve(String isin, String name, HomeMarket market) {
                return Optional.of(new CachedDailyHistory.Target("i-a", "AAAT", "Alphatest Corp", "", NEW_YORK, true));
            }

            @Override public List<DailyBar> bars(CachedDailyHistory.Target target, LocalDate from, HomeMarket market) {
                return List.of(bar(5, 90), bar(6, 95), bar(7, 100), bar(10, 110));
            }
        }, CachedDailyHistory.Store.none(), () -> true, Clock.fixed(TUESDAY, ZoneOffset.UTC));
        watch = new CloseWatch(history);
        history.series("XX0000000017", "", HomeMarket.US, 20);
    }

    private static Listing listing(String venue, String currency) {
        return new Listing(new ListingId("i-a@" + venue), "i-a", venue, venue, currency, BigDecimal.ONE);
    }

    private static DailyBar bar(int day, int close) {
        BigDecimal price = BigDecimal.valueOf(close);
        return new DailyBar(LocalDate.of(2031, 3, day), price, price, price, price, null);
    }

    @BeforeEach void listen() {
        log.addHandler(ear);
    }

    @AfterEach void leave() {
        log.removeHandler(ear);
    }

    private void quote(Listing listing, Instant traded, String previousClose) {
        watch.quoted(new MarketDataSnapshot(listing, "realtime", Optional.of(new MarketDataSnapshot.Quote(new BigDecimal("26"), null, traded)), Optional.empty(),
                Optional.empty(), Optional.ofNullable(previousClose).map(BigDecimal::new), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), traded));
    }

    @Test void aContradictionIsToldOncePerDay() {
        quote(NEW_YORK, TUESDAY, "27.5");
        quote(NEW_YORK, TUESDAY.plusSeconds(60), "27.5");
        assertEquals(List.of("Zwei Quellen laufen auseinander: Alphatest Corp (XX0000000017) schloss am 10.03.2031 laut gespeicherten Tageskursen bei 110,00, "
                + "laut Kursanzeige bei 27,50 USD."), lines);
    }

    @Test void smallDifferencesAreNone() {
        quote(NEW_YORK, TUESDAY, "112.4");
        assertEquals(List.of(), lines);
    }

    @Test void aheadOfTheOpeningTheCloseMayBeTheOneBefore() {
        quote(NEW_YORK, TUESDAY, "100");
        assertEquals(List.of(), lines);
    }

    @Test void onlyWhatIsComparableIsCompared() {
        // Another venue in another currency, no close stated, and a day whose day before is not stored.
        quote(FRANKFURT, TUESDAY, "27.5");
        quote(NEW_YORK, TUESDAY, null);
        quote(NEW_YORK, TUESDAY.plusSeconds(86_400), "27.5");
        assertEquals(List.of(), lines);
        quote(NEW_YORK, TUESDAY, "27.5");
        assertEquals(1, lines.size(), "none of them counts as the comparison of the day");
    }
}
