package com.aresstack.hermes.speech;

/**
 * Decides from the loudness of successive microphone frames when the user's turn begins and ends in a
 * conversation in which the microphone stays open, also while Hermes itself is speaking.
 *
 * <p>While Hermes is silent it works as {@link SpeechGate}: the turn begins when it gets loud and ends with a
 * pause. While Hermes's voice may be in the microphone, loudness says nothing; then the turn begins only when
 * somebody who understands the words says so ({@link #bargeIn}), and this gate merely tells when a look is worth
 * it ({@link #worthALook}).</p>
 */
final class OpenGate {
    private static final int FLOOR_FRAMES = 10;
    /** How much of the recording is kept while the voice sounds: what a look at the words reads. */
    static final int LOOK_MILLIS = 4000;
    /** How much is kept before the turn begins while it is quiet: the beginning of the first word. */
    static final int LEAD_MILLIS = 1000;
    /** How much of the time the voice still sounded is kept once it has ended: somebody who began in its last moment. */
    static final int OVERLAP_MILLIS = 300;

    private final int pauseMillis;
    private final int waitMillis;
    private final int maxMillis;
    private double floorSum;
    private int frames;
    private double threshold = 0.012;
    private int recentLoud; // bit history of the last frames
    private long loudLately; // bit history of the last 64 frames, for a look while the voice sounds
    private volatile boolean started;
    private volatile boolean overOwnVoice;
    private volatile boolean worthALook;
    private int waited;
    private int turn;
    private int silent;
    private int quiet = Integer.MAX_VALUE / 2; // since the own voice ended
    private boolean ownBefore;
    private double loudest;
    private volatile boolean ended;

    OpenGate(int pauseMillis, int waitMillis, int maxMillis) {
        this.pauseMillis = pauseMillis;
        this.waitMillis = waitMillis;
        this.maxMillis = maxMillis;
    }

    /**
     * @param level       root mean square of the frame, samples in [-1, 1]
     * @param ownSounding Hermes's own voice may be in this frame
     * @param ownBusy     Hermes is about to speak or speaking: nobody is waiting for the user to say something
     */
    SpeechGate.Verdict accept(double level, int frameMillis, boolean ownSounding, boolean ownBusy) {
        if (ended) return started ? SpeechGate.Verdict.SPOKEN : SpeechGate.Verdict.SILENT;
        if (!ownSounding && frames < FLOOR_FRAMES) {
            // The room's own noise, measured in the first quiet moments, sets what counts as speech.
            floorSum += level;
            frames++;
            threshold = Math.max(0.008, Math.min(0.05, floorSum / frames * 4));
        }
        loudest = Math.max(loudest, level);
        boolean loud = level > threshold;
        if (started) {
            turn += frameMillis;
            silent = loud ? 0 : silent + frameMillis;
            if (silent >= pauseMillis) return SpeechGate.Verdict.SPOKEN;
            return turn >= maxMillis ? SpeechGate.Verdict.FULL : SpeechGate.Verdict.CONTINUE;
        }
        if (ownSounding) {
            // Loud says nothing here; it only tells whether there is anything to read words from.
            loudLately = (loudLately << 1) | (loud ? 1 : 0);
            worthALook = Long.bitCount(loudLately & 0x1FFFFFFL) >= 5;
            recentLoud = 0;
            quiet = 0;
            ownBefore = true;
            return SpeechGate.Verdict.CONTINUE;
        }
        worthALook = false;
        loudLately = 0;
        quiet += frameMillis;
        recentLoud = ((recentLoud << 1) | (loud ? 1 : 0)) & 0x3F;
        if (Integer.bitCount(recentLoud) >= 4) {
            started = true;
            overOwnVoice = ownBefore && quiet < LEAD_MILLIS + OVERLAP_MILLIS;
            silent = 0;
            turn = 0;
            return SpeechGate.Verdict.CONTINUE;
        }
        if (!ownBusy) waited += frameMillis;
        return waited >= waitMillis ? SpeechGate.Verdict.SILENT : SpeechGate.Verdict.CONTINUE;
    }

    /**
     * Words of the user were understood while the own voice sounded: the turn has begun, with what is recorded.
     * Called from another thread than the one that records.
     */
    void bargeIn() {
        overOwnVoice = true;
        silent = 0;
        turn = 0;
        started = true;
    }

    /** What was taken for a turn was none (a noise, listening along): wait for the next one. */
    void again() {
        started = false;
        overOwnVoice = false;
        recentLoud = 0;
        loudLately = 0;
        worthALook = false;
        silent = 0;
        turn = 0;
    }

    /** The microphone is muted: whatever had begun is no turn, and nobody is being waited for meanwhile. */
    void deaf() {
        again();
        waited = 0;
    }

    /** The listener does not want to wait for the pause; called from another thread. */
    void end() {
        ended = true;
    }

    boolean endedByHand() {
        return ended;
    }

    boolean started() {
        return started;
    }

    /** While the own voice sounds: it has been loud enough lately that words of the user may be in the recording. */
    boolean worthALook() {
        return !started && worthALook;
    }

    /** Whether the turn's recording may begin with Hermes's own voice. */
    boolean overOwnVoice() {
        return overOwnVoice;
    }

    /** Before the turn has begun: how many milliseconds of the recording up to now may still matter. */
    int keepMillis() {
        if (quiet == 0) return LOOK_MILLIS;
        return Math.min(LEAD_MILLIS, OVERLAP_MILLIS + quiet);
    }

    double loudest() {
        return loudest;
    }

    double threshold() {
        return threshold;
    }
}
