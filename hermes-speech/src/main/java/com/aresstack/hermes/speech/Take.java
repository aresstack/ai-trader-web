package com.aresstack.hermes.speech;

import java.util.Arrays;

/**
 * The sound of one recording while it grows: the recording thread adds frames, another thread may ask for
 * everything recorded so far.
 */
final class Take {
    private float[] samples = new float[Ear.RATE * 10];
    private int count;
    private float rate = Ear.RATE;

    /** A recording begins anew at this capture rate, e.g. after a microphone refused another rate. */
    synchronized void begin(float captureRate) {
        rate = captureRate;
        count = 0;
    }

    synchronized void add(float sample) {
        if (count == samples.length) samples = Arrays.copyOf(samples, samples.length * 2);
        samples[count++] = sample;
    }

    /** Forgets all but the last moments, once there is clearly more than that; for a recording that only waits. */
    synchronized void keepLast(int millis) {
        int keep = (int) (rate * millis / 1000);
        if (count <= keep + (int) (rate / 2)) return;
        System.arraycopy(samples, count - keep, samples, 0, keep);
        count = keep;
    }

    synchronized void clear() {
        count = 0;
    }

    /** Everything recorded so far as Whisper wants it: 16 kHz mono. */
    synchronized float[] soFar() {
        return Ear.resample(Arrays.copyOf(samples, count), rate);
    }
}
