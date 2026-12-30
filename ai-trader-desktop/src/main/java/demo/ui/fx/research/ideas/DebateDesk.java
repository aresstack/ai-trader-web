package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.background.BackgroundRefusal;
import com.aresstack.aitrader.application.ideas.IdeaDebates;
import com.aresstack.aitrader.domain.ideas.IdeaDebate;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What two advisors said about ideas and positions, and whom they are thinking about right now. A debate goes on when the user looks
 * at something else in the meantime. JavaFX thread; whatever waits runs beside it.
 */
final class DebateDesk {
    private static final Logger LOG = Logger.getLogger(DebateDesk.class.getName());

    /** Who finds the words, and what that costs. */
    interface Speakers extends IdeaDebates.Writer {
        /** "höchstens 1 US-Cent", or a sentence on why nobody would answer. Blocking. */
        Price price(String brief, String material);
    }

    /** @param possible whether somebody would answer; else {@code words} says why not */
    record Price(String words, boolean possible) {
    }

    /** Something that can be weighed up. */
    record About(String key, Supplier<IdeaDebates.Case> prepared) {
    }

    /**
     * @param debate  what was said last; {@code null} for nothing
     * @param running whether the two are being asked right now
     * @param problem why the last question got no answer, as a sentence; empty when it got one
     * @param noModel whether that is because no language model is set up
     */
    record Shown(IdeaDebate debate, boolean running, String problem, boolean noModel) {
        static final Shown NOTHING = new Shown(null, false, "", false);
    }

    private final IdeaDebates debates;
    private final Speakers speakers;
    private final Function<PositionAdvice, String> atStop;
    private final Map<String, Shown> shown = new HashMap<>();
    private final List<Consumer<String>> watchers = new CopyOnWriteArrayList<>();

    /** @param atStop what a warrant held is worth with the share at the suggested stop, as a sentence */
    DebateDesk(IdeaDebates debates, Speakers speakers, Function<PositionAdvice, String> atStop) {
        this.debates = debates;
        this.speakers = speakers;
        this.atStop = atStop;
    }

    About about(IdeaEntry entry) {
        return new About(IdeaDebates.key(entry), () -> debates.about(entry));
    }

    About about(PositionAdvice advice) {
        return new About(IdeaDebates.key(advice), () -> debates.about(advice, atStop.apply(advice)));
    }

    /** What there is about it now; what was said in an earlier run of the program follows in a moment. */
    Shown shown(About about) {
        Shown known = shown.get(about.key());
        if (known == null) {
            shown.put(about.key(), Shown.NOTHING);
            IdeasDesk.aside(() -> debates.known(about.key()).ifPresent(debate -> IdeasDesk.ui(() -> {
                if (shown.get(about.key()) == Shown.NOTHING) now(about, new Shown(debate, false, "", false));
            })));
            return Shown.NOTHING;
        }
        return known.debate() == null || debates.counts(about.key(), known.debate()) ? known : new Shown(null, known.running(), known.problem(), known.noModel());
    }

    /** Has the two weigh it up; the watchers hear when they begin and when they are done. */
    void hold(About about) {
        IdeaDebate before = shown(about).debate();
        if (shown.get(about.key()).running()) return;
        now(about, new Shown(before, true, "", false));
        IdeasDesk.aside(() -> {
            Shown after;
            try {
                after = new Shown(debates.hold(about.prepared().get()), false, "", false);
            } catch (BackgroundRefusal nobody) {
                after = new Shown(before, false, nobody.getMessage(), nobody.reason() == BackgroundRefusal.Reason.NO_MODEL);
            } catch (IllegalStateException useless) {
                after = new Shown(before, false, useless.getMessage(), false);
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Die Berater konnten nicht abwägen.", failure);
                after = new Shown(before, false, "Das hat nicht geklappt. Versuch es noch einmal.", false);
            }
            Shown done = after;
            IdeasDesk.ui(() -> now(about, done));
        });
    }

    /** Finds out what it would cost. */
    void price(About about, Consumer<Price> then) {
        IdeasDesk.aside(() -> {
            try {
                IdeaDebates.Case prepared = about.prepared().get();
                Price price = speakers.price(IdeaDebates.brief(prepared), prepared.material());
                IdeasDesk.ui(() -> then.accept(price));
            } catch (RuntimeException unknown) {
                LOG.log(Level.FINE, "Preis unbekannt", unknown);
            }
        });
    }

    private void now(About about, Shown now) {
        shown.put(about.key(), now);
        for (Consumer<String> watcher : watchers) watcher.accept(about.key());
    }

    /** Called with the key of whatever has changed, on the JavaFX thread. Returns how to stop. */
    Runnable watch(Consumer<String> watcher) {
        watchers.add(watcher);
        return () -> watchers.remove(watcher);
    }
}
