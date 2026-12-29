package com.aresstack.aitrader.adapter.avatar;

import java.io.BufferedOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Draws a figure saying recorded sentences, picture by picture at 25 a second, so that picture and sound can be
 * put together into a film and the movement of the mouth judged against the voice:
 * {@code gradlew :ai-trader-adapter-avatar:speakingPreview -Pfigure=avatars/politik.glb -Plines=<file> -Pout=<file>}.
 * Every line of the file is {@code <seconds at which it begins>|<wav>|<sentence>}; the last line gives only the
 * seconds at which the film ends. The pictures are written one after the other as raw BGRA, 800 x 800.
 */
public final class SpeakingPreview {
    private static final int PICTURES_A_SECOND = 25;

    private record Line(double begins, Sound sound, String sentence) { }

    private SpeakingPreview() {
    }

    public static void main(String[] args) throws Exception {
        List<Line> lines = new ArrayList<>();
        double ends = 0;
        for (String line : Files.readAllLines(Path.of(args[1]))) {
            String[] parts = line.split("\\|", 3);
            if (parts.length < 3) ends = Double.parseDouble(parts[0]);
            else lines.add(new Line(Double.parseDouble(parts[0]), Wavs.read(Files.readAllBytes(Path.of(parts[1]))), parts[2]));
        }
        int pictures = (int) Math.round(ends * PICTURES_A_SECOND);
        long[] nanos = {0};
        Performance performance = new Performance(() -> nanos[0]);
        performance.mood(Mood.LISTENING);
        int[] asked = {0};
        int[] next = {0};
        double[] soundEnds = {-1};
        Acting acting = ignored -> {
            // One picture is one twenty-fifth of a second, however long the engine takes to draw it.
            double now = asked[0]++ / (double) PICTURES_A_SECOND;
            if (soundEnds[0] >= 0 && now >= soundEnds[0]) {
                performance.silent();
                soundEnds[0] = -1;
                if (next[0] >= lines.size()) performance.mood(Mood.LISTENING);
            }
            if (next[0] < lines.size() && now >= lines.get(next[0]).begins()) {
                Line line = lines.get(next[0]++);
                performance.mood(Mood.SPEAKING);
                nanos[0] = Math.round(line.begins() * 1e9);
                performance.sounds(line.sentence(), line.sound());
                soundEnds[0] = line.begins() + line.sound().seconds();
            }
            nanos[0] = Math.round(now * 1e9);
            return performance.pose(now);
        };
        CountDownLatch done = new CountDownLatch(1);
        int[] written = {0};
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(Path.of(args[2])), 1 << 22)) {
            byte[] picture = new byte[AvatarStage.WIDTH * AvatarStage.HEIGHT * 4];
            AvatarStage stage = AvatarStage.open(args[0], acting, (bgra, width, height) -> {
                if (written[0] >= pictures) return;
                bgra.get(picture);
                try {
                    out.write(picture);
                } catch (java.io.IOException failed) {
                    throw new java.io.UncheckedIOException(failed);
                }
                if (++written[0] == pictures) done.countDown();
            });
            if (!done.await(30, TimeUnit.MINUTES)) throw new IllegalStateException("only " + written[0] + " pictures");
            stage.close();
        } finally {
            AvatarStage.shutdown();
        }
        System.out.println(written[0] + " pictures");
    }
}
