package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.product.Holdings;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** What the user holds in all practice accounts of their own, whichever account the windows show. */
final class PracticeHoldings implements Holdings {
    private final PracticeBroker broker;

    PracticeHoldings(PracticeBroker broker) {
        this.broker = Objects.requireNonNull(broker, "broker");
    }

    @Override public List<Held> all() {
        return broker.ownAccounts().stream().flatMap(account -> broker.positions(account).stream()).map(ChosenDepot::held).toList();
    }

    @Override public Optional<String> account() {
        return Optional.of("practice");
    }

    @Override public Subscription onChange(Runnable listener) {
        return broker.onReport(account -> listener.run());
    }
}
