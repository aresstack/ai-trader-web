package com.aresstack.aitrader.adapter.context;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Properties;

/**
 * Counts the requests of one day (UTC, as the providers count) against a provider's free allowance and keeps
 * the count in a file, so restarting the application does not spend the allowance twice.
 */
public final class DailyBudget {
    private final Path file;
    private final int perDay;
    private final Clock clock;
    private LocalDate day;
    private int used;

    /** @param file where the count is kept; null keeps it in memory only */
    public DailyBudget(Path file, int perDay, Clock clock) {
        this.file = file;
        this.perDay = perDay;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        if (file != null && Files.isRegularFile(file)) {
            Properties stored = new Properties();
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                stored.load(reader);
                day = LocalDate.parse(stored.getProperty("day", ""));
                used = Integer.parseInt(stored.getProperty("used", "0"));
            } catch (IOException | RuntimeException damaged) {
                day = null;
                used = 0;
            }
        }
    }

    public int perDay() {
        return perDay;
    }

    public synchronized int left() {
        roll();
        return Math.max(0, perDay - used);
    }

    /** Takes one request from today's allowance; false when it is spent. */
    public synchronized boolean take() {
        roll();
        if (used >= perDay) return false;
        used++;
        store();
        return true;
    }

    /** The provider said the allowance is spent, e.g. because another program used the same key. */
    public synchronized void spent() {
        roll();
        used = perDay;
        store();
    }

    private void roll() {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        if (!today.equals(day)) {
            day = today;
            used = 0;
        }
    }

    private void store() {
        if (file == null) return;
        Properties values = new Properties();
        values.setProperty("day", day.toString());
        values.setProperty("used", Integer.toString(used));
        try {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                values.store(writer, null);
            }
        } catch (IOException unwritable) {
            // The count then lives for this session only.
        }
    }
}
