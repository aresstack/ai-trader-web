package com.aresstack.aitrader.application.briefing;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * What the application knows about companies without asking anyone: the industry they belong to and, in one
 * German sentence, what they do. The industries are its own, plain ones ("Halbleiter", "Fluggesellschaften"),
 * the same for American, German and other companies, so that a share finds its neighbours whatever its
 * market. Covers the members of the large American, German and European indexes and Japan's Nikkei.
 *
 * <p>The list is a text resource; its header names where the assignment comes from. A company that is
 * missing has no industry rather than a guessed one.
 */
public final class CompanyDirectory {
    private static final String RESOURCE = "companies.tsv";
    private static CompanyDirectory bundled;

    /**
     * @param industry industry in plain German, e.g. "Halbleiter"
     * @param portrait what the company does in one sentence, without its name; empty when nobody wrote one yet
     */
    public record Entry(String isin, String industry, String portrait) {
        public Entry {
            isin = isin.strip().toUpperCase(Locale.ROOT);
            industry = industry == null ? "" : industry.strip();
            portrait = portrait == null ? "" : portrait.strip();
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    private CompanyDirectory(Collection<Entry> known) {
        for (Entry entry : known) entries.putIfAbsent(entry.isin(), entry);
    }

    public static CompanyDirectory of(Collection<Entry> entries) {
        return new CompanyDirectory(entries);
    }

    public static CompanyDirectory none() {
        return of(List.of());
    }

    /** The list shipped with the application. */
    public static synchronized CompanyDirectory bundled() {
        if (bundled == null) {
            try (InputStream in = CompanyDirectory.class.getResourceAsStream(RESOURCE)) {
                if (in == null) throw new IllegalStateException("Firmenliste fehlt: " + RESOURCE);
                bundled = parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
            } catch (IOException unreadable) {
                throw new UncheckedIOException(unreadable);
            }
        }
        return bundled;
    }

    /** @param lines {@code ISIN <tab> industry [<tab> sentence]}; lines starting with {@code #} and blank lines are skipped */
    public static CompanyDirectory parse(List<String> lines) {
        List<Entry> read = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t");
            if (parts.length < 2 || parts[0].isBlank() || parts[1].isBlank()) continue;
            read.add(new Entry(parts[0], parts[1], parts.length > 2 ? parts[2] : ""));
        }
        return of(read);
    }

    /** Both lists together; this one's entry wins where both know a company. */
    public CompanyDirectory and(CompanyDirectory other) {
        List<Entry> all = new ArrayList<>(entries.values());
        all.addAll(other.entries.values());
        return of(all);
    }

    public Optional<Entry> of(String isin) {
        return isin == null ? Optional.empty() : Optional.ofNullable(entries.get(isin.strip().toUpperCase(Locale.ROOT)));
    }

    /** The industry of a company; empty when it is not known. */
    public String industryOf(String isin) {
        return of(isin).map(Entry::industry).orElse("");
    }

    /** The ISINs of an industry's companies, in the order of the list. */
    public List<String> members(String industry) {
        if (industry == null || industry.isBlank()) return List.of();
        return entries.values().stream().filter(entry -> entry.industry().equalsIgnoreCase(industry.strip())).map(Entry::isin).toList();
    }

    public List<String> industries() {
        TreeSet<String> names = new TreeSet<>(java.text.Collator.getInstance(Locale.GERMAN));
        entries.values().forEach(entry -> names.add(entry.industry()));
        return List.copyOf(names);
    }

    public int size() {
        return entries.size();
    }
}
