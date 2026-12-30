package com.aresstack.aitrader.application.depot;

import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.cards.DayCourses;
import com.aresstack.aitrader.application.today.cards.DepotSource;
import com.aresstack.aitrader.application.today.cards.TodayInstruments;
import com.aresstack.aitrader.application.today.cards.TodayQuotes;
import com.aresstack.aitrader.application.today.cards.Underlyings;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.currency.ExchangeRate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * What a day has done to a depot, holding by holding. The start page and the depot window read it here, so that both say
 * the same.
 */
public final class DepotDays {
    /**
     * One holding with everything known about its day.
     *
     * @param change its own change of the day in percent
     * @param gained the same in money of the depot
     * @param day    the trading day of its price; null when it is not known
     * @param behind what a derivative follows; null for a share
     */
    public record Held(PositionValuation value, Double change, Double gained, LocalDate day, Underlyings.Behind behind) {
        /** The same on the newest day in the depot: without a price of that day a paper has not moved on it, however far it went the day before. */
        private Held on(LocalDate newest) {
            return day == null || newest == null || !day.isBefore(newest) ? this : new Held(value, null, 0.0, day, behind);
        }
    }

    /**
     * @param prices  of the holdings and of what stands behind them, with the close before that belongs to their day
     * @param newest  the day these gains are of; null while no price is known
     * @param pending whether more will be known soon
     */
    public record Reading(List<Held> holdings, Map<ListingId, MarketDataSnapshot> prices, LocalDate newest, boolean pending) {
        /** What the day has brought in money of the depot, as far as it is known; empty when no holding tells. */
        public OptionalDouble gained() {
            return holdings.stream().filter(held -> held.gained() != null).mapToDouble(Held::gained).reduce(Double::sum);
        }

        /** Holdings the day's gain does not contain. */
        public int unknown() {
            return (int) holdings.stream().filter(held -> held.gained() == null).count();
        }
    }

    private final TodayInstruments instruments;
    private final TodayQuotes quotes;
    private final DayCourses courses;
    private final Underlyings underlyings;
    private final CurrencyRates rates;
    private final ValueAccountPositions valuation;

    public DepotDays(TodayInstruments instruments, TodayQuotes quotes, DayCourses courses, Underlyings underlyings, CurrencyRates rates) {
        this.instruments = Objects.requireNonNull(instruments, "instruments");
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.courses = Objects.requireNonNull(courses, "courses");
        this.underlyings = Objects.requireNonNull(underlyings, "underlyings");
        this.rates = Objects.requireNonNull(rates, "rates");
        this.valuation = new ValueAccountPositions(rates);
    }

    /** Follow the prices for somebody who shows them, or leave them. */
    public void watched(String reader, boolean open) {
        quotes.watched(reader, open);
    }

    /** Never waits; what is missing is fetched meanwhile. @param reader who asks, see {@link #watched} */
    public Reading read(DepotSource.Depot depot, String reader, TodayMoment moment) {
        List<AccountPosition> held = depot.positions().stream().filter(position -> position.quantity() != null && position.quantity().signum() != 0).toList();
        List<TodayInstruments.Found> papers = new ArrayList<>();
        boolean pending = false;
        for (AccountPosition position : held) {
            find(depot, position.instrumentId()).ifPresent(value -> {
                papers.add(value);
                underlyings.of(value.instrument()).filter(share -> share.listing() != null)
                        .ifPresent(share -> papers.add(new TodayInstruments.Found(share.instrument(), share.listing())));
            });
            pending |= depot.known(position.instrumentId()).isEmpty() && instruments.byIds(List.of(position.instrumentId())).pending();
        }
        List<Listing> listings = papers.stream().map(TodayInstruments.Found::listing).toList();
        Map<ListingId, MarketDataSnapshot> prices = courses.settled(papers, quotes.want(reader, listings));
        pending |= quotes.pending(listings) || courses.settling(papers);

        List<Held> known = new ArrayList<>();
        for (AccountPosition position : held) {
            TodayInstruments.Found found = find(depot, position.instrumentId()).orElse(null);
            known.add(held(position, depot.currency(), found, found == null ? null : prices.get(found.listing().id()), moment));
        }
        // In the morning the exchanges begin one after the other, and what one brought yesterday is no gain of today.
        LocalDate newest = known.stream().map(Held::day).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
        return new Reading(known.stream().map(one -> one.on(newest)).toList(), prices, newest, pending);
    }

    /** A security of the depot with the venue that values it. */
    public Optional<TodayInstruments.Found> find(DepotSource.Depot depot, String instrumentId) {
        Optional<TodayInstruments.Found> known = depot.known(instrumentId);
        return known.isPresent() ? known : instruments.byIds(List.of(instrumentId)).get();
    }

    /** The course of the day of one holding; empty while it is not known. */
    public Optional<TodayLine.Course> course(Held held, Reading reading) {
        PositionValuation value = held.value();
        if (value.instrument() == null || value.listing() == null) return Optional.empty();
        MarketDataSnapshot quote = reading.prices().get(value.listing().id());
        return quote == null ? Optional.empty() : courses.course(new TodayInstruments.Found(value.instrument(), value.listing()), quote);
    }

    private Held held(AccountPosition position, String currency, TodayInstruments.Found found, MarketDataSnapshot quote, TodayMoment moment) {
        PositionValuation value = valuation.value(position, currency, found == null ? null : found.instrument(), found == null ? null : found.listing(), quote,
                moment.now());
        OptionalDouble change = TodayQuotes.change(quote);
        Double gained = null;
        BigDecimal price = TodayQuotes.price(quote).orElse(null);
        BigDecimal factor = found == null ? null : found.listing().priceFactor() == null ? found.instrument().priceFactor() : found.listing().priceFactor();
        LocalDate day = found == null ? null : DayCourses.day(found, quote).orElse(null);
        if (change.isPresent() && price != null && factor != null) {
            gained = gained(price, quote.previousClose().orElseThrow(), found.listing().currency(), currency, day == null ? moment.today() : day)
                    .map(each -> each.multiply(position.quantity()).multiply(factor).doubleValue()).orElse(null);
        }
        return new Held(value, change.isPresent() ? change.getAsDouble() : null, gained, day,
                found == null ? null : underlyings.of(found.instrument()).orElse(null));
    }

    /**
     * What a piece has gained on its trading day in the money of the depot. The close before counts at the exchange rate of
     * its own day: with a share in dollars the day also brings what the dollar did. Empty without a rate; the head then says
     * how many holdings are left out.
     */
    private Optional<BigDecimal> gained(BigDecimal price, BigDecimal close, String from, String to, LocalDate day) {
        return rates.rateOn(from, to, day).map(now -> {
            ExchangeRate before = rates.rateOn(from, to, TodayMoment.previousTradingDay(day)).orElse(now);
            return now.convert(price).subtract(before.convert(close));
        });
    }
}
