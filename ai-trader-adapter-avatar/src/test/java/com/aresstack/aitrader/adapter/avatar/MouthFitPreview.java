package com.aresstack.aitrader.adapter.avatar;

import java.nio.file.Files;
import java.nio.file.Path;

/** Prints how a sentence's mouth shapes fall onto a recording of it: {@code <wav> <sentence>}. */
public final class MouthFitPreview {
    public static void main(String[] args) throws Exception {
        Sound sound = Wavs.read(Files.readAllBytes(Path.of(args[0])));
        long started = System.nanoTime();
        var cues = MouthFit.of(args[1], sound);
        System.err.printf("fitted in %.1f ms%n", (System.nanoTime() - started) / 1e6);
        MouthFit.Heard heard = MouthFit.Heard.of(sound, MouthFit.PIECE);
        for (int i = 0; i < heard.pieces(); i++) System.out.printf(java.util.Locale.ROOT, "H %.2f %.3f %.3f%n", i * MouthFit.PIECE, heard.level()[i], heard.hiss()[i]);
        for (LipSync.Cue cue : cues) System.out.printf(java.util.Locale.ROOT, "C %.2f %.2f %s %s %.2f%n", cue.start(), cue.end(), cue.mouth(), cue.kind(), cue.weight());
        for (LipSync.Cue cue : LipSync.of(args[1])) System.out.printf(java.util.Locale.ROOT, "T %.3f %.3f %s %s%n", cue.start(), cue.end(), cue.mouth(), cue.kind());
    }
}
