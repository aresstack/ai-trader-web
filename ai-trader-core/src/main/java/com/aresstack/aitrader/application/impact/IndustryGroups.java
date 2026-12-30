package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The industry groups shipped with the application, and what somebody means who names an industry in words. */
public final class IndustryGroups {
    private static final class Bundled {
        static final IndustryGroups GROUPS = new IndustryGroups(TableFile.rows("industry-groups.tsv", 5));
    }

    private final Map<String, IndustryGroup> byCode = new LinkedHashMap<>();
    private final Map<String, IndustryGroup> byIndustry = new HashMap<>();
    private final Map<String, IndustryGroup> byWord = new LinkedHashMap<>();

    public static IndustryGroups bundled() {
        return Bundled.GROUPS;
    }

    /** @param rows code, label, industries, "rest" and the words somebody may use for it */
    IndustryGroups(List<String[]> rows) {
        for (String[] row : rows) {
            List<String> industries = Arrays.stream(row[2].split(",")).map(String::strip).toList();
            IndustryGroup group = new IndustryGroup(row[0], row[1], industries, row[3].equals("rest"));
            byCode.put(group.code(), group);
            for (String industry : industries) byIndustry.put(industry, group);
            for (String word : row[4].split("\\|")) if (!word.isBlank()) byWord.put(plain(word), group);
        }
    }

    public List<IndustryGroup> all() {
        return List.copyOf(byCode.values());
    }

    public Optional<IndustryGroup> find(String code) {
        return Optional.ofNullable(byCode.get(code));
    }

    /** The group an industry of the company directory belongs to. */
    public IndustryGroup of(String industry) {
        return byIndustry.getOrDefault(industry == null ? "" : industry, IndustryGroup.UNKNOWN);
    }

    /**
     * What somebody means by "Autos", "Automobilsektor", "Fluggesellschaften" or "Technologie": a group first, then a
     * single industry of the company directory, then a whole sector, and at last the group whose word is part of it.
     */
    public Optional<IndustryChoice> named(String words) {
        String asked = plain(words);
        if (asked.isEmpty()) return Optional.empty();
        for (IndustryGroup group : byCode.values()) {
            if (plain(group.label()).equals(asked) || group.code().equals(asked)) return Optional.of(IndustryChoice.of(group));
        }
        for (String industry : byIndustry.keySet()) {
            if (plain(industry).equals(asked)) return Optional.of(IndustryChoice.ofIndustry(industry));
        }
        Optional<Sector> sector = Sector.of(asked);
        if (sector.isPresent()) return sector.map(IndustryChoice::of);
        List<String> known = new ArrayList<>(byWord.keySet());
        return known.stream().filter(word -> holds(asked, word)).max(java.util.Comparator.comparingInt(String::length))
                .map(word -> IndustryChoice.of(byWord.get(word)));
    }

    /** A short word like "öl" has to stand alone or begin a word; a long one also counts inside another. */
    private static boolean holds(String asked, String word) {
        if (word.length() > 4) return asked.contains(word);
        return (" " + asked).contains(" " + word);
    }

    /** All names a question may use, for an answer that says what there is. */
    public Set<String> labels() {
        Set<String> labels = new java.util.TreeSet<>(java.text.Collator.getInstance(Locale.GERMAN));
        byCode.values().forEach(group -> labels.add(group.label()));
        return labels;
    }

    private static String plain(String text) {
        return text == null ? "" : text.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{N}-]+", " ").strip();
    }
}
