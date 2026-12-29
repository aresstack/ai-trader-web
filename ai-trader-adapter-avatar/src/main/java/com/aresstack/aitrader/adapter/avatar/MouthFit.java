package com.aresstack.aitrader.adapter.avatar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Lays the mouth shapes of a sentence onto the sound a voice made of it, so that the mouth moves with what is
 * heard: closed in every silence, open on the loud vowels, and finished when the sound is.
 *
 * <p>The sound is cut into hundredths of a second, each with its loudness and how much it hisses. The sounds of
 * the sentence ({@link LipSync}) are then spread over them in their order so that pauses fall on silence, vowels
 * on the loud stretches and hissing sounds on the hissing ones, while every sound stays near its usual length.
 * That needs no model and no knowledge of the voice, so it works for every voice alike.</p>
 */
public final class MouthFit {
    /** The length of one piece of the sound, in seconds. */
    static final double PIECE = 0.01;
    /** What is this far below the loud parts of the sentence counts as silence, in decibels. */
    private static final double SILENCE_BELOW = 40;
    /** The longest sentence that is fitted piece by piece; a longer one is cut into coarser pieces. */
    private static final int MOST_PIECES = 3000;

    private MouthFit() {
    }

    /**
     * The mouth shapes of a sentence at the times they are heard.
     *
     * @return the shapes in seconds from the start of the sound, without gaps; empty for a sound that is silent
     *         or a sentence without anything to say
     */
    public static List<LipSync.Cue> of(String sentence, Sound sound) {
        List<LipSync.Cue> said = LipSync.of(sentence);
        if (said.isEmpty() || sound == null || sound.rate() <= 0) return List.of();
        double piece = Math.max(PIECE, sound.seconds() / MOST_PIECES);
        Heard heard = Heard.of(sound, piece);
        if (heard.pieces() == 0 || heard.silent()) return List.of();

        // Silence before the first and after the last sound belongs to nobody.
        List<LipSync.Cue> sounds = new ArrayList<>();
        sounds.add(new LipSync.Cue(0, 0, null, 0, LipSync.Kind.PAUSE));
        sounds.addAll(said);
        if (sounds.get(sounds.size() - 1).kind() != LipSync.Kind.PAUSE) {
            sounds.add(new LipSync.Cue(0, 0, null, 0, LipSync.Kind.PAUSE));
        }
        int[] lengths = spread(sounds, heard, piece);

        List<LipSync.Cue> fitted = new ArrayList<>();
        int at = 0;
        for (int i = 0; i < sounds.size(); i++) {
            int length = lengths[i];
            if (length == 0) continue;
            LipSync.Cue cue = sounds.get(i);
            float weight = cue.weight();
            if (cue.mouth() != null) {
                // A sound said softly opens the mouth less than one said loudly.
                double loudest = 0;
                for (int t = at; t < at + length; t++) loudest = Math.max(loudest, heard.level[t]);
                weight *= (float) (0.55 + 0.45 * loudest);
            }
            fitted.add(new LipSync.Cue(at * piece, (at + length) * piece, cue.mouth(), weight, cue.kind()));
            at += length;
        }
        return fitted;
    }

    /**
     * How many pieces of the sound every sound of the sentence takes: the cheapest way of handing all pieces
     * out in order.
     */
    private static int[] spread(List<LipSync.Cue> sounds, Heard heard, double piece) {
        int count = sounds.size();
        int pieces = heard.pieces();
        // How fast this voice speaks: what is not silence, shared among the sounds by their usual lengths.
        double usual = 0;
        for (LipSync.Cue cue : sounds) if (cue.kind() != LipSync.Kind.PAUSE) usual += cue.end() - cue.start();
        double pace = usual <= 0 ? 1 : heard.loudPieces() * piece / usual;

        LipSync.Kind[] kinds = LipSync.Kind.values();
        // cost[k][t]: what the first t pieces cost a sound of kind k, summed up.
        double[][] cost = new double[kinds.length][pieces + 1];
        for (LipSync.Kind kind : kinds) {
            double[] sums = cost[kind.ordinal()];
            for (int t = 0; t < pieces; t++) sums[t + 1] = sums[t] + mismatch(kind, heard.level[t], heard.hiss[t]);
        }

        double[] before = new double[pieces + 1];
        double[] now = new double[pieces + 1];
        Arrays.fill(before, Double.POSITIVE_INFINITY);
        before[0] = 0;
        int[][] taken = new int[count][pieces + 1];
        for (int i = 0; i < count; i++) {
            LipSync.Cue cue = sounds.get(i);
            boolean pause = cue.kind() == LipSync.Kind.PAUSE;
            double expected = Math.max(1, (cue.end() - cue.start()) * pace / piece);
            boolean edge = i == 0 || i == count - 1;
            // Between two words a voice is silent for a moment at most, at a comma or a full stop for longer.
            int longest = edge ? pieces
                    : pause ? (int) ((cue.end() - cue.start() >= 0.2 ? 2.5 : 0.4) / piece)
                    : (int) Math.ceil(expected * 4) + 3;
            double[] sums = cost[cue.kind().ordinal()];
            // A pause that is written but not made costs little; a sound that is not said costs much.
            double left = pause ? (cue.end() - cue.start() >= 0.2 ? 0.4 : 0) : 1.5;
            double[] lengthCost = new double[Math.min(longest, pieces) + 1];
            for (int d = 1; d < lengthCost.length; d++) {
                double off = Math.log(d / expected);
                lengthCost[d] = pause ? 0 : 0.7 * off * off;
            }
            for (int t = 0; t <= pieces; t++) {
                double best = before[t] + left;
                int bestLength = 0;
                int most = Math.min(longest, t);
                for (int d = 1; d <= most; d++) {
                    double from = before[t - d];
                    if (from == Double.POSITIVE_INFINITY) continue;
                    double total = from + sums[t] - sums[t - d] + lengthCost[d];
                    if (total < best) {
                        best = total;
                        bestLength = d;
                    }
                }
                now[t] = best;
                taken[i][t] = bestLength;
            }
            double[] swap = before;
            before = now;
            now = swap;
        }
        int[] lengths = new int[count];
        int t = pieces;
        for (int i = count - 1; i >= 0; i--) {
            lengths[i] = taken[i][t];
            t -= lengths[i];
        }
        return lengths;
    }

    /** How badly a piece of sound suits a kind of sound, 0 for a perfect match. */
    private static double mismatch(LipSync.Kind kind, double level, double hiss) {
        return switch (kind) {
            case PAUSE -> 2.5 * level;
            case VOWEL -> 2.0 * Math.max(0, 0.7 - level) + 1.2 * hiss;
            case HISS -> 1.2 * (1 - hiss);
            case STOP -> 0.8 * Math.max(0, level - 0.6) + 0.6 * hiss;
            case HUM -> Math.max(0, 0.4 - level) + 0.8 * hiss + 0.3 * Math.max(0, level - 0.9);
        };
    }

    /** A sound in pieces: how loud each is, 0 (silence) to 1 (the loud parts), and how much it hisses, 0 to 1. */
    record Heard(double[] level, double[] hiss) {
        int pieces() {
            return level.length;
        }

        boolean silent() {
            return loudPieces() == 0;
        }

        /** The pieces in which something is said. */
        int loudPieces() {
            int loud = 0;
            for (double each : level) if (each > 0.25) loud++;
            return loud;
        }

        static Heard of(Sound sound, double piece) {
            short[] samples = sound.samples();
            int step = Math.max(1, (int) Math.round(sound.rate() * piece));
            int pieces = samples.length / step;
            double[] energy = new double[pieces];
            double[] hiss = new double[pieces];
            for (int p = 0; p < pieces; p++) {
                // Twice the step wide, so that a piece does not jump with the place it happens to be cut at.
                int from = Math.max(0, p * step - step / 2);
                int to = Math.min(samples.length, p * step + step + step / 2);
                double sum = 0;
                int crossings = 0;
                for (int i = from; i < to; i++) {
                    sum += (double) samples[i] * samples[i];
                    if (i > from && (samples[i] >= 0) != (samples[i - 1] >= 0)) crossings++;
                }
                energy[p] = Math.sqrt(sum / Math.max(1, to - from));
                // Crossings of the zero line as a pitch: a vowel stays below 1500 Hz, a hiss lies above 3000 Hz.
                double pitch = crossings * sound.rate() / (2.0 * Math.max(1, to - from));
                hiss[p] = Math.max(0, Math.min(1, (pitch - 1500) / 1500));
            }
            double[] sorted = energy.clone();
            Arrays.sort(sorted);
            double loud = pieces == 0 ? 0 : sorted[(int) (pieces * 0.9)];
            double[] level = new double[pieces];
            // Below this nothing is a voice, however quiet the rest: 16 bit noise.
            if (loud < 30) return new Heard(level, new double[pieces]);
            for (int p = 0; p < pieces; p++) {
                double decibels = energy[p] <= 0 ? -200 : 20 * Math.log10(energy[p] / loud);
                level[p] = Math.max(0, Math.min(1, (decibels + SILENCE_BELOW) / SILENCE_BELOW));
                // What is nearly silent hisses for nobody.
                if (level[p] < 0.2) hiss[p] = 0;
            }
            return new Heard(level, hiss);
        }
    }
}
