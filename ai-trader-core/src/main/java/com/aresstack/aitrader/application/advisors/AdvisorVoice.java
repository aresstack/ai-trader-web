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
     * As {@link #listen()}, and says what has been understood so far while the user still speaks. That is a
     * preview: every call of {@code soFar} replaces the one before and may correct it, and the returned text
     * counts. A voice that understands only at the end says nothing before it.
     *
     * @param soFar hears the text understood so far, on any thread
     */
    default String listen(java.util.function.Consumer<String> soFar) {
        return listen();
    }

    /**
     * Closes the microphone of a {@link #listen()} that is running on another thread: that call then returns
     * what was understood up to now. Without it the ear closes itself when the user pauses.
     *
     * @return false when this voice cannot end listening early; the running call then ends as usual
     */
    default boolean stopListening() {
        return false;
    }

    /** What a conversation with an open microphone is told while it waits for the user's turn. */
    /**
     * Mutes the microphone or opens it again, also while {@link #converse} or {@link #listen()} is running:
     * while muted nothing of the microphone is recognised, what the user had begun to say just before is thrown
     * away, and the voice is not interrupted. Listening goes on and waits. A voice that cannot do it ignores it.
     */
    default void mute(boolean muted) {
    }

    /**
     * Whether the user can take the word in the middle of a sentence right now, in {@link #converse}. A voice
     * that can only begin a turn while it is silent itself says no, and the user is told.
     */
    default boolean interruptible() {
        return true;
    }

    interface Hearing {
        /** What has been understood of the turn so far; every call replaces the one before. On any thread. */
        void soFar(String text);

        /**
         * The user has taken the word while the voice had it, and the voice has fallen silent. On any thread.
         *
         * @param sentence the sentence the voice was cut off in; empty when it had not begun to speak or
         *                 cannot tell
         */
        void interrupting(String sentence);
    }

    /**
     * The user's next turn in a conversation in which the microphone stays open: no tone, and this may be
     * called while the voice speaks. The user may begin whenever they like, also in the middle of the voice's
     * sentence; the voice then falls silent by itself and {@code hearing} is told. Only words of the user's own
     * count as taking the word, not a noise and not a sound of listening along.
     *
     * @return what was understood; empty when nobody spoke for a while; null when this voice cannot listen
     *         while it speaks, in which case the conversation has to take turns with {@link #listen()}
     * @throws AdvisorVoiceException with a message for the user when hearing is not possible
     */
    default String converse(Hearing hearing) {
        return null;
    }

    /**
     * Whether the usual voice can speak with what is on this computer. Whoever speaks without being asked looks here
     * first, so that nothing is fetched for it. May open the voice and therefore does not belong on the UI thread.
     */
    default boolean readyToSpeak() {
        return true;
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

    /**
     * As {@link #speak(String)}, and tells where the voice is, so the sentence being spoken can be marked in the
     * text. A voice that does not know where it is never calls.
     *
     * @param saying told every sentence, as it was handed over, at the moment it starts to sound; on a thread
     *               of the voice
     */
    default Speaking speak(String voice, java.util.function.Consumer<String> saying) {
        return speak(voice);
    }

    /**
     * A stretch of sound as the voice plays it: one channel, 16 bit.
     *
     * @param rate    samples per second
     * @param samples the sound
     */
    record Sound(int rate, short[] samples) {
    }

    /** Follows what the voice plays, sentence by sentence; told on a thread of the voice. */
    interface Sounding {
        /**
         * A sentence starts to sound as this returns; what is done here delays the sound and has to be quick.
         *
         * @param sentence the sentence as it was handed over
         * @param sound    how it sounds; null when the voice cannot tell
         */
        void begins(String sentence, Sound sound);

        /** The sound of the sentence that began last is over: played to its end, or silenced in its middle. */
        void ends();
    }

    /**
     * As {@link #speak(String)}, and tells when the sound of every sentence begins and ends, with the sound
     * itself, so that a figure can move its mouth with what is heard. A voice that knows only which sentence
     * begins tells that, without a sound and without an end.
     *
     * @param sounding told on a thread of the voice
     */
    default Speaking speak(String voice, Sounding sounding) {
        return speak(voice, sentence -> sounding.begins(sentence, null));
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
