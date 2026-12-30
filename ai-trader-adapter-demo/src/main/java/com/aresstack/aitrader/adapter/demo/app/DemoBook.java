package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The invented order book behind a quote: at every price a number of pieces that stays for some seconds and then changes,
 * empty prices in between, and large orders where people put them, at round prices. Everything is a pure function of the
 * listing, the price and the clock, so the same moment always shows the same book.
 */
final class DemoBook {
    /** What waits at a usual price, in the currency of the venue. */
    private static final double MONEY = 9_000;
    /** What a venue is like: how much waits there beside a large exchange, how many prices there are, and how many of them are empty. */
    private record Character(double money, int levels, double empty) {
    }

    private DemoBook() {
    }

    /** Whether other investors' orders wait at a venue. A bank and an issuer make their own price, and one exchange does not show its book. */
    static boolean at(Listing listing) {
        return !listing.exchangeId().equals(DemoMarket.QUIET_VENUE) && !listing.exchangeId().equals(DemoMarket.DIRECT_VENUE);
    }

    private static Character of(Listing listing) {
        return switch (listing.exchangeId()) {
            case DemoMarket.DELAYED_VENUE -> new Character(0.15, 6, 0.5);
            case DemoMarket.EVENING_VENUE -> new Character(0.6, 7, 0.4);
            case DemoMarket.US_VENUE -> new Character(2.5, 40, 0.1);
            default -> new Character(1, 40, 0.25);
        };
    }

    /** One side of the book, the best price of the quote first; empty when nobody is there. */
    static List<BookEntry> side(MarketDataSnapshot quote, BookSide side, int levels) {
        Optional<MarketDataSnapshot.Quote> best = side == BookSide.BID ? quote.bid() : quote.ask();
        if (best.isEmpty() || best.get().price().signum() <= 0) return List.of();
        Character venue = of(quote.listing());
        BigDecimal step = DemoMarket.step(best.get().price()), price = best.get().price();
        Instant at = quote.last().map(MarketDataSnapshot.Quote::time).orElse(best.get().time());
        List<BookEntry> entries = new ArrayList<>();
        for (int k = 0; entries.size() < Math.min(levels, venue.levels()) && price.signum() > 0 && k < levels * 4; k++) {
            long spell = at.getEpochSecond() / 240;
            boolean large = k > 0 && price.remainder(round(step)).signum() == 0 && dice(quote.listing(), side, price, 6, spell) < 0.6;
            if (k == 0 || large || dice(quote.listing(), side, price, 1, spell) >= venue.empty()) entries.add(entry(quote.listing(), venue, side, price, large, at));
            price = side == BookSide.BID ? price.subtract(step) : price.add(step);
        }
        return entries;
    }

    private static BookEntry entry(Listing listing, Character venue, BookSide side, BigDecimal price, boolean large, Instant at) {
        long lasts = 6 + (long) (30 * dice(listing, side, price, 2, 0)), since = (at.getEpochSecond() + (long) (100 * dice(listing, side, price, 3, 0))) % lasts;
        long turn = (at.getEpochSecond() - since) / 3;
        double much = dice(listing, side, price, 4, turn), split = dice(listing, side, price, 5, turn);
        double money = MONEY * venue.money() * (large ? 3.5 + 4 * much : 0.25 + 1.5 * much * much);
        double each = price.doubleValue();
        long grid = money / each > 200 ? 10 : money / each > 50 ? 5 : 1;
        long pieces = Math.max(1, Math.round(money / each / grid) * grid);
        int orders = (int) Math.max(1, Math.min(pieces, large ? Math.round(1 + 4 * split) : Math.round(money / (1_200 + 3_000 * split))));
        return new BookEntry(side, Optional.of(price), BigDecimal.valueOf(pieces), Optional.of(at.minusSeconds(since)), Optional.empty(), OptionalInt.of(orders));
    }

    /** Between which prices people think: half a euro among steps of five cents, ten cents among steps of one. */
    private static BigDecimal round(BigDecimal step) {
        return step.multiply(BigDecimal.TEN);
    }

    /** A number between 0 and 1 that is always the same for the same question. */
    private static double dice(Listing listing, BookSide side, BigDecimal price, int question, long turn) {
        long z = listing.id().value().hashCode() * 31L + side.ordinal();
        z = z * 1_000_003L + price.stripTrailingZeros().hashCode();
        z = z * 1_000_003L + turn * 16 + question;
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return ((z ^ (z >>> 31)) >>> 11) * 0x1.0p-53;
    }
}
