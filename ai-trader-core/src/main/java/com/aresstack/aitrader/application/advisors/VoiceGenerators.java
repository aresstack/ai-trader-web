package com.aresstack.aitrader.application.advisors;

import java.util.List;

/**
 * The speech generators the speech service can add beside its usual voices: larger models that sound more alive
 * and have to be fetched first. The application shows them and their cost to the user; nothing is fetched unless
 * the user asks. Every call may block for seconds and does not belong on the UI thread.
 */
public interface VoiceGenerators {
    /** One part of a generator that is being fetched; {@code total} is -1 while its size is not known. */
    record Step(String label, long done, long total, boolean finished, String error) {
    }

    /**
     * @param name           the generator's short name, e.g. {@code orpheus}
     * @param title          its name for the user
     * @param download       what fetching it brings onto the machine, in words
     * @param graphicsMemory what it takes on the graphics card while loaded, in words
     * @param voices         its speakers as the names to speak with, e.g. {@code orpheus:Thomas}
     * @param steps          what is being fetched or was fetched in this run of the service
     */
    record Generator(String name, String title, String download, String graphicsMemory, String licence,
                     State state, List<String> voices, List<Step> steps) {
        public Generator {
            voices = List.copyOf(voices);
            steps = List.copyOf(steps);
        }

        /** True when the generator can speak now or after loading its model, without fetching anything. */
        public boolean usable() {
            return state == State.INSTALLED || state == State.READY;
        }
    }

    enum State {
        /** Not on the machine. */
        MISSING,
        /** Being fetched. */
        LOADING,
        /** On the machine; its model is loaded with the first sentence. */
        INSTALLED,
        /** Loaded: the next sentence starts without a wait. */
        READY
    }

    /** @throws AdvisorVoiceException with a message for the user when the service cannot be asked */
    List<Generator> list();

    /**
     * Fetches the generator because the user asked for it; returns at once with what the service says.
     *
     * @throws AdvisorVoiceException with a message for the user
     */
    String install(String name);

    /** Stops fetching the generator. */
    String cancel(String name);
}
