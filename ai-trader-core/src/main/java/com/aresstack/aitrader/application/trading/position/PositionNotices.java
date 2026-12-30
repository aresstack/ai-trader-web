package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.trading.plan.PlanPrice;
import com.aresstack.aitrader.application.trading.position.PositionNote.Topic;
import com.aresstack.aitrader.application.trading.position.PositionNote.Urgency;
import com.aresstack.aitrader.application.trading.position.PositionRange.Mark;
import com.aresstack.aitrader.application.trading.position.PositionRange.Origin;
import com.aresstack.aitrader.domain.trading.PlanId;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;

/**
 * Speaks up about positions with a trade plan while nobody looks at them: the price has come to the stop or the target of
 * the plan, its rules say sell, its time is over. What an alarm, an order or the watch over warrants tells anyway is left
 * to them. Every occasion is told once, also after a restart, and again only after it was gone for some days.
 *
 * <p>Somebody calls {@link #look()} about once a minute. It returns at once and works in the background.
 */
public final class PositionNotices {
    private static final System.Logger LOG = System.getLogger(PositionNotices.class.getName());
    /** A day begins now; nobody wants to hear at midnight that their time is up. */
    private static final LocalTime MORNING = LocalTime.of(7, 30);
    /** Days an occasion has to be gone before it is one again, and days after which nobody remembers it. */
    private static final int GONE = 4, FORGOTTEN = 90;

    /** @param note what is told of all there is to say about the position */
    public record Occasion(WatchedPosition held, PositionNote note) {
        /** Names the notice about this position; a later one replaces it. */
        public String id() {
            return idOf(held.position().key());
        }
    }

    /** Where the notices go; called on a worker. */
    public interface Voice {
        /** @param occasions one for each position, the most pressing first; never empty */
        void tell(List<Occasion> occasions);

        /** What was told about a position no longer holds. */
        void settle(String id);
    }

    /** On which day every occasion stood last, also after a restart. */
    public interface Memory {
        Map<String, LocalDate> read();

        void keep(Map<String, LocalDate> stood);
    }

    private final PositionWatch watch;
    private final BiPredicate<PlanId, PlanPrice> alarmed;
    private final Memory memory;
    private final Voice voice;
    private final Clock clock;
    private final Executor worker;
    private final AtomicBoolean looking = new AtomicBoolean();
    /** By the key of the position; one look at a time touches it. */
    private final Map<String, Told> told = new HashMap<>();

    /**
     * What was told about a position since the start.
     *
     * @param about the occasions that stood at that moment
     */
    private record Told(boolean practising, Set<String> about) {
    }

    /** @param alarmed whether an alarm tells of this price of a plan, or has told already */
    public PositionNotices(PositionWatch watch, BiPredicate<PlanId, PlanPrice> alarmed, Memory memory, Voice voice, Clock clock, Executor worker) {
        this.watch = Objects.requireNonNull(watch, "watch");
        this.alarmed = Objects.requireNonNull(alarmed, "alarmed");
        this.memory = Objects.requireNonNull(memory, "memory");
        this.voice = Objects.requireNonNull(voice, "voice");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = Objects.requireNonNull(worker, "worker");
    }

    private static String idOf(String position) {
        return "position:" + position;
    }

    public void look() {
        if (LocalTime.now(clock).isBefore(MORNING) || !looking.compareAndSet(false, true)) return;
        try {
            worker.execute(() -> {
                try {
                    round();
                } catch (RuntimeException failure) {
                    LOG.log(System.Logger.Level.WARNING, "Die Positionen mit Handelsplan ließen sich nicht prüfen.", failure);
                } finally {
                    looking.set(false);
                }
            });
        } catch (RejectedExecutionException programEnds) {
            looking.set(false);
        }
    }

    private void round() {
        PositionWatch.Board board = watch.planned();
        LocalDate today = LocalDate.now(clock);
        Map<String, LocalDate> before = memory.read(), stood = new TreeMap<>(before);
        stood.values().removeIf(day -> day.isBefore(today.minusDays(FORGOTTEN)));
        Set<String> standing = new HashSet<>();
        List<Occasion> news = new ArrayList<>();
        for (WatchedPosition held : board.positions()) {
            PositionNote first = null;
            Set<String> about = new HashSet<>();
            for (PositionNote note : held.notes()) {
                if (!ours(held, note)) continue;
                String key = key(held, note);
                about.add(key);
                LocalDate last = stood.put(key, today);
                boolean fresh = last == null || last.isBefore(today.minusDays(GONE));
                // Of several things at once the most pressing is told; the window shows the others.
                if (fresh && first == null) first = note;
            }
            standing.addAll(about);
            if (first == null) continue;
            news.add(new Occasion(held, first));
            told.put(held.position().key(), new Told(held.position().practising(), about));
        }
        if (!stood.equals(before)) memory.keep(stood);
        settle(board, standing);
        if (!news.isEmpty()) voice.tell(List.copyOf(news));
    }

    /** Whether nobody else tells of it. */
    private boolean ours(WatchedPosition held, PositionNote note) {
        if (held.plan() == null) return false;
        return switch (note.topic()) {
            case STOP -> of(held.range().stop()) && !alarmed.test(held.plan().id(), PlanPrice.STOP);
            case TARGET -> of(held.range().target()) && !alarmed.test(held.plan().id(), PlanPrice.TARGET);
            case PLAN_EXIT, TIME_UP -> true;
            default -> false;
        };
    }

    private static boolean of(Mark mark) {
        return mark != null && mark.origin() == Origin.PLAN;
    }

    /** The last day of a plan and the days after it are two occasions, and so are two prices of one stop. */
    private static String key(WatchedPosition held, PositionNote note) {
        BigDecimal price = note.topic() == Topic.STOP ? held.range().stop().price() : note.topic() == Topic.TARGET ? held.range().target().price() : null;
        String when = note.topic() == Topic.TIME_UP && held.leave() != null ? held.leave().toString() : "";
        return String.join("|", held.position().key(), held.plan().id().value(), note.topic().name(), note.urgency() == Urgency.ACT ? "" : note.urgency().name(),
                price == null ? when : price.stripTrailingZeros().toPlainString());
    }

    /** A position that was sold, or whose price has turned, needs no notice any more. Of a depot nobody can read nothing is known. */
    private void settle(PositionWatch.Board board, Set<String> standing) {
        told.entrySet().removeIf(one -> {
            boolean unknown = !board.depot() && !one.getValue().practising();
            if (unknown || one.getValue().about().stream().anyMatch(standing::contains)) return false;
            voice.settle(idOf(one.getKey()));
            return true;
        });
    }
}
