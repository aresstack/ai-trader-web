package com.aresstack.aitrader.adapter.avatar;

/**
 * A stretch of sound as it is played: one channel, 16 bit.
 *
 * @param rate    samples per second
 * @param samples the sound
 */
public record Sound(int rate, short[] samples) {
    /** How long it sounds, in seconds. */
    public double seconds() {
        return rate <= 0 ? 0 : samples.length / (double) rate;
    }
}
