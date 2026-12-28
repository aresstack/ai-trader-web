package com.aresstack.aitrader.adapter.avatar;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * How a figure behaves in a conversation: it blinks, nods now and then while listening, looks aside while
 * thinking and moves its mouth to the sounds of what it says. Everything follows from the {@link Mood} and the
 * text being spoken; nothing else reaches the face.
 *
 * <p>Safe to use from several threads: the conversation sets mood and text, the engine asks for the pose.</p>
 */
public final class Performance implements Acting {
    /** Seconds until speech is heard after its text arrived: the voice first has to form the sentence. */
    static final double VOICE_LEAD = 0.35;

    private static final float DEGREE = (float) (Math.PI / 180);
    /** How quickly the head follows, as the time to cover most of the way, in seconds. */
    private static final double HEAD_FOLLOWS = 0.28;
    private static final double MOUTH_FOLLOWS = 0.045;
    private static final double BLINK_CLOSES = 0.06;
    private static final double BLINK_OPENS = 0.11;

    private Mood mood = Mood.REST;
    private double now;
    private double moodSince;
    private double restSince = 0;

    private final Deque<LipSync.Cue> cues = new ArrayDeque<>();
    private final StringBuilder unspoken = new StringBuilder();
    private double spokenUntil;
    private double lastPieceAt;
    /** A sentence without its end is said after all once nothing more has come for this long, in seconds. */
    private static final double WAITS_FOR_SENTENCE_END = 0.7;

    private double nextBlink = 1.2;
    private double blinkStart = -1;
    private double nextNod = 2.5;
    private double nodStart = -1;
    private long dice = 0x5DEECE66DL;

    private float turn;
    private float nod;
    private float tilt;
    private float jaw;
    private final float[] mouth = new float[Mouth.values().length];

    /** Changes what the figure is doing. */
    public synchronized void mood(Mood changed) {
        if (changed == mood) return;
        mood = changed;
        moodSince = now;
        if (changed != Mood.SPEAKING) {
            // Whatever was not said yet is not said any more.
            cues.clear();
            unspoken.setLength(0);
            spokenUntil = now;
        }
        if (changed == Mood.LISTENING) nextNod = now + 1.5 + chance() * 2.5;
    }

    public synchronized Mood mood() {
        return mood;
    }

    /**
     * The next piece of the answer being spoken. A sentence moves the mouth once it is complete, as the voice
     * also only starts a sentence it has whole.
     */
    public synchronized void says(String piece) {
        if (piece == null || piece.isEmpty()) return;
        unspoken.append(piece);
        lastPieceAt = now;
        int end = -1;
        for (int i = unspoken.length() - 1; i >= 0; i--) {
            char c = unspoken.charAt(i);
            if (c == '.' || c == '!' || c == '?' || c == ':' || c == '\n') {
                end = i;
                break;
            }
        }
        if (end >= 0) {
            schedule(unspoken.substring(0, end + 1));
            unspoken.delete(0, end + 1);
        }
    }

    /** The answer is complete: what was held back for the end of its sentence is said too. */
    public synchronized void saidAll() {
        if (unspoken.length() > 0) schedule(unspoken.toString());
        unspoken.setLength(0);
    }

    private void schedule(String sentence) {
        double start = Math.max(spokenUntil, now + VOICE_LEAD);
        for (LipSync.Cue cue : LipSync.of(readable(sentence))) {
            cues.add(new LipSync.Cue(start + cue.start(), start + cue.end(), cue.mouth(), cue.weight()));
            spokenUntil = start + cue.end();
        }
    }

    /** Without what a voice does not read out: marks of formatting and addresses. */
    static String readable(String text) {
        return text.replaceAll("https?://\\S+", " ").replaceAll("[*_#`>|\\[\\]]", "");
    }

    /** True once the figure has come to rest and no longer moves: nothing needs to be drawn any more. */
    public synchronized boolean still() {
        return mood == Mood.REST && now - restSince > 0.4 && blinkStart < 0;
    }

    @Override
    public synchronized Pose pose(double seconds) {
        double passed = Math.max(0, Math.min(0.25, seconds - now));
        now = seconds;
        double inMood = now - moodSince;

        float wantTurn = 0;
        float wantNod = 0;
        float wantTilt = 0;
        switch (mood) {
            case REST -> { }
            case LISTENING -> {
                // Attentive: slightly inclined, with a small nod every few seconds.
                wantTilt = 2.5f * DEGREE;
                wantNod = 1.5f * DEGREE;
                if (nodStart < 0 && now >= nextNod) nodStart = now;
                if (nodStart >= 0) {
                    double part = (now - nodStart) / 0.7;
                    if (part >= 1) {
                        nodStart = -1;
                        nextNod = now + 3.5 + chance() * 4;
                    } else {
                        wantNod += (float) (Math.sin(part * Math.PI) * 6 * DEGREE);
                    }
                }
            }
            case THINKING -> {
                // Looks away and up, and lets the gaze wander slowly.
                wantTurn = (float) ((-11 + 3 * Math.sin(inMood * 0.9)) * DEGREE);
                wantNod = (float) ((-5 + 1.5 * Math.sin(inMood * 0.6 + 1)) * DEGREE);
                wantTilt = -3 * DEGREE;
            }
            case SPEAKING -> {
                // Small movements that go with speech, never a mood.
                wantTurn = (float) ((3.2 * Math.sin(inMood * 0.83) + 1.6 * Math.sin(inMood * 1.9 + 0.7)) * DEGREE);
                wantNod = (float) ((1.8 * Math.sin(inMood * 1.31 + 0.4) + 1.1 * Math.sin(inMood * 2.7)) * DEGREE);
                wantTilt = (float) (1.6 * Math.sin(inMood * 0.57 + 2) * DEGREE);
            }
        }
        float head = follow(passed, HEAD_FOLLOWS);
        turn += (wantTurn - turn) * head;
        nod += (wantNod - nod) * head;
        tilt += (wantTilt - tilt) * head;

        // The mouth.
        if (unspoken.length() > 0 && now - lastPieceAt > WAITS_FOR_SENTENCE_END) saidAll();
        while (!cues.isEmpty() && cues.peek().end() <= now) cues.poll();
        LipSync.Cue cue = cues.peek();
        Mouth shape = cue != null && cue.start() <= now ? cue.mouth() : null;
        float weight = shape == null ? 0 : cue.weight();
        float lips = follow(passed, MOUTH_FOLLOWS);
        for (Mouth each : Mouth.values()) {
            float want = each == shape ? weight : 0;
            mouth[each.ordinal()] += (want - mouth[each.ordinal()]) * lips;
        }
        float wantJaw = shape == null ? 0 : weight * switch (shape) {
            case AA -> 0.55f;
            case OO -> 0.25f;
            case EE, UH -> 0.18f;
            case FV -> 0.06f;
            case MBP -> 0f;
        };
        jaw += (wantJaw - jaw) * lips;

        float blink = blink();

        boolean moving = Math.abs(turn) > 0.002 || Math.abs(nod) > 0.002 || Math.abs(tilt) > 0.002 || jaw > 0.01;
        if (mood != Mood.REST || moving) {
            restSince = now;
        } else {
            // Arrived: exactly the resting pose, so that the still picture is the same every time.
            turn = 0;
            nod = 0;
            tilt = 0;
            jaw = 0;
            java.util.Arrays.fill(mouth, 0);
        }
        return new Pose(turn, nod, tilt, blink, jaw, mouth.clone());
    }

    /** Eyes close quickly and open a little slower, at irregular intervals; less often while thinking. */
    private float blink() {
        if (blinkStart < 0 && now >= nextBlink && mood != Mood.REST) blinkStart = now;
        if (blinkStart < 0) return 0;
        double since = now - blinkStart;
        if (since < BLINK_CLOSES) return (float) (since / BLINK_CLOSES);
        if (since < BLINK_CLOSES + BLINK_OPENS) return (float) (1 - (since - BLINK_CLOSES) / BLINK_OPENS);
        blinkStart = -1;
        nextBlink = now + (mood == Mood.THINKING ? 4 : 2.2) + chance() * 3.5;
        return 0;
    }

    /** The share of the remaining way covered in a span of time. */
    private static float follow(double passed, double within) {
        return (float) (1 - Math.exp(-3 * passed / within));
    }

    /** The same irregular sequence every time, so the figure behaves the same in every test. */
    private double chance() {
        dice = (dice * 0x5DEECE66DL + 0xBL) & ((1L << 48) - 1);
        return (dice >>> 22) / (double) (1 << 26);
    }
}
