package com.aresstack.aitrader.adapter.windows;

import java.awt.AWTException;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

/**
 * Windows' own notices, through the notification area of the task bar. Windows shows such a notice only for a
 * program with an icon there, so the icon comes with the first notice and leaves again a while after the last one;
 * nothing stands there for good. All of it happens on one thread of its own, so the window never waits for it.
 */
public final class WindowsNotices implements SystemNotices {
    private static final System.Logger LOG = System.getLogger(WindowsNotices.class.getName());
    /** What Windows takes at most; longer texts are cut here instead of in the middle of a word there. */
    static final int TITLE = 63, TEXT = 250;
    /** So long the icon stays after the last notice: the user may still click on that one. */
    private static final long STAYS = 90;

    private final String program;
    private final IconPictures pictures;
    private final ScheduledExecutorService thread = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread own = new Thread(task, "system-notices");
        own.setDaemon(true);
        return own;
    });
    // Only touched on the thread above; the click arrives on a thread of AWT.
    private TrayIcon icon;
    private ScheduledFuture<?> leaving;
    private volatile Runnable clicked;
    private volatile String problem = "";

    private WindowsNotices(String program, IconPictures pictures) {
        this.program = program;
        this.pictures = pictures;
    }

    /**
     * The notices of this computer, or none with the reason.
     *
     * @param program  the program's name, for the icon in the task bar
     * @param pictures the program's icon by size
     */
    public static SystemNotices detect(String program, IconPictures pictures) {
        String os = System.getProperty("os.name", "");
        if (!os.toLowerCase(Locale.ROOT).contains("win")) return SystemNotices.none("Nur unter Windows möglich.");
        return new WindowsNotices(program, pictures);
    }

    @Override public boolean available() {
        return problem.isEmpty();
    }

    @Override public String unavailableReason() {
        return problem;
    }

    @Override public void show(String title, String text, Runnable clicked) {
        run(() -> {
            if (!present()) return;
            this.clicked = clicked;
            // A notice needs a text; without one Windows shows none.
            icon.displayMessage(cut(title, TITLE), text == null || text.isBlank() ? " " : cut(text, TEXT), TrayIcon.MessageType.NONE);
            if (leaving != null) leaving.cancel(false);
            leaving = thread.schedule(this::leave, STAYS, TimeUnit.SECONDS);
        });
    }

    @Override public void close() {
        run(this::leave);
        thread.shutdown();
        try {
            // An icon left behind would stay in the task bar until the mouse passes over it.
            if (!thread.awaitTermination(2, TimeUnit.SECONDS)) thread.shutdownNow();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean present() {
        if (icon != null) return true;
        if (GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) {
            problem = "Windows bietet dem Programm gerade keine Benachrichtigungen an.";
            return false;
        }
        try {
            SystemTray tray = SystemTray.getSystemTray();
            TrayIcon next = new TrayIcon(picture(tray.getTrayIconSize()), program);
            next.setImageAutoSize(true);
            next.addActionListener(event -> {
                Runnable open = clicked;
                if (open != null) open.run();
            });
            tray.add(next);
            icon = next;
            problem = "";
            return true;
        } catch (AWTException | RuntimeException refused) {
            problem = "Windows nimmt gerade keine Benachrichtigungen an.";
            LOG.log(System.Logger.Level.WARNING, "No icon in the notification area", refused);
            return false;
        }
    }

    private void leave() {
        TrayIcon last = icon;
        icon = null;
        clicked = null;
        if (last != null) SystemTray.getSystemTray().remove(last);
    }

    /** The smallest picture that fills the place, so that it stays sharp. */
    private Image picture(Dimension place) {
        byte[] png = pictures == null ? new byte[0] : pictures.pictureFor(Math.max(place.width, place.height));
        try {
            BufferedImage image = png.length == 0 ? null : ImageIO.read(new ByteArrayInputStream(png));
            if (image != null) return image;
        } catch (IOException unreadable) {
            // Without its picture the notice still comes.
        }
        return new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
    }

    private void run(Runnable step) {
        try {
            thread.execute(() -> {
                try {
                    step.run();
                } catch (RuntimeException | LinkageError failure) {
                    problem = "Windows zeigt gerade keine Benachrichtigungen an.";
                    LOG.log(System.Logger.Level.WARNING, "Notice of the operating system failed", failure);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException closed) {
            // The program is ending.
        }
    }

    /** The text at most this long, cut between two words. */
    static String cut(String text, int most) {
        String clean = text == null ? "" : text.strip();
        if (clean.length() <= most) return clean;
        int end = clean.lastIndexOf(' ', most - 1);
        return clean.substring(0, end > most / 2 ? end : most - 1).stripTrailing() + "…";
    }
}
