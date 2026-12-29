package com.aresstack.hermes.speech;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What Orpheus writes and what the SNAC sound decoder reads. Orpheus is a language model that writes speech as
 * tokens named {@code <custom_token_N>}: seven per frame of 2048 samples (85 ms at 24 kHz), each position of the
 * seven with its own range of 4096 numbers. SNAC wants them as three layers: one coarse code per frame, two
 * middle ones and four fine ones.
 */
final class OrpheusCodes {
    static final int SAMPLE_RATE = 24_000;
    static final int SAMPLES_PER_FRAME = 2048;
    private static final int CODES = 4096;
    /** The first ten custom tokens are marks (start and end of speech and the like), not sound. */
    private static final int MARKS = 10;
    private static final Pattern TOKEN = Pattern.compile("<custom_token_(\\d{1,7})>");

    private OrpheusCodes() {
    }

    /** What to send to the model so that {@code speaker} says {@code text}. */
    static String prompt(String speaker, String text) {
        // <|audio|> opens the speaker's turn, <|eot_id|><custom_token_4> closes it: the layout the model was
        // trained with, as llama.cpp names those tokens.
        return "<|audio|>" + speaker + ": " + text.strip() + "<|eot_id|><custom_token_4>";
    }

    /**
     * The sound codes in what the model wrote, in whole frames of seven. A token that is a mark or that does not
     * belong at its position is left out, as the reference decoder does.
     */
    static int[] codes(CharSequence written) {
        List<Integer> codes = new ArrayList<>();
        Matcher token = TOKEN.matcher(written);
        while (token.find()) {
            int code = Integer.parseInt(token.group(1)) - MARKS - (codes.size() % 7) * CODES;
            if (code >= 0 && code < CODES) codes.add(code);
        }
        int[] whole = new int[codes.size() / 7 * 7];
        for (int i = 0; i < whole.length; i++) whole[i] = codes.get(i);
        return whole;
    }

    /**
     * The three layers SNAC decodes: of each frame's seven codes the first is the coarse one, the second and
     * fifth the middle ones, the others the fine ones.
     */
    static long[][] layers(int[] codes) {
        int frames = codes.length / 7;
        long[] coarse = new long[frames];
        long[] middle = new long[frames * 2];
        long[] fine = new long[frames * 4];
        for (int frame = 0; frame < frames; frame++) {
            int at = frame * 7;
            coarse[frame] = codes[at];
            middle[frame * 2] = codes[at + 1];
            middle[frame * 2 + 1] = codes[at + 4];
            fine[frame * 4] = codes[at + 2];
            fine[frame * 4 + 1] = codes[at + 3];
            fine[frame * 4 + 2] = codes[at + 5];
            fine[frame * 4 + 3] = codes[at + 6];
        }
        return new long[][]{coarse, middle, fine};
    }

    /** How many tokens a sentence may take: about 83 per second of speech, with room to spare. */
    static int budget(String sentence) {
        return Math.min(3800, 250 + sentence.length() * 9);
    }
}
