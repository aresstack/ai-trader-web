package demo.ui.fx.research.events;

import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * The identifiers the calendar's list "Offene Positionen" matches events against: every position
 * itself and the underlying it resolves to, so that a certificate on a share shows the share's
 * report date. Resolving may read a product sheet, so it runs on the worker; until an answer is
 * there the position counts by its own identifier only, and {@code changed} is called once more
 * is known.
 *
 * <p>An ambiguous underlying contributes all its candidates: an event shown once too often costs a
 * glance, one left out can cost a position held through a report.
 */
final class PositionSubjects {
    /** How long an unanswered or unknown resolution rests before it is asked again. */
    static final Duration RETRY = Duration.ofMinutes(2);

    private record Known(Set<String> keys, boolean settled, Instant at) {
    }

    private final Function<InstrumentRef, UnderlyingLink> lookup;
    private final Executor worker;
    private final Clock clock;
    private final Runnable changed;
    private final Map<String, Known> known = new HashMap<>();
    private final Set<String> pending = new LinkedHashSet<>();

    PositionSubjects(Function<InstrumentRef, UnderlyingLink> lookup, Executor worker, Clock clock, Runnable changed) {
        this.lookup = lookup;
        this.worker = worker;
        this.clock = clock;
        this.changed = changed;
    }

    /** Never blocks: what is known now. */
    Set<String> keys(Collection<AccountPosition> positions) {
        Set<String> result = new LinkedHashSet<>();
        if (positions == null) return result;
        for (AccountPosition position : positions) {
            String id = position.instrumentId();
            if (id == null || id.isBlank()) continue;
            result.add(id);
            boolean ask;
            synchronized (this) {
                Known answer = known.get(id);
                if (answer != null) result.addAll(answer.keys());
                ask = (answer == null || (!answer.settled() && !clock.instant().isBefore(answer.at().plus(RETRY)))) && pending.add(id);
            }
            if (ask) resolveLater(id);
        }
        return result;
    }

    private void resolveLater(String id) {
        try {
            worker.execute(() -> resolve(id));
        } catch (RuntimeException rejected) {
            synchronized (this) {
                pending.remove(id);
            }
        }
    }

    private void resolve(String id) {
        Set<String> keys = new LinkedHashSet<>();
        boolean settled = false;
        try {
            UnderlyingLink link = lookup.apply(new InstrumentRef(id, "", "", ""));
            if (link != null) {
                for (UnderlyingLink.Candidate candidate : link.candidates()) {
                    add(keys, candidate.instrument() == null ? "" : candidate.instrument().isin());
                    add(keys, candidate.instrument() == null ? "" : candidate.instrument().instrumentId());
                    String value = candidate.id() == null ? "" : candidate.id().value();
                    int colon = value.indexOf(':');
                    add(keys, colon < 0 ? value : value.substring(colon + 1));
                }
                settled = link.resolution() != UnderlyingLink.Resolution.UNKNOWN;
            }
        } catch (RuntimeException failure) {
            // Asked again after the pause; the position keeps counting by its own identifier.
        }
        boolean news;
        synchronized (this) {
            Known before = known.put(id, new Known(Set.copyOf(keys), settled, clock.instant()));
            pending.remove(id);
            news = before == null ? !keys.isEmpty() : !before.keys().equals(keys);
        }
        if (news) changed.run();
    }

    private static void add(Set<String> keys, String text) {
        if (text != null && !text.isBlank()) keys.add(text.strip());
    }
}
