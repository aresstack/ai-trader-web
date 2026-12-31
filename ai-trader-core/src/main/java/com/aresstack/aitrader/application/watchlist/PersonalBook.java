package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What the user notes down about his values: a note, and the price he waits for with an alarm on it if he wants one. The note is
 * the newest one of his own in {@link SecurityNotes}, so it is the same in every window. Reading is quick enough for every row
 * of a list; writing may take a moment and belongs on a worker.
 */
public final class PersonalBook {
    private final SecurityNotes notes;
    private final WishPrices wishes;
    /** Null where the program has no alarms. */
    private final WishAlarms alarms;
    private final Clock clock;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** What was read since the last change; another one takes its place with every change. */
    private volatile Map<String, Personal> known = new ConcurrentHashMap<>();

    /** @param alarms null where the program has none */
    public PersonalBook(SecurityNotes notes, WishPrices wishes, WishAlarms alarms, Clock clock) {
        this.notes = notes;
        this.wishes = wishes;
        this.alarms = alarms;
        this.clock = clock;
        notes.onChange(key -> changed());
        wishes.onChange(this::changed);
        if (alarms != null) alarms.onChange(this::changed);
    }

    private void changed() {
        known = new ConcurrentHashMap<>();
        listeners.forEach(Runnable::run);
    }

    public Personal of(WatchlistEntry entry) {
        return known.computeIfAbsent(Watched.key(entry), this::read);
    }

    private Personal read(String key) {
        return new Personal(own(key).map(SecurityNote::text).orElse(""), wishes.of(key).orElse(null), alarms != null && alarms.on(key));
    }

    private Optional<SecurityNote> own(String key) {
        return notes.of(key).stream().filter(SecurityNote::own).findFirst();
    }

    /** How many more notes there are about a value, older ones and those of the advisors. */
    public int more(WatchlistEntry entry) {
        List<SecurityNote> all = notes.of(Watched.key(entry));
        return all.size() - (all.stream().anyMatch(SecurityNote::own) ? 1 : 0);
    }

    /** Whether a wish price can have an alarm. */
    public boolean alarming() {
        return alarms != null;
    }

    /**
     * A wish for a price in the currency of the value. The one that is noted down already keeps its moment, and with it the side
     * it is reached from.
     */
    public WishPrice wish(Watched value, BigDecimal price) {
        String currency = value.entry().listing().currency();
        return wishes.of(value.key()).filter(wish -> wish.price().compareTo(price) == 0 && wish.in(currency))
                .orElseGet(() -> new WishPrice(value.key(), value.entry().instrumentName(), price, currency, value.last().orElse(null), clock.instant()));
    }

    /**
     * Writes down what the user wants to remember about a value.
     *
     * @param note  empty for none
     * @param wish  the price he waits for, see {@link #wish(Watched, BigDecimal)}; null for none
     * @param alarm whether he wants to be told when it is reached
     * @return takes all of it back
     */
    public Runnable write(Watched value, String note, WishPrice wish, boolean alarm) {
        String key = value.key();
        SecurityNote noted = own(key).orElse(null);
        if (noted != null) notes.change(noted.id(), note);
        else notes.add(key, value.entry().instrumentName(), SecurityNote.USER, note);
        Runnable wished = writeWish(value, wish, alarm);
        return () -> {
            if (noted == null) own(key).ifPresent(written -> notes.delete(written.id()));
            else if (notes.of(key).stream().anyMatch(left -> left.id().equals(noted.id()))) notes.change(noted.id(), noted.text());
            else notes.restore(noted);
            wished.run();
        };
    }

    /**
     * Writes down only the price the user waits for; the notes stay as they are.
     *
     * @return takes it back, whatever was noted down meanwhile
     */
    public Runnable writeWish(Watched value, WishPrice wish, boolean alarm) {
        WishPrice before = wishes.of(value.key()).orElse(null);
        boolean rang = alarms != null && alarms.on(value.key());
        keep(value, wish, alarm);
        return () -> keep(value, before, rang);
    }

    private void keep(Watched value, WishPrice wish, boolean alarm) {
        String key = value.key();
        boolean moved = !Objects.equals(wish, wishes.of(key).orElse(null)), rings = alarms != null && alarms.on(key);
        if (rings && (wish == null || !alarm)) alarms.lift(key);
        if (wish == null) wishes.remove(key);
        else wishes.set(wish);
        if (alarms != null && wish != null && alarm && (moved || !rings)) alarms.set(wish, value);
    }

    /** Sets the alarm on the wish price of a value, or takes it away. */
    public void alarm(Watched value, boolean on) {
        wishes.of(value.key()).ifPresent(wish -> keep(value, wish, on));
    }

    /** Told, on any thread, when something was written down here or elsewhere. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
