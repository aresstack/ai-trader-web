package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.CountryIndustries.Firm;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.world.WorldMarketSource;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.ui.OnScreen;
import javafx.application.Platform;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * What the world windows share, and the way into them from the rest of the program: the events with the shares they
 * reach, what the user has set, the broker's instrument for a share, and "Weltlage zur Aktie".
 */
final class WorldDesk {
    /** A share the broker did not find is looked for again after this time. */
    private static final long ANOTHER_TRY = Duration.ofMinutes(3).toNanos();
    /** A window that opens later than this after a question was opened for something else. */
    private static final long OPENING = Duration.ofSeconds(20).toNanos();

    private final WorldImpact impact;
    private final OwnShares own;
    private final WorldMemory memory;
    private final WorldMarketSource markets;
    private final IndustryBook industries;
    private final Function<String, Optional<Instrument>> broker;
    private final Runnable openWindow;
    private final Executor worker;
    private final Map<String, Instrument> instruments = new ConcurrentHashMap<>();
    private final Map<String, Long> looked = new ConcurrentHashMap<>();
    /** Who waits for the broker's answer about a share, by its ISIN; interface thread only. */
    private final Map<String, List<Runnable>> waiting = new HashMap<>();
    private final List<Consumer<Question>> listeners = new CopyOnWriteArrayList<>();
    private final List<WorldPanel> windows = new CopyOnWriteArrayList<>();
    private Question asked;
    private long askedAt;

    /**
     * Which events reach a share.
     *
     * @param event id of the event to begin with; null for the share itself with its countries
     */
    record Question(Company company, String event) {
    }

    /**
     * @param markets    the closes of the lead indexes
     * @param industries the large companies of the countries
     * @param broker     the broker's instrument for an ISIN; may wait
     * @param openWindow opens the world window, or brings it to the front; called on the interface thread
     */
    WorldDesk(WorldImpact impact, OwnShares own, WorldMemory memory, WorldMarketSource markets, IndustryBook industries,
              Function<String, Optional<Instrument>> broker, Runnable openWindow, Executor worker) {
        this.impact = impact;
        this.own = own;
        this.memory = memory;
        this.markets = markets;
        this.industries = industries;
        this.broker = broker;
        this.openWindow = openWindow;
        this.worker = worker;
    }

    WorldImpact impact() {
        return impact;
    }

    OwnShares own() {
        return own;
    }

    WorldMemory memory() {
        return memory;
    }

    WorldMarketSource markets() {
        return markets;
    }

    IndustryBook industries() {
        return industries;
    }

    // ── From a share to its instrument ──────────────────────────

    /**
     * The instrument of a share, at once: the broker's when it was looked up already, else one with the ISIN as its id,
     * which is what the broker calls most securities.
     */
    Instrument instrument(Company company) {
        Instrument known = instruments.get(company.isin());
        return known != null ? known : new Instrument(company.isin(), company.name(), "", "", company.isin(), "", BigDecimal.ONE, List.of(), "", "Aktie");
    }

    /** Looks the instrument up in good time, so a click on the chart need not wait for it. */
    void prepare(Company company) {
        find(company, instrument -> {
        });
    }

    /**
     * Hands over the instrument on the interface thread, where it is also called from, when need be after the broker was
     * asked. Whoever asks while the broker is still being asked waits for the same answer.
     */
    void find(Company company, Consumer<Instrument> found) {
        String isin = company.isin();
        List<Runnable> others = waiting.get(isin);
        if (others != null) {
            others.add(() -> found.accept(instrument(company)));
            return;
        }
        Long before = looked.get(isin);
        long now = System.nanoTime();
        if (instruments.containsKey(isin) || before != null && now - before < ANOTHER_TRY) {
            found.accept(instrument(company));
            return;
        }
        looked.put(isin, now);
        waiting.put(isin, new ArrayList<>(List.of(() -> found.accept(instrument(company)))));
        worker.execute(() -> {
            try {
                broker.apply(isin).ifPresent(instrument -> instruments.put(isin, instrument));
            } catch (RuntimeException unreachable) {
                // Without the broker the share keeps its ISIN; the chart says itself when it has no prices.
            } finally {
                Platform.runLater(() -> waiting.remove(isin).forEach(Runnable::run));
            }
        });
    }

    /** Hands over the share of a company known by its name only, or nothing when the broker has none, on the interface thread. */
    void find(Firm firm, Consumer<Optional<Instrument>> found) {
        worker.execute(() -> {
            Optional<Instrument> share = Optional.empty();
            try {
                share = industries.byName(firm);
            } catch (RuntimeException unreachable) {
                // The same as not found: the line of the company says so, and another click asks again.
            }
            Optional<Instrument> answer = share;
            Platform.runLater(() -> found.accept(answer));
        });
    }

    // ── The windows ─────────────────────────────────────────────

    /** A world window is there, until the subscription is closed. */
    Subscription opened(WorldPanel window) {
        windows.add(window);
        return () -> windows.remove(window);
    }

    /** The world window the user sees, for whoever wants to show something in it; call on the interface thread. */
    Optional<WorldPanel> window() {
        return windows.stream().filter(window -> OnScreen.seen(window.node())).findFirst();
    }

    // ── "Weltlage zur Aktie" ────────────────────────────────────

    /** Opens the window with the events that reach this share; call on the interface thread. */
    void ask(Company company) {
        ask(new Question(company, null));
    }

    void ask(Question question) {
        asked = question;
        askedAt = System.nanoTime();
        openWindow.run();
        listeners.forEach(listener -> listener.accept(question));
        // A window that was open knows it now; another one opened later begins as it was left.
        if (!listeners.isEmpty()) asked = null;
    }

    /** What the user has just asked for; the window that opens because of it begins with that. */
    Optional<Question> asked() {
        Question question = System.nanoTime() - askedAt < OPENING ? asked : null;
        asked = null;
        return Optional.ofNullable(question);
    }

    /** Told on the interface thread when the user wants to see the world for a share. */
    Subscription onAsk(Consumer<Question> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
