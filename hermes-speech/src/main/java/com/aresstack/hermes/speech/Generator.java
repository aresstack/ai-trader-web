package com.aresstack.hermes.speech;

import java.io.IOException;
import java.util.List;

/**
 * A speech generator other than Piper: a larger model on the graphics card that sounds more alive and needs its own
 * runtime. A caller names one of its speakers as {@code <name>:<speaker>}, e.g. {@code orpheus:Thomas}.
 *
 * <p>Nothing of a generator is fetched unless the user asked for it ({@link #install()}): runtime and model are
 * gigabytes. Until it is on the machine and loaded, and whenever it fails, a Piper voice speaks instead.</p>
 */
public interface Generator extends AutoCloseable {
    /** What {@link #install()} would bring onto the machine and what the model then takes while it is loaded. */
    record Offer(String title, String download, String graphicsMemory, String licence) {
    }

    /** The prefix callers use, lower case, e.g. {@code orpheus}. */
    String name();

    Offer offer();

    /** The speakers this generator knows, spelled as it expects them; the first one speaks when none is named. */
    List<String> speakers();

    /** True when runtime and model are on the machine. */
    boolean installed();

    /** True when the model is loaded and the next sentence starts without a wait. */
    boolean ready();

    /** Loads the model in the background; does nothing when it is not installed or already loaded. */
    void warmUp();

    /** Fetches runtime and model in the background; progress shows in {@link Downloads}. Only on the user's wish. */
    void install();

    /** Stops a running {@link #install()}; what is complete stays. */
    void cancel();

    /** The labels under which {@link #install()} reports its progress in {@link Downloads}. */
    List<String> labels();

    /**
     * @param speaker one of {@link #speakers()} in any case, or null or blank for the first
     * @return 16-bit mono WAV of the sentence
     * @throws IllegalArgumentException when the generator has no such speaker
     */
    byte[] synthesize(String speaker, String sentence) throws IOException, InterruptedException;

    /** One line for the status tool. */
    String describe();

    @Override
    void close();

    /** The speaker as the generator spells it, the first one for null or blank. */
    static String speaker(Generator generator, String asked) {
        List<String> known = generator.speakers();
        if (asked == null || asked.isBlank()) return known.get(0);
        for (String speaker : known) if (speaker.equalsIgnoreCase(asked.strip())) return speaker;
        throw new IllegalArgumentException("Kein Sprecher von " + generator.name() + ": " + asked.strip()
                + " (bekannt: " + String.join(", ", known) + ").");
    }
}
