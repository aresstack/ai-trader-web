package com.aresstack.aitrader.application.today;

import com.aresstack.aitrader.application.port.Subscription;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The page "Heute" without its window: asks the registered cards for what they have to show, keeps the last content of
 * each, puts them in the order of the time of day or of the user, and remembers all of it for the next start.
 *
 * <p>Without a connection a card that needs the broker keeps what it showed last. One that has nothing of its own yet, or
 * only something from an earlier day, is asked what it can say without the broker ({@link TodayCard#offline}).
 *
 * <p>While somebody looks at the page ({@link #watch}) every card is asked again at its own pace. An advisor reads the
 * same page without a window ({@link #read}).
 */
public final class TodayOverview implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(TodayOverview.class.getName());
    /** A card that is still fetching is asked again this soon. */
    private static final Duration SOON = Duration.ofSeconds(1);
    /** And this soon once it has been fetching for longer than anybody waits for. */
    private static final Duration LATER = Duration.ofSeconds(5);
    /** How long the content of the last start stays when the new one is not complete yet. */
    private static final Duration PATIENCE = Duration.ofSeconds(8);
    /** A card that has had nothing to show for this long gives its place away until it has. */
    private static final Duration GIVE_UP = Duration.ofSeconds(20);
    /** Without a connection hardly anything changes but the time of day. */
    private static final Duration OFFLINE = Duration.ofMinutes(1);
    /** The last content is written at most this often. */
    private static final Duration SAVE_EVERY = Duration.ofSeconds(30);

    /**
     * A card as the page shows it.
     *
     * @param at      when the content was read; null while there is none
     * @param loading the first content of this session is still on its way
     * @param old     the content is from before: from the last start, or from before the connection was lost
     * @param problem why the last reading failed; empty when it did not
     */
    public record Shown(String key, String title, String meaning, TodayTarget target, TodayContent content, Instant at,
                        boolean loading, boolean old, String problem) {
    }

    /** A card the user has hidden. */
    public record Hidden(String key, String title) {
    }

    /**
     * The whole page at one moment.
     *
     * @param cards    those with something to show, in their order
     * @param hidden   those the user has hidden
     * @param ownOrder the user has arranged the cards; otherwise the time of day decides
     * @param online   the broker's data can be read
     * @param at       the newest content that needs the broker; null when there is none
     */
    public record Page(TodayMoment moment, TodayHeader header, List<Shown> cards, List<Hidden> hidden, boolean ownOrder,
                       boolean online, Instant at) {
        public Page {
            cards = List.copyOf(cards);
            hidden = List.copyOf(hidden);
        }
    }

    /** What is known of one card. */
    private static final class Slot {
        private TodayContent content;
        private Instant at;
        /** Its content was read in this session and since the last loss of the connection. */
        private boolean fresh;
        /** Its content is what the card could say without the broker. */
        private boolean offline;
        private boolean loading;
        private boolean due = true;
        private long askAt;
        /** When the first reading of an incomplete content ended; 0 while none is. */
        private long pendingSince;
        /** When it was first asked without having anything to show; 0 while it has. */
        private long emptySince;
        private String problem = "";
    }

    private final TodayCards cards;
    private final TodayStore store;
    private final Clock clock;
    private final LongSupplier nanos;
    private final Executor worker;
    private final BooleanSupplier online;
    private final Map<String, Slot> slots = new LinkedHashMap<>();
    private final List<Runnable> watchers = new CopyOnWriteArrayList<>();
    private final Subscription registrations;
    private TodaySettings settings;
    private ScheduledExecutorService ticker;
    /** The cards that had something to show at an earlier start. */
    private final Set<String> left;
    private boolean wasOnline;
    private String shownHead = "";
    /** The cards somebody looks at, by their keys. */
    private final Set<String> open = new HashSet<>();
    /** So many lines of a card the page has room for. */
    private int room = TodayMoment.FEW;
    /** Counts the changes of the contents: those up to {@code asked} are with the worker, those up to {@code written} on the disk. */
    private long changes;
    private long asked;
    private long written;
    private long saveAt;

    /**
     * @param clock  the time of day the page tells and orders by
     * @param nanos  a clock that never stands still, such as {@code System::nanoTime}; the pace of the cards
     * @param worker runs the readings; never the thread of the window
     * @param online whether the broker's data can be read right now
     */
    public TodayOverview(TodayCards cards, TodayStore store, Clock clock, LongSupplier nanos, Executor worker, BooleanSupplier online) {
        this.cards = Objects.requireNonNull(cards, "cards");
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.nanos = Objects.requireNonNull(nanos, "nanos");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.online = Objects.requireNonNull(online, "online");
        settings = store.settings().orElse(TodaySettings.NONE);
        store.contents().forEach((key, stored) -> {
            Slot slot = new Slot();
            slot.content = stored.content();
            slot.at = stored.at();
            slots.put(key, slot);
        });
        left = Set.copyOf(slots.keySet());
        wasOnline = online.getAsBoolean();
        registrations = cards.onChange(this::changed);
    }

    // ── What the page shows ────────────────────────────────────

    public TodayMoment moment() {
        int lines;
        synchronized (this) {
            lines = room;
        }
        return TodayMoment.at(clock.instant()).room(lines);
    }

    /** The page tells how many lines of a card it has room for. The cards are asked again when that has changed. */
    public void room(int lines) {
        synchronized (this) {
            if (room == lines) return;
            room = lines;
            slots.values().forEach(slot -> slot.due = true);
        }
        ask(false);
    }

    /** The page as it stands now; never waits and starts nothing. */
    public synchronized Page page() {
        TodayMoment moment = moment();
        boolean connected = online.getAsBoolean();
        List<TodayCard> ordered = ordered(moment.phase());
        List<Shown> shown = new ArrayList<>();
        List<Hidden> hidden = new ArrayList<>();
        String sentence = "";
        Instant newest = null;
        long now = nanos.getAsLong();
        for (TodayCard card : ordered) {
            Slot slot = slots.get(card.key());
            TodayContent content = slot == null || slot.content == null ? TodayContent.NOTHING : slot.content;
            if (sentence.isEmpty()) sentence = content.sentence();
            if (settings.hidden().contains(card.key())) {
                hidden.add(new Hidden(card.key(), title(card, content)));
                continue;
            }
            boolean reachable = connected || !card.needsBroker();
            // On the first page of all a card keeps its place until its first answer; one that then has nothing to say disappears.
            // Later the page stands as it was left, and a card that had nothing to say then comes when it has.
            boolean waiting = first(card) && reachable && !watchers.isEmpty() && (slot == null || (slot.at == null || content.pending())
                    && (slot.emptySince == 0 || now - slot.emptySince < GIVE_UP.toNanos()));
            if (!content.visible() && !waiting) continue;
            if (card.needsBroker() && content.visible() && slot != null && slot.at != null && (newest == null || slot.at.isAfter(newest))) newest = slot.at;
            boolean old = slot == null || !slot.fresh || !reachable;
            if (old && slot != null && slot.at != null && card.needsBroker()) content = dated(content, slot.at, moment.today());
            shown.add(new Shown(card.key(), title(card, content), card.meaning(), card.target(), content, slot == null ? null : slot.at,
                    reachable && (old || content.pending()), old && content.visible(), slot == null ? "" : slot.problem));
        }
        return new Page(moment, TodayHeader.of(moment, sentence), shown, hidden, !settings.order().isEmpty(), connected, newest);
    }

    /** Whether no card that lives on the same source as this one has ever had anything to show. */
    private boolean first(TodayCard card) {
        return cards.all().stream().noneMatch(other -> other.needsBroker() == card.needsBroker() && left.contains(other.key()));
    }

    private static String title(TodayCard card, TodayContent content) {
        return content.title().isEmpty() ? card.title() : content.title();
    }

    /** All registered cards: in the user's order if there is one, each unknown one behind its neighbour by the time of day. */
    private List<TodayCard> ordered(DayPhase phase) {
        List<TodayCard> byTime = new ArrayList<>(cards.all());
        byTime.sort(Comparator.comparingInt(card -> card.rank(phase)));
        if (settings.order().isEmpty()) return byTime;
        List<TodayCard> result = new ArrayList<>();
        for (String key : settings.order()) byTime.stream().filter(card -> card.key().equals(key)).findFirst().ifPresent(result::add);
        for (int at = 0; at < byTime.size(); at++) {
            TodayCard card = byTime.get(at);
            if (result.contains(card)) continue;
            result.add(at == 0 ? 0 : result.indexOf(byTime.get(at - 1)) + 1, card);
        }
        return result;
    }

    // ── What the user arranges ─────────────────────────────────

    public synchronized TodaySettings settings() {
        return settings;
    }

    public void hide(String key) {
        change(settings().hide(key, true));
    }

    public void show(String key) {
        synchronized (this) {
            Slot slot = slots.get(key);
            if (slot != null) {
                slot.due = true;
                slot.emptySince = 0;
            }
        }
        change(settings().hide(key, false));
        ask(false);
    }

    /** Puts a card in front of another one, or at the end when {@code before} is null; from then on this order applies. */
    public void move(String key, String before) {
        if (key.equals(before)) return;
        List<String> keys;
        synchronized (this) {
            keys = new ArrayList<>(ordered(moment().phase()).stream().map(TodayCard::key).toList());
        }
        if (!keys.remove(key)) return;
        int at = before == null ? -1 : keys.indexOf(before);
        keys.add(at < 0 ? keys.size() : at, key);
        change(settings().ordered(keys));
    }

    /** The time of day decides about the order again. */
    public void byTimeOfDay() {
        change(settings().ordered(List.of()));
    }

    /** What the user chose for a card to show; empty while the card's own choice applies. */
    public List<String> chosen(String card) {
        return settings().chosen().getOrDefault(card, List.of());
    }

    public void choose(String card, List<String> keys) {
        synchronized (this) {
            Slot slot = slots.get(card);
            if (slot != null) slot.due = true;
        }
        change(settings().choose(card, keys));
        ask(false);
    }

    /** The invitations of the very first start were shown; they never come back. */
    public void welcomed() {
        if (!settings().welcome()) change(settings().welcomed());
    }

    private void change(TodaySettings changed) {
        synchronized (this) {
            if (changed.equals(settings)) return;
            settings = changed;
        }
        look();
        worker.execute(() -> {
            synchronized (store) {
                store.save(settings());
            }
        });
        changed();
    }

    // ── Reading the cards ──────────────────────────────────────

    /**
     * Keeps the page up to date until the subscription is closed.
     *
     * @param changed called on a background thread whenever {@link #page()} has something new to say
     */
    public Subscription watch(Runnable changed) {
        Runnable watcher = () -> changed.run();
        synchronized (this) {
            watchers.add(watcher);
            if (watchers.size() == 1) {
                slots.values().forEach(slot -> {
                    slot.due = true;
                    slot.emptySince = 0;
                });
                ticker = Executors.newSingleThreadScheduledExecutor(task -> {
                    Thread thread = new Thread(task, "today-page");
                    thread.setDaemon(true);
                    return thread;
                });
                ticker.scheduleWithFixedDelay(this::tick, 0, 1, TimeUnit.SECONDS);
            }
        }
        return () -> {
            boolean last;
            synchronized (this) {
                last = watchers.remove(watcher) && watchers.isEmpty();
                if (last) {
                    ticker.shutdownNow();
                    ticker = null;
                }
            }
            if (last) {
                look();
                saveNow();
            }
        };
    }

    /** Tells each card that came on the open page or left it, whether by opening the page, by hiding a card or by registering one. */
    private void look() {
        for (TodayCard card : cards.all()) {
            boolean seen;
            synchronized (this) {
                seen = !watchers.isEmpty() && read(card);
                if (seen ? !open.add(card.key()) : !open.remove(card.key())) continue;
            }
            try {
                card.watched(seen);
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Karte „" + card.title() + "“", failure);
            }
        }
    }

    /** Whether the content of a card is of any use: it is shown, or it fills the head of the page. */
    private boolean read(TodayCard card) {
        return card.speaks() || !settings.hidden().contains(card.key());
    }

    /** Asks every card at once instead of at its own pace; what it shows stays until the answer is there. */
    public void refresh() {
        synchronized (this) {
            slots.values().forEach(slot -> {
                slot.due = true;
                slot.emptySince = 0;
            });
        }
        ask(false);
    }

    private void tick() {
        try {
            look();
            boolean connected = online.getAsBoolean();
            boolean turned;
            synchronized (this) {
                turned = connected != wasOnline;
                wasOnline = connected;
                if (turned) {
                    for (TodayCard card : cards.all()) {
                        Slot slot = slots.get(card.key());
                        if (slot == null) continue;
                        // Every card may know more now: with the depot come the news and dates of what is in it.
                        slot.due = true;
                        slot.emptySince = 0;
                        if (card.needsBroker()) slot.fresh = false;
                    }
                }
            }
            ask(false);
            // The clock moves on by itself: "in 35 Minuten", the phase of the day.
            TodayHeader head = TodayHeader.of(moment(), "");
            String words = moment().phase() + " " + head;
            boolean moved;
            synchronized (this) {
                moved = !words.equals(shownHead);
                shownHead = words;
            }
            if (turned || moved || gaveUp()) changed();
            boolean save;
            synchronized (this) {
                save = changes != asked && nanos.getAsLong() - saveAt >= 0;
            }
            if (save) saveNow();
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "Startseite", failure);
        }
    }

    /** Whether a card has just lost its place because it still has nothing to show. */
    private synchronized boolean gaveUp() {
        long now = nanos.getAsLong();
        return slots.values().stream().anyMatch(slot -> slot.emptySince != 0 && now - slot.emptySince >= GIVE_UP.toNanos()
                && now - slot.emptySince < GIVE_UP.toNanos() + 2 * SOON.toNanos());
    }

    /** Asks every card whose content has grown old. */
    private void ask(boolean unwatched) {
        TodayMoment moment = moment();
        boolean connected = online.getAsBoolean();
        for (TodayCard card : cards.all()) {
            boolean offline = card.needsBroker() && !connected;
            Slot slot;
            synchronized (this) {
                if (!read(card)) continue;
                if (watchers.isEmpty() && !unwatched) return;
                slot = slots.computeIfAbsent(card.key(), key -> new Slot());
                if (slot.loading || !slot.due && nanos.getAsLong() - slot.askAt < 0) continue;
                slot.loading = true;
                if (slot.emptySince == 0 && (slot.content == null || !slot.content.visible())) slot.emptySince = Math.max(1, nanos.getAsLong());
            }
            try {
                worker.execute(() -> load(card, slot, moment, offline));
            } catch (RuntimeException rejected) {
                synchronized (this) {
                    slot.loading = false;
                }
            }
        }
    }

    /** @param offline the card needs the broker, and there is no connection */
    private void load(TodayCard card, Slot slot, TodayMoment moment, boolean offline) {
        TodayContent loaded = null;
        Instant at = null;
        String problem = "";
        try {
            if (offline) {
                TodayStore.Stored kept = card.offline(moment).orElse(null);
                loaded = kept == null ? TodayContent.NOTHING : kept.content();
                at = kept == null ? null : kept.at();
            } else {
                loaded = card.load(moment);
                if (loaded == null) loaded = TodayContent.NOTHING;
                at = clock.instant();
            }
        } catch (Exception failure) {
            // Without a connection nobody expects an answer, so its lack is no problem to tell of.
            if (!offline) problem = failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
            LOG.log(Level.FINE, "Karte „" + card.title() + "“", failure);
        }
        boolean news;
        synchronized (this) {
            long now = nanos.getAsLong();
            slot.loading = false;
            // The connection came or went meanwhile: this answer is none to the question that stands now.
            boolean outdated = card.needsBroker() && offline == online.getAsBoolean();
            slot.due = outdated;
            news = !problem.equals(slot.problem);
            slot.problem = problem;
            boolean more = loaded != null && loaded.pending();
            if (more && slot.pendingSince == 0) slot.pendingSince = Math.max(1, now);
            if (!more) slot.pendingSince = 0;
            boolean patient = more && now - slot.pendingSince < PATIENCE.toNanos();
            slot.askAt = now + (patient ? SOON : more ? LATER : loaded == null ? Duration.ofSeconds(20) : offline ? OFFLINE : card.every(moment.phase())).toNanos();
            if (loaded != null && !(outdated && offline) && !keep(slot, loaded, at, offline, patient)) {
                news |= !loaded.equals(slot.content) || !slot.fresh && !offline;
                slot.content = loaded;
                slot.at = at;
                slot.offline = offline;
                slot.fresh = !offline && (!more || loaded.visible());
                if (loaded.visible()) slot.emptySince = 0;
                if (news) {
                    if (changes == asked) saveAt = now + SAVE_EVERY.toNanos();
                    changes++;
                }
            }
        }
        if (news) changed();
    }

    /** Whether what a card shows stays although it has given a new answer. */
    private static boolean keep(Slot slot, TodayContent loaded, Instant at, boolean offline, boolean patient) {
        if (slot.content == null || !slot.content.visible()) return false;
        if (offline) {
            // What the last login showed says more than what is kept of the same day.
            return !loaded.visible() || !slot.offline && slot.at != null && (at == null || !day(at).isAfter(day(slot.at)));
        }
        // What stands there stays until the new content is complete, or at least worth more than waiting. Nothing takes its
        // place as long as the new content has nothing to show yet.
        return loaded.pending() && (!loaded.visible() || patient && !slot.fresh);
    }

    /** What a card called "heute" when it was asked on an earlier day is the news of that day. */
    private static TodayContent dated(TodayContent content, Instant at, LocalDate today) {
        TodayLine head = content.head();
        if (head == null || !"heute".equals(head.lead()) || !day(at).isBefore(today)) return content;
        return content.head(head.lead(TodayText.ago(day(at), today)));
    }

    private static LocalDate day(Instant at) {
        return at.atZone(TodayMoment.ZONE).toLocalDate();
    }

    /**
     * The page for somebody without a window: asks what is old and waits until every card has answered, but not longer
     * than {@code patience}. Blocks.
     */
    public Page read(Duration patience) {
        long until = nanos.getAsLong() + patience.toNanos();
        do {
            ask(true);
            if (settled()) break;
            try {
                Thread.sleep(150);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        } while (nanos.getAsLong() - until < 0);
        return page();
    }

    private synchronized boolean settled() {
        for (TodayCard card : cards.all()) {
            if (!read(card)) continue;
            Slot slot = slots.get(card.key());
            if (slot == null || slot.loading || slot.due || slot.pendingSince != 0) return false;
        }
        return true;
    }

    private void changed() {
        watchers.forEach(Runnable::run);
    }

    /** Contents on their way to the disk, with the number of the last change in them. */
    private record Saving(Map<String, TodayStore.Stored> contents, long change) {
    }

    private void saveNow() {
        Saving saving = toSave();
        worker.execute(() -> save(saving));
    }

    private synchronized Saving toSave() {
        Map<String, TodayStore.Stored> contents = new LinkedHashMap<>();
        slots.forEach((key, slot) -> {
            // What a card says without the broker it can say again at the next start, and then with the right day.
            if (slot.content != null && slot.at != null && slot.content.visible() && !slot.offline) {
                contents.put(key, new TodayStore.Stored(slot.content.pending(false), slot.at));
            }
        });
        asked = changes;
        return new Saving(contents, changes);
    }

    private void save(Saving saving) {
        synchronized (store) {
            synchronized (this) {
                if (saving.change() < written) return;
            }
            store.save(saving.contents());
            synchronized (this) {
                written = saving.change();
            }
        }
    }

    /** Stops everything and writes what has not been written yet before it returns; the program may end right after. */
    @Override public void close() {
        registrations.close();
        synchronized (this) {
            if (ticker != null) ticker.shutdownNow();
            ticker = null;
            watchers.clear();
        }
        look();
        boolean save;
        synchronized (this) {
            // The worker of a program that ends may never come to what it was asked for.
            save = changes != written;
        }
        if (save) save(toSave());
    }
}
