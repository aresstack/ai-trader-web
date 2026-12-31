package com.aresstack.aitrader.application.advisors;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The answer an advisor is giving right now, for a tool that shows something in several steps and says a sentence to
 * each. What the tool says here becomes part of the answer as if the model had written it: it stands in the
 * conversation, and whoever reads the answer aloud speaks it. So the voice and what is shown can keep pace.
 *
 * <p>A tool finds it with {@link #running()} on the thread that called it, and may use it on any thread until it
 * returns.</p>
 */
public final class AdvisorTelling {
    /** Reads an advisor's answers aloud while they are being given, see {@link AdvisorReplies#readBy}. */
    public interface Reader {
        /** Whether something of what was said so far has still to be heard. */
        boolean speaking();

        /** Falls silent at once, also about what was handed over and not begun; what is said next is read again. */
        void hush();

        /** Reads something again that stands in the answer already. */
        void again(String text);
    }

    private static final ThreadLocal<AdvisorTelling> RUNNING = new ThreadLocal<>();

    private final String advisorId;
    private final Consumer<String> draft;
    private final BooleanSupplier cancelled;
    private final BooleanSupplier overtaken;
    private final Supplier<Reader> reader;
    private final StringBuilder soFar = new StringBuilder();
    private boolean told;
    /** The tool spoke last: what the model writes next begins a paragraph of its own. */
    private boolean apart;

    AdvisorTelling(String advisorId, Consumer<String> draft, BooleanSupplier cancelled, BooleanSupplier overtaken, Supplier<Reader> reader) {
        this.advisorId = advisorId;
        this.draft = draft;
        this.cancelled = cancelled;
        this.overtaken = overtaken;
        this.reader = reader;
    }

    /** The answer that is being given on this thread; empty where nobody answers, e.g. for an assistant outside the program. */
    public static Optional<AdvisorTelling> running() {
        return Optional.ofNullable(RUNNING.get());
    }

    /** What whoever speaks on this thread is called, e.g. "Handelsberater"; "Berater" for an assistant outside the program. */
    public static String speaker() {
        String id = running().map(AdvisorTelling::advisorId).orElse("");
        return Advisor.staff().stream().filter(advisor -> advisor.id().equals(id)).map(Advisor::title).findFirst().orElse("Berater");
    }

    void begin() {
        RUNNING.set(this);
    }

    void end() {
        RUNNING.remove();
    }

    public String advisorId() {
        return advisorId;
    }

    /** Adds whole sentences to the answer, on a line of their own. */
    public void say(String text) {
        String sentences = text == null ? "" : text.strip();
        if (sentences.isEmpty()) return;
        String now;
        synchronized (soFar) {
            if (!soFar.isEmpty() && soFar.charAt(soFar.length() - 1) != '\n') soFar.append('\n');
            // The line break lets the voice begin at once instead of waiting for how the sentence goes on.
            soFar.append(sentences).append('\n');
            told = true;
            apart = true;
            now = soFar.toString();
        }
        draft.accept(now);
    }

    /** The next piece of the model's own words. */
    void written(String piece) {
        String now;
        synchronized (soFar) {
            String words = piece;
            if (apart) {
                // One empty line after what the tool said, however the model begins.
                words = piece.stripLeading();
                if (words.isEmpty()) return;
                soFar.append('\n');
                apart = false;
            }
            soFar.append(words);
            now = soFar.toString();
        }
        draft.accept(now);
    }

    /** Whether a tool said something in this answer; the model's own text is then only a part of it. */
    boolean told() {
        synchronized (soFar) {
            return told;
        }
    }

    String text() {
        synchronized (soFar) {
            return soFar.toString();
        }
    }

    /** True once the answer is over early, e.g. because the user spoke into it on the phone or hung up. */
    public boolean cancelled() {
        return cancelled.getAsBoolean();
    }

    /** True once the user has asked this advisor something new; it is answered when this answer is complete. */
    public boolean overtaken() {
        return overtaken.getAsBoolean();
    }

    /** Who is reading this answer aloud right now; empty while it is only shown. */
    public Optional<Reader> reader() {
        return Optional.ofNullable(reader.get());
    }
}
