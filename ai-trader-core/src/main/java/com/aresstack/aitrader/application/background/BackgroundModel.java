package com.aresstack.aitrader.application.background;

import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.port.Subscription;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;

/**
 * The one way for the program to have a language model do something by itself: translate headlines, put a finished
 * calculation into words, write the daily report. All parts of the program share one daily limit, so no two of
 * them add up to a surprise, and the user sees what each of them cost.
 *
 * <p>A model is always an extra. Whoever asks has to manage without an answer ({@link BackgroundRefusal}) and then
 * shows what the program knows itself. What the user says to an advisor does not go through here; it is only
 * {@linkplain #note counted} here, and no limit stops it.
 *
 * <p>May be used from any thread.
 */
public final class BackgroundModel implements AutoCloseable {
    /**
     * @param on          whether the program may ask by itself at all
     * @param centsPerDay US cents it may spend by itself on one day
     */
    public record Limits(boolean on, int centsPerDay) {
        public static final Limits STANDARD = new Limits(true, 10);

        public Limits {
            if (centsPerDay < 0) throw new IllegalArgumentException("centsPerDay");
        }
    }

    /**
     * What a task would cost.
     *
     * @param model    who would answer; empty when nobody can be asked
     * @param cents    US cents at the most
     * @param obstacle why nobody is asked right now, a sentence for the user; empty when somebody would be
     */
    public record Quote(String model, ModelPrice price, double cents, String obstacle) {
        public boolean possible() {
            return obstacle.isEmpty();
        }

        /** For a button or a line beside it, e.g. "höchstens 2 US-Cent". */
        public String words() {
            return cents <= 0 ? "kostenlos" : "höchstens " + Spending.words(cents);
        }
    }

    /**
     * @param cents      US cents this answer cost; zero when it was remembered
     * @param estimated  worked out from the length, because the service did not say what it charged
     * @param remembered the same question was answered before, nobody was asked
     */
    public record Answer(String text, String model, double cents, boolean estimated, boolean remembered) {
    }

    /** What is kept between runs; {@code greeted}: the user was told once that the program asks by itself. */
    public record State(Limits limits, boolean greeted, List<Spending> days) {
        public State {
            days = List.copyOf(days);
        }

        public static State fresh() {
            return new State(Limits.STANDARD, false, List.of());
        }
    }

    public interface Store {
        State load();

        void save(State state);
    }

    public record Kept(String text, String model, Instant at) {
    }

    /** Answers by the question they belong to, so that nothing is paid for twice. */
    public interface Shelf {
        Optional<Kept> find(String question);

        void keep(String question, Kept answer);

        static Shelf none() {
            return new Shelf() {
                @Override public Optional<Kept> find(String question) {
                    return Optional.empty();
                }

                @Override public void keep(String question, Kept answer) {
                }
            };
        }
    }

    /** Tells the user what they would otherwise only notice on the bill. Called on the thread that asks. */
    public interface Teller {
        /** For the first time ever the program asks a model by itself, here for this purpose. */
        void begins(Limits limits, String purpose);

        /** Today's limit stopped a task with this purpose, for the first time today. */
        void limitReached(Limits limits, String purpose);

        static Teller silent() {
            return new Teller() {
                @Override public void begins(Limits limits, String purpose) {
                }

                @Override public void limitReached(Limits limits, String purpose) {
                }
            };
        }
    }

    /** So many days are kept for looking them up. */
    static final int KEPT_DAYS = 60;
    private static final int AT_ONCE = 2;

    private final PlainModel model;
    private final Store store;
    private final Shelf shelf;
    private final Teller teller;
    private final Clock clock;
    private final Semaphore places = new Semaphore(AT_ONCE, true);
    private final ExecutorService workers = Executors.newFixedThreadPool(AT_ONCE, work -> {
        Thread thread = new Thread(work, "KI im Hintergrund");
        thread.setDaemon(true);
        return thread;
    });
    private final ConcurrentHashMap<String, CompletableFuture<Answer>> running = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Object writing = new Object();
    private volatile boolean closed;

    private Limits limits;
    private boolean greeted;
    private final List<Spending> days = new ArrayList<>();
    /** US dollars that running questions may still cost; without it two of them could pass the limit together. */
    private double reserved;
    private LocalDate limitTold;

    public BackgroundModel(PlainModel model, Store store, Shelf shelf, Teller teller, Clock clock) {
        this.model = Objects.requireNonNull(model, "model");
        this.store = Objects.requireNonNull(store, "store");
        this.shelf = Objects.requireNonNull(shelf, "shelf");
        this.teller = Objects.requireNonNull(teller, "teller");
        this.clock = Objects.requireNonNull(clock, "clock");
        State kept = store.load();
        limits = kept.limits();
        greeted = kept.greeted();
        days.addAll(kept.days());
    }

    // --- Asking ----------------------------------------------------------------------------------

    /**
     * What a task would cost, or why nobody would be asked. May look up the service's prices, so not on the UI
     * thread.
     */
    public Quote quote(BackgroundTask task) {
        String off = switchedOff(task);
        if (!off.isEmpty()) return new Quote("", ModelPrice.UNKNOWN, 0, off);
        PlainModel.Offer offer = model.offer(task.thorough());
        if (!offer.possible()) return new Quote("", offer.price(), 0, offer.obstacle());
        if (remembered(key(offer.model(), task), task).isPresent()) return new Quote(offer.model(), offer.price(), 0, "");
        double most = most(offer.price(), task);
        synchronized (this) {
            return new Quote(offer.model(), offer.price(), most * 100, fits(task, most) ? "" : limitText());
        }
    }

    /**
     * Asks and waits for the answer. The very same question is not asked twice: a second caller gets the answer
     * of the first, and one that was given before is used again as long as the task allows.
     *
     * @throws BackgroundRefusal when nobody is asked or nobody answers; its message is a sentence for the user
     */
    public Answer ask(BackgroundTask task) {
        String off = switchedOff(task);
        if (!off.isEmpty()) throw new BackgroundRefusal(BackgroundRefusal.Reason.OFF, off);
        PlainModel.Offer offer = model.offer(task.thorough());
        if (!offer.possible()) throw new BackgroundRefusal(BackgroundRefusal.Reason.NO_MODEL, offer.obstacle());
        String key = key(offer.model(), task);
        Optional<Answer> before = remembered(key, task);
        if (before.isPresent()) return before.get();
        CompletableFuture<Answer> own = new CompletableFuture<>();
        CompletableFuture<Answer> other = running.putIfAbsent(key, own);
        if (other != null) return waitFor(other);
        try {
            Answer answer = work(task, offer, key);
            own.complete(answer);
            return answer;
        } catch (RuntimeException failure) {
            own.completeExceptionally(failure);
            throw failure;
        } finally {
            running.remove(key, own);
        }
    }

    /** Asks on a thread of its own, one task after the other; ends with {@link BackgroundRefusal} like {@link #ask}. */
    public CompletableFuture<Answer> later(BackgroundTask task) {
        try {
            return CompletableFuture.supplyAsync(() -> ask(task), workers);
        } catch (RejectedExecutionException closing) {
            return CompletableFuture.failedFuture(new BackgroundRefusal(BackgroundRefusal.Reason.OFF, "Das Programm wird beendet."));
        }
    }

    private Answer waitFor(CompletableFuture<Answer> other) {
        try {
            Answer answer = other.join();
            return new Answer(answer.text(), answer.model(), 0, false, true);
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) throw cause;
            throw failure;
        }
    }

    private Answer work(BackgroundTask task, PlainModel.Offer offer, String key) {
        double most = most(offer.price(), task);
        boolean first = false;
        boolean stopped = false;
        boolean told = false;
        Limits now;
        synchronized (this) {
            now = limits;
            if (fits(task, most)) {
                if (!task.wished()) {
                    reserved += most;
                    first = !greeted;
                    greeted = true;
                }
            } else {
                stopped = true;
                LocalDate today = LocalDate.now(clock);
                told = !today.equals(limitTold);
                limitTold = today;
            }
        }
        if (stopped) {
            if (told) teller.limitReached(now, task.purpose());
            throw new BackgroundRefusal(BackgroundRefusal.Reason.LIMIT, limitText());
        }
        if (first) teller.begins(now, task.purpose());
        boolean booked = false;
        try {
            PlainModel.Reply reply = answered(task);
            boolean estimated = Double.isNaN(reply.dollars());
            double dollars = !estimated ? reply.dollars() : offer.price().dollars(
                    reply.questionTokens() > 0 ? reply.questionTokens() : task.questionTokens(),
                    reply.answerTokens() > 0 ? reply.answerTokens() : reply.text().length() / 3 + 1);
            synchronized (this) {
                // In one step: the real amount takes the place of the reserved one.
                if (!task.wished()) reserved -= most;
                booked = true;
                add(task.purpose(), !task.wished(), dollars, estimated && !offer.price().free());
            }
            if (!task.keep().isZero()) shelf.keep(key, new Kept(reply.text(), offer.model(), clock.instant()));
            return new Answer(reply.text(), offer.model(), dollars * 100, estimated, false);
        } finally {
            if (!booked && !task.wished()) {
                synchronized (this) {
                    reserved -= most;
                }
            }
            changed();
        }
    }

    private PlainModel.Reply answered(BackgroundTask task) {
        // What the user waits for does not queue behind what the program does by itself.
        boolean queued = !task.wished();
        try {
            if (queued) places.acquire();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new BackgroundRefusal(BackgroundRefusal.Reason.FAILED, "Die Anfrage wurde abgebrochen.");
        }
        try {
            PlainModel.Reply reply = model.ask(new PlainModel.Question(task.brief(), task.material(), task.answerTokens(), task.thorough()), () -> closed);
            if (reply == null || reply.text() == null || reply.text().isBlank()) {
                throw new BackgroundRefusal(BackgroundRefusal.Reason.FAILED, "Das Sprachmodell hat nichts geantwortet.");
            }
            return reply;
        } catch (AdvisorModelException failure) {
            throw new BackgroundRefusal(BackgroundRefusal.Reason.FAILED, failure.getMessage());
        } finally {
            if (queued) places.release();
        }
    }

    private synchronized String switchedOff(BackgroundTask task) {
        return limits.on() || task.wished() ? "" : "Das Programm fragt von selbst keine KI, so ist es eingestellt. "
                + "Ändern kannst du das in den Einstellungen unter „Berater“.";
    }

    /** Called with the lock held. */
    private boolean fits(BackgroundTask task, double most) {
        return task.wished() || most == 0 || spending().cents(true) + (reserved + most) * 100 <= limits.centsPerDay() + 1e-9;
    }

    private synchronized String limitText() {
        return "Die Tagesgrenze von " + limits.centsPerDay() + " US-Cent für die KI im Hintergrund reicht für heute nicht mehr. "
                + "Ändern kannst du sie in den Einstellungen unter „Berater“.";
    }

    private static double most(ModelPrice price, BackgroundTask task) {
        return price.dollars(task.questionTokens(), task.answerTokens());
    }

    private Optional<Answer> remembered(String key, BackgroundTask task) {
        if (task.keep().isZero()) return Optional.empty();
        return shelf.find(key).filter(kept -> kept.at().plus(task.keep()).isAfter(clock.instant()))
                .map(kept -> new Answer(kept.text(), kept.model(), 0, false, true));
    }

    private static String key(String model, BackgroundTask task) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : List.of(model, task.brief(), task.material(), String.valueOf(task.answerTokens()))) {
                digest.update(part.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    // --- What it costs ---------------------------------------------------------------------------

    /** Counts what the user asked for elsewhere, e.g. a conversation with an advisor. No limit stops that. */
    public void note(String purpose, double dollars, boolean estimated) {
        synchronized (this) {
            add(purpose, false, dollars, estimated);
        }
        changed();
    }

    public synchronized Limits limits() {
        return limits;
    }

    public void limit(Limits wanted) {
        synchronized (this) {
            if (limits.equals(wanted)) return;
            limits = Objects.requireNonNull(wanted, "wanted");
            // A higher limit may be used up again today, and the user learns of that, too.
            limitTold = null;
        }
        changed();
    }

    /** What language models cost today. */
    public synchronized Spending today() {
        return spending();
    }

    /** The last days on which anything was asked, the newest first. */
    public synchronized List<Spending> recent(int most) {
        return days.stream().limit(most).toList();
    }

    /** Called after every change of the limits or the costs, on the thread that caused it. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Called with the lock held. */
    private Spending spending() {
        LocalDate today = LocalDate.now(clock);
        return !days.isEmpty() && days.getFirst().day().equals(today) ? days.getFirst() : Spending.none(today);
    }

    /** Called with the lock held. */
    private void add(String purpose, boolean byItself, double dollars, boolean estimated) {
        Spending before = spending();
        Spending after = before.plus(purpose, byItself, Math.max(0, dollars), estimated);
        if (!days.isEmpty() && days.getFirst().day().equals(after.day())) days.set(0, after);
        else days.addFirst(after);
        while (days.size() > KEPT_DAYS) days.removeLast();
    }

    private void changed() {
        synchronized (writing) {
            State state;
            synchronized (this) {
                state = new State(limits, greeted, days);
            }
            try {
                store.save(state);
            } catch (RuntimeException unwritable) {
                // The count goes on in memory; the next change writes everything.
                System.getLogger(BackgroundModel.class.getName()).log(System.Logger.Level.WARNING, "KI-Kosten nicht gespeichert", unwritable);
            }
        }
        for (Runnable listener : listeners) listener.run();
    }

    @Override public void close() {
        closed = true;
        workers.shutdownNow();
    }
}
