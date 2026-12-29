package com.aresstack.hermes.speech;

/**
 * Decides from the loudness of successive microphone frames when a spoken answer is over: after the speaker has
 * started and then paused long enough, when nobody started speaking at all, or when the time is up.
 */
final class SpeechGate {
    enum Verdict { CONTINUE, SPOKEN, SILENT, FULL }

    private static final int FLOOR_FRAMES = 10;
    private final int pauseMillis;
    private final int waitMillis;
    private final int maxMillis;
    private double floorSum;
    private int frames;
    private double threshold = 0.012;
    private int recentLoud; // bit history of the last frames
    private boolean started;
    private int elapsed;
    private int silent;
    private double loudest;
    private volatile boolean ended;

    SpeechGate(int pauseMillis, int waitMillis, int maxMillis) {
        this.pauseMillis = pauseMillis;
        this.waitMillis = waitMillis;
        this.maxMillis = maxMillis;
    }

    /** @param level root mean square of the frame, samples in [-1, 1] */
    Verdict accept(double level, int frameMillis) {
        if (ended) return started ? Verdict.SPOKEN : Verdict.SILENT;
        elapsed += frameMillis;
        if (frames < FLOOR_FRAMES) {
            // The room's own noise, measured in the first moments, sets what counts as speech.
            floorSum += level;
            frames++;
            threshold = Math.max(0.008, Math.min(0.05, floorSum / frames * 4));
        }
        loudest = Math.max(loudest, level);
        boolean loud = level > threshold;
        recentLoud = ((recentLoud << 1) | (loud ? 1 : 0)) & 0x3F;
        if (!started && Integer.bitCount(recentLoud) >= 4) started = true;
        if (started) {
            silent = loud ? 0 : silent + frameMillis;
            if (silent >= pauseMillis) return Verdict.SPOKEN;
        } else if (elapsed >= waitMillis) {
            return Verdict.SILENT;
        }
        return elapsed >= maxMillis ? Verdict.FULL : Verdict.CONTINUE;
    }

    /**
     * The listener does not want to wait for the pause: the answer is over with the frame being recorded. What
     * was said so far counts as the answer; called from another thread than the one that records.
     */
    void end() {
        ended = true;
    }

    boolean started() {
        return started;
    }

    /** The loudest frame so far and the level a frame had to exceed: why nothing counted as speech. */
    double loudest() {
        return loudest;
    }

    double threshold() {
        return threshold;
    }
}
