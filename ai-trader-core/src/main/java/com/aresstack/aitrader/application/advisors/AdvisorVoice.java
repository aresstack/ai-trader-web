package com.aresstack.aitrader.application.advisors;

/**
 * Ear and voice of a spoken conversation with an advisor. What hears and speaks lies outside the application;
 * every call may block for seconds and does not belong on the UI thread.
 */
public interface AdvisorVoice {
    /**
     * Opens the microphone until the user has spoken and paused.
     *
     * @return what was understood; empty when nobody spoke
     * @throws AdvisorVoiceException with a message for the user when hearing is not possible
     */
    String listen();

    /**
     * Closes the microphone of a {@link #listen()} that is running on another thread: that call then returns
     * what was understood up to now. Without it the ear closes itself when the user pauses.
     *
     * @return false when this voice cannot end listening early; the running call then ends as usual
     */
    default boolean stopListening() {
        return false;
    }

    /**
     * Starts speaking an answer that is still being written.
     *
     * @throws AdvisorVoiceException with a message for the user when speaking is not possible
     */
    Speaking speak();

    /**
     * Starts speaking an answer with one advisor's voice, see {@link AdvisorCharacter#voice()}. A voice that
     * knows only one way of speaking uses that.
     *
     * @param voice the voice's name; empty for the usual voice
     */
    default Speaking speak(String voice) {
        return speak();
    }

    /** One answer being spoken. */
    interface Speaking {
        /** The next piece of the answer; sentences are spoken as soon as they are complete. */
        void say(String piece);

        /** The answer is complete; returns when its last word has been spoken. */
        void finish();

        /** Breaks the answer off: what has not been said yet is dropped. */
        void breakOff();
    }
}
