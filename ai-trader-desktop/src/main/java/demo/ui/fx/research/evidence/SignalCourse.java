package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * How a share went since it gave a signal.
 *
 * @param closes the closes from some weeks before the signal to now, oldest first
 * @param signal the close on the day of the signal
 * @param since  percent from that close to the newest one; null when the signal is of the newest day
 * @param newest day of the newest close
 */
record SignalCourse(List<Double> closes, double signal, Double since, LocalDate newest) {
    /** So many trading days before the signal belong to the course, so that one sees what led to it. */
    private static final int BEFORE = 20;
    /** Newest bars that have to be read for a signal of up to sixty trading days ago. */
    static final int BARS = 60 + BEFORE + 10;

    /** The stored closes of a share, and what is needed to open any window with it, also without a connection. */
    record Prices(Instrument instrument, Listing listing, List<LocalDate> days, List<Double> closes) {
        /** @param last the last day whose close is final; empty when there is no such close */
        static Optional<Prices> of(DailySeries series, LocalDate last) {
            List<DailyBar> bars = series.bars().stream().filter(bar -> !bar.session().isAfter(last)).toList();
            if (bars.isEmpty()) return Optional.empty();
            Listing listing = series.listing();
            Instrument share = new Instrument(series.instrumentId(), series.name(), listing.venue(), listing.currency(), series.isin(), series.wkn(),
                    listing.priceFactor(), List.of(listing.exchangeId()), series.symbol(), "Aktie");
            return Optional.of(new Prices(share, listing, bars.stream().map(DailyBar::session).toList(), bars.stream().map(bar -> bar.close().doubleValue()).toList()));
        }

        /** Empty when the stored prices do not hold the day of the signal. */
        Optional<SignalCourse> since(LocalDate day) {
            int at = days.lastIndexOf(day);
            if (at < 0) return Optional.empty();
            double then = closes.get(at);
            boolean running = at < closes.size() - 1 && then > 0;
            return Optional.of(new SignalCourse(closes.subList(Math.max(0, at - BEFORE), closes.size()), then, running ? (closes.getLast() / then - 1) * 100 : null, days.getLast()));
        }
    }
}
