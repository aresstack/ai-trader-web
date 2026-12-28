package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.LeadIndex;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Which index stands for which country. The list is a text resource, one line per country, and only names
 * indexes the broker's index overview really lists, so every line can be asked for by its ISIN.
 */
public final class LeadIndexes {
    private static final String RESOURCE = "lead-indexes.tsv";

    private LeadIndexes() {
    }

    /** The list shipped with the application, one index per country. */
    public static List<LeadIndex> bundled() {
        try (InputStream in = LeadIndexes.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Leitindizes fehlen: " + RESOURCE);
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) lines.add(line);
            }
            return parse(lines);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /**
     * @param lines {@code code <tab> name <tab> ISIN [<tab> note]}; lines starting with {@code #} and blank lines
     *              are skipped, and so is a second line for a country already read
     */
    public static List<LeadIndex> parse(List<String> lines) {
        List<LeadIndex> read = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t");
            if (parts.length < 3) continue;
            String code = parts[0].strip();
            if (code.isEmpty() || parts[2].isBlank() || read.stream().anyMatch(index -> index.countryCode().equals(code))) continue;
            read.add(new LeadIndex(code, parts[1].strip(), parts[2].strip(), parts.length > 3 ? parts[3] : ""));
        }
        return List.copyOf(read);
    }
}
