package demo.ui.fx;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeMarket;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/** A market with one share at 99.90 to 100, open all day. */
final class PracticePrices implements PracticeMarket {
    static final Listing XETRA = new Listing(new ListingId("DEMO-A.XETRA"), "DEMO-A", "XETRA", "Demo Xetra", "EUR", BigDecimal.ONE);

    private final Clock clock;
    /** Pieces offered at the ask; null when nobody says. */
    String offered;

    PracticePrices(Clock clock) {
        this.clock = clock;
    }

    @Override public Optional<Instrument> instrument(String instrumentId) {
        return Optional.of(new Instrument("DEMO-A", "Demo Aktie", "", "EUR", "", "DEMO0A", BigDecimal.ONE, List.of("XETRA"), "", "Aktie"));
    }

    @Override public QuoteSnapshot quote(Listing listing) {
        return new QuoteSnapshot(listing, known("99.90"), known("100"), known("99.95"), null, offered == null ? null : known(offered));
    }

    private Sourced<BigDecimal> known(String value) {
        return Sourced.of(new BigDecimal(value), clock.instant(), "Test", DataQuality.LIVE);
    }

    @Override public Subscription follow(Listing listing, Consumer<QuoteSnapshot> onQuote) {
        onQuote.accept(quote(listing));
        return () -> { };
    }

    @Override public Optional<Candles> candles(Listing listing, Instant since, Instant now) { return Optional.empty(); }
    @Override public Optional<List<Candle>> days(Listing listing, LocalDate from) { return Optional.empty(); }
    @Override public TradingCalendar calendar(String exchangeId) {
        return TradingCalendar.weekdays(ZoneId.of("Europe/Berlin"), LocalTime.of(8, 0), LocalTime.of(22, 0), null);
    }
    @Override public Optional<BigDecimal> perEuro(String currency) { return Optional.of(BigDecimal.ONE); }
    @Override public FeeQuote fee(FeeRequest request) { return FeeQuote.unknown("", "Kein Tarif."); }
    @Override public String feeGroup(Instrument instrument) { return ""; }
    @Override public Optional<Product> product(Instrument instrument) { return Optional.empty(); }
    @Override public Optional<BigDecimal> payout(DerivativeTerms terms, BigDecimal underlyingPrice, LocalDate day) { return Optional.empty(); }
    @Override public List<Dividend> dividends(Instrument instrument, String currency, LocalDate after, LocalDate until) { return List.of(); }
}
