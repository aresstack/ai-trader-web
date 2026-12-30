package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The end of a product's life inside a run: a product held past its valuation date is paid out
 * by its terms, a knock-out product ends at its barrier, and nothing is bought that has already
 * run out. What the underlying did after the valuation date is stated next to the payout, so a
 * loss by lack of time can be told from a loss by direction. Nothing here ever uses a model value
 * or an intrinsic value as a sale price before the valuation date.
 */
final class ProductLife {
    static final String PAYOUT_BY_TERMS = "PAYOUT_BY_TERMS";
    static final String NOT_DUE = "NOT_DUE";
    /** The product ended, but its payout cannot be determined; the position is neither won nor lost. */
    static final String ENDED_UNVALUED = "PRODUCT_ENDED_UNVALUED";
    static final String PRODUCT_EXPIRED = "PRODUCT_EXPIRED";
    static final String KNOCKED_OUT = "KNOCKED_OUT";
    static final String TERM_AT_ENTRY = "TERM_AT_ENTRY";
    /** After the valuation date the underlying closed at a price that would have paid more. */
    static final String TIME_RAN_OUT = "TIME_RAN_OUT";
    /** After the valuation date the underlying closed nowhere that would have paid more. */
    static final String NO_BETTER_AFTER_MATURITY = "NO_BETTER_AFTER_MATURITY";
    static final String UNDERLYING_ASSUMED = "UNDERLYING_ASSUMED";
    /** How far past the valuation date the later closes of the underlying are looked at, in calendar days. */
    static final int LOOK_AHEAD_DAYS = 90;

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private final ReplayMarket market;
    private final DerivativeAnalysis derivatives;

    ProductLife(ReplayMarket market, DerivativeAnalysis derivatives) {
        this.market = market;
        this.derivatives = derivatives;
    }

    /** The terms of a product from its master data page; empty when there is none or it cannot be read. */
    Optional<DerivativeTerms> terms(InstrumentRef product) {
        try {
            return market.data().productSheet(product).map(derivatives::terms).filter(terms -> terms.type() != ProductType.UNKNOWN);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /**
     * What holding to the valuation date gave.
     *
     * @param fill  the payout as a filled sale, or an indeterminate one that says what is missing
     * @param notes what else the position should carry: the assumed underlying, the closes after the valuation date
     */
    record Settlement(VirtualFill fill, List<Finding> notes) {
        boolean paid() {
            return fill.certainty() == VirtualFill.Certainty.FILLED;
        }
    }

    /** Whether the valuation date of these terms lies before the day of a moment. */
    static boolean due(DerivativeTerms terms, Instant at) {
        return terms.valuationDate() != null && terms.valuationDate().isBefore(at.atZone(ZONE).toLocalDate());
    }

    /**
     * Pay out {@code quantity} pieces by the terms at the underlying's close of the valuation day; what is counted
     * in another currency is converted at that day's exchange rate, never at today's.
     *
     * @param now       newest moment the decision may see
     * @param analysis  newest moment the closes after the valuation date may be read up to; they never change the payout
     * @param fallback  listing to read the underlying from when the data supply does not link the product uniquely; may be {@code null}
     * @param currency  currency or price unit the prices of the position are in
     */
    Settlement settle(String fillId, InstrumentRef product, DerivativeTerms terms, BigDecimal quantity, Instant now, Instant analysis,
                      Listing fallback, String currency) {
        List<Finding> notes = new ArrayList<>();
        if (terms == null || terms.valuationDate() == null) {
            return unvalued(fillId, quantity, "Bewertungstag und Bedingungen des Produkts sind nicht bekannt.", notes);
        }
        LocalDate valuation = terms.valuationDate();
        if (!due(terms, now)) {
            notes.add(Finding.info(NOT_DUE, "Bewertungstag " + valuation + " liegt nicht in der Vergangenheit."));
            return unvalued(fillId, quantity, "Das Produkt ist noch nicht fällig.", notes);
        }
        Optional<Listing> underlying = underlying(product, fallback, notes);
        if (underlying.isEmpty()) return unvalued(fillId, quantity, "Der Basiswert ist nicht eindeutig zugeordnet oder hat keine Kurse.", notes);
        TradingCalendar calendar = market.calendar(underlying.get());
        List<Candle> days = market.bars(underlying.get(), valuation.minusDays(5), AggregationPeriod.ONE_DAY).until(analysis.isBefore(now) ? now : analysis)
                .closedCandles();
        Candle bar = days.stream().filter(candle -> calendar.dayOf(candle.time()).equals(valuation)).findFirst().orElse(null);
        if (bar == null) return unvalued(fillId, quantity, "Der Schlusskurs des Basiswerts am Bewertungstag " + valuation + " fehlt.", notes);
        BigDecimal exchange = null;
        if (terms.needsFx()) {
            Optional<ExchangeRate> rate = rate(terms.settlementCurrency(), terms.underlyingCurrency(), valuation, notes);
            if (rate.isEmpty()) return unvalued(fillId, quantity, "Wechselkurs des Bewertungstags fehlt.", notes);
            exchange = rate.get().value();
        }
        Optional<Money> payout = derivatives.payoutAtMaturity(terms, bar.close(), exchange);
        if (payout.isEmpty()) return unvalued(fillId, quantity, "Für dieses Produkt gibt es kein geprüftes Auszahlungsmodell.", notes);
        BigDecimal price = payout.get().amount();
        if (!CurrencyUnit.same(payout.get().currency(), currency)) {
            Optional<ExchangeRate> rate = rate(payout.get().currency(), currency, valuation, notes);
            if (rate.isEmpty()) return unvalued(fillId, quantity, "Wechselkurs des Bewertungstags fehlt.", notes);
            price = rate.get().convert(price);
        }
        notes.addAll(afterwards(terms, days, calendar, valuation, bar.close(), payout.get()));
        FeeQuote none = new FeeQuote(FeeStatus.ESTIMATED, Optional.of(Money.zero(currency)), Optional.empty(), "", "", List.of());
        VirtualFill fill = new VirtualFill(fillId, OrderDraft.Side.SELL, OrderIntent.PRODUCT_TERMINATION, VirtualFill.Certainty.FILLED, quantity,
                price, bar.time(), none, List.of(Finding.info(PAYOUT_BY_TERMS, "Auszahlung laut Bedingungen (Modell "
                + derivatives.modelVersion() + ") zum Schluss des Basiswerts " + bar.close().toPlainString() + " am Bewertungstag " + valuation + ".")));
        return new Settlement(fill, notes);
    }

    /** The exchange rate of the valuation day, noted with its source; without one the note says why. */
    private Optional<ExchangeRate> rate(String from, String to, LocalDate valuation, List<Finding> notes) {
        CurrencyRates rates = market.rates();
        Optional<ExchangeRate> rate = rates.rateOn(from, to, valuation);
        if (rate.isEmpty()) notes.add(CurrencyNotes.missing("Der Wechselkurs des Bewertungstags " + valuation + " liegt nicht vor. " + rates.missing(from, to)));
        else if (!rate.get().same()) notes.add(CurrencyNotes.converted(rate.get()));
        return rate;
    }

    private static Settlement unvalued(String fillId, BigDecimal quantity, String why, List<Finding> notes) {
        return new Settlement(new VirtualFill(fillId, OrderDraft.Side.SELL, OrderIntent.PRODUCT_TERMINATION, VirtualFill.Certainty.INDETERMINATE,
                quantity, null, null, null, List.of(Finding.warning(Finding.Codes.FILL_INDETERMINATE, why + " Der Ausgang bleibt unbestimmt."))), notes);
    }

    /** The listing the underlying's closes are read from. */
    private Optional<Listing> underlying(InstrumentRef product, Listing fallback, List<Finding> notes) {
        try {
            UnderlyingLink link = market.data().underlying(product);
            if (link.resolution() == UnderlyingLink.Resolution.UNIQUE) {
                Optional<Listing> listing = market.listings(link.candidates().get(0).instrument()).stream().findFirst();
                if (listing.isPresent()) return listing;
            }
        } catch (RuntimeException unavailable) {
            // falls through to the listing the caller named
        }
        if (fallback == null) return Optional.empty();
        notes.add(Finding.info(UNDERLYING_ASSUMED, "Die Datenversorgung ordnet dem Produkt keinen eindeutigen Basiswert zu; gerechnet wird mit "
                + fallback.id().value() + ", der Notierung der Signale."));
        return Optional.of(fallback);
    }

    /**
     * The question a short term raises: did the underlying, in the weeks after the valuation date,
     * close where the same product would have paid more? Read from later prices and exchange rates, so
     * it explains a result and never changes one.
     */
    private List<Finding> afterwards(DerivativeTerms terms, List<Candle> days, TradingCalendar calendar, LocalDate valuation,
                                     BigDecimal closeAtValuation, Money paid) {
        LocalDate last = valuation.plusDays(LOOK_AHEAD_DAYS);
        Candle best = null;
        Optional<Money> bestPayout = Optional.empty();
        int seen = 0;
        for (Candle candle : days) {
            LocalDate day = calendar.dayOf(candle.time());
            if (!day.isAfter(valuation) || day.isAfter(last)) continue;
            Optional<ExchangeRate> rate = terms.needsFx() ? market.rates().rateOn(terms.settlementCurrency(), terms.underlyingCurrency(), day) : Optional.empty();
            if (terms.needsFx() && rate.isEmpty()) continue;
            seen++;
            Optional<Money> hypothetical = derivatives.payoutAtMaturity(terms, candle.close(), rate.map(ExchangeRate::value).orElse(null));
            if (hypothetical.isEmpty()) continue;
            if (bestPayout.isEmpty() || hypothetical.get().amount().compareTo(bestPayout.get().amount()) > 0) {
                best = candle;
                bestPayout = hypothetical;
            }
        }
        if (seen == 0 || bestPayout.isEmpty()) return List.of();
        if (bestPayout.get().amount().compareTo(paid.amount()) > 0) {
            return List.of(Finding.warning(TIME_RAN_OUT, "Die Laufzeit endete am " + valuation + " bei einem Schluss des Basiswerts von "
                    + closeAtValuation.toPlainString() + " (Auszahlung " + paid.amount().toPlainString() + " je Stück). In den " + LOOK_AHEAD_DAYS
                    + " Tagen danach schloss der Basiswert am " + calendar.dayOf(best.time()) + " bei " + best.close().toPlainString()
                    + "; bei diesem Schluss hätten dieselben Bedingungen " + bestPayout.get().amount().toPlainString()
                    + " je Stück gezahlt. Das ist ein Blick auf spätere Kurse, kein Ergebnis."));
        }
        return List.of(Finding.info(NO_BETTER_AFTER_MATURITY, "In den " + LOOK_AHEAD_DAYS + " Tagen nach dem Bewertungstag " + valuation
                + " schloss der Basiswert an keinem von " + seen + " Tagen so, dass dieselben Bedingungen mehr gezahlt hätten."));
    }

    static final String MATURITY_SUMMARY = "MATURITY_SUMMARY";

    /**
     * One line for a report on how its positions ended with their products: how many were held to
     * the valuation date, what those made together, for how many the underlying closed better
     * afterwards, and how many ended at a barrier. Empty when no position ended with its product.
     */
    static Optional<Finding> summary(List<com.aresstack.aitrader.domain.trading.history.SimulatedTrade> trades, String currency) {
        int paidOut = 0;
        int ranOut = 0;
        int knockedOut = 0;
        int unvalued = 0;
        BigDecimal result = BigDecimal.ZERO;
        int counted = 0;
        for (com.aresstack.aitrader.domain.trading.history.SimulatedTrade trade : trades) {
            boolean barrier = trade.exits().stream().anyMatch(fill -> Finding.contains(fill.findings(), KNOCKED_OUT));
            boolean paid = trade.exits().stream().anyMatch(fill -> Finding.contains(fill.findings(), PAYOUT_BY_TERMS));
            if (Finding.contains(trade.findings(), ENDED_UNVALUED)) unvalued++;
            if (barrier) knockedOut++;
            if (!paid) continue;
            paidOut++;
            if (Finding.contains(trade.findings(), TIME_RAN_OUT)) ranOut++;
            if (trade.result().isPresent()) {
                result = result.add(trade.result().get().amount());
                counted++;
            }
        }
        if (paidOut + knockedOut + unvalued == 0) return Optional.empty();
        StringBuilder text = new StringBuilder();
        text.append(paidOut).append(" Positionen wurden bis zum Bewertungstag gehalten und laut Bedingungen ausgezahlt");
        if (counted > 0) text.append(" (Ergebnis zusammen ").append(result.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()).append(' ').append(currency).append(')');
        text.append(". Bei ").append(ranOut).append(" davon schloss der Basiswert in den ").append(LOOK_AHEAD_DAYS)
                .append(" Tagen danach so, dass dieselben Bedingungen mehr gezahlt hätten.");
        if (knockedOut > 0) text.append(' ').append(knockedOut).append(" Positionen endeten an der Barriere.");
        if (unvalued > 0) text.append(' ').append(unvalued).append(" ausgelaufene Positionen haben keine belegte Auszahlung.");
        return Optional.of(Finding.info(MATURITY_SUMMARY, text.toString()));
    }

    /** How much term the product had left when it was bought and, where given, when it was last sold. */
    static Finding term(DerivativeTerms terms, LocalDate entry, LocalDate lastSale) {
        StringBuilder text = new StringBuilder("Restlaufzeit beim Einstieg am ").append(entry).append(": ")
                .append(terms.daysToValuation(entry).orElse(0L)).append(" Tage bis zum Bewertungstag ").append(terms.valuationDate()).append('.');
        if (lastSale != null) {
            text.append(" Beim letzten Verkauf am ").append(lastSale).append(": ").append(terms.daysToValuation(lastSale).orElse(0L)).append(" Tage.");
        }
        return Finding.info(TERM_AT_ENTRY, text.toString());
    }

    /**
     * Whether a bar of the underlying touched the barrier of a knock-out product.
     *
     * @return the knocked-out position as a sale at the contractual minimum amount, or at nothing where none is stated
     */
    static Optional<VirtualFill> knockedOut(String fillId, DerivativeTerms terms, Candle underlyingBar, BigDecimal quantity, String currency) {
        if (terms == null || !terms.type().hasBarrier() || terms.barrier() == null) return Optional.empty();
        boolean touched = terms.type().gainsWhenUnderlyingRises() ? underlyingBar.low().compareTo(terms.barrier()) <= 0
                : underlyingBar.high().compareTo(terms.barrier()) >= 0;
        if (!touched) return Optional.empty();
        BigDecimal residual = terms.minimumAmount() != null && terms.minimumAmount().currency().equals(currency)
                ? terms.minimumAmount().amount() : BigDecimal.ZERO;
        FeeQuote none = new FeeQuote(FeeStatus.ESTIMATED, Optional.of(Money.zero(currency)), Optional.empty(), "", "", List.of());
        return Optional.of(new VirtualFill(fillId, OrderDraft.Side.SELL, OrderIntent.PRODUCT_TERMINATION, VirtualFill.Certainty.FILLED, quantity,
                residual, underlyingBar.time(), none, List.of(Finding.warning(KNOCKED_OUT, "Der Basiswert berührte in dieser Kerze die Barriere "
                + terms.barrier().toPlainString() + " (Tief " + underlyingBar.low().toPlainString() + ", Hoch " + underlyingBar.high().toPlainString()
                + "): das Produkt endet. Gerechnet wird mit " + (residual.signum() > 0 ? "dem Mindestbetrag " + residual.toPlainString()
                : "einem Restwert von null") + " je Stück; ein höherer Restwert des Emittenten ist nicht belegt."))));
    }
}
