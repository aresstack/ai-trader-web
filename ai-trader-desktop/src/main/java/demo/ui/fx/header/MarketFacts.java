package demo.ui.fx.header;

import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.context.RateQuote;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * What the figures beside the clock say and why one of them is missing. A figure without a source shows a
 * dash and the reason, never a remembered or estimated number.
 */
final class MarketFacts {
    /** The effective federal funds rate, as the New York Fed publishes it. */
    static final String US_RATE = "EFFR";
    /** The deposit facility rate of the European Central Bank. */
    static final String EURO_RATE = "ECBDFR";
    /** A missing figure keeps its unit, so the place says what belongs there even without data. */
    static final String NONE = "–";
    static final String NO_RATE = NONE + " %";
    static final String NO_PRICE = NONE + " $";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    /** @param text what stands beside the flag; @param tip what the tooltip explains */
    record Fact(String text, String tip) {
    }

    private MarketFacts() {
    }

    /**
     * One interest rate out of what the publishers answered.
     *
     * @param title   what the figure is, first line of the tooltip
     * @param answers null while no source is installed
     * @param notice  the notice a publisher asks for, by provider
     */
    static Fact rate(String title, String id, List<MarketContext.Answer<RateQuote>> answers, Function<String, String> notice) {
        if (answers == null) return new Fact(NO_RATE, title + "\nKeine Quelle angebunden.");
        String failure = "";
        for (MarketContext.Answer<RateQuote> answer : answers) {
            Optional<RateQuote> newest = answer.items().stream().filter(quote -> quote.id().equals(id))
                    .max(Comparator.comparing(RateQuote::day));
            if (newest.isPresent()) {
                RateQuote quote = newest.get();
                StringBuilder tip = new StringBuilder(title).append('\n').append(quote.name()).append(": ")
                        .append(percent(quote.percent())).append("\nStand ").append(DAY.format(quote.day()));
                if (!quote.note().isEmpty()) tip.append('\n').append(quote.note().replace('.', ','));
                tip.append("\nQuelle: ").append(answer.label());
                String asked = notice.apply(answer.provider());
                if (asked != null && !asked.isBlank()) tip.append('\n').append(asked);
                return new Fact(percent(quote.percent()), tip.toString());
            }
            if (answer.failed()) failure = answer.label() + ": " + answer.failure();
        }
        return new Fact(NO_RATE, title + "\n" + (failure.isEmpty() ? "Keine Quelle liefert diesen Satz." : failure));
    }

    /** The exchange rate from a live quote: the middle of bid and ask, or the last price without both. */
    static Fact pair(String title, MarketDataSnapshot snapshot) {
        Optional<BigDecimal> bid = snapshot.bid().map(MarketDataSnapshot.Quote::price).filter(price -> price.signum() > 0);
        Optional<BigDecimal> ask = snapshot.ask().map(MarketDataSnapshot.Quote::price).filter(price -> price.signum() > 0);
        Optional<BigDecimal> value = value(snapshot);
        if (value.isEmpty()) return missingPair(title, "Der Broker liefert gerade keinen Kurs.");
        StringBuilder tip = new StringBuilder(title);
        if (bid.isPresent() && ask.isPresent()) {
            tip.append("\nGeld ").append(price(bid.get())).append(" · Brief ").append(price(ask.get())).append(", gezeigt ist die Mitte");
        } else {
            tip.append("\nLetzter Kurs");
        }
        tip.append("\n").append(snapshot.listing().venue()).append(", empfangen ").append(TIME.format(snapshot.receivedAt()));
        // The dollar sign is the unit: one euro, shown by its flag, costs this many dollars.
        return new Fact(dollars(value.get()), tip.toString());
    }

    /** The price a quote stands for: the middle of bid and ask, or the last price without both. */
    static Optional<BigDecimal> value(MarketDataSnapshot snapshot) {
        Optional<BigDecimal> bid = snapshot.bid().map(MarketDataSnapshot.Quote::price).filter(price -> price.signum() > 0);
        Optional<BigDecimal> ask = snapshot.ask().map(MarketDataSnapshot.Quote::price).filter(price -> price.signum() > 0);
        if (bid.isPresent() && ask.isPresent()) return Optional.of(bid.get().add(ask.get()).divide(BigDecimal.valueOf(2), MathContext.DECIMAL64));
        return snapshot.last().map(MarketDataSnapshot.Quote::price).filter(price -> price.signum() > 0);
    }

    /** When the price of {@link #value} was made: the newest time the quote states; null when it states none. */
    static java.time.Instant valueAt(MarketDataSnapshot snapshot) {
        java.time.Instant newest = null;
        for (Optional<MarketDataSnapshot.Quote> side : java.util.List.of(snapshot.bid(), snapshot.ask(), snapshot.last())) {
            java.time.Instant time = side.map(MarketDataSnapshot.Quote::time).orElse(null);
            if (time != null && (newest == null || time.isAfter(newest))) newest = time;
        }
        return newest;
    }

    static Fact missingPair(String title, String reason) {
        return new Fact(NO_PRICE, title + "\n" + reason);
    }

    static String percent(double value) {
        return String.format(Locale.GERMANY, "%.2f %%", value);
    }

    static String dollars(BigDecimal value) {
        return price(value) + " $";
    }

    static String price(BigDecimal value) {
        return String.format(Locale.GERMANY, "%.4f", value);
    }
}
