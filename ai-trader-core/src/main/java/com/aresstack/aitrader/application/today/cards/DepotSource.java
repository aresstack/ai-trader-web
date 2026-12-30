package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.practice.PracticeDay;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** Where the page reads a depot: the user's own at the broker, or the practice account. */
public interface DepotSource {
    /** The depot as it stands; empty while it is not known yet, e.g. right after signing in. Never waits for long. */
    Optional<Depot> read();

    /**
     * @param name      what the user calls it; empty when there is only one
     * @param currency  currency of all its amounts
     * @param value     what it is worth; null when the depot does not say, and its prices have to
     * @param positions what it holds
     * @param orders    its orders in any state
     * @param known     securities of these positions and orders the depot can name itself, with the venue that values them
     * @param course    its value over the days; null when the depot keeps none
     */
    record Depot(String name, String currency, BigDecimal value, List<AccountPosition> positions, List<BrokerOrder> orders,
                 List<TodayInstruments.Found> known, Course course) {
        /** There is a depot, and there is nothing to say about it: no card for it. */
        public static final Depot UNUSED = new Depot("", "", null, List.of(), List.of(), List.of(), null);

        public Depot {
            name = name == null ? "" : name;
            currency = currency == null ? "" : currency;
            positions = positions == null ? List.of() : List.copyOf(positions);
            orders = orders == null ? List.of() : List.copyOf(orders);
            known = known == null ? List.of() : List.copyOf(known);
        }

        /** What the depot itself knows about a security. */
        public Optional<TodayInstruments.Found> known(String instrumentId) {
            return known.stream().filter(found -> found.instrument().id().equals(instrumentId)).findFirst();
        }
    }

    /**
     * The value of a depot that counts its cash as well, so that gains and losses can be read from it.
     *
     * @param start the money it began with
     * @param days  its value at the end of each day, oldest first; the last one is as it stands now
     */
    record Course(BigDecimal start, List<PracticeDay> days) {
        public Course {
            days = List.copyOf(days);
        }
    }

    /** No depot at all, e.g. in a test. */
    static DepotSource none() {
        return Optional::empty;
    }
}
