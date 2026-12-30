package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Everything a practice account may know of the outside world: prices, candles, trading hours,
 * exchange rates, fees and product data. It is read only. There is no way to an account, to an
 * order or to the broker's cost service here, so nothing a practice account does can leave this
 * application.
 *
 * <p>Unless a method says otherwise it may block; the practice account calls it on its own worker.
 */
public interface PracticeMarket {
    /** A dividend of one share. */
    record Dividend(LocalDate exDay, BigDecimal amount, String currency) {
    }

    /** Finished candles of one length, oldest first. */
    record Candles(java.time.Duration length, List<Candle> candles) {
        public Candles {
            candles = List.copyOf(candles);
        }
    }

    Optional<Instrument> instrument(String instrumentId);

    QuoteSnapshot quote(Listing listing);

    /** Every change of a quote until closed; the receiver must return at once. */
    Subscription follow(Listing listing, Consumer<QuoteSnapshot> onQuote);

    /** The finest finished candles since a moment; empty when the history cannot be read right now. */
    Optional<Candles> candles(Listing listing, Instant since, Instant now);

    /** Finished daily candles from a day on; empty when the history cannot be read right now. */
    Optional<List<Candle>> days(Listing listing, LocalDate from);

    /** Trading hours of a venue. Does not block. */
    TradingCalendar calendar(String exchangeId);

    /** Units of a currency per euro; empty while no rate is known. */
    Optional<BigDecimal> perEuro(String currency);

    /** The fee by the user's tariff. Does not block. */
    FeeQuote fee(FeeRequest request);

    /** The product group a tariff knows an instrument by; empty when it cannot be told. Does not block. */
    String feeGroup(Instrument instrument);

    /** Contract terms of a product; empty for a share and while they cannot be read. */
    Optional<DerivativeTerms> terms(Instrument instrument);

    /** A listing of the product's underlying in the currency of its terms, to watch a barrier with. */
    Optional<Listing> underlying(DerivativeTerms terms);

    /** What a product pays per piece in its settlement currency when it ends at this price of the underlying. */
    Optional<BigDecimal> payout(DerivativeTerms terms, BigDecimal underlyingPrice);

    /** Dividends with an ex-day after {@code after} up to and including {@code until}, only those a source states. */
    List<Dividend> dividends(Instrument instrument, String currency, LocalDate after, LocalDate until);
}
