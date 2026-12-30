package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.AccountState;

import java.util.List;
import java.util.Optional;

/** What lies in the depot the user works with right now, whoever keeps it. */
public interface Holdings {
    record Held(InstrumentRef security, Holding holding) {
        static Optional<Held> of(AccountPosition position) {
            String id = position.instrumentId();
            return Holding.of(position).map(holding -> new Held(new InstrumentRef(id, "", Isin.valid(id) ? id : "", ""), holding));
        }
    }

    /** Everything held, as far as it is known. Never waits. */
    List<Held> all();

    /**
     * Names the account that {@link #all} was read from; empty while it has not been read. Only then nothing in the
     * list means nothing in the depot.
     */
    Optional<String> account();

    /** Called on any thread whenever that may have changed, until closed. */
    Subscription onChange(Runnable listener);

    default Optional<Holding> of(Instrument security) {
        InstrumentRef wanted = InstrumentRef.of(security);
        return all().stream().filter(held -> held.security().sameInstrument(wanted) || held.security().instrumentId().equalsIgnoreCase(security.id()))
                .findFirst().map(Held::holding);
    }

    /** The chosen depot of the bank. */
    static Holdings of(TradingData data) {
        return new Holdings() {
            @Override public List<Held> all() {
                return data.account().positions().stream().map(Held::of).flatMap(Optional::stream).toList();
            }

            @Override public Optional<String> account() {
                AccountState state = data.account();
                return Optional.of(state).filter(AccountState::positionsKnown).map(AccountState::account).map(AccountId::value);
            }

            @Override public Subscription onChange(Runnable listener) {
                return data.followAccount(state -> listener.run());
            }
        };
    }
}
