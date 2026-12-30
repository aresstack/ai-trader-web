package demo.ui.fx.setup.access;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.setup.access.AccessState.Kind;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One access the program can use: a login, a key, an address. It says what it is good for and what it costs and
 * whether it works, and it takes what is needed to set it up. Whatever asks a provider or KeePass blocks and
 * belongs on a worker; {@link #state()} never does.
 */
public abstract class Access {
    /**
     * What there is to say about an access before it is set up.
     *
     * @param purpose what the program gets from it
     * @param price   what it costs, in a few words
     * @param help    what else one should know; shown on demand
     * @param pages   where one gets it, the page for the next step first
     */
    public record Offer(String id, String name, String purpose, String price, String help, List<Page> pages) {
        public Offer {
            Objects.requireNonNull(id, "id");
            pages = List.copyOf(pages);
        }
    }

    /** A page in the browser, named by what one does there. */
    public record Page(String text, String address) {
    }

    /**
     * What the user gives to set an access up.
     *
     * @param secret whether it goes to KeePass and is never shown again
     * @param prompt what the empty field says
     * @param now    what holds at the moment, for what is no secret
     * @param keep   stores it, and refuses with a message for the user; blocks
     */
    public record Entry(boolean secret, String prompt, Supplier<String> now, Consumer<String> keep) {
        public static Entry key(Consumer<String> keep) {
            return new Entry(true, "Schlüssel einfügen", () -> "", keep);
        }

        public static Entry text(String prompt, Supplier<String> now, Consumer<String> keep) {
            return new Entry(false, prompt, now, keep);
        }
    }

    /**
     * Something that only has to be started, e.g. the login.
     *
     * @param start blocks until it is done or on its way, and refuses with a message for the user
     */
    public record Step(String name, Runnable start) {
    }

    private final Offer offer;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final AtomicInteger asking = new AtomicInteger();
    private volatile AccessState last = AccessState.of(Kind.UNTRIED);

    protected Access(Offer offer) {
        this.offer = Objects.requireNonNull(offer, "offer");
    }

    public Offer offer() {
        return offer;
    }

    public final String id() {
        return offer().id();
    }

    /** Whether there is such an access at all with what the user chose elsewhere. */
    public boolean offered() {
        return true;
    }

    /** What is known at the moment. Never blocks. */
    public final AccessState state() {
        return asking.get() > 0 ? AccessState.of(Kind.CHECKING) : known();
    }

    /** What the last answer said, for an access that nothing else watches. */
    protected AccessState known() {
        return last;
    }

    /** Asks the provider. Blocks. */
    protected abstract AccessState ask();

    private void answer() {
        try {
            last = ask();
        } catch (RuntimeException failure) {
            last = AccessState.of(Kind.SILENT, failure.getMessage());
        }
    }

    /** Asks now and says how it went. Blocks. */
    public final AccessState check() {
        during(this::answer);
        return state();
    }

    /** Asks unless the answer is known already and nothing the user does elsewhere could have changed it. Blocks. */
    public final void look() {
        if (asking.get() == 0 && worthAsking(known().kind())) check();
    }

    protected boolean worthAsking(Kind known) {
        return known == Kind.UNTRIED || known == Kind.MISSING || known == Kind.CLOSED || known == Kind.SILENT;
    }

    /** What the user can enter; empty where nothing is typed in. */
    public Optional<Entry> entry() {
        return Optional.empty();
    }

    /** What helps in the present state and only has to be started. */
    public Optional<Step> step() {
        return Optional.empty();
    }

    /** More that can be done with it, rarely needed. */
    public List<Step> more() {
        return List.of();
    }

    /** Switches a provider on or off that the user can do without; empty where there is no such choice. */
    public Optional<Consumer<Boolean>> choice() {
        return Optional.empty();
    }

    /**
     * Does a step the access offers. Blocks.
     *
     * @throws RuntimeException with a message for the user when it did not work
     */
    public final AccessState take(Step step) {
        during(() -> {
            step.start().run();
            answer();
        });
        return state();
    }

    /**
     * Keeps what the user entered and asks the provider with it. Blocks.
     *
     * @param kept told as soon as it is kept; the provider's answer may take longer
     * @throws RuntimeException with a message for the user when it could not be kept; nothing has changed then
     */
    public final AccessState enter(String text, Runnable kept) {
        Entry entry = entry().orElseThrow(() -> new IllegalStateException(offer().name() + " takes no entry."));
        String given = text == null ? "" : text.strip();
        during(() -> {
            entry.keep().accept(given);
            kept.run();
            answer();
        });
        return state();
    }

    /** Switches it on or off; switched on, it is asked at once. Blocks. */
    public final AccessState use(boolean on) {
        Consumer<Boolean> choice = choice().orElseThrow(() -> new IllegalStateException(offer().name() + " cannot be switched off."));
        during(() -> {
            choice.accept(on);
            answer();
        });
        return state();
    }

    /** Called after every change of the state, on the thread that caused it. */
    public final Subscription observe(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    protected final void changed() {
        for (Runnable listener : listeners) listener.run();
    }

    private void during(Runnable work) {
        asking.incrementAndGet();
        changed();
        try {
            work.run();
        } finally {
            asking.decrementAndGet();
            changed();
        }
    }
}
