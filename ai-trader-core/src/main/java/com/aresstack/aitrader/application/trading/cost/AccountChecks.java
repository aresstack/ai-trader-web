package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Position keeping from one account reading: free pieces of an instrument and the capital at
 * stake per underlying. Nothing is invented: with stale, missing or contradicting data no piece
 * is free and a hard limit counts as not checkable. Limits restrict buys only; a sale is refused
 * by nothing but overselling.
 *
 * <p>The stake is stated in the currency of the limit. The broker keeps the depot in euros, so purchase
 * prices are euros whatever the venue; an open order names no currency either and counts the same way.
 */
final class AccountChecks {
    /** Currency the broker keeps the account in. */
    private static final String ACCOUNT = "EUR";

    Holdings holdings(AccountState account, String instrumentId) {
        if (account == null || account.account() == null) {
            return Holdings.unavailable(account == null ? null : account.account(), instrumentId, "Kein Konto gewählt.");
        }
        if (!account.positionsKnown()) {
            return Holdings.unavailable(account.account(), instrumentId, "Keine Bestandsdaten; das ist kein Nullbestand.");
        }
        BigDecimal total = BigDecimal.ZERO;
        for (AccountPosition position : account.positions()) {
            if (instrumentId != null && instrumentId.equals(position.instrumentId()) && position.quantity() != null) {
                total = total.add(position.quantity());
            }
        }
        if (account.orderState() == TradeActivity.OrderState.UNAVAILABLE) {
            return new Holdings(account.account(), instrumentId, Holdings.Status.STALE, total, null, account.asOf(),
                    "Keine Orderdaten; reservierte Stücke unbekannt. Bestand direkt beim Broker prüfen.");
        }
        BigDecimal reserved = BigDecimal.ZERO;
        for (BrokerOrderState order : account.orders()) {
            if (instrumentId == null || !instrumentId.equals(order.instrumentId())) {
                // An order without instrument might hold these pieces.
                // An unknown status does not prove that the order released its pieces.
                boolean mayHold = order.working() || order.status() == com.aresstack.aitrader.domain.OrderLifecycleStatus.UNKNOWN;
                if (order.instrumentId() == null && mayHold && order.side() != OrderDraft.Side.BUY) {
                    return conflict(account, instrumentId, total, "Order " + order.orderId() + " ohne Wertpapierangabe; Status direkt beim Broker prüfen.");
                }
                continue;
            }
            if (!order.determinate()) {
                return conflict(account, instrumentId, total, "Order " + order.orderId() + " hat einen unklaren Status; direkt beim Broker prüfen, bevor ein Verkauf geplant wird.");
            }
            reserved = reserved.add(order.reserved());
        }
        if (account.orderState() == TradeActivity.OrderState.STALE) {
            return new Holdings(account.account(), instrumentId, Holdings.Status.STALE, total, reserved, account.asOf(),
                    "Letzter bekannter Stand; Orders können inzwischen ausgeführt, geändert oder gelöscht sein.");
        }
        if (reserved.compareTo(total) > 0) {
            return conflict(account, instrumentId, total, "Offene Verkaufsorders reservieren " + Text.pieces(reserved) + " Stück bei einem Bestand von "
                    + Text.pieces(total) + "; Bestand neu abrufen und beim Broker prüfen.");
        }
        return new Holdings(account.account(), instrumentId, Holdings.Status.RECONCILED, total, reserved, account.asOf(), "");
    }

    private static Holdings conflict(AccountState account, String instrumentId, BigDecimal total, String note) {
        return new Holdings(account.account(), instrumentId, Holdings.Status.CONFLICT, total, null, account.asOf(), note);
    }

    Exposure check(PlannedOrder draft, AccountState account, List<UnderlyingLink> links, RiskLimits limits, Exchange exchange) {
        RiskLimits effective = limits == null ? RiskLimits.none() : limits;
        List<UnderlyingLink> known = links == null ? List.of() : links;
        String instrumentId = draft.draft().listing().instrumentId();
        String currency = effective.maxStakePerUnderlying() != null ? effective.maxStakePerUnderlying().currency()
                : effective.maxStakePerPlan() != null ? effective.maxStakePerPlan().currency() : ACCOUNT;
        List<Finding> findings = new ArrayList<>();
        Optional<UnderlyingLink> draftLink = link(known, instrumentId);
        Optional<UnderlyingId> underlying = draftLink.flatMap(UnderlyingLink::underlying);
        Optional<Money> limit = Optional.ofNullable(effective.maxStakePerUnderlying());

        // Capital already at stake on the underlying.
        BigDecimal held = BigDecimal.ZERO;
        BigDecimal reservedBuys = BigDecimal.ZERO;
        List<String> uncheckable = new ArrayList<>();
        List<String> unresolved = new ArrayList<>();
        // The rate from the account's books into the currency of the limit; none is needed when they are the same.
        Optional<ExchangeRate> books = ACCOUNT.equals(currency) ? Optional.empty() : exchange.present(ACCOUNT, currency);
        boolean comparable = ACCOUNT.equals(currency) || books.isPresent();
        boolean accountKnown = account != null && account.reconciled();
        if (account != null && underlying.isPresent()) {
            for (AccountPosition position : account.positions()) {
                if (position.quantity() == null || position.quantity().signum() <= 0) continue;
                Optional<UnderlyingLink> link = link(known, position.instrumentId());
                if (link.isEmpty() || link.get().resolution() != UnderlyingLink.Resolution.UNIQUE) {
                    if (link.isEmpty() || link.get().resolution() == UnderlyingLink.Resolution.UNKNOWN
                            || link.get().candidates().stream().anyMatch(candidate -> candidate.id().equals(underlying.get()))) {
                        unresolved.add(position.instrumentId());
                    }
                    continue;
                }
                if (!link.get().underlying().get().equals(underlying.get())) continue;
                if (position.averageCost() == null) uncheckable.add("Bestand " + position.instrumentId() + " ohne Einstandskurs");
                else held = held.add(position.quantity().multiply(position.averageCost()));
            }
            for (BrokerOrderState order : account.orders()) {
                if (order.side() == OrderDraft.Side.SELL) continue;
                if (order.status() == com.aresstack.aitrader.domain.OrderLifecycleStatus.UNKNOWN || order.side() == null) {
                    if (order.instrumentId() == null || sameUnderlying(known, order.instrumentId(), underlying.get())) {
                        uncheckable.add("Order " + order.orderId() + " mit unklarem Status");
                    }
                    continue;
                }
                if (!order.working() || !sameUnderlying(known, order.instrumentId(), underlying.get())) continue;
                Optional<BigDecimal> price = Optional.ofNullable(order.limit());
                if (order.quantity() == null || price.isEmpty()) {
                    uncheckable.add("offene Kauforder " + order.orderId() + " ohne bekannten Wert");
                    continue;
                }
                BigDecimal open = order.quantity().subtract(order.executed() == null ? BigDecimal.ZERO : order.executed()).max(BigDecimal.ZERO);
                reservedBuys = reservedBuys.add(open.multiply(price.get()));
            }
        }

        if (draft.draft().side() == OrderDraft.Side.SELL) {
            Holdings holdings = holdings(account, instrumentId);
            Optional<BigDecimal> free = holdings.free();
            if (free.isPresent() && draft.quantity().compareTo(free.get()) > 0) {
                findings.add(Finding.blocking(Finding.Codes.OVERSELL, "Der Entwurf verkauft " + Text.pieces(draft.quantity()) + " Stück, frei sind "
                        + Text.pieces(free.get()) + " (Bestand " + Text.pieces(holdings.total()) + ", reserviert " + Text.pieces(holdings.reserved())
                        + "). Für reservierte Stücke wird keine zweite Order vorbereitet."));
            } else if (free.isEmpty()) {
                findings.add(Finding.warning(Finding.Codes.HOLDINGS_UNRELIABLE, "Freie Stücke nicht belegt"
                        + (holdings.note().isEmpty() ? "." : ": " + holdings.note()) + " Der Verkauf bleibt möglich; Bestand und offene Orders direkt beim Broker prüfen."));
            }
            return new Exposure(underlying, booked(held, currency, books, comparable), booked(reservedBuys, currency, books, comparable), Money.zero(currency), limit, findings);
        }
        if (!comparable && (held.signum() > 0 || reservedBuys.signum() > 0)) {
            uncheckable.add("Bestand in " + ACCOUNT + " ohne Wechselkurs nach " + currency);
        }

        BigDecimal volume = draft.plannedVolume();
        String traded = Exchange.unit(draft.draft().listing());
        if (volume != null && !traded.equals(currency)) {
            Optional<ExchangeRate> rate = exchange.present(traded, currency);
            if (rate.isPresent()) {
                volume = rate.get().convert(volume).setScale(2, RoundingMode.HALF_UP);
                if (!rate.get().same()) findings.add(CurrencyNotes.converted(rate.get()));
            } else {
                uncheckable.add("Entwurf in " + traded + " ohne Wechselkurs nach " + currency);
                findings.add(CurrencyNotes.missing(exchange.missing(traded, currency)));
                volume = null;
            }
        }
        Money draftMoney = new Money(volume == null ? BigDecimal.ZERO : volume, currency);
        Exposure figures = new Exposure(underlying, booked(held, currency, books, comparable), booked(reservedBuys, currency, books, comparable), draftMoney, limit, List.of());
        if (underlying.isEmpty()) {
            String text = draftLink.map(link -> link.resolution() == UnderlyingLink.Resolution.AMBIGUOUS).orElse(false)
                    ? "Der Basiswert des Produkts ist mehrdeutig" : "Der Basiswert des Produkts ist unbekannt";
            findings.add(limit.isPresent()
                    ? Finding.blocking(Finding.Codes.UNDERLYING_AMBIGUOUS, text + "; die Grenze je Basiswert ist nicht prüfbar, es gibt keine automatische Freigabe.")
                    : Finding.warning(Finding.Codes.UNDERLYING_AMBIGUOUS, text + "; der Einsatz je Basiswert lässt sich nicht zusammenrechnen."));
        } else if (limit.isPresent()) {
            if (draft.plannedVolume() == null) {
                findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Der Entwurf hat kein Limit; sein Volumen und damit die Grenze je Basiswert sind nicht prüfbar."));
            } else if (figures.total().compareTo(limit.get()) > 0) {
                findings.add(Finding.blocking(Finding.Codes.CONCENTRATION_LIMIT, "Einsatz auf " + underlying.get() + ": Bestand " + Text.money(figures.held())
                        + " + offene Käufe " + Text.money(figures.reservedBuys()) + " + Entwurf " + Text.money(draftMoney) + " = " + Text.money(figures.total())
                        + ". Die Grenze von " + Text.money(limit.get()) + " wird um " + Text.money(figures.total().minus(limit.get()))
                        + " überschritten. Verkäufe bleiben möglich."));
            }
            if (!accountKnown) {
                findings.add(Finding.blocking(Finding.Codes.HOLDINGS_UNRELIABLE, "Bestand oder Orders sind nicht aktuell; die Grenze je Basiswert ist nicht prüfbar. Verkäufe bleiben möglich."));
            } else if (!uncheckable.isEmpty()) {
                findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Die Grenze je Basiswert ist nicht vollständig prüfbar: " + String.join(", ", uncheckable) + "."));
            }
        }
        if (underlying.isPresent() && !unresolved.isEmpty()) {
            findings.add(Finding.warning(Finding.Codes.UNDERLYING_AMBIGUOUS, "Nicht eindeutig einem Basiswert zugeordnet und deshalb nicht mitgezählt: "
                    + String.join(", ", unresolved) + "."));
        }
        Money guide = effective.maxStakePerPlan();
        if (guide != null && volume != null) {
            Optional<Money> stake = guide.currency().equals(currency) ? Optional.of(draftMoney)
                    : exchange.present(currency, guide.currency()).map(rate -> rate.convert(draftMoney).toCents());
            stake.filter(amount -> amount.compareTo(guide) > 0).ifPresent(amount -> findings.add(Finding.warning(CostCodes.PLAN_STAKE,
                    "Der Entwurf liegt mit " + Text.money(amount) + " um " + Text.money(amount.minus(guide)) + " über dem Richtwert je Plan von "
                            + Text.money(guide) + ".")));
        }
        return new Exposure(underlying, figures.held(), figures.reservedBuys(), draftMoney, limit, findings);
    }

    /** An amount of the account's books in the currency of the limit; zero while no rate allows stating it, the findings say so. */
    private static Money booked(BigDecimal amount, String currency, Optional<ExchangeRate> rate, boolean comparable) {
        if (!comparable) return Money.zero(currency);
        return new Money(rate.map(found -> found.convert(amount).setScale(2, RoundingMode.HALF_UP)).orElse(amount), currency);
    }

    private static Optional<UnderlyingLink> link(List<UnderlyingLink> links, String instrumentId) {
        if (instrumentId == null) return Optional.empty();
        return links.stream().filter(link -> instrumentId.equals(link.product().instrumentId())).findFirst();
    }

    private static boolean sameUnderlying(List<UnderlyingLink> links, String instrumentId, UnderlyingId underlying) {
        return link(links, instrumentId).flatMap(UnderlyingLink::underlying).map(underlying::equals).orElse(false);
    }
}
