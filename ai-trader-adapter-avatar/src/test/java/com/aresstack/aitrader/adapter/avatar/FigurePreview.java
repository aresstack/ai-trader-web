package com.aresstack.aitrader.adapter.avatar;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Draws a figure in a few telling poses and saves the pictures, to judge a model while it is being built:
 * {@code gradlew :ai-trader-adapter-avatar:figurePreview -Pfigure=avatars/politik.glb -Pout=/some/folder}.
 */
public final class FigurePreview {
    private FigurePreview() {
    }

    public static void main(String[] args) throws Exception {
        String model = args[0];
        File folder = new File(args[1]);
        folder.mkdirs();
        Map<String, Pose> poses = new LinkedHashMap<>();
        poses.put("rest", Pose.REST);
        poses.put("turned", new Pose(0.3f, 0.05f, 0.03f, 0, 0, new float[Mouth.values().length]));
        // The whole figure seen from further round, to judge hair and clothes from the side.
        poses.put("turned-left", new Pose(-0.3f, 0.05f, 0.03f, 0, 0, new float[Mouth.values().length]));
        // The head as it is held while thinking and while nodding in a conversation: what the user sees most.
        poses.put("thinking", new Pose(-0.19f, -0.087f, -0.052f, 0, 0, new float[Mouth.values().length]));
        poses.put("nodding", new Pose(0, 0.13f, 0.044f, 0, 0, new float[Mouth.values().length]));
        poses.put("round-270", Pose.REST);
        poses.put("round-300", Pose.REST);
        poses.put("round-330", Pose.REST);
        poses.put("round-30", Pose.REST);
        poses.put("round-60", Pose.REST);
        poses.put("round-90", Pose.REST);
        poses.put("round-180", Pose.REST);
        poses.put("blink", new Pose(0, 0, 0, 1, 0, new float[Mouth.values().length]));
        for (Mouth mouth : Mouth.values()) {
            float[] weights = new float[Mouth.values().length];
            weights[mouth.ordinal()] = 1;
            poses.put("mouth-" + mouth.name(), new Pose(0, 0, 0, 0, 0, weights));
        }
        try {
            // How long the figure takes to appear and how many pictures a second the engine manages with it.
            java.util.concurrent.atomic.AtomicInteger drawn = new java.util.concurrent.atomic.AtomicInteger();
            CountDownLatch first = new CountDownLatch(1);
            long asked = System.nanoTime();
            AvatarStage timed = AvatarStage.open(model, seconds -> new Pose((float) Math.sin(seconds) * 0.3f, 0, 0,
                    0, 0, new float[Mouth.values().length]), (bgra, width, height) -> {
                drawn.incrementAndGet();
                first.countDown();
            });
            first.await(60, TimeUnit.SECONDS);
            long appeared = System.nanoTime();
            int before = drawn.get();
            Thread.sleep(4000);
            System.out.printf("first picture after %.2f s, then %.1f pictures a second%n", (appeared - asked) / 1e9,
                    (drawn.get() - before) / 4.0);
            timed.close();
            for (Map.Entry<String, Pose> pose : poses.entrySet()) {
                System.setProperty("aitrader.advisor.figure.turned",
                        pose.getKey().startsWith("round-") ? pose.getKey().substring(6) : "0");
                CountDownLatch taken = new CountDownLatch(3);
                BufferedImage picture = new BufferedImage(AvatarStage.WIDTH, AvatarStage.HEIGHT,
                        BufferedImage.TYPE_INT_ARGB);
                AvatarStage stage = AvatarStage.open(model, seconds -> pose.getValue(), (bgra, width, height) -> {
                    if (taken.getCount() == 1) {
                        for (int y = 0; y < height; y++) {
                            for (int x = 0; x < width; x++) {
                                int i = (y * width + x) * 4;
                                picture.setRGB(x, y, ((bgra.get(i + 3) & 255) << 24) | ((bgra.get(i + 2) & 255) << 16)
                                        | ((bgra.get(i + 1) & 255) << 8) | (bgra.get(i) & 255));
                            }
                        }
                    }
                    taken.countDown();
                });
                taken.await(20, TimeUnit.SECONDS);
                stage.close();
                ImageIO.write(picture, "png", new File(folder, pose.getKey() + ".png"));
            }
        } finally {
            AvatarStage.shutdown();
        }
    }
}
