package com.aresstack.aitrader.application.indexes;

import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketIndex;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * What people call the indexes of the market overview, where they look for them and what each of them is about. The broker's
 * own names are full of what only computers need: "S&P 500 INDEX,RTH", "DAXsector Software Performance-In..".
 */
public final class IndexGuide {
    private static final String RESOURCE = "index-guide.tsv";

    /** The headings of the list, in their order. */
    public enum Heading {
        DE("Deutschland", false), US("USA", false), EARLY("Vor und nach der Börse", false), EU("Europa", false), ASIA("Asien", false),
        AMERICA("Kanada und Südamerika", false), WORLD("Welt", false),
        SECTOR_DE("Branchen Deutschland", true), SECTOR_EU("Branchen Europa", true), SECTOR_US("Branchen USA", true);

        private final String label;
        private final boolean sectors;

        Heading(String label, boolean sectors) {
            this.label = label;
            this.sectors = sectors;
        }

        public String label() {
            return label;
        }

        /** Whether the indexes below it stand for a line of business each. */
        public boolean sectors() {
            return sectors;
        }

        /** The country, else the region, that everything below it belongs to; none for indexes from all over. */
        public Optional<String> home() {
            return switch (this) {
                case DE, SECTOR_DE -> Optional.of("Deutschland");
                case US, SECTOR_US -> Optional.of("USA");
                case EU, SECTOR_EU -> Optional.of(MarketGeography.EUROPE);
                case ASIA -> Optional.of(MarketGeography.ASIA);
                case AMERICA -> Optional.of(MarketGeography.AMERICAS);
                case EARLY, WORLD -> Optional.empty();
            };
        }
    }

    /**
     * One index.
     *
     * @param main    shown at once; the others only on request
     * @param sector  the line of business it stands for; empty for a whole market
     * @param name    the name people know it by
     * @param meaning what it is, in one or two sentences
     * @param place   its place among all of them
     */
    public record About(String isin, Heading heading, boolean main, String sector, String name, String meaning, int place) {
        /** The name below its own heading, which says the country already: "Auto" instead of "Auto Deutschland". */
        public String brief() {
            String country = switch (heading) {
                case SECTOR_DE -> " Deutschland";
                case SECTOR_EU -> " Europa";
                case SECTOR_US -> " USA";
                default -> "";
            };
            return !country.isEmpty() && name.endsWith(country) ? name.substring(0, name.length() - country.length()) : name;
        }
    }

    private static final class Bundled {
        private static final IndexGuide GUIDE = read();
    }

    private final Map<String, About> known = new HashMap<>();

    private IndexGuide(List<String> lines) {
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length != 6) throw new IllegalStateException("Unlesbare Zeile im Verzeichnis der Indizes: " + line);
            About about = new About(parts[0], Heading.valueOf(parts[1]), parts[2].equals("1"), parts[3], parts[4], parts[5], known.size());
            if (known.putIfAbsent(about.isin(), about) != null) throw new IllegalStateException("Doppelt im Verzeichnis der Indizes: " + about.isin());
        }
    }

    /** The guide shipped with the application; read on first use. */
    public static IndexGuide bundled() {
        return Bundled.GUIDE;
    }

    /** @param lines ISIN, heading, 1 or 2, line of business, name and meaning, separated by tabs */
    static IndexGuide of(List<String> lines) {
        return new IndexGuide(lines);
    }

    private static IndexGuide read() {
        try (InputStream in = IndexGuide.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Verzeichnis der Indizes fehlt: " + RESOURCE);
            return of(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    public Optional<About> about(String isin) {
        return isin == null ? Optional.empty() : Optional.ofNullable(known.get(isin.strip().toUpperCase(Locale.ROOT)));
    }

    public int size() {
        return known.size();
    }

    /** All of them in the order of the list. */
    public List<About> all() {
        return known.values().stream().sorted(Comparator.comparingInt(About::place)).toList();
    }

    /** The name people know the index by; for one that is missing here the broker's, as far as it can be read. */
    public String name(MarketIndex index) {
        return about(index.isin()).map(About::name).orElseGet(() -> plain(index.name()));
    }

    /** What the index is, in one or two sentences; empty when nobody has written it down. */
    public String meaning(String isin) {
        return about(isin).map(About::meaning).orElse("");
    }

    /** The broker's name without trade marks, kinds of calculation and what was cut off. */
    static String plain(String name) {
        String text = name.replaceAll("[®©™]", " ").replaceAll("\\.\\.+$", "")
                .replaceAll("(?i)\\s*\\((?:kurs|price|performance|net|gross|total|eur|usd|gbp|chf)\\b[^)]*\\)", "").replaceAll("\\s*\\([^)]*$", "")
                .replaceAll("(?i)[\\s,]+(?:performance-?(?:index|inde|ind|in|i)?|index|index,\\s*rth|pr)\\s*$", "").replaceAll("\\s+", " ").strip();
        return text.isEmpty() ? name.strip() : text;
    }
}
