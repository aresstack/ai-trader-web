package com.aresstack.hermes.speech;

/**
 * Follows what a voice plays, sentence by sentence, e.g. to mark the sentence in a text or to move a figure's
 * mouth with the sound. Called on a thread of the voice; what {@link #begins} does delays the sound, so it has
 * to be quick.
 */
public interface Sounding {
    /**
     * A sentence starts to play as this returns.
     *
     * @param sentence the sentence as it was written
     * @param wav      its sound: a WAV file, 16 bit; what is heard may be louder, never longer or shorter
     */
    void begins(String sentence, byte[] wav);

    /** The sound of the sentence that began last is over: played to its end, or silenced in its middle. */
    void ends();

    /** Tells only which sentence begins, as callers do that mark the place in a text; null for null. */
    static Sounding of(java.util.function.Consumer<String> saying) {
        if (saying == null) return null;
        return new Sounding() {
            @Override
            public void begins(String sentence, byte[] wav) {
                saying.accept(sentence);
            }

            @Override
            public void ends() {
            }
        };
    }
}
