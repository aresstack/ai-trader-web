package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.domain.AccountId;

import java.util.List;
import java.util.Objects;

/** What the user holds in all practice accounts of their own; the model accounts belong to the advisors. */
public final class PracticePositions implements PositionSource {
    private final PracticeBroker broker;

    public PracticePositions(PracticeBroker broker) {
        this.broker = Objects.requireNonNull(broker, "broker");
    }

    @Override public List<OwnPosition> read() {
        return broker.ownAccounts().stream().flatMap(account -> broker.positions(account).stream().map(position -> position(account, position))).toList();
    }

    private OwnPosition position(AccountId account, PracticePosition position) {
        return new OwnPosition(account, position.accountName(), position.instrument(), position.listing(), position.quantity(), broker.free(account, position.instrument().id()),
                position.averageCost(), "EUR", position.entry(), position.bid(), position.value(), position.result(),
                position.resultPercent() == null ? null : position.resultPercent().doubleValue(), position.stop(), position.target(), position.since());
    }

    @Override public boolean known() {
        return true;
    }

    @Override public Subscription onChange(Runnable listener) {
        Subscription prices = broker.onReport(account -> listener.run()), accounts = broker.onAccounts(listener);
        return () -> {
            prices.close();
            accounts.close();
        };
    }
}
